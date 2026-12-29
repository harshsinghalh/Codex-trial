// SPDX-License-Identifier: EPL-2.0
package io.huly.android.feature.love

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import io.huly.android.core.enginebridge.Record
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class OfficeRequestTest {
    @get:Rule val compose = createComposeRule()
    private val knock = Record("room", ROOM, "Blue", """{"type":0,"width":4,"access":1}""")
    private val request = Request("first", "Ada", "Blue", false)

    @Test fun invitationListExcludesInactiveMissingAndCurrentMembers() {
        val person = Record("a", PERSON, "Ada", """{"personUuid":"account","contact:mixin:Employee":{"active":true}}""")
        assertTrue(person.invitable("b"))
        assertFalse(person.invitable("a"))
        assertFalse(person.copy(type = OFFICE).invitable("b"))
        assertFalse(person.copy(json = person.json.replace("account", "")).invitable("b"))
        for (bad in listOf("false", "null", "1", "\"true\"")) {
            assertFalse(person.copy(json = person.json.replace("true", bad)).invitable("b"))
        }
    }

    @Test fun knockDoesNotChangeEligibilityForDirectEntry() {
        assertNull(knock.videoMode())
        assertEquals(true, knock.videoMode(1))
        assertNull(knock.copy(type = OFFICE).videoMode(1))
        assertNull(knock.copy(id = "love:ids:Reception").videoMode(1))
        for ((key, bad) in listOf("type" to 2, "access" to 2, "access" to "1", "person" to "me", "archived" to true)) {
            val other = knock.copy(json = JSONObject(knock.json).put(key, bad).toString())
            assertNull(other.videoMode(1))
            assertNull(other.videoMode(2))
        }
    }

    @Test fun directoryOnlyOffersKnockWhileAvailable() {
        val directory = office(emptyList(), listOf(knock), emptyList(), null)
        val connected = mutableStateOf(true)
        var selected: String? = null
        compose.setContent {
            val send: ((SpaceRoom) -> Unit)? = if (connected.value) ({ selected = it.source.id }) else null
            MaterialTheme { RoomDirectory(directory, join = { error("Direct join") }, knock = send) {} }
        }
        compose.onNodeWithText("Join video room").assertDoesNotExist()
        compose.onNodeWithText("Knock").performClick()
        compose.runOnIdle {
            assertEquals("room", selected)
            connected.value = false
        }
        compose.onNodeWithText("Knock").assertDoesNotExist()
    }

    @Test fun switchedPromptUsesCurrentRequestAndExplicitDecision() {
        val current = mutableStateOf(request)
        val answers = mutableListOf<Pair<String, Boolean>>()
        compose.setContent {
            val prompt = current.value
            MaterialTheme { IncomingRequest(prompt) { answers.add(prompt.id to it) } }
        }
        compose.onNodeWithText("Ada wants to join Blue.").assertExists()
        compose.onNodeWithText("Admit").performClick()
        compose.runOnIdle { current.value = Request("next", "Grace", "Green", true) }
        compose.onNodeWithText("Grace invited you to Green.").assertExists()
        compose.onNodeWithText("Admit").assertDoesNotExist()
        compose.onNodeWithText("Decline").performClick()
        compose.runOnIdle { assertEquals(listOf("first" to true, "next" to false), answers) }
    }

    @Test fun cancelIsAvailableWhileWaitingAndDoesNotAnswerAnIncomingRequest() {
        var count = 0
        compose.setContent { MaterialTheme { WaitingForReply(request) { count++ } } }
        compose.onNodeWithText("Admit").assertDoesNotExist()
        compose.onNodeWithText("Cancel request").performClick()
        compose.runOnIdle { assertEquals(1, count) }
    }
}
