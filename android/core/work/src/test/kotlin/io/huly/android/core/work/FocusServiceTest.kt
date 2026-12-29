// SPDX-License-Identifier: EPL-2.0
package io.huly.android.core.work

import android.app.Notification
import android.app.Service
import android.content.Intent
import android.net.Uri
import android.os.Looper
import android.os.SystemClock
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class FocusServiceTest {
    private val storage = mutableMapOf<String, String?>()
    private val timers = FocusBook(storage::get, storage::set)

    @Test fun startsPrivateChronometerAndOnlyCurrentNotificationCanPauseIt() {
        val controller = Robolectric.buildService(FocusService::class.java).create()
        val service = controller.get()
        val run = timers.start(focusTarget, null, SystemClock.elapsedRealtime(), 1)
        val status = service.dispatch(timers, Intent(), 1)
        val shadow = shadowOf(service)
        assertEquals(Service.START_NOT_STICKY, status)
        val notification = requireNotNull(shadow.lastForegroundNotification)
        assertTrue(shadow.isLastForegroundNotificationAttached)
        assertTrue(notification.flags and Notification.FLAG_ONGOING_EVENT != 0)
        assertTrue(notification.extras.getBoolean(Notification.EXTRA_SHOW_CHRONOMETER))
        assertEquals(Notification.VISIBILITY_PRIVATE, notification.visibility)
        assertFalse(notification.extras.toString().contains(focusTarget.label))
        val pause = notification.actions.single()
        assertEquals("Pause", pause.title.toString())
        val intent = shadowOf(pause.actionIntent).savedIntent
        assertEquals(run.token, intent.data?.schemeSpecificPart)
        assertEquals(service.javaClass.name, intent.component?.className)
        service.dispatch(timers, Intent(intent).setData(Uri.parse("huly-focus:expired")), 2)
        assertEquals(run, timers.active.value)
        service.dispatch(timers, intent, 3)
        val main = shadowOf(Looper.getMainLooper())
        runBlocking {
            withTimeout(5000) {
                timers.active.first { it == null }
                while (!shadow.isStoppedBySelf || !shadow.isForegroundStopped) {
                    main.idle()
                    delay(1)
                }
            }
        }
        assertTrue(shadow.isStoppedBySelf)
        assertTrue(shadow.isForegroundStopped)
        assertFalse(requireNotNull(timers.current(timerOwner)).running)
        controller.destroy()
    }

    @Test fun backgroundStartDenialLeavesARecoverablePausedSession() {
        val controller = Robolectric.buildService(FocusService::class.java).create()
        val service = controller.get()
        val run = timers.start(focusTarget, null, 1, 80)
        shadowOf(service).setThrowInStartForeground(SecurityException("Foreground permission denied"))
        service.dispatch(timers, Intent(), 1)
        assertNull(timers.active.value)
        assertEquals(run.session.pause(1), timers.current(timerOwner))
        assertEquals(1, shadowOf(service).stopSelfResultId)
        controller.destroy()
    }

    @Test fun chronometerIncludesEarlierSegmentsAndNeverExposesIssueDetails() {
        val controller = Robolectric.buildService(FocusService::class.java).create()
        val prior = FocusSession(focusTarget, 1, elapsed = 4500, note = "Private description")
        val notification = controller.get().focusNotification(Running(prior.resume(100)), 2100, 12000)
        assertEquals(5500L, notification.`when`)
        assertFalse(notification.extras.toString().contains(prior.note))
        assertFalse(notification.extras.toString().contains(focusTarget.label))
        controller.destroy()
    }
}
