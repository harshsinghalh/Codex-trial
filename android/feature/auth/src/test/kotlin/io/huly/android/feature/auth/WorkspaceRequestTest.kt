// SPDX-License-Identifier: EPL-2.0
package io.huly.android.feature.auth

import io.huly.android.core.enginebridge.Profile
import io.huly.android.core.enginebridge.Space
import kotlinx.collections.immutable.persistentListOf
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

class WorkspaceRequestTest {
    private val first = Profile("https://one.invalid/", "me", "A", "https://one.invalid/accounts/")
    private val other = first.copy(front = "https://two.invalid/", accounts = "https://two.invalid/accounts/")
    private val home = Space("shared", "main", "Private", "active")
    private val ticket = WorkspaceRequest(first)
    private val initial = Access(profile = first, spaces = persistentListOf(home), busy = false, refresh = ticket)
    private val state = MutableStateFlow(initial)

    @Test fun cachedRowOpensWhileNetworkWaitsAndAStaleRowCannotOpen() =
        runBlocking {
            val reply = CompletableDeferred<Space>()
            val job =
                launch(start = CoroutineStart.UNDISPATCHED) {
                    state.refreshWorkspaces(ticket, { "error" }) { persistentListOf(reply.await()) }
                }
            assertEquals(home, state.value.validSelection(first, home))
            assertNull(state.value.validSelection(other, home))
            reply.complete(home.copy(slug = "renamed"))
            job.join()
            assertNull(state.value.validSelection(first, home))
            assertNull(state.value.refresh)
        }

    @Test fun returningToTheSameServerRejectsPreviousResults() =
        runBlocking {
            val latest = initial.copy(refresh = WorkspaceRequest(first))
            state.value = latest
            state.refreshWorkspaces(ticket, { "error" }) { persistentListOf(home.copy(title = "stale")) }
            assertEquals(latest, state.value)
        }

    @Test fun aLateErrorCannotReplaceTheOtherProfileMessage() =
        runBlocking {
            val next = initial.copy(profile = other, message = "new", refresh = WorkspaceRequest(other))
            state.value = next
            state.refreshWorkspaces(ticket, { "late" }) { throw IOException() }
            assertEquals(next, state.value)
        }

    @Test fun networkFailureKeepsSavedRowsAvailable() =
        runBlocking {
            state.refreshWorkspaces(ticket, { "offline" }) { throw IOException() }
            assertEquals("offline", state.value.message)
            assertNull(state.value.refresh)
            assertEquals(home, state.value.validSelection(first, home))
        }

    @Test fun foregroundActionRejectsRepeatedTapsAndStaleNetworkUpdates() =
        runBlocking {
            assertTrue(state.beginAction())
            assertFalse(state.beginAction())
            assertNull(state.value.validSelection(first, home))
            state.refreshWorkspaces(ticket, { "error" }) { persistentListOf() }
            assertEquals(initial.copy(busy = true, refresh = null), state.value)
        }
}
