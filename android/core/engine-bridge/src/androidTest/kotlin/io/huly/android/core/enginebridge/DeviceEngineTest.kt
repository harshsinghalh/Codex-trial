// SPDX-License-Identifier: EPL-2.0
package io.huly.android.core.enginebridge

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.huly.android.core.security.Vault
import io.huly.android.nativebridge.Engine
import io.huly.android.nativebridge.TextEdit
import io.huly.android.nativebridge.between
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.security.SecureRandom

@RunWith(AndroidJUnit4::class)
class DeviceEngineTest {
    @Test fun nativeStorageSearchAndRank() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        AndroidTrust.load(context)
        val dir = File(context.cacheDir, documentId())
        check(dir.mkdir())
        val key = ByteArray(32).also(SecureRandom()::nextBytes)

        fun open() = Engine.open(File(dir, "db").absolutePath, "https://front.invalid/", "test", "space", key)
        val text = "नमस्ते 👋"
        try {
            val first = between(null, null)
            val second = between(first, null)
            val mid = between(first, second)
            assertTrue(first < mid && mid < second)
            val change =
                Change("a", "tracker:class:Issue", "project", """{"title":"Android offline","rank":"$mid"}""", true)
            open().use { engine ->
                assertEquals(listOf("a"), engine.apply(change.envelope("me"), true))
                engine.editText("a%description", 0, "description", TextEdit(emptyList(), 0u, 0u, text))
            }
            open().use { engine ->
                assertTrue(engine.pending() != null)
                assertEquals("a", records(engine.search("offli", 10u)).single().id)
                assertTrue(engine.editorSnapshot("a%description", "description").tree.contains(text))
            }
        } finally {
            key.fill(0)
            dir.deleteRecursively()
        }
    }

    @Test fun prefixIndexReopensAndRestoresRejectedTitle() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        AndroidTrust.load(context)
        val dir = File(context.cacheDir, documentId())
        check(dir.mkdir())
        val key = ByteArray(32).also(SecureRandom()::nextBytes)

        fun open() = Engine.open(File(dir, "lookup").absolutePath, "https://front.invalid/", "test", "workspace", key)
        val edit = Change("item", "tracker:class:Issue", "project", """{"title":"Budget revision"}""").envelope("me")
        try {
            open().use { engine ->
                engine.mergePage(
                    """[{"_id":"item","_class":"tracker:class:Issue","space":"project",
                    "title":"Résumé final","modifiedOn":1}]""",
                )
                assertEquals("item", records(engine.search("res", 10u)).single().id)
                engine.apply(edit, true)
                assertTrue(records(engine.search("res", 10u)).isEmpty())
            }
            open().use { engine ->
                assertEquals("item", records(engine.search("bu", 10u)).single().id)
                assertEquals("item", records(engine.search("bu rev", 10u)).single().id)
                engine.finish(JSONObject(edit).getString("_id"), false)
                assertTrue(records(engine.search("bu", 10u)).isEmpty())
            }
            open().use { engine ->
                assertEquals("item", records(engine.search("ré", 10u)).single().id)
                assertTrue(records(engine.search("b", 10u)).isEmpty())
                assertNull(engine.pending())
            }
        } finally {
            key.fill(0)
            dir.deleteRecursively()
        }
    }

    @Test fun workspaceDeliveryKeysSurviveReopenAndChangeOnRevocation() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        AndroidTrust.load(context)
        val folder = File(context.cacheDir, documentId())
        check(folder.mkdir())
        val key = ByteArray(32).also(SecureRandom()::nextBytes)

        fun open(workspace: String) =
            Engine.open(File(folder, workspace).absolutePath, "https://front.invalid/", "me", workspace, key)
        try {
            val initial = open("first").use { it.notificationRegistration() }
            val another = open("second").use { it.notificationRegistration() }
            assertFalse(initial == another)
            open("first").use {
                assertEquals(initial, it.notificationRegistration())
                it.forgetNotifications(JSONObject(initial).getString("device"))
            }
            open("first").use { assertFalse(initial == it.notificationRegistration()) }
            open("second").use { assertEquals(another, it.notificationRegistration()) }
        } finally {
            key.fill(0)
            folder.deleteRecursively()
        }
        val arguments = InstrumentationRegistry.getArguments()
        arguments.getString("gatewayStage")?.let { GatewayProbe.exchange(it, arguments) }
    }

    @Test fun keystoreReopenIsolationAndRemoval() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val first = "test." + documentId()
        val second = "test." + documentId()
        val value = documentId()
        val vault = Vault(context)
        try {
            vault.update(first to value)
            val again = Vault(context)
            assertEquals(value, again.read(first))
            assertNull(again.read(second))
            val used =
                vault.withSeed(first) { original ->
                    again.withSeed(first) { reopened -> assertTrue(original.contentEquals(reopened)) }
                    again.withSeed(second) { other -> assertFalse(original.contentEquals(other)) }
                    original
                }
            assertTrue(used.all { it == 0.toByte() })
            again.update(second to documentId(), first to null)
            assertNull(Vault(context).read(first))
            assertTrue(again.read(second) != null)
        } finally {
            vault.update(first to null, second to null, "seed.$first" to null, "seed.$second" to null)
        }
    }
}
