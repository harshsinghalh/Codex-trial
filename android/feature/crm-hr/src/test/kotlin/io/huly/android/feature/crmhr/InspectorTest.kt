// SPDX-License-Identifier: EPL-2.0
package io.huly.android.feature.crmhr

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import io.huly.android.core.designsystem.HulyTheme
import io.huly.android.core.enginebridge.Change
import io.huly.android.core.enginebridge.Record
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class InspectorTest {
    @get:Rule val compose = createComposeRule()
    private val row =
        Record(
            "p",
            "contact:class:Person",
            "Ada",
            """{"space":"team","name":"Ada","custom:Employee":{"days":3},"notify":true,"start":0}""",
        )
    private val model =
        """
        [
        {"owner":"contact:class:Person","name":"name","required":true,"type":{"_class":"core:class:TypeString"}},
        {"owner":"custom:Employee","name":"days","label":"custom:string:LeaveDays","mixin":"custom:Employee",
        "required":true,"type":{"_class":"core:class:TypeNumber","min":0,"max":10,"digits":1}},
        {"owner":"person","name":"secret","hidden":true,"type":{"_class":"core:class:TypeString"}},
        {"owner":"person","name":"notify","type":{"_class":"core:class:TypeBoolean"}},
        {"owner":"person","name":"start","type":{"_class":"core:class:TypeDate"}},
        {"owner":"person","name":"internal","readonly":true,"type":{"_class":"core:class:TypeString"}},
        {"owner":"person","name":"owner","type":{"_class":"core:class:RefTo"}}
        ]
        """.trimIndent()
    private val fields = attributes(row, model)
    private val days = fields.single { it.key == "days" }

    @Test fun schemaPreservesTypesAndHonorsVisibility() {
        assertEquals(6, fields.size)
        assertFalse(fields.any { it.key == "secret" })
        assertFalse(fields.single { it.key == "internal" }.editable)
        assertFalse(fields.single { it.key == "owner" }.editable)
        assertEquals("Leave Days", days.label)
        assertEquals("3", days.value)
        assertFalse(attributes(row.copy(json = "{}"), model).any { it.key == "days" })
    }

    @Test fun invalidOrStaleInputCannotSubmit() {
        for (value in listOf("11", "-1", "1.25", "NaN", " ", "1E9999")) {
            assertThrows(IllegalArgumentException::class.java) { days.update(row, value) }
        }
        assertThrows(IllegalArgumentException::class.java) { days.update(row.copy(json = "{}"), "4") }
        assertThrows(
            IllegalArgumentException::class.java,
        ) { days.update(row.copy(json = row.json.replace(":3", ":4")), "6") }
    }

    @Test fun scalarEditsKeepTheWireTypes() {
        val start = fields.single { it.key == "start" }
        val flag = fields.single { it.key == "notify" }
        assertEquals("1970-01-01T00:00:00Z", start.value)
        val transaction = JSONObject(start.update(row, "1970-01-01T00:00:05Z").envelope("me"))
        assertEquals("core:class:TxUpdateDoc", transaction.getString("_class"))
        assertEquals(5000L, transaction.getJSONObject("operations").getLong("start"))
        assertEquals(false, JSONObject(flag.update(row, "false").body).get("notify"))
        assertThrows(IllegalArgumentException::class.java) { flag.update(row, "yes") }
    }

    @Test fun readOnlyInspectorShowsValuesWithoutEditActions() {
        compose.setContent { HulyTheme { FieldList(fields, false) { error("read-only") } } }
        compose.onNodeWithText("Ada").assertIsDisplayed()
        compose.onNodeWithText("Edit Name").assertDoesNotExist()
        compose.onNodeWithText("Secret").assertDoesNotExist()
    }

    @Test fun mixinEditorValidatesAndBuildsATypedPatch() {
        var sent: Change? = null
        compose.setContent { HulyTheme { FieldEditor(days, row, false, false, {}, {}) { sent = it } } }
        compose.onNodeWithText("Save").assertIsNotEnabled()
        compose.onNodeWithText("3").performTextReplacement("30")
        compose.onNodeWithText("Save").assertIsNotEnabled()
        compose.onNodeWithText("30").performTextReplacement("4.5")
        compose.onNodeWithText("Save").assertIsEnabled().performClick()
        val tx = JSONObject(requireNotNull(sent).envelope("me"))
        assertEquals("core:class:TxMixin", tx.getString("_class"))
        assertEquals("custom:Employee", tx.getString("mixin"))
        assertEquals(4.5, tx.getJSONObject("attributes").getDouble("days"), 0.0)
        assertFalse(tx.has("operations"))
    }
}
