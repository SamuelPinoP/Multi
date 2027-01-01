package com.example.multi.ui.components

import android.content.res.Configuration
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.multi.ui.theme.MultiTheme
import kotlinx.coroutines.flow.first

/**
 * The field for a name in a dialog, as AI Multi's (`ai-chat-dialogs.tsx`, #915): 12 dp corners on `sunken`, and on `surface`
 * with an `accent` ring while the person types, which they can as soon as the dialog is there. [label] says what it's for to
 * TalkBack; the dialog's title shows it.
 */
@Composable
internal fun NameField(
    value: TextFieldValue,
    onValueChange: (TextFieldValue) -> Unit,
    label: String,
    onDone: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MultiTheme.colors
    val focus = remember { FocusRequester() }
    val window = LocalWindowInfo.current
    LaunchedEffect(focus, window) {
        // Android brings the keyboard up only for the window that is in front.
        snapshotFlow { window.isWindowFocused }.first { it }
        focus.requestFocus()
    }
    val interactions = remember { MutableInteractionSource() }
    val isFocused by interactions.collectIsFocusedAsState()
    BasicTextField(
        value = value,
        onValueChange = onValueChange,
        singleLine = true,
        textStyle = MultiTheme.typography.body.copy(
            fontSize = 16.sp,
            lineHeight = 24.sp,
            fontWeight = FontWeight(600),
            color = colors.ink,
        ),
        cursorBrush = SolidColor(colors.accent),
        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions(onDone = { onDone() }),
        interactionSource = interactions,
        modifier = modifier
            .fillMaxWidth()
            .focusRequester(focus)
            .semantics { contentDescription = label },
        decorationBox = { field ->
            Box(
                Modifier
                    .drawBehind {
                        if (!isFocused) return@drawBehind
                        val ring = 4.dp.toPx()
                        drawRoundRect(
                            color = colors.accent.copy(alpha = 0.2f),
                            topLeft = Offset(-ring, -ring),
                            size = Size(size.width + 2 * ring, size.height + 2 * ring),
                            cornerRadius = CornerRadius(12.dp.toPx() + ring),
                        )
                    }
                    .background(if (isFocused) colors.surface else colors.sunken, SHAPE)
                    .border(1.dp, if (isFocused) colors.accent else colors.line, SHAPE)
                    .padding(horizontal = 17.dp, vertical = 13.dp),
            ) { field() }
        },
    )
}

private val SHAPE = RoundedCornerShape(12.dp)

@Preview(name = "Light", showBackground = true, backgroundColor = 0xFFFFFFFF)
@Preview(name = "Dark", showBackground = true, backgroundColor = 0xFF202B2A, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun NameFieldPreview() {
    MultiTheme {
        NameField(TextFieldValue("Plan the launch"), onValueChange = {}, label = "Chat name", onDone = {}, modifier = Modifier.padding(16.dp))
    }
}
