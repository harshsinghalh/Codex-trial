// SPDX-License-Identifier: EPL-2.0
package io.huly.android.feature.love

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import io.huly.android.core.enginebridge.Query
import io.huly.android.core.enginebridge.Record
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class OfficeTest {
    @get:Rule val compose = createComposeRule()
    private val floors = listOf(Record("main", FLOOR, "North", "{}"), Record("other", FLOOR, "South", "{}"))
    private val room = Record("design", ROOM, "Design", """{"type":0,"access":1,"floor":"main"}""")
    private val rooms = listOf(room, Record("sales", OFFICE, "Sales", """{"type":1,"access":2,"floor":"other"}"""))
    private val person =
        Record(
            "p",
            PARTICIPANT,
            "",
            """{"person":"ada","name":"Lovelace,Ada","room":"design","modifiedOn":80}""",
        )

    @Test fun unavailableIsDistinctFromAnEmptyRoom() {
        val disconnected = office(floors, rooms, null, null)
        assertNull(disconnected.first().people)
        val empty = office(floors, rooms, emptyList(), null)
        assertEquals("Video", empty.first().mode)
        assertEquals("Knock to enter", empty.first().access)
        assertEquals("Do not disturb", empty.last().access)
        assertEquals("Audio", empty.last().mode)
        assertTrue(requireNotNull(empty.first().people).isEmpty())
    }

    @Test fun movingAPersonSupersedesEarlierPresenceExceptForTheSharedBot() {
        val older = person.copy(id = "prior", json = person.json.replace("80", "40").replace("design", "sales"))
        val unknown = person.copy(type = "irrelevant")
        val events = listOf(person, older, unknown)
        val latest = office(floors, rooms, events, null)
        assertEquals(
            "Ada Lovelace",
            latest
                .first()
                .people
                ?.single()
                ?.name,
        )
        assertTrue(requireNotNull(latest.last().people).isEmpty())
        val shared = office(floors, rooms, events, "ada")
        assertEquals(1, shared.last().people?.size)
        assertEquals(1, shared.first().people?.size)
    }

    @Test fun unnamedFloorAndUnknownRoomPermissionsRemainVisibleWithoutGrantingAccess() {
        val orphan = room.copy(json = """{"floor":"removed","access":19}""")
        val mapped = office(floors, listOf(orphan, orphan), emptyList(), null).single()
        assertEquals("Other rooms", mapped.floor)
        assertEquals("Access unknown", mapped.access)
    }

    @Test fun filterByFloorOrParticipantAndOpenTheExactTarget() {
        var opened: Query? = null
        val directory = office(floors, rooms, listOf(person), null)
        compose.setContent { MaterialTheme { RoomDirectory(directory) { opened = it } } }
        compose.onNodeWithText("South").performClick().assertIsSelected()
        compose.onNodeWithText("Design").assertDoesNotExist()
        compose.onNodeWithText("Room details").performClick()
        compose.runOnIdle { assertEquals(OFFICE, opened?.type) }
        compose.onNodeWithText("All floors").performClick().assertIsSelected()
        compose.onNode(hasSetTextAction()).performTextInput("ada")
        compose.onNodeWithText("Sales").assertDoesNotExist()
        compose.onNodeWithText("Ada Lovelace").performClick()
        compose.runOnIdle {
            assertEquals(PERSON, opened?.type)
            assertEquals("ada", JSONObject(requireNotNull(opened).filter).getString("_id"))
        }
    }
}
