package com.example.multi.ui.notes

import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.ClipboardManager
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import com.example.multi.ui.theme.MultiTheme
import com.example.multi.util.capitalizeSentences

/**
 * The box of a note's title or text. Its sentences start with a capital, whatever the keyboard types.
 *
 * The capitals only show, here and in what is copied: [value] keeps every letter as it was typed. A letter changed in
 * [value] itself would make Android connect the keyboard to the box again, and lose what it types meanwhile (#863).
 *
 * @param readOnly for a note in the trash, which shows as it is.
 */
@Composable
internal fun NoteTextField(
    value: TextFieldValue,
    onValueChange: (TextFieldValue) -> Unit,
    readOnly: Boolean,
    textStyle: TextStyle,
    modifier: Modifier = Modifier,
    maxLines: Int = Int.MAX_VALUE,
    onTextLayout: (TextLayoutResult) -> Unit = {},
) {
    val clipboard = LocalClipboardManager.current
    val current by rememberUpdatedState(value)
    val clipboardWithCapitals = remember(clipboard) { ClipboardWithCapitals(clipboard) { current } }
    CompositionLocalProvider(LocalClipboardManager provides clipboardWithCapitals) {
        BasicTextField(
            value = value,
            onValueChange = onValueChange,
            enabled = !readOnly,
            cursorBrush = SolidColor(MultiTheme.colors.accent),
            modifier = modifier,
            textStyle = textStyle,
            keyboardOptions = KeyboardOptions.Default.copy(capitalization = KeyboardCapitalization.Sentences),
            maxLines = maxLines,
            onTextLayout = onTextLayout,
            visualTransformation = if (readOnly) VisualTransformation.None else SentenceCapitals,
        )
    }
}

/** Shows a capital where a sentence starts. No letter moves, so the cursor stays where it is. */
private val SentenceCapitals = VisualTransformation { typed ->
    TransformedText(AnnotatedString(typed.text.capitalizeSentences()), OffsetMapping.Identity)
}

/** The phone's [clipboard], which gets what is selected in the [box] with the capitals that show there. */
private class ClipboardWithCapitals(
    private val clipboard: ClipboardManager,
    private val box: () -> TextFieldValue,
) : ClipboardManager by clipboard {
    override fun setText(annotatedString: AnnotatedString) {
        val (selection, shown) = box().run { selection to text.capitalizeSentences() }
        clipboard.setText(AnnotatedString(shown.substring(selection.min, selection.max)))
    }
}
