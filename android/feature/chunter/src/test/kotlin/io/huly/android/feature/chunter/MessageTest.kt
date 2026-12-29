// SPDX-License-Identifier: EPL-2.0
package io.huly.android.feature.chunter

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performTextInput
import io.huly.android.core.designsystem.HulyTheme
import io.huly.android.core.enginebridge.LiveSignals
import io.huly.android.core.enginebridge.Record
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class MessageTest {
    @Test fun emptyPresenceIsHiddenAndTypingTakesPrecedence() {
        assertEquals("", LiveSignals().subtitle())
        assertEquals("Someone is typing…", LiveSignals(3, 1).subtitle())
        assertEquals("2 others here", LiveSignals(2, 0).subtitle())
    }

    @get:Rule val compose = createComposeRule()
    private val room = Record("r", CHANNEL, "Engineering", """{"space":"core:space:Space"}""")

    @Test fun messagePreservesMarksAndReference() {
        val raw = composeMessage("**Hi** " + room.token() + "\n_hello_ 👋", listOf(room))
        val marks = JSONObject(raw).getJSONArray("content").getJSONObject(0).getJSONArray("content")
        assertEquals(
            "bold",
            marks
                .getJSONObject(0)
                .getJSONArray("marks")
                .getJSONObject(0)
                .getString("type"),
        )
        assertEquals(CHANNEL, marks.getJSONObject(2).getJSONObject("attrs").getString("objectclass"))
        assertEquals("Hi #Engineering\nhello 👋", messageText(raw))
        assertEquals("plain", messageText("plain"))
    }

    @Test fun threadVoiceAndReactionsUseCorrectCollection() {
        val start = room.message("", true)
        assertEquals("r", start.space)
        assertEquals("messages", start.link?.name)
        val audio = start.audioAttachment("song", 777)
        assertEquals(start.id, audio.link?.id)
        assertEquals("attachments", audio.link?.name)
        val item = Record("m", CHAT, "", """{"space":"r","attachedTo":"r","attachedToClass":"$CHANNEL"}""")
        val reply = item.message("reply", false)
        assertEquals(THREAD, reply.type)
        assertEquals("replies", reply.link?.name)
        assertEquals("r", JSONObject(reply.body).getString("objectId"))
        assertEquals("me", JSONObject(item.react("🙂", "me").body).getString("createBy"))
    }

    @Test fun directMessagesStayPrivate() {
        val dm = chatSpace("me", "", false, "you")
        assertTrue(JSONObject(dm.body).getBoolean("private"))
        assertEquals(2, JSONObject(dm.body).getJSONArray("members").length())
        assertFalse(JSONObject(chatSpace("me", "team", false, null).body).getBoolean("private"))
    }

    @Test fun composerAcceptsMultilingualInput() {
        var body by mutableStateOf("")
        compose.setContent { HulyTheme { MessageField(body, true) { body = it } } }
        compose.onNodeWithText("Message").performTextInput("हैलो 🌊")
        compose.runOnIdle { assertEquals("हैलो 🌊", body) }
    }

    @Test fun playerReadsBoundedAudioRanges() {
        val bytes = audioSource(byteArrayOf(1, 2, 3))
        val buffer = ByteArray(5)
        assertEquals(2, bytes.readAt(1, buffer, 1, 4))
        assertEquals(3, buffer[2].toInt())
        assertEquals(-1, bytes.readAt(3, buffer, 0, 1))
    }
}
