// SPDX-License-Identifier: EPL-2.0
package io.huly.android.core.editor

import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.OutputTransformation
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import io.huly.android.core.designsystem.LocalHulyColors

@Composable
internal fun TextInput(
    state: TextFieldState,
    style: TextStyle,
    modifier: Modifier = Modifier,
    annotated: AnnotatedString? = null,
    editable: Boolean = true,
    change: (String, String) -> Unit = { _, _ -> },
    layout: (TextLayoutResult?) -> Unit = {},
) {
    val palette = LocalHulyColors.current
    BasicTextField(
        state = state,
        modifier = modifier,
        textStyle = style,
        readOnly = !editable,
        inputTransformation =
            InputTransformation {
                val before = originalText.toString()
                val after = asCharSequence().toString()
                if (before != after) change(before, after)
            },
        outputTransformation =
            OutputTransformation {
                annotated?.takeIf { it.text.contentEquals(asCharSequence()) }?.spanStyles?.forEach {
                    if (it.start < it.end && it.end <= length) addStyle(it.item, it.start, it.end)
                }
            },
        cursorBrush = SolidColor(palette.accentPrimary),
        onTextLayout = { layout(it()) },
    )
}
