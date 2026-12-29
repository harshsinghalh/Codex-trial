// SPDX-License-Identifier: EPL-2.0
package io.huly.android.core.editor

import android.app.Activity
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.activity.result.ActivityResultRegistry
import androidx.activity.result.ActivityResultRegistryOwner
import androidx.activity.result.contract.ActivityResultContract
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.core.app.ActivityOptionsCompat
import io.huly.android.core.designsystem.HulyTheme
import io.huly.android.core.enginebridge.Change
import io.huly.android.core.enginebridge.EditorAction
import io.huly.android.core.enginebridge.EditorFrame
import io.huly.android.core.enginebridge.Query
import io.huly.android.core.enginebridge.Record
import io.huly.android.core.enginebridge.WorkspaceData
import io.huly.android.core.enginebridge.markup
import kotlinx.collections.immutable.persistentListOf
import kotlinx.coroutines.flow.flowOf
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class DeviceImageFlowTest {
    @get:Rule val ui = createComposeRule()
    private val actions = mutableListOf<EditorAction>()
    private val media = TestMedia()
    private val frame =
        mutableStateOf(
            EditorFrame(
                "page",
                markup(
                    """
                    {"type":"doc","content":[{"key":"p","type":"paragraph","content":[
                    {"key":"a","type":"text","text":""}]}]}
                    """.trimIndent(),
                ),
                connected = true,
            ),
        )
    private val send get() = ui.onNodeWithText("Upload and insert")

    private fun launch(select: Boolean = true) {
        val context = photoContext(true)
        val uri = Uri.parse("content://test/location.jpg")
        shadowOf(context.contentResolver).registerInputStreamSupplier(uri) { samplePng().inputStream() }
        val registry =
            object : ActivityResultRegistry() {
                override fun <I, O> onLaunch(
                    requestCode: Int,
                    contract: ActivityResultContract<I, O>,
                    input: I,
                    options: ActivityOptionsCompat?,
                ) {
                    val intent = contract.createIntent(context, input)
                    assertEquals(Intent.ACTION_OPEN_DOCUMENT, intent.action)
                    val types = intent.getStringArrayExtra(Intent.EXTRA_MIME_TYPES)
                    assertEquals(setOf("image/jpeg", "image/png", "image/webp"), types?.toSet())
                    val result = if (select) Activity.RESULT_OK else Activity.RESULT_CANCELED
                    dispatchResult(requestCode, result, Intent().setData(uri))
                }
            }
        val owner =
            object : ActivityResultRegistryOwner {
                override val activityResultRegistry = registry
            }
        val watch: EditorWatch = { flowOf(persistentListOf()) }
        ui.setContent {
            CompositionLocalProvider(LocalActivityResultRegistryOwner provides owner, LocalContext provides context) {
                HulyTheme {
                    DocumentEditor("Page", frame.value, { actions.add(it) }, {}, { _, _ -> }, watch, media) {}
                }
            }
        }
        ui.onNodeWithTag("block-a").performClick().performTextInput("/drive")
        ui.onNodeWithText("Drive image").performClick()
        ui.onNodeWithText("From this device").performClick()
        if (select) {
            ui.waitUntil(10000) {
                ui.onAllNodesWithText("Upload and insert").fetchSemanticsNodes().isNotEmpty()
            }
        }
    }

    @Test
    fun approvedUploadTargetsTheOriginalDocument() {
        launch()
        assertTrue(media.files.isEmpty())
        ui.onNode(hasSetTextAction() and hasText("Image description")).performTextInput("Garden")
        send.performClick()
        ui.waitUntil(10000) { ui.onAllNodesWithText("Upload and insert").fetchSemanticsNodes().isEmpty() }
        ui.runOnIdle {
            val action = actions.filterIsInstance<EditorAction.Structure>().single()
            val json = JSONObject(action.command)
            val file = media.files.single()
            assertFalse(file.exists())
            assertEquals(file.name, json.getString("file-id"))
            assertEquals("Garden", json.getString("text"))
            assertEquals("page", action.document)
            assertEquals("a", action.target)
            assertEquals("/drive", action.clear?.before)
        }
    }

    @Test
    fun cancelledPickerIgnoresReturnedUri() {
        launch(false)
        ui.onNodeWithText("From this device").assertExists()
        send.assertDoesNotExist()
        assertTrue(media.files.isEmpty())
        assertTrue(actions.none { it is EditorAction.Structure })
    }

    @Test
    fun losingWriteAccessDropsPendingPreview() {
        launch()
        ui.runOnIdle { frame.value = frame.value.copy(writable = false) }
        send.assertDoesNotExist()
        assertTrue(media.files.isEmpty())
        assertTrue(actions.none { it is EditorAction.Structure })
    }

    private class TestMedia : WorkspaceData {
        val files = mutableListOf<File>()

        override suspend fun uploadImage(
            file: File,
            mime: String,
        ) {
            check(file.length() > 0 && mime == "image/png")
            files.add(file)
        }

        override suspend fun query(request: Query) = error("Unexpected query")

        override suspend fun write(change: Change) = error("Unexpected write")

        override suspend fun image(file: String) = error("Unexpected read")

        override suspend fun history(
            document: Record,
            source: String,
        ) = error("Unexpected history")

        override suspend fun draft(name: String) = error("Unexpected draft")

        override suspend fun save(
            name: String,
            value: String?,
        ) = error("Unexpected save")
    }
}
