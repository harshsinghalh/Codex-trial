// SPDX-License-Identifier: EPL-2.0
package io.huly.android.core.enginebridge

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.huly.android.nativebridge.BridgeException
import io.huly.android.nativebridge.Engine
import io.huly.android.nativebridge.TextEdit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.security.SecureRandom

@RunWith(AndroidJUnit4::class)
class DeviceEditorTest {
    @Test fun commandIsAtomicAfterReopen() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        AndroidTrust.load(context)
        val dir = File(context.cacheDir, documentId())
        check(dir.mkdir())
        val key = ByteArray(32).also(SecureRandom()::nextBytes)
        val name = "mobile%content"
        val input = "/صورة"

        fun open() = Engine.open(File(dir, "edits").absolutePath, "https://front.invalid/", "test", "workspace", key)
        try {
            open().use { db ->
                db.editText(name, 0, "content", TextEdit(emptyList(), 0u, 0u, input))
                val initial = db.editorSnapshot(name, "content")
                val root = markup(initial.tree)
                val block =
                    root.children
                        .single()
                        .children
                        .single()
                val frame = EditorFrame(name, root, initial.head)
                val command = """{"op":"insert","type":"image","file-id":"blob42","text":"صورة"}"""
                val action = EditorAction.Structure(command, block.id, EditorAction.Replace(block.id, input, ""))
                val stale = action.copy(clear = EditorAction.Replace(block.id, "/other", ""))
                assertTrue(runCatching { stale.commit(db, name, frame) }.exceptionOrNull() is BridgeException.Conflict)
                assertEquals(initial.tree, db.editorSnapshot(name, "content").tree)
                action.commit(db, name, frame)
                assertTrue(runCatching { action.commit(db, name, frame) }.exceptionOrNull() is BridgeException)
            }
            open().use { db ->
                val saved = db.editorSnapshot(name, "content")
                val blocks = markup(saved.tree).children
                assertEquals(2L, saved.head)
                assertEquals(2, blocks.size)
                assertEquals(
                    "",
                    blocks
                        .first()
                        .children
                        .single()
                        .text,
                )
                assertEquals("paragraph", blocks.last().kind)
                val image = blocks.last().children.first()
                assertEquals("image", image.kind)
                assertEquals("blob42", image.attr("file-id"))
                assertEquals("صورة", image.attr("alt"))
            }
        } finally {
            key.fill(0)
            dir.deleteRecursively()
        }
    }
}
