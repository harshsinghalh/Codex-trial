// SPDX-License-Identifier: EPL-2.0
package io.huly.android.feature.tracker

import io.huly.android.core.enginebridge.Record
import kotlinx.collections.immutable.persistentListOf
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class IssueReferenceTest {
    private val project =
        projectCatalog.project.copy(
            json = """{"members":["a","a","b"],"type":"t","identifier":"P"}""",
        )
    private val bug = Record("bug", KIND, "Bug", """{"parent":"t","statuses":["open"]}""")
    private val assigned = issueRow.ticket().copy(assignee = "p1")

    @Test fun projectMemberUuidsAndPersonIdsUseDifferentPredicates() {
        val refs = project.assigneeRefs(listOf(assigned, assigned.copy(project = "q", assignee = "foreign")), "p2")
        assertEquals(listOf("a", "b"), refs.accounts)
        assertEquals(listOf("p1", "p2"), refs.people)
        val request = requireNotNull(refs.query(200))
        assertEquals(201, JSONObject(request.options).getInt("limit"))
        val queries = JSONObject(request.filter).getJSONArray("\$or")
        assertEquals(
            "a",
            queries
                .getJSONObject(0)
                .getJSONObject("personUuid")
                .getJSONArray("\$in")
                .getString(0),
        )
        assertEquals(
            "p1",
            queries
                .getJSONObject(1)
                .getJSONObject("_id")
                .getJSONArray("\$in")
                .getString(0),
        )
        assertNull(projectCatalog.project.assigneeRefs(emptyList(), null).query(2))
    }

    @Test fun namesOnlyResolveForRelevantPeopleAndUnassignedIsRetained() {
        val refs = project.assigneeRefs(listOf(assigned), null)
        val person = Record("p1", "contact:class:Person", "Doe,Jane", """{"personUuid":"previous"}""")
        val member = person.copy(id = "p2", title = "Lee,Sam", json = """{"personUuid":"b"}""")
        val directory = refs.choices(listOf(person, member, person.copy(id = "unrelated"), issueRow))
        assertEquals(listOf("Jane Doe", "Sam Lee"), directory.map { it.label })
        val catalog = projectCatalog.copy(people = Options(directory))
        val view = IssueView(group = Grouping.Assignee)
        val groups = view.grouped(listOf(assigned, issueRow.ticket()), emptyList(), catalog, "")
        assertEquals(listOf("Jane Doe", "Unassigned"), groups.map { it.title })
    }

    @Test fun assigneeSurvivesSaveRestoreAndSupportsExplicitNull() {
        val view = IssueView(group = Grouping.Assignee, assignee = "p1")
        val saved = SavedViews("a", "p").save("My work", view)
        assertEquals(saved, saved.load(saved.encode()))
        assertEquals("p1", JSONObject(view.request("p", 5).filter).getString("assignee"))
        val unassigned = JSONObject(view.copy(assignee = "").request("p", 5).filter)
        assertTrue(unassigned.has("assignee") && unassigned.isNull("assignee"))
        assertFalse(JSONObject(view.copy(assignee = null).request("p", 5).filter).has("assignee"))
        val old = JSONObject("""{"group":"Status","order":"Rank"}""").readView()
        assertEquals(IssueView(), old)
    }

    @Test fun initialAssignmentsAreInTheCreateTransaction() {
        val refs = InitialReferences("target", "target")
        assertTrue(refs.valid(projectCatalog))
        assertFalse(refs.copy(milestone = "stale").valid(projectCatalog))
        assertFalse(refs.valid(projectCatalog.copy(member = null)))
        val draft = NewIssue(project, bug, "New", "open", references = refs)
        val body = JSONObject(draft.create(1L, "rank").body)
        assertEquals("target", body.getString("component"))
        assertEquals("target", body.getString("milestone"))
        val empty = JSONObject(draft.copy(references = InitialReferences()).create(2L, "rank").body)
        assertTrue(empty.has("component") && empty.isNull("component"))
        assertTrue(empty.has("milestone") && empty.isNull("milestone"))
    }
}
