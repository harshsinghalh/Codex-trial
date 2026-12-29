// SPDX-License-Identifier: EPL-2.0
package io.huly.android.core.enginebridge

import kotlinx.coroutines.CancellationException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.FutureTask
import java.util.concurrent.TimeUnit

class WorkspaceUpdatesTest {
    private val updates = WorkspaceUpdates()
    private val first = Profile("https://one.invalid/", "me", "A", "https://one.invalid/accounts/")
    private val other = first.copy(front = "https://two.invalid/", accounts = "https://two.invalid/accounts/")
    private val cache = mutableMapOf(first.id to "original")

    private fun request(
        profile: Profile,
        value: String,
    ) = updates.prepare(profile.id, { value }) { cache[profile.id] = it }

    @Test fun sameAccountOnTwoServersHasIndependentCaches() {
        val a = request(first, "one")
        val b = request(other, "two")
        b()
        a()
        assertEquals(mapOf(first.id to "one", other.id to "two"), cache)
    }

    @Test fun lateAndReplayedCallsCannotOverwriteNewResults() {
        var creations = 0
        val old = request(first, "obsolete")
        val new = updates.prepare(first.id, { creations++ }) { cache[first.id] = "active" }
        assertThrows(CancellationException::class.java) { old() }
        new()
        assertThrows(CancellationException::class.java) { new() }
        assertEquals(1, creations)
        assertEquals("active", cache[first.id])
    }

    @Test fun newestFailureKeepsTheCacheAndDoesNotReviveOldWork() {
        val old = request(first, "obsolete")
        val fresh = updates.prepare<String>(first.id, { throw IOException() }) { cache[first.id] = it }
        assertThrows(IOException::class.java) { fresh() }
        assertThrows(CancellationException::class.java) { old() }
        assertEquals("original", cache[first.id])
    }

    @Test fun signOutAndReloginWinAgainstBlockedNetworkRequest() {
        val started = CountDownLatch(1)
        val release = CountDownLatch(1)
        val fetch =
            updates.prepare(first.id, {
                started.countDown()
                check(release.await(10, TimeUnit.SECONDS))
                "late"
            }) { cache[first.id] = it }
        val pending = FutureTask { assertThrows(CancellationException::class.java) { fetch() } }
        Thread(pending).start()
        try {
            assertTrue(started.await(5, TimeUnit.SECONDS))
            updates.replace(first.id) { cache.remove(first.id) }
            updates.replace(first.id) { cache[first.id] = "other session" }
        } finally {
            release.countDown()
        }
        pending.get(10, TimeUnit.SECONDS)
        assertEquals("other session", cache[first.id])
    }

    @Test fun reauthenticationDuringDiscoveryCannotExposeTheReplacementToken() {
        var token = "before"
        var reads = 0
        val request =
            updates.prepare(first.id, {
                current { first.accounts }
                updates.replace(first.id) { token = "after" }
                current {
                    reads++
                    token
                }
            }) { cache[first.id] = it }
        assertThrows(CancellationException::class.java) { request() }
        assertEquals(0, reads)
        assertEquals("original", cache[first.id])
        assertEquals("after", updates.access(first.id) { current { token } })
    }

    @Test fun connectionAndRefreshAreIndependentUntilSignOut() {
        updates.access(first.id) {
            request(first, "refreshed")()
            updates.replace(other.id) { cache.remove(other.id) }
            assertEquals("refreshed", current { cache[first.id] })
            updates.replace(first.id) { cache.remove(first.id) }
            updates.replace(first.id) { cache[first.id] = "another login" }
            assertThrows(CancellationException::class.java) { ensureCurrent() }
        }
    }

    @Test fun supersededCreationCannotIssueFollowUpCalls() {
        var followUp = false
        val old =
            updates.prepare(first.id, {
                request(first, "new")()
                ensureCurrent()
                followUp = true
                "old"
            }) { cache[first.id] = it }
        assertThrows(CancellationException::class.java) { old() }
        assertEquals(false, followUp)
        assertEquals("new", cache[first.id])
    }

    @Test fun failedDiscoveryReleasesCredentialAccess() {
        lateinit var stale: WorkspaceUpdates.Access
        assertThrows(IOException::class.java) {
            updates.access(first.id) {
                stale = this
                throw IOException()
            }
        }
        assertThrows(CancellationException::class.java) { stale.ensureCurrent() }
    }
}
