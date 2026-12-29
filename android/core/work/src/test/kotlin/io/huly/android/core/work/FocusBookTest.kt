// SPDX-License-Identifier: EPL-2.0
package io.huly.android.core.work

import io.huly.android.core.enginebridge.Membership
import io.huly.android.core.enginebridge.Record
import kotlinx.collections.immutable.persistentSetOf
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

internal val timerOwner = TimerOwner("profile", "workspace", "account")
internal val focusTarget = TimeTarget(timerOwner, "ticket", "project", "ENG-46", "social", "employee")

class FocusBookTest {
    private val storage = mutableMapOf<String, String?>()

    private fun open() = FocusBook(storage::get, storage::set)

    private val user = Membership("account", "social", persistentSetOf("social"), false)
    private val issue = Record("ticket", "tracker:class:Issue", "Delivery", """{"space":"project"}""")

    @Test fun monotonicSegmentsExcludePausesAndKeepTheOriginalWorkDay() {
        val book = open()
        val first = book.start(focusTarget, null, 400, 1_000)
        assertEquals(0L, first.session.duration(200))
        book.pause(first, 900_400)
        val paused = requireNotNull(book.current(timerOwner))
        val second = book.start(focusTarget, paused, 2_000_000, 96_000_000, "working note")
        assertNotEquals(first.token, second.token)
        book.pause(first, 2_100_000)
        assertEquals(second, book.active.value)
        book.pause(second, 2_900_000)
        val result = requireNotNull(book.current(timerOwner))
        assertEquals("working note", result.note)
        assertEquals(0.5, result.hours, 0.0)
        assertEquals(1000L, result.date)
        assertEquals(first.session.report, result.report)
    }

    @Test fun processDeathReopensPausedAtLastCheckpointAndCannotChargeOfflineTime() {
        val book = open()
        val running = book.start(focusTarget.copy(employee = null), null, 200, 80)
        book.checkpoint(running, 15200)
        val restored = requireNotNull(open().current(timerOwner))
        assertNull(restored.target.employee)
        assertFalse(restored.running)
        assertEquals(15000L, restored.duration(90_000_000))
        assertEquals(0.004, restored.hours, 0.0)
        assertThrows(IllegalArgumentException::class.java) { running.session.encode() }
        assertThrows(IllegalArgumentException::class.java) { open().start(focusTarget, null, 101, 700) }
    }

    @Test fun oneLiveClockWithSeparateEncryptedKeysAndStaleActionProtection() {
        val book = open()
        val first = book.start(focusTarget, null, 200, 80)
        val other = focusTarget.copy(owner = timerOwner.copy(workspace = "elsewhere"))
        assertThrows(IllegalStateException::class.java) { book.start(other, null, 200, 80) }
        assertNull(book.current(other.owner))
        book.pause(first, 6000)
        val another = book.start(other, null, 7000, 5500)
        book.interrupt(first)
        assertEquals(another, book.active.value)
        assertThrows(IllegalArgumentException::class.java) {
            other.owner.decode(requireNotNull(storage[timerOwner.key]))
        }
        book.interrupt(another)
        assertEquals(5800L, book.current(timerOwner)?.elapsed)
        assertEquals(0L, book.current(other.owner)?.elapsed)
    }

    @Test fun invalidTransitionsAndSubprecisionReportsAreRejected() {
        val session = FocusSession(focusTarget, 80)
        assertThrows(IllegalArgumentException::class.java) { session.copy(elapsed = 3599).prepare("", 100) }
        assertThrows(IllegalArgumentException::class.java) { session.resume(2).prepare("", 100) }
        val ready = session.copy(elapsed = 3600).prepare("private note", 100)
        assertEquals(0.001, ready.hours, 0.0)
        assertThrows(IllegalArgumentException::class.java) { ready.resume(5000) }
        assertFalse(ready.toString().contains("private note"))
        assertFalse(ready.target.toString().contains(ready.target.label))
    }

    @Test fun interruptionAfterEnqueueReplaysTheSameIssueTransaction() =
        runBlocking {
            val book = open()
            book.pause(book.start(focusTarget, null, 0, 1250), 900_000)
            val session = requireNotNull(book.current(timerOwner))
            val attempts = mutableListOf<String>()
            val result =
                runCatching {
                    book.enqueue(session, "  meeting ", 900_050) {
                        attempts.add(it.change(timerOwner, issue, user).envelope("social"))
                        error("Process interrupted after local commit")
                    }
                }
            assertTrue(result.isFailure)
            val reopened = open()
            val frozen = requireNotNull(reopened.current(timerOwner))
            assertEquals("meeting", frozen.note)
            reopened.enqueue(frozen, "replaced", 999_999) {
                attempts.add(it.change(timerOwner, issue, user).envelope("social"))
            }
            assertEquals(2, attempts.size)
            assertEquals(attempts.first(), attempts.last())
            val tx = JSONObject(attempts.last())
            assertEquals("core:class:TxCreateDoc", tx.getString("_class"))
            assertEquals("tracker:class:TimeSpendReport", tx.getString("objectClass"))
            assertEquals("project", tx.getString("objectSpace"))
            assertEquals("social", tx.getString("modifiedBy"))
            assertEquals(900050L, tx.getLong("modifiedOn"))
            assertEquals("reports", tx.getString("collection"))
            assertEquals("ticket", tx.getString("attachedTo"))
            assertEquals(issue.type, tx.getString("attachedToClass"))
            assertEquals(session.report, tx.getString("objectId"))
            assertEquals(frozen.submission?.transactionId, tx.getString("_id"))
            val fields = tx.getJSONObject("attributes")
            assertEquals("employee", fields.getString("employee"))
            assertEquals(0.25, fields.getDouble("value"), 0.0)
            assertEquals("meeting", fields.getString("description"))
            assertEquals(1250L, fields.getLong("date"))
            assertNull(open().current(timerOwner))
        }

    @Test fun refusesMovedIssuesStaleActorsAndOtherWorkspaces() {
        val report = FocusSession(focusTarget, 1, elapsed = 5000).prepare("", 2)
        for (actor in listOf(user.copy(readOnly = true), user.copy(account = "new"), user.copy(primary = "other"))) {
            assertThrows(IllegalArgumentException::class.java) { report.change(timerOwner, issue, actor) }
        }
        val moved = issue.copy(json = """{"space":"other"}""")
        for (other in listOf(moved, issue.copy(type = "contact:class:Person"), issue.copy(id = "different"))) {
            assertThrows(IllegalArgumentException::class.java) { report.change(timerOwner, other, user) }
        }
        assertThrows(IllegalArgumentException::class.java) {
            report.change(timerOwner.copy(workspace = "other"), issue, user)
        }
        assertThrows(IllegalArgumentException::class.java) {
            report.change(timerOwner, issue, user).envelope("other")
        }
    }

    @Test fun storageErrorBeforeReservationCannotSendOrLosePausedTime() =
        runBlocking {
            val book = open()
            book.pause(book.start(focusTarget, null, 100, 80), 6600)
            val session = requireNotNull(book.current(timerOwner))
            var sent = false
            val full = FocusBook(storage::get) { _, _ -> error("Disk full") }
            val failure = runCatching { full.enqueue(session, "", 10000) { sent = true } }
            assertTrue(failure.isFailure)
            assertFalse(sent)
            assertEquals(session, book.current(timerOwner))
            book.discard(session)
            assertNull(book.current(timerOwner))
        }
}
