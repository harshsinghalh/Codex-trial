// SPDX-License-Identifier: EPL-2.0
package io.huly.android.core.editor

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.github.takahirom.roborazzi.ExperimentalRoborazziApi
import com.github.takahirom.roborazzi.RoborazziOptions
import com.github.takahirom.roborazzi.RoborazziTaskType
import com.github.takahirom.roborazzi.captureRoboImage
import io.huly.android.core.designsystem.HulyTheme
import io.huly.android.core.designsystem.LocalHulyColors
import io.huly.android.core.designsystem.Theme
import io.huly.android.core.enginebridge.EditorFrame
import io.huly.android.core.enginebridge.Record
import io.huly.android.core.enginebridge.markup
import kotlinx.collections.immutable.persistentListOf
import kotlinx.coroutines.flow.flowOf
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

private const val PHONE = "w360dp-h800dp-port-mdpi"

@OptIn(ExperimentalRoborazziApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = PHONE)
class EditorVisualTest {
    @get:Rule val ui = createComposeRule()

    @Test fun oledPhone() = capture("oled", Theme.Oled)

    @Test fun lightPhone() = capture("light", Theme.Light)

    @Test fun accessiblePhone() = capture("large", Theme.Oled, scale = 2f)

    @Test
    @Config(qualifiers = "ar-ldrtl-$PHONE")
    fun arabicPhone() = capture("rtl", Theme.Light, rtl = true)

    @Test
    @Config(qualifiers = "w840dp-h840dp-port-mdpi")
    fun unfolded() = capture("fold", Theme.Dark, hinge = Rect(412f, 0f, 428f, 840f))

    @Test
    @Config(qualifiers = "w1280dp-h800dp-land-mdpi")
    fun expanded() = capture("expanded", Theme.Dark)

    private fun capture(
        name: String,
        theme: Theme,
        scale: Float = 1f,
        rtl: Boolean = false,
        hinge: Rect? = null,
    ) {
        val frame = EditorFrame("document", sample(rtl), head = 4, confirmed = 4, connected = true)
        val title = if (rtl) "خطة الإصدار" else "Release plan"
        val watch: EditorWatch = { flowOf(persistentListOf<Record>()) }
        ui.setContent {
            CompositionLocalProvider(
                LocalDensity provides Density(LocalDensity.current.density, scale),
                LocalLayoutDirection provides if (rtl) LayoutDirection.Rtl else LayoutDirection.Ltr,
            ) {
                HulyTheme(theme) {
                    Surface(Modifier.fillMaxSize(), color = LocalHulyColors.current.canvas) {
                        TestPanes(hinge, title) {
                            DocumentEditor(
                                title,
                                frame,
                                { error("Unexpected edit") },
                                { error("Unexpected navigation") },
                                { _, _ -> error("Unexpected image") },
                                watch,
                            ) {
                                Text(
                                    if (rtl) "المستندات  /  الهاتف" else "Documents  /  Mobile",
                                    Modifier.padding(vertical = 16.dp),
                                    color = LocalHulyColors.current.textSecondary,
                                    style = MaterialTheme.typography.labelLarge,
                                )
                            }
                        }
                    }
                }
            }
        }
        ui.waitForIdle()
        val detailTitle = ui.onAllNodesWithText(title).onLast().assertIsDisplayed()
        if (hinge != null) assertTrue(detailTitle.fetchSemanticsNode().boundsInRoot.left >= hinge.right)
        ui.onNodeWithText(if (rtl) "إضافة كتلة" else "Add block").assertIsDisplayed()
        if (hinge != null) {
            val text = ui.onNodeWithText("Beta checklist").fetchSemanticsNode()
            assertTrue(text.boundsInRoot.left >= hinge.right)
        }
        val golden = File("src/test/screenshots/$name.png")
        ui.onRoot().captureRoboImage(golden, RoborazziOptions(taskType = RoborazziTaskType.Verify))
        if (scale > 1f) {
            ui.onNodeWithText("Link issue").assertIsDisplayed()
            ui.onNodeWithText("APP-42").performScrollTo().assertIsDisplayed()
        }
    }

    @Composable
    private fun TestPanes(
        hinge: Rect?,
        title: String,
        editor: @Composable () -> Unit,
    ) {
        if (hinge == null) {
            editor()
        } else {
            val colors = LocalHulyColors.current
            Box(Modifier.fillMaxSize()) {
                Column(
                    Modifier
                        .width(hinge.left.dp)
                        .fillMaxHeight()
                        .background(colors.surface1)
                        .padding(16.dp),
                ) {
                    Text("Documents", style = MaterialTheme.typography.titleLarge)
                    Text("Mobile", Modifier.padding(vertical = 12.dp), color = colors.textSecondary)
                    Text(title, Modifier.background(colors.accentSubtle).padding(12.dp), color = colors.textPrimary)
                    Text("Design notes", Modifier.padding(12.dp))
                }
                Box(Modifier.width((840f - hinge.right).dp).fillMaxHeight().align(Alignment.CenterEnd)) { editor() }
            }
        }
    }
}

private fun sample(rtl: Boolean): io.huly.android.core.enginebridge.Block {
    fun text(
        key: String,
        en: String,
        ar: String,
    ) = """{"type":"text","key":"$key","text":"${if (rtl) ar else en}"}"""

    val intro = text("intro", "Check the mobile build before inviting the team.", "راجع إصدار الهاتف قبل دعوة الفريق.")
    val heading = text("heading", "Beta checklist", "قائمة المراجعة")
    val one = text("one", "Check offline sync", "اختبر المزامنة دون اتصال")
    val two = text("two", "Review tablet layout", "راجع تصميم الجهاز اللوحي")
    val quote = text("quote", "Keep a copy of the previous build.", "احتفظ بنسخة من الإصدار السابق.")
    val related = text("related", "Related work", "العمل المرتبط")
    return markup(
        """
        {"type":"doc","content":[
          {"type":"paragraph","key":"p","content":[$intro]},
          {"type":"heading","key":"h","attrs":{"level":1},"content":[$heading]},
          {"type":"taskList","key":"list","content":[
            {"type":"taskItem","key":"a","attrs":{"checked":true},"content":[
                {"type":"paragraph","key":"p1","content":[$one]}]},
            {"type":"taskItem","key":"b","attrs":{"checked":false},"content":[
                {"type":"paragraph","key":"p2","content":[$two]}]}]},
          {"type":"blockquote","key":"q","content":[{"type":"paragraph","key":"p3","content":[$quote]}]},
          {"type":"heading","key":"h2","attrs":{"level":2},"content":[$related]},
          {"type":"paragraph","key":"p4","content":[
            {"type":"reference","key":"issue","attrs":{"objectclass":"tracker:class:Issue","id":"42","label":"APP-42"}}]}
        ]}
        """.trimIndent(),
    )
}
