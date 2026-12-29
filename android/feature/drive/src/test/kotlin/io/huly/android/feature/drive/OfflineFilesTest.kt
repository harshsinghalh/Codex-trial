// SPDX-License-Identifier: EPL-2.0
package io.huly.android.feature.drive

import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import io.huly.android.core.designsystem.HulyTheme
import io.huly.android.core.enginebridge.Record
import io.huly.android.core.security.scope
import io.huly.android.core.work.DEFAULT_MB
import io.huly.android.core.work.fileMime
import io.huly.android.core.work.pinName
import io.huly.android.core.work.quotaMb
import io.huly.android.core.work.savedVersions
import kotlinx.collections.immutable.persistentListOf
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class OfflineFilesTest {
    @get:Rule val compose = createComposeRule()

    @get:Rule val folder = TemporaryFolder()
    private val digest = "ba".repeat(32)

    private fun version(name: String) =
        JSONObject()
            .put("title", name)
            .put("version", 3)
            .put("type", "application/pdf")
            .put("hash", digest)

    @Test fun pinsAreWorkspaceAndVersionSpecific() {
        val tenant = scope("ab", "c")
        val name = pinName(tenant, "../name")
        assertNotEquals(name, pinName(scope("a", "bc"), "../name"))
        assertNotEquals(name, pinName(tenant, "name"))
        assertFalse(name.contains('/'))
        assertEquals(name, pinName(tenant, "../name"))
    }

    @Test fun sharedContentDoesNotCollapseDistinctVersions() {
        val raw = JSONObject().put("one", version("Beta")).put("two", version("Alpha"))
        val saved = savedVersions(raw.toString())
        assertTrue(savedVersions(null).isEmpty())
        assertEquals(listOf("two", "one"), saved.map { it.id })
        assertEquals(saved[0].hash, saved[1].hash)
        assertEquals(3, saved[0].number)
    }

    @Test fun metadataCannotPointOutsideTheTenantDirectory() {
        val unsafe = version("Test").put("hash", "../" + "a".repeat(61))
        assertThrows(IllegalArgumentException::class.java) { savedVersions(JSONObject().put("id", unsafe).toString()) }
    }

    @Test fun cacheLimitCanBeZeroAndHasABoundedFallback() {
        assertEquals(0, quotaMb("0"))
        assertEquals(4096, quotaMb("4096"))
        for (invalid in listOf(null, "", "-1", "4294967296", "4097")) assertEquals(DEFAULT_MB, quotaMb(invalid))
    }

    @Test fun mediaUsesSanitizedTypesAndHasAnExportFallback() {
        assertEquals(Viewer.Pdf, viewer(fileMime("Application/PDF; charset=utf-8")))
        assertEquals(Viewer.Image, viewer(fileMime("image/jpeg")))
        assertEquals(Viewer.Media, viewer("audio/ogg"))
        assertEquals(Viewer.Media, viewer("video/mp4"))
        assertEquals(Viewer.Text, viewer("application/json"))
        assertEquals(Viewer.Text, viewer("text/x-kotlin"))
        assertEquals(Viewer.Unsupported, viewer(fileMime("*/*")))
        assertEquals(Viewer.Unsupported, viewer(fileMime("image/jpeg\r\nBad: header")))
    }

    @Test fun boundedCodeReadReportsTruncationOnlyForLongerFiles() {
        val path = folder.newFile()
        val code = "x".repeat(128 * 1024)
        path.writeText(code)
        assertEquals(code, readCode(path.path))
        path.appendText("abc")
        assertEquals(code + "\n… First 128 KiB shown", readCode(path.path))
    }

    @Test fun switchingGridToListPreservesTheSelectedFileIdentity() {
        val directory = Record("one", FOLDER, "Invoices", "{}")
        val invoice = Record("two", FILE, "Receipt.pdf", "{}")
        val mode = mutableStateOf(true)
        var selection: Record? = null
        compose.setContent {
            HulyTheme { FileList(persistentListOf(invoice, directory), mode.value) { selection = it } }
        }
        compose.onNodeWithText("Invoices").assertIsDisplayed().performClick()
        assertEquals(directory, selection)
        compose.runOnIdle { mode.value = false }
        compose.onNodeWithText("Receipt.pdf").assertIsDisplayed().performClick()
        assertEquals(invoice, selection)
    }
}
