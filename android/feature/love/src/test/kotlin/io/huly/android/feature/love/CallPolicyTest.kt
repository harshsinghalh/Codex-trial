// SPDX-License-Identifier: EPL-2.0
package io.huly.android.feature.love

import android.Manifest
import android.app.Notification
import android.app.Service
import android.content.Intent
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import io.huly.android.core.enginebridge.Discovery
import io.huly.android.core.enginebridge.Record
import io.livekit.android.room.track.Track
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Request
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.IOException

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class CallPolicyTest {
    @get:Rule val compose = createComposeRule()
    private val room = Record("room", ROOM, "North", """{"type":0,"width":4,"access":0}""")

    @Test fun onlyOpenRoomsWithKnownMediaAndSeatingCanOfferJoin() {
        assertEquals(true, room.videoMode())
        assertEquals(false, room.copy(json = room.json.replace("type\":0", "type\":1")).videoMode())
        assertNull(room.copy(type = OFFICE).videoMode())
        assertNull(room.copy(json = "{}").videoMode())
        for ((key, value) in listOf(
            "access" to 1,
            "access" to 2,
            "access" to "0",
            "type" to 2,
            "type" to -1,
            "archived" to true,
            "person" to "owner",
            "person" to JSONObject.NULL,
            "width" to 0,
            "width" to "4",
        )) {
            val blocked = room.copy(json = JSONObject(room.json).put(key, value).toString())
            assertNull(blocked.json, blocked.videoMode())
        }
    }

    @Test fun directoryOnlyOffersActionForEligibleConnectedRoom() {
        val rooms = listOf(room, room.copy(type = OFFICE, id = "personal", title = "Private"))
        val directory = office(emptyList(), rooms, emptyList(), null)
        var selected: SpaceRoom? = null
        val online = androidx.compose.runtime.mutableStateOf(true)
        compose.setContent {
            val join: ((SpaceRoom) -> Unit)? = if (online.value) ({ selected = it }) else null
            MaterialTheme { RoomDirectory(directory, join) {} }
        }
        compose.onNodeWithText("Join video room").performClick()
        compose.runOnIdle {
            assertEquals(room, selected?.source)
            online.value = false
        }
        compose.onNodeWithText("Join video room").assertDoesNotExist()
    }

    @Test fun microphonePrecedesCameraAndOptionalAndroidPermissionsFollowSdk() {
        assertEquals(listOf(Manifest.permission.RECORD_AUDIO), joinPermissions(26))
        assertFalse(Manifest.permission.BLUETOOTH_CONNECT in joinPermissions(30))
        assertTrue(Manifest.permission.BLUETOOTH_CONNECT in joinPermissions(31))
        assertFalse(Manifest.permission.POST_NOTIFICATIONS in joinPermissions(32))
        assertTrue(Manifest.permission.POST_NOTIFICATIONS in joinPermissions(33))
        assertFalse(Manifest.permission.CAMERA in joinPermissions(36))
    }

    @Test fun lowBandwidthDropsAllVideoIncludingLaterPublications() {
        assertTrue(receive(Track.Kind.AUDIO, true))
        assertTrue(receive(Track.Kind.AUDIO, false))
        assertFalse(receive(Track.Kind.VIDEO, true))
        assertTrue(receive(Track.Kind.VIDEO, false))
        assertFalse(receive(Track.Kind.UNRECOGNIZED, false))
    }

    @Test fun signalingBindsSchemeHostAndEffectivePortBeforeNetworkIo() {
        val base = "https://media.invalid:444/prefix".toHttpUrl()
        assertTrue(base.matchesOrigin("https://media.invalid:444/prefix/rtc?protocol=13".toHttpUrl()))
        val client = Discovery("https://front.invalid").signalingClient("wss://media.invalid:444/prefix")
        assertFalse(client.followRedirects)
        assertFalse(client.followSslRedirects)
        for (url in listOf(
            "https://media.invalid/rtc",
            "https://media.invalid.evil.invalid:444/",
            "http://media.invalid:444/",
            "https://user@media.invalid:444/",
        )) {
            assertFalse(base.matchesOrigin(url.toHttpUrl()))
            val error =
                assertThrows(IOException::class.java) {
                    client.newCall(Request.Builder().url(url).build()).execute().close()
                }
            assertEquals("Unexpected signaling origin", error.message)
        }
    }

    @Test fun credentialsAndCleartextSignalingAreRejected() {
        for (url in listOf("ws://media.invalid", "wss://media.invalid/?token=x", "wss://user@media.invalid")) {
            assertThrows(
                IllegalArgumentException::class.java,
            ) { Discovery("https://front.invalid").signalingClient(url) }
        }
    }

    @Test fun ongoingCallActionsArePrivateAndIsolatedAcrossMeetings() {
        val controller = Robolectric.buildService(CallService::class.java).create()
        val service = controller.get()
        val first = service.callNotification("A-secret-key", true)
        val second = service.callNotification("B-secret-key", false)
        assertEquals(Notification.VISIBILITY_PRIVATE, first.visibility)
        assertEquals(Notification.CATEGORY_CALL, first.category)
        assertTrue(first.flags and Notification.FLAG_ONGOING_EVENT != 0)
        assertFalse(
            first.extras
                .getCharSequence(Notification.EXTRA_TITLE)
                .toString()
                .contains("secret-key"),
        )
        val action = first.actions.single().actionIntent
        assertTrue(action.isImmutable)
        assertNotEquals(action, second.actions.single().actionIntent)
        val intent = shadowOf(action).savedIntent
        assertEquals(CallService::class.java.name, intent.component?.className)
        assertEquals("A-secret-key", intent.data?.schemeSpecificPart)
        assertEquals(setOf("session"), intent.extras?.keySet())
        assertEquals(Service.START_NOT_STICKY, service.onStartCommand(intent, 0, 2))
        assertNull(shadowOf(service).lastForegroundNotification)
        controller.destroy()
    }

    @Test fun restartCannotRestoreOrCreateMediaFromAnIntent() {
        val controller = Robolectric.buildService(CallService::class.java).create()
        val service = controller.get()
        val intent = Intent().putExtra("session", "old")
        assertEquals(Service.START_NOT_STICKY, service.onStartCommand(intent, 0, 1))
        assertEquals(Service.START_NOT_STICKY, service.onStartCommand(null, 0, 2))
        assertNull(OfficeCalls.current)
        assertNull(shadowOf(service).lastForegroundNotification)
        controller.destroy()
    }
}
