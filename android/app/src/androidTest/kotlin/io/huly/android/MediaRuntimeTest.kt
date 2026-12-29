// SPDX-License-Identifier: EPL-2.0
package io.huly.android

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.livekit.android.AudioOptions
import io.livekit.android.LiveKit
import io.livekit.android.LiveKitOverrides
import io.livekit.android.RoomOptions
import io.livekit.android.audio.NoAudioHandler
import io.livekit.android.renderer.TextureViewRenderer
import io.livekit.android.room.Room
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Exercise packaged WebRTC and EGL offline. No tenant credentials or capture grants are needed. */
@RunWith(AndroidJUnit4::class)
class MediaRuntimeTest {
    @Test fun initializeRenderAndReleaseWithNoImplicitCapture() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        instrumentation.runOnMainSync {
            val options = AudioOptions(audioHandler = NoAudioHandler(), disableCommunicationModeWorkaround = true)
            val room =
                LiveKit.create(
                    context,
                    RoomOptions(adaptiveStream = true, dynacast = true),
                    LiveKitOverrides(audioOptions = options),
                )
            try {
                assertEquals(Room.State.DISCONNECTED, room.state)
                assertTrue(room.localParticipant.trackPublications.isEmpty())
                assertFalse(room.localParticipant.isCameraEnabled)
                assertFalse(room.localParticipant.isMicrophoneEnabled)
                assertFalse(room.localParticipant.isScreenShareEnabled)
                val renderer = TextureViewRenderer(context)
                room.initVideoRenderer(renderer)
                renderer.release()
            } finally {
                room.release()
            }
        }
    }
}
