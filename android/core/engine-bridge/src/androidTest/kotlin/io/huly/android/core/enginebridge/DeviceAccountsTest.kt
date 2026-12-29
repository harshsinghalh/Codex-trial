// SPDX-License-Identifier: EPL-2.0
package io.huly.android.core.enginebridge

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.huly.android.core.security.Vault
import io.huly.android.core.security.scope
import kotlinx.collections.immutable.persistentListOf
import kotlinx.coroutines.CancellationException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class DeviceAccountsTest {
    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext
    private val workspace = Space(documentId(), "shared", "Team", "active")
    private val first = Profile("https://one.invalid/", documentId(), "One", "https://one.invalid/id")
    private val other = first.copy(front = "https://two.invalid/", accounts = "https://two.invalid/id", label = "Two")

    @Test fun cachedSwitchAndSignOutAreScopedByServer() {
        val vault = Vault(context)
        val original = vault.read("profile-index")
        val users = profiles(original).addAll(listOf(first, other))
        try {
            for (user in listOf(first, other)) save(vault, user)
            vault.update("profile-index" to users.encoded())
            val directory = Accounts(context)
            val change = Change("1", "tracker:class:Issue", "project", """{"title":"Private work"}""", true)
            directory.local(first, workspace).use { it.apply(change.envelope(first.account), true) }
            val again = Accounts(context)
            assertEquals(workspace, again.cached(other).single())
            again.local(other, workspace).use { assertNull(it.pending()) }
            again.local(first, workspace).use { assertEquals("1", records(it.search("private", 5u)).single().id) }
            val pending = directory.prepareRefresh(first, "Unsent")
            again.signOut(first)
            assertThrows(CancellationException::class.java) { pending() }
            assertThrows(IllegalArgumentException::class.java) { directory.local(first, workspace).close() }
            assertTrue(directory.cached(first).isEmpty())
            assertNull(vault.read("account.${first.id}"))
            assertNull(vault.read("server.${first.id}"))
            assertEquals(other.front, directory.discovery(other).front)
            assertEquals(persistentListOf(workspace), directory.cached(other))
            directory.local(other, workspace).use { assertNull(it.pending()) }
        } finally {
            vault.update("profile-index" to original)
            for (user in listOf(first, other)) remove(vault, user)
        }
    }

    private fun save(
        vault: Vault,
        user: Profile,
    ) {
        val json = """[{"uuid":"${workspace.id}","name":"Team","url":"shared","mode":"active"}]"""
        vault.update(
            "account.${user.id}" to documentId(),
            "server.${user.id}" to Discovery(user.front).encode(),
            "spaces.${user.id}" to json,
        )
    }

    private fun remove(
        vault: Vault,
        user: Profile,
    ) {
        val id = scope(user.front, user.account, workspace.id)
        vault.update(
            "account.${user.id}" to null,
            "server.${user.id}" to null,
            "spaces.${user.id}" to null,
            "seed.$id" to null,
        )
        for (suffix in listOf("", "-shm", "-wal", "-journal")) {
            val file = context.noBackupFilesDir.resolve("$id.db$suffix")
            check(!file.exists() || file.delete())
        }
    }
}
