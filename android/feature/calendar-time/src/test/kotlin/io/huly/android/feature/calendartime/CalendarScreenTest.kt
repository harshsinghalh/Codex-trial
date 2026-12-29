// SPDX-License-Identifier: EPL-2.0
package io.huly.android.feature.calendartime

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDate
import java.time.ZoneId

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class CalendarScreenTest {
    @get:Rule val compose = createComposeRule()
    private val zone = ZoneId.of("Asia/Kolkata")
    private val cal =
        Json
            .parseToJsonElement(
                """{"_id":"cal","_class":"$CALENDAR","name":"Work","access":"owner","user":"me"}""",
            ).jsonObject

    private fun sample(writable: Boolean): CalendarSnapshot {
        val who = Identity("ws", "account", "me", emptySet(), writable)
        val start =
            LocalDate
                .now(zone)
                .atTime(11, 0)
                .atZone(zone)
                .toInstant()
                .toEpochMilli()
        val e =
            buildJsonObject {
                put("_id", "abc")
                put("_class", EVENT)
                put("calendar", "cal")
                put("user", "me")
                put("createdBy", "me")
                put("access", "owner")
                put("title", "Studio time")
                put("date", start)
                put("dueDate", start + 3600000)
            }
        return CalendarSnapshot(who, listOf(cal), listOf(e), zone)
    }

    @Test fun createFromAgenda() {
        var write: Write? = null
        val state = sample(true)
        compose.setContent { MaterialTheme { CalendarScreen(state, null) { write = it } } }
        compose.onNodeWithText("New").performClick()
        compose.onNodeWithText("Save").assertIsNotEnabled()
        compose.onAllNodes(hasSetTextAction())[0].performTextInput("टीम बैठक")
        compose.onNodeWithText("Save").performClick()
        compose.runOnIdle {
            assertEquals(
                "टीम बैठक",
                write
                    ?.tx
                    ?.get("attributes")
                    ?.jsonObject
                    ?.get("title")
                    ?.jsonPrimitive
                    ?.content,
            )
        }
    }

    @Test fun readOnlyWeek() {
        val state = sample(false)
        compose.setContent { MaterialTheme { CalendarScreen(state, null) { error("Read-only") } } }
        compose.onNodeWithText("New").assertDoesNotExist()
        compose.onNodeWithText("Week").performClick()
        compose.onNodeWithText("Week").assertIsSelected()
        compose.onNodeWithText("Day").performClick()
        compose.waitUntil(8000) { compose.onAllNodesWithText("Studio time").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("Studio time").performClick()
        compose.onNodeWithText("Edit event").assertDoesNotExist()
    }
}
