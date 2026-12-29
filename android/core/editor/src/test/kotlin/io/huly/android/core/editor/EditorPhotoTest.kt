// SPDX-License-Identifier: EPL-2.0
package io.huly.android.core.editor

import android.content.Context
import android.content.ContextWrapper
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.ExifInterface
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.util.UUID

internal fun photoContext(granted: Boolean): Context =
    object : ContextWrapper(ApplicationProvider.getApplicationContext<Context>()) {
        override fun checkUriPermission(
            uri: Uri,
            pid: Int,
            uid: Int,
            modeFlags: Int,
        ): Int = if (granted) PackageManager.PERMISSION_GRANTED else PackageManager.PERMISSION_DENIED
    }

internal fun samplePng(): ByteArray =
    ByteArrayOutputStream().use {
        check(Bitmap.createBitmap(4, 3, Bitmap.Config.ARGB_8888).compress(Bitmap.CompressFormat.PNG, 100, it))
        it.toByteArray()
    }

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class EditorPhotoTest {
    @get:Rule val temp = TemporaryFolder()

    @Test
    fun jpegUsesCorrectOrientationAndDropsOriginalTags() =
        runBlocking {
            val source = temp.newFile("private-name.jpg")
            val bitmap = Bitmap.createBitmap(20, 10, Bitmap.Config.ARGB_8888)
            source.outputStream().use { check(bitmap.compress(Bitmap.CompressFormat.JPEG, 90, it)) }
            ExifInterface(source.path).apply {
                setAttribute(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_ROTATE_90.toString())
                setAttribute(ExifInterface.TAG_MAKE, "private camera")
                setAttribute(ExifInterface.TAG_GPS_LATITUDE, "12/1,34/1,56/1")
                saveAttributes()
            }
            val photo = decodePhoto(source.readBytes())
            assertEquals(10, photo.width)
            assertEquals(20, photo.height)
            var file: File? = null
            val item =
                photo.send(temp.root, "  View  ") { encoded, type ->
                    file = encoded
                    assertEquals("image/jpeg", type)
                    val exif = ExifInterface(encoded.path)
                    assertNull(exif.getAttribute(ExifInterface.TAG_MAKE))
                    assertNull(exif.getAttribute(ExifInterface.TAG_GPS_LATITUDE))
                    assertEquals(10, BitmapFactory.decodeFile(encoded.path).width)
                }
            assertFalse(requireNotNull(file).exists())
            assertEquals(file?.name, UUID.fromString(item.file).toString())
            val action = item.insertion(InsertPoint("p", 3, "/image"))
            val data = JSONObject(action.command)
            assertEquals("View", data.getString("text"))
            assertEquals(item.file, data.getString("file-id"))
            assertEquals("/image", action.clear?.before)
            assertTrue(source.exists())
        }

    @Test
    fun editingTheSourceCannotChangeTheReviewedUpload() =
        runBlocking {
            val source = Bitmap.createBitmap(4, 3, Bitmap.Config.ARGB_8888)
            source.eraseColor(android.graphics.Color.RED)
            val photo = EditorPhoto(source, true)
            source.eraseColor(android.graphics.Color.BLUE)
            source.recycle()
            photo.send(temp.root, "Frame") { file, _ ->
                assertEquals(android.graphics.Color.RED, BitmapFactory.decodeFile(file.path).getPixel(0, 0))
            }
            assertTrue(
                temp.root
                    .listFiles()
                    .orEmpty()
                    .isEmpty(),
            )
        }

    @Test
    fun transparencySurvivesEncoding() =
        runBlocking {
            val photo = decodePhoto(samplePng())
            assertTrue(photo.transparent)
            photo.send(temp.root, "Diagram") { file, type ->
                assertEquals("image/png", type)
                assertEquals(0, BitmapFactory.decodeFile(file.path).getPixel(0, 0))
            }
            assertTrue(
                temp.root
                    .listFiles()
                    .orEmpty()
                    .isEmpty(),
            )
        }

    @Test
    fun rejectsOversizedOrCorruptImages() {
        assertEquals(4, sampleSize(4096, 3072))
        assertThrows(IllegalArgumentException::class.java) { sampleSize(0, 1) }
        assertThrows(IllegalArgumentException::class.java) { sampleSize(Int.MAX_VALUE, Int.MAX_VALUE) }
        assertThrows(IllegalArgumentException::class.java) { decodePhoto("bad data".toByteArray()) }
        assertThrows(IllegalArgumentException::class.java) {
            runBlocking { ByteArray(16 * 1024 * 1024 + 1).inputStream().readPhotoBytes() }
        }
        assertThrows(
            IllegalArgumentException::class.java,
        ) { runBlocking { byteArrayOf().inputStream().readPhotoBytes() } }
    }

    @Test
    fun readsExplicitContentGrant() =
        runBlocking {
            val context = photoContext(true)
            val uri = Uri.parse("content://test/picture")
            shadowOf(context.contentResolver).registerInputStreamSupplier(uri) { samplePng().inputStream() }
            assertEquals(4, context.readPhoto(uri).width)
        }

    @Test
    fun deniesUntrustedInput() {
        val uri = Uri.parse("content://test/picture")
        assertThrows(IllegalArgumentException::class.java) { runBlocking { photoContext(false).readPhoto(uri) } }
        assertThrows(IllegalArgumentException::class.java) {
            runBlocking { photoContext(true).readPhoto(Uri.parse("file:///private.jpg")) }
        }
    }

    @Test
    fun failuresAndCancellationCleanUp() {
        val photo = decodePhoto(samplePng())
        for (error in listOf(IOException(), CancellationException())) {
            assertThrows(error.javaClass) {
                runBlocking {
                    photo.send(temp.root, "Caption") { file, _ ->
                        check(file.exists())
                        throw error
                    }
                }
            }
            assertTrue(
                temp.root
                    .listFiles()
                    .orEmpty()
                    .isEmpty(),
            )
        }
    }

    @Test
    fun invalidDescriptionsNeverReachUpload() {
        val photo = decodePhoto(samplePng())
        for (label in listOf("   ", "a\nb", "x".repeat(257))) {
            assertThrows(IllegalArgumentException::class.java) {
                runBlocking { photo.send(temp.root, label) { _, _ -> error("Unexpected upload") } }
            }
        }
    }
}
