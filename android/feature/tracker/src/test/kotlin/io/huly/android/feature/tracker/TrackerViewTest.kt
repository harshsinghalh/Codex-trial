// SPDX-License-Identifier: EPL-2.0
package io.huly.android.feature.tracker

import io.huly.android.core.enginebridge.Membership
import io.huly.android.core.enginebridge.Record
import io.huly.android.core.enginebridge.groupEnvelope
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.persistentMapOf
import kotlinx.collections.immutable.persistentSetOf
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

internal val issueRow =
    Record("a", ISSUE, "Connect sync", """{"space":"p","status":"open","kind":"bug","identifier":"T-1"}""")
internal val openLane = Lane("open", "Open", persistentListOf(issueRow.ticket()))
internal val projectCatalog =
    Catalog(
        Record("p", PROJECT, "Project", "{}"),
        Membership("account", "id", persistentSetOf("id"), false),
        Options(persistentListOf(Choice("target", "Mobile"))),
        Options(persistentListOf(Choice("target", "Winter", "Planned"))),
    )

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class TrackerViewTest {
    private val empty = SavedViews("account", "p")
    private val filter = IssueView(Grouping.Milestone, Ordering.Updated, "open", 1, "target", "")

    @Test fun queryFiltersBeforeLimitAndDoesNotChangeBoardRank() {
        val base = IssueWindow("project 'one'").next()
        val window = base.show(filter).moreMatches().moreMatches()
        val query = requireNotNull(window.listQuery())
        val where = JSONObject(query.filter)
        assertEquals(base.project, where.getString("space"))
        assertEquals("open", where.getString("status"))
        assertEquals(1, where.getInt("priority"))
        assertEquals("target", where.getString("component"))
        assertTrue(where.has("milestone") && where.isNull("milestone"))
        assertEquals(-1, JSONObject(query.options).getJSONObject("sort").getInt("modifiedOn"))
        assertEquals(1501, JSONObject(query.options).getInt("limit"))
        assertEquals(window, IssueWindow.restore(window.snapshot()))
        assertEquals(base.query(), window.query())
        assertNull(window.copy(board = true).listQuery())
        assertNull(window.show(IssueView(group = Grouping.None)).listQuery())
        assertEquals(500, window.show(filter.copy(priority = null)).filteredCount)
        assertThrows(IllegalArgumentException::class.java) { IssueView(priority = 5) }
    }

    @Test fun privateViewRoundTripRequiresExplicitReplacementAndSameScope() {
        val saved = empty.save("  Winter  ", filter)
        assertEquals(saved, empty.load(saved.encode()))
        val existing = requireNotNull(saved.find("WINTER"))
        assertThrows(IllegalArgumentException::class.java) { saved.save("winter", IssueView()) }
        val next = saved.save("Winter", IssueView(), existing)
        assertEquals(IssueView(), next.entries.single().view)
        assertNull(next.delete(next.entries.single()).encode())
        assertThrows(IllegalArgumentException::class.java) { SavedViews("other", "p").load(saved.encode()) }
        assertThrows(IllegalArgumentException::class.java) { SavedViews("account", "other").load(saved.encode()) }
        assertTrue(SavedViews("a.b", "c").key != SavedViews("a", "b.c").key)
    }

    @Test fun invalidOrFutureDataCannotOverwriteViews() {
        val full = (1..MAX_VIEWS).fold(empty) { views, i -> views.save("v$i", filter) }
        assertThrows(IllegalArgumentException::class.java) { full.save("extra", filter) }
        assertThrows(IllegalArgumentException::class.java) { empty.save(" ", filter) }
        assertThrows(IllegalArgumentException::class.java) { empty.save("x".repeat(MAX_VIEW_NAME + 1), filter) }
        val obj = JSONObject(requireNotNull(full.encode()))
        assertThrows(IllegalArgumentException::class.java) { empty.load(obj.put("format", 2).toString()) }
        obj
            .put("format", 1)
            .getJSONArray("views")
            .getJSONObject(0)
            .put("group", "Unknown")
        assertThrows(IllegalArgumentException::class.java) { empty.load(obj.toString()) }
    }

    @Test fun groupingRetainsUnknownAndUnassignedReferencesInQueryOrder() {
        val row = issueRow.ticket()
        val tickets =
            listOf(
                row,
                row.copy(component = "other"),
                row.copy(component = "target", priority = 2),
                row.copy(component = "target", priority = 1),
            )
        val view = IssueView(group = Grouping.Component)
        val lanes = view.grouped(tickets, listOf(openLane), projectCatalog, "SYNC")
        assertEquals(listOf("Mobile", "Unassigned", "other"), lanes.map { it.title })
        assertEquals(listOf(2, 1), lanes.first().cards.map { it.priority })
        assertEquals(
            tickets,
            IssueView(Grouping.None).grouped(tickets, emptyList(), projectCatalog, "t-1").single().cards,
        )
        assertTrue(view.grouped(tickets, emptyList(), projectCatalog, "missing").isEmpty())
    }

    @Test fun refreshInvalidatesMissingOrChangedSelections() {
        val selection = persistentMapOf(issueRow.id to issueRow)
        assertEquals(listOf(issueRow), listOf(openLane).resolveSelection(selection))
        assertNull(emptyList<Lane>().resolveSelection(selection))
        val row = issueRow.copy(title = "Changed")
        assertNull(listOf(openLane.copy(cards = persistentListOf(row.ticket()))).resolveSelection(selection))
        assertNull(listOf(openLane).resolveSelection(selection.put("missing", issueRow)))
    }

    @Test fun assignmentRejectsUnknownTargetsAndInvalidMembershipOrRows() {
        val field = ProjectField.Component
        val rows = listOf(issueRow)
        val catalog = projectCatalog
        assertTrue(catalog.assign(rows, field, "").isEmpty())
        assertThrows(IllegalArgumentException::class.java) { catalog.assign(rows, field, "missing") }
        val prior = issueRow.copy(id = "b", json = """{"space":"p","component":"missing"}""")
        assertTrue(catalog.assign(listOf(prior), field, "missing").isEmpty())
        assertThrows(IllegalArgumentException::class.java) { catalog.assign(rows + prior, field, "missing") }
        val guest = catalog.copy(member = catalog.member?.copy(readOnly = true))
        val archived = catalog.copy(project = catalog.project.copy(json = """{"archived":true}"""))
        listOf(guest, archived, catalog.copy(member = null)).forEach {
            assertThrows(IllegalArgumentException::class.java) { it.assign(rows, field, "target") }
        }
        listOf(
            rows + rows,
            listOf(issueRow.copy(type = PROJECT)),
            listOf(issueRow.copy(json = """{"space":"other"}""")),
        ).forEach {
            assertThrows(IllegalArgumentException::class.java) { catalog.assign(it, field, "target") }
        }
    }

    @Test fun milestoneChoicesUseProjectBeforeLimitAndShowLifecycle() {
        val field = ProjectField.Milestone
        val query = field.query("p", 200)
        assertEquals("p", JSONObject(query.filter).getString("space"))
        assertEquals(201, JSONObject(query.options).getInt("limit"))
        assertEquals(1, JSONObject(query.options).getJSONObject("sort").getInt("_id"))
        val row = Record("m", field.type, "Winter", """{"space":"p","status":1}""")
        val other = row.copy(json = """{"space":"other"}""")
        val options = Options(field.choices(listOf(row, other, issueRow), "p"))
        assertEquals("In progress", options.items.single().detail)
        assertEquals(listOf(null, "", "m"), options.withEmpty(true).items.map { it.id })
    }

    @Test fun projectUpdatesMatchPinnedWebHandlersAndEnvelope() {
        val fixture = JSONObject(requireNotNull(javaClass.getResource("/tracker.json")).readText())
        assertEquals(
            listOf("NoPriority") +
                Priority.entries.drop(1).map {
                    it.name
                },
            fixture.getJSONArray("priorities").names(),
        )
        assertEquals(
            listOf("Planned", "InProgress", "Completed", "Canceled"),
            fixture.getJSONArray("milestones").names(),
        )
        assertTrue(
            fixture
                .getJSONArray(
                    "grouping",
                ).names()
                .containsAll(Grouping.entries.map { if (it == Grouping.None) "NoGrouping" else it.name }),
        )
        assertTrue(
            fixture
                .getJSONArray(
                    "ordering",
                ).names()
                .containsAll(listOf("Manual", "Priority", "LastUpdated", "DueDate")),
        )
        val cases = fixture.getJSONArray("cases")
        assertEquals(8, cases.length())
        repeat(cases.length()) { checkCase(cases.getJSONObject(it)) }
    }

    private fun JSONArray.names() = (0 until length()).map { getString(it) }

    private fun checkCase(case: JSONObject) {
        val field = ProjectField.valueOf(case.getString("name"))
        val source = case.getJSONArray("issues")
        val rows =
            (0 until source.length()).map {
                val obj = source.getJSONObject(it)
                Record(obj.getString("_id"), obj.getString("_class"), "Issue", obj.toString())
            }
        val target = if (case.isNull("target")) "" else case.getString("target")
        val edits = projectCatalog.assign(rows, field, target)
        val expected = case.getJSONArray("changes")
        assertEquals(expected.length(), edits.size)
        if (edits.isNotEmpty()) {
            val group = JSONObject(groupEnvelope(edits, "actor"))
            assertEquals("core:class:TxApplyIf", group.getString("_class"))
            val txes = group.getJSONArray("txes")
            assertEquals(expected.length(), txes.length())
            repeat(expected.length()) {
                val tx = txes.getJSONObject(it)
                val change = expected.getJSONObject(it)
                assertEquals(change.getString("id"), tx.getString("objectId"))
                assertEquals(change.getJSONObject("patch").toString(), tx.getJSONObject("operations").toString())
            }
        }
    }
}
