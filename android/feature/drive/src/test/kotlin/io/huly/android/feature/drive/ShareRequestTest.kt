// SPDX-License-Identifier: EPL-2.0
package io.huly.android.feature.drive

import android.content.ClipData
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Column
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import io.huly.android.core.designsystem.HulyTheme
import io.huly.android.core.enginebridge.Record
import io.huly.android.core.work.uploadDirectory
import kotlinx.collections.immutable.persistentListOf
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ShareRequestTest {
    @get:Rule val compose = createComposeRule()
    private val room = Record("room", CHANNEL, "Design", "{}")
    private val issue = Record("ticket", ISSUE, "Design review", """{"space":"project","identifier":"PR-1"}""")
    private val drive = Record("drive", DRIVE, "Assets", "{}")
    private val folder = Record("folder", FOLDER, "Icons", """{"space":"drive","path":["art"]}""")
    private val image = StagedFile("blob", "Logo.png", 72, "image/png", 3000)
    private val photo = Uri.parse("content://photos.example/item/3")

    @Test fun linksAndImagesAreParsedWithoutOpeningThem() {
        val link = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, "https://example.org")
        assertEquals("https://example.org", sharedContent(link)?.text)
        val stream = Intent(Intent.ACTION_SEND).setType("image/png").putExtra(Intent.EXTRA_STREAM, photo)
        stream.clipData = ClipData.newRawUri("photo", photo)
        assertEquals(listOf(photo.toString()), sharedContent(stream)?.streams)
        assertNull(sharedContent(Intent(Intent.ACTION_VIEW).setData(photo)))
    }

    @Test fun multipleStreamsKeepOrderAndRejectPartialOrUnsafeRequests() {
        val pdf = Uri.parse("content://files.example/report.pdf")
        val share = Intent(Intent.ACTION_SEND_MULTIPLE)
        share.putParcelableArrayListExtra(Intent.EXTRA_STREAM, arrayListOf(photo, pdf, photo))
        assertEquals(listOf(photo.toString(), pdf.toString()), sharedContent(share)?.streams)
        val bad = arrayListOf(photo, Uri.parse("file:///data/private"))
        share.putParcelableArrayListExtra(Intent.EXTRA_STREAM, bad)
        assertNull(sharedContent(share))
        val excess = ArrayList((0..32).map { Uri.parse("content://photos.example/$it") })
        share.putParcelableArrayListExtra(Intent.EXTRA_STREAM, excess)
        assertNull(sharedContent(share))
        assertNull(sharedContent(Intent(Intent.ACTION_SEND)))
        assertNull(sharedContent(Intent(Intent.ACTION_SEND).putExtra(Intent.EXTRA_TEXT, "x".repeat(64001))))
    }

    @Test fun aDriveUploadBindsTheFirstVersionToTheRightParent() {
        val (file, version) = folder.delivery("", listOf(image))
        val body = JSONObject(file.body)
        assertEquals("drive", file.space)
        assertEquals("folder", body.getString("parent"))
        assertEquals("""["folder","art"]""", body.getJSONArray("path").toString())
        assertEquals(version.id, body.getString("file"))
        assertEquals(1, body.getInt("version"))
        assertEquals("versions", version.link?.name)
        assertEquals(file.id, version.link?.id)
        assertEquals("blob", JSONObject(version.body).getString("file"))
        assertEquals(ROOT, JSONObject(drive.newFolder("Photos").body).getString("parent"))
        assertEquals("folder", JSONObject(folder.children(FILE).filter).getString("parent"))
    }

    @Test fun postsUseTheCorrectMessageCollections() {
        val channel = room.delivery("Review", listOf(image, image.copy(key = "second")))
        assertEquals("messages", channel.first().link?.name)
        assertEquals(2, JSONObject(channel.first().body).getInt("attachments"))
        assertEquals("room", channel.first().space)
        assertTrue(channel.drop(1).all { it.link?.id == channel.first().id && it.link?.name == "attachments" })
        val comment = issue.delivery("Link", emptyList()).single()
        assertEquals("project", comment.space)
        assertEquals("comments", comment.link?.name)
        assertThrows(IllegalArgumentException::class.java) { room.delivery("", emptyList()) }
        assertFalse(channel.any { it.id.isEmpty() })
    }

    @Test fun cannotStageContentWithoutReadPermission() {
        val app =
            androidx.test.core.app.ApplicationProvider
                .getApplicationContext<android.content.Context>()
        val denied =
            object : android.content.ContextWrapper(app) {
                override fun checkUriPermission(
                    uri: Uri,
                    pid: Int,
                    uid: Int,
                    modeFlags: Int,
                ): Int {
                    assertEquals(photo, uri)
                    assertEquals(Intent.FLAG_GRANT_READ_URI_PERMISSION, modeFlags)
                    return android.content.pm.PackageManager.PERMISSION_DENIED
                }
            }
        val directory = app.uploadDirectory("test", "grant")
        assertThrows(IllegalArgumentException::class.java) {
            kotlinx.coroutines.runBlocking { denied.stage(directory, photo.toString()) }
        }
        assertFalse(directory.exists())
    }

    @Test fun grantedContentIsCopiedBeforeTheShareReturns() {
        val app =
            androidx.test.core.app.ApplicationProvider
                .getApplicationContext<android.content.Context>()
        val granted =
            object : android.content.ContextWrapper(app) {
                override fun checkUriPermission(
                    uri: Uri,
                    pid: Int,
                    uid: Int,
                    modeFlags: Int,
                ): Int {
                    assertEquals(photo, uri)
                    assertEquals(Intent.FLAG_GRANT_READ_URI_PERMISSION, modeFlags)
                    return android.content.pm.PackageManager.PERMISSION_GRANTED
                }
            }
        val content = byteArrayOf(3, 4, 7, 8)
        org.robolectric.Shadows
            .shadowOf(
                app.contentResolver,
            ).registerInputStreamSupplier(photo) { content.inputStream() }
        val directory = app.uploadDirectory("test", "copy")
        assertTrue(directory.mkdirs())
        try {
            val stage = kotlinx.coroutines.runBlocking { granted.stage(directory, photo.toString()) }
            assertEquals(content.size.toLong(), stage.size)
            org.junit.Assert.assertArrayEquals(content, java.io.File(directory, stage.key).readBytes())
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test fun namesCannotEscapeThePrivateStagingDirectory() {
        assertEquals("report.pdf", "../pictures/../../report.pdf".safeName())
        assertEquals("file.png", "C:\\fakepath\\fi\nle.png".safeName())
        assertEquals("Attachment", "..".safeName())
    }

    @Test fun destinationFilterSelectsByIssueIdentifier() {
        var selected: Record? = null
        compose.setContent { HulyTheme { Column { DestinationRows(persistentListOf(room, issue)) { selected = it } } } }
        compose.onNodeWithText("Find destination").performTextInput("PR-1")
        compose.onNodeWithText("#Design").assertDoesNotExist()
        compose.onNodeWithText("PR-1 · Design review").assertIsDisplayed().performClick()
        assertEquals(issue, selected)
    }
}
