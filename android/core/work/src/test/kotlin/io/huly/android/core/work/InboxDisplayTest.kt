// SPDX-License-Identifier: EPL-2.0
package io.huly.android.core.work

import android.app.Notification
import android.content.Context
import android.content.Intent
import androidx.test.core.app.ApplicationProvider
import io.huly.android.core.enginebridge.Profile
import io.huly.android.core.enginebridge.Space
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class InboxDisplayTest {
    private val app = ApplicationProvider.getApplicationContext<Context>()
    private val profile = Profile("https://front.invalid/root/", "me", "Test", "https://account.invalid")
    private val space = Space("96cf9229-1e2c-4cbc-ad8e-b0c54350a9ed", "team", "Team", "active")
    private val recipient = Recipient(profile, space)
    private val item = InboxAlert("n", "Subject", "Sensitive", true)

    private fun display(gateway: Boolean = true) =
        app.inboxMessage(recipient, item, gateway, Intent().setClassName(app, "TestActivity"))

    @Test fun targetsExplicitActivityAndAuthenticatedReplyReceiver() {
        val result = display()
        val launch = shadowOf(result.contentIntent).savedIntent
        assertTrue(result.contentIntent.isImmutable)
        assertEquals(Intent.ACTION_VIEW, launch.action)
        assertEquals("TestActivity", launch.component?.className)
        assertEquals("${profile.front}workbench/${space.id}/inbox/n", launch.dataString)
        val action = result.actions.single()
        assertTrue(action.isAuthenticationRequired)
        assertEquals("answer", action.remoteInputs.single().resultKey)
        val target = shadowOf(action.actionIntent).savedIntent
        assertEquals(InboxReplyReceiver::class.java.name, target.component?.className)
        assertEquals(listOf(recipient.id, item.id), target.data?.pathSegments)
    }

    @Test fun hidesTextAndReplyWhenAppLockIsEnabled() {
        app
            .getSharedPreferences("appearance", Context.MODE_PRIVATE)
            .edit()
            .putBoolean("lock", true)
            .apply()
        val result = display()
        assertEquals(Notification.VISIBILITY_SECRET, result.visibility)
        assertFalse(result.extras.toString().contains("Sensitive"))
        assertEquals("Huly", result.extras.getCharSequence(Notification.EXTRA_TITLE))
        assertTrue(result.actions.isNullOrEmpty())
        assertFalse(app.replyAllowed())
    }

    @Test fun separatesAccountsAndDisablesActionsWithoutGateway() {
        assertNotEquals(recipient.id, alertScope(profile.copy(account = "other"), space))
        assertNotEquals(recipient.id, alertScope(profile.copy(front = "https://other.invalid"), space))
        assertNotEquals(recipient.id, alertScope(profile, space.copy(id = "other")))
        assertTrue(display(false).actions.isNullOrEmpty())
    }
}
