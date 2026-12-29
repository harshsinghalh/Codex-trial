// SPDX-License-Identifier: EPL-2.0
package io.huly.android.feature.crmhr

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import io.huly.android.core.designsystem.rememberOperations
import io.huly.android.core.enginebridge.Membership
import io.huly.android.core.enginebridge.Query
import io.huly.android.core.enginebridge.Record
import io.huly.android.feature.chunter.messageText
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.persistentSetOf
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDate
import java.time.ZoneId

private fun department(
    id: String,
    parent: String = "",
) = Record(
    id,
    DEPARTMENT,
    id,
    """{"parent":"$parent","members":["member","member"],"teamLead":"lead","managers":["manager"]}""",
)

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class TimeOffTest {
    @get:Rule val compose = createComposeRule()
    private val me = Membership("account", "actor", persistentSetOf("actor"), false)
    private val staff =
        Record(
            "member",
            PERSON,
            "Lovelace,Ada",
            """{"personUuid":"account","contact:mixin:Employee":{"active":true},
            "hr:mixin:Staff":{"department":"team"}}""",
        )
    private val vacation = Record("vacation", REQUEST_TYPE, "hr:string:Vacation", "{}")
    private val first = LocalDate.of(2026, 3, 8).toEpochDay()
    private val draft = LeaveDraft(staff, vacation, LeaveDates(first, first + 1), "One\nTwo")
    private val zone = ZoneId.of("America/New_York")

    @Test fun tenReferenceDatesMatchThePinnedHulyHelperAcrossFiveZones() {
        val stream = requireNotNull(javaClass.getResourceAsStream("/hr-dates.json"))
        val table = JSONArray(stream.bufferedReader().use { it.readText() })
        assertEquals(10, table.length())
        for (index in 0 until table.length()) {
            val sample = table.getJSONObject(index)
            val actual = LocalDate.parse(sample.getString("date")).hulyDate(ZoneId.of(sample.getString("zone")))
            for (key in listOf("year", "month", "day", "offset")) {
                assertEquals(sample.getJSONObject("expected").getInt(key), actual.getInt(key))
            }
        }
    }

    @Test fun selfRequestUsesRealStaffClassInclusiveDatesAndMarkup() {
        val tx = JSONObject(draft.change(me, zone).envelope("actor"))
        assertEquals(REQUEST, tx.getString("objectClass"))
        assertEquals("core:space:Workspace", tx.getString("objectSpace"))
        assertEquals("member", tx.getString("attachedTo"))
        assertEquals(PERSON, tx.getString("attachedToClass"))
        assertEquals("requests", tx.getString("collection"))
        val attrs = tx.getJSONObject("attributes")
        assertEquals("team", attrs.getString("department"))
        assertEquals("vacation", attrs.getString("type"))
        assertEquals(300, attrs.getJSONObject("tzDate").getInt("offset"))
        assertEquals(240, attrs.getJSONObject("tzDueDate").getInt("offset"))
        assertEquals("One\nTwo", messageText(attrs.getString("description")))
        val saved = Record("request", REQUEST, "", attrs.toString())
        assertEquals(draft.dates, saved.leaveDates())
        assertEquals("2026-03-08 – 2026-03-09", saved.leaveDates().label())
    }

    @Test fun anotherAccountInactiveStaffOrReaderCannotCreateTimeOff() {
        for (blocked in listOf(me.copy(account = "other"), me.copy(readOnly = true))) {
            assertThrows(IllegalArgumentException::class.java) { draft.change(blocked, zone) }
        }
        for (json in listOf(staff.json.replace("true", "false"), staff.json.replace("team", ""))) {
            assertThrows(
                IllegalArgumentException::class.java,
            ) { draft.copy(staff = staff.copy(json = json)).change(me, zone) }
        }
        assertThrows(IllegalArgumentException::class.java) { LeaveDates(first, first - 1) }
        assertFalse(draft.dates.overlaps(LeaveDates(first + 2, first + 5)))
        assertTrue(draft.dates.overlaps(LeaveDates(first + 1, first + 3)))
    }

    @Test fun overlapCannotHideBeyondTheFirstPage() =
        runBlocking {
            val saved = JSONObject(draft.change(me, zone).body).put("attachedTo", "member")
            val past =
                saved
                    .put("tzDate", LocalDate.ofEpochDay(first - 3).hulyDate(zone))
                    .put("tzDueDate", LocalDate.ofEpochDay(first - 2).hulyDate(zone))
            val previous = Record("previous", REQUEST, "", past.toString())
            val overlap =
                Record(
                    "conflict",
                    REQUEST,
                    "",
                    JSONObject(draft.change(me, zone).body).put("attachedTo", "member").toString(),
                )
            var visited = 0
            val result =
                runCatching {
                    draft.checkAvailability {
                        visited++
                        val count = JSONObject(it.options).getInt("limit")
                        if (visited == 1) {
                            List(count) { id -> previous.copy(id = "entry-$id") }
                        } else {
                            assertTrue(JSONObject(it.filter).getJSONObject("_id").getString("\$gt").isNotEmpty())
                            listOf(overlap)
                        }
                    }
                }
            assertEquals(2, visited)
            assertTrue(result.exceptionOrNull() is IllegalArgumentException)
            draft.checkAvailability { listOf(previous) }
        }

    @Test fun hierarchyKeepsOrphansTerminatesCyclesAndDeduplicatesStaffRoles() {
        val members = listOf(staff, staff.copy(id = "manager"), staff.copy(id = "lead"))
        val chart =
            organizationChart(
                listOf(
                    department("a", "b"),
                    department("b", "a"),
                    department("team", "root"),
                    department("root"),
                    department("orphan", "missing"),
                ),
                members,
            )
        assertEquals(5, chart.size)
        assertEquals(5, chart.map { it.department.id }.toSet().size)
        val team = chart.single { it.department.id == "team" }
        assertEquals(1, team.depth)
        assertEquals(3, team.people.size)
        assertEquals(listOf("Team lead", "Manager", "Member"), team.people.map { team.department.teamRole(it.id) })
        assertEquals(0, chart.single { it.department.id == "orphan" }.depth)
    }

    @Test fun formRequiresTypeAndExplicitSubmission() {
        var sent: LeaveDraft? = null
        compose.setContent {
            MaterialTheme { LeaveForm(staff, persistentListOf(vacation), true, rememberOperations(), {}) { sent = it } }
        }
        compose.onNodeWithText("Submit request").assertIsNotEnabled()
        compose.onNodeWithText("Vacation").performClick()
        compose.onNode(hasSetTextAction()).performTextInput("Family trip")
        compose.runOnIdle { assertNull(sent) }
        compose.onNodeWithText("Submit request").performClick()
        compose.runOnIdle {
            assertEquals(vacation, sent?.category)
            assertEquals("Family trip", sent?.text)
            assertEquals(sent?.dates?.first, sent?.dates?.last)
        }
    }

    @Test fun managerCanSelectAnEmployeeInADescendantDepartment() {
        val manager = staff.copy(id = "manager")
        val subject = staff.copy(json = staff.json.replace("account", "peer"))
        val root = department(HEAD)
        val team = Record("team", DEPARTMENT, "Team", """{"parent":"$HEAD"}""")
        val chart = organizationChart(listOf(root, team), listOf(subject))
        val grant = authority(manager, listOf(root, team))
        var filing: Record? = null
        compose.setContent {
            MaterialTheme { DepartmentRow(chart.last(), grant, { filing = it }) {} }
        }
        compose.onNodeWithText("Team · 1 · Expand").performClick()
        compose.onNodeWithText("Request time off for Ada Lovelace").performClick()
        compose.runOnIdle { assertEquals(subject, filing) }
    }

    @Test fun expandingDepartmentOpensTheSelectedPerson() {
        val node = organizationChart(listOf(department("team")), listOf(staff)).single()
        var opened: Query? = null
        compose.setContent { MaterialTheme { DepartmentRow(node) { opened = it } } }
        compose.onNodeWithText("team · 1 · Expand").performClick()
        compose.onNodeWithText("Ada Lovelace · Member").performClick()
        compose.runOnIdle {
            assertEquals(PERSON, opened?.type)
            assertEquals("member", JSONObject(requireNotNull(opened).filter).getString("_id"))
        }
    }
}
