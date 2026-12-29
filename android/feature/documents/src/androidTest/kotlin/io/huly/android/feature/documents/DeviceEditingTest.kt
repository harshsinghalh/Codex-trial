// SPDX-License-Identifier: EPL-2.0
package io.huly.android.feature.documents

import androidx.compose.runtime.collectAsState
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextInputSelection
import androidx.compose.ui.text.TextRange
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.huly.android.core.designsystem.HulyTheme
import io.huly.android.core.editor.DocumentEditor
import io.huly.android.core.enginebridge.Accounts
import io.huly.android.core.enginebridge.LiveEditor
import io.huly.android.core.enginebridge.Profile
import io.huly.android.core.enginebridge.Record
import io.huly.android.core.enginebridge.blobKey
import io.huly.android.core.enginebridge.documentId
import io.huly.android.core.enginebridge.editorField
import io.huly.android.core.enginebridge.markup
import io.huly.android.nativebridge.Engine
import io.huly.android.nativebridge.TextEdit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.security.SecureRandom

@RunWith(AndroidJUnit4::class)
class DeviceEditingTest {
    @get:Rule val ui = createComposeRule()

    private val document = Record("memo", "document:class:Document", "Notes", "{}")
    private val profile = Profile("https://front.invalid/", "tester", "Editor", "https://accounts.invalid/")
    private val live = LiveEditor(profile)

    @Test
    fun slashHeadingAndSelectionSurviveEncryptedReopen() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        Accounts(context)
        val dir = File(context.cacheDir, documentId())
        check(dir.mkdir())
        val key = ByteArray(32).also(SecureRandom()::nextBytes)

        fun open() = Engine.open(File(dir, "db").absolutePath, profile.front, profile.account, "workspace", key)
        try {
            open().use { db ->
                db.editText(document.blobKey, 0, document.editorField, TextEdit(emptyList(), 0u, 0u, ""))
                runBlocking {
                    live.select(document)
                    val job = launch(Dispatchers.IO) { live.local(db) }
                    try {
                        exerciseEditor()
                    } finally {
                        job.cancelAndJoin()
                    }
                }
            }
            open().use { db ->
                val saved = db.editorSnapshot(document.blobKey, document.editorField)
                assertEquals(5L, saved.head)
                val blocks = markup(saved.tree).children
                assertEquals(2, blocks.size)
                assertEquals(
                    "",
                    blocks
                        .first()
                        .children
                        .single()
                        .text,
                )
                val heading = blocks.last()
                assertEquals("heading", heading.kind)
                assertEquals("2", heading.attr("level"))
                val text = heading.children.single()
                assertEquals("Plan 👋", text.text)
                val mark = text.marks.single()
                assertEquals("bold", mark.name)
                assertEquals(0 to 4, mark.start to mark.end)
            }
        } finally {
            key.fill(0)
            dir.deleteRecursively()
        }
    }

    private fun exerciseEditor() {
        ui.setContent {
            HulyTheme {
                DocumentEditor(
                    document.title,
                    live.state.collectAsState().value,
                    live::submit,
                    { error("Unexpected link") },
                    { _, _ -> error("Unexpected image") },
                ) {}
            }
        }
        awaitHead(1)
        val first =
            requireNotNull(live.state.value.root)
                .children
                .single()
                .children
                .single()
        ui.onNode(hasSetTextAction()).performClick().performTextInput("/hd2")
        awaitHead(2)
        ui.onNodeWithText("Heading 2").performClick()
        awaitHead(3)
        assertEquals(
            "/hd2",
            live.state.value.consumed
                ?.input,
        )
        ui.onNodeWithTag("block-${first.id}").assertTextEquals("")
        val next =
            requireNotNull(live.state.value.root)
                .children
                .last()
                .children
                .single()
        val line = ui.onNodeWithTag("block-${next.id}")
        line.performClick().performTextInput("Plan 👋")
        awaitHead(4)
        line.performTextInputSelection(TextRange(0, 4))
        ui.onNodeWithText("Bold").performClick()
        awaitHead(5)
    }

    private fun awaitHead(expected: Long) {
        ui.waitUntil(30_000) { live.state.value.run { head >= expected || problem != null } }
        ui.waitForIdle()
        assertNull(live.state.value.problem)
        assertEquals(expected, live.state.value.head)
    }
}
