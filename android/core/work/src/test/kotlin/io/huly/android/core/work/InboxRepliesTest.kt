// SPDX-License-Identifier: EPL-2.0
package io.huly.android.core.work

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class InboxRepliesTest {
    private var saved: String? = null
    private val replies = InboxReplies({ saved }, { saved = it })

    @Test fun keepsTwoRepliesAcrossRestartAndConsumesEachExactlyOnce() {
        val first = requireNotNull(replies.enqueue("msg1", "first", 100) { true })
        val second = requireNotNull(replies.enqueue("msg2", "second", 110) { true })
        assertNotEquals(first, second)
        val restored = InboxReplies({ saved }, { saved = it })
        assertNull(restored.take("unknown", 115))
        assertEquals("second", restored.take(second, 120)?.getString("text"))
        assertNull(restored.take(second, 125))
        val other = restored.take(first, 130)
        assertEquals("msg1", other?.getString("id"))
        assertEquals("first", other?.getString("text"))
        assertNull(saved)
    }

    @Test fun refusesDisabledExpiredAndRevokedReplies() {
        assertNull(replies.enqueue("a", "disabled", 100) { false })
        assertNull(saved)
        val expired = requireNotNull(replies.enqueue("a", "old", 100) { true })
        assertNull(replies.take(expired, 3600100))
        assertNull(saved)
        val stale = requireNotNull(replies.enqueue("b", "pending", 3600100) { true })
        replies.clear()
        assertNull(replies.take(stale, 3600200))
    }

    @Test fun snoozeAppliesOnlyToThatItemUntilTheDeadline() {
        val draft = """{"a":1500,"b":1200}"""
        assertTrue(snoozed(draft, "a", 1499))
        assertFalse(snoozed(draft, "a", 1500))
        assertFalse(snoozed(draft, "b", 1499))
        assertFalse(snoozed(null, "a", 0))
    }
}
