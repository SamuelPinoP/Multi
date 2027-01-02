package com.example.multi.ui.components

import android.content.res.Configuration
import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.multi.R
import com.example.multi.ui.theme.MultiColors
import com.example.multi.ui.theme.MultiTheme

/** What a [MultiButton] is for, which is how it looks. */
internal enum class ButtonKind {
    /** The web's `uiButtonClass`, such as Cancel. */
    QUIET,

    /** The web's `uiPrimaryButtonClass`: what the person most likely came for. */
    PRIMARY,

    /** The web's `uiDangerButtonClass`: what loses something, where it isn't the answer that's asked for. */
    DANGER,

    /** The web's solid `DeleteButton`: the answer to a question before something is deleted. */
    DELETE,
}

/**
 * A button as AI Multi draws them (`ui/index.tsx` and `ui/delete-button.tsx`, #915): 36 dp tall, or 38 with its border,
 * with 8 dp corners. Compose makes its touch target 48 dp tall, with the room above and below it.
 *
 * @param isSmall whether it's the web's smaller one, such as under the words of an empty page: 34 dp tall with its border.
 */
@Composable
internal fun MultiButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    kind: ButtonKind = ButtonKind.QUIET,
    @DrawableRes icon: Int? = null,
    enabled: Boolean = true,
    isSmall: Boolean = false,
) {
    val look = kind.look(MultiTheme.colors)
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
        modifier = modifier
            .alpha(if (enabled) 1f else 0.6f)
            .then(if (kind == ButtonKind.DELETE) Modifier.buttonShadow(look.ground, CORNERS) else Modifier)
            .clip(SHAPE)
            .background(look.ground)
            .border(1.dp, look.line, SHAPE)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .heightIn(min = maxOf(if (isSmall) look.height - 4.dp else look.height, LocalButtonHeight.current))
            .padding(horizontal = if (isSmall) 13.dp else 16.dp, vertical = if (isSmall) 7.dp else 8.dp),
    ) {
        if (icon != null) Icon(painterResource(icon), contentDescription = null, tint = look.ink, modifier = Modifier.size(16.dp))
        Text(
            text = text,
            style = MultiTheme.typography.body.copy(fontSize = 14.sp, lineHeight = 20.sp, fontWeight = FontWeight(look.weight)),
            color = look.ink,
            textAlign = TextAlign.Center,
            modifier = Modifier.weight(1f, fill = false),
        )
    }
}

/** How tall the buttons are at least, where they stand side by side. */
internal val LocalButtonHeight = compositionLocalOf { 0.dp }

private class Look(val ground: Color, val line: Color, val ink: Color, val weight: Int, val height: Dp)

private fun ButtonKind.look(colors: MultiColors): Look = when (this) {
    ButtonKind.QUIET -> Look(ground = colors.surface, line = colors.line, ink = colors.ink, weight = 500, height = 38.dp)
    ButtonKind.PRIMARY -> Look(ground = colors.accent, line = colors.accent, ink = colors.accentInk, weight = 500, height = 36.dp)
    ButtonKind.DANGER ->
        Look(ground = colors.dangerSoft, line = colors.danger.copy(alpha = 0.3f), ink = colors.danger, weight = 500, height = 38.dp)
    ButtonKind.DELETE -> {
        val isDark = colors.canvas.luminance() < 0.5f
        Look(ground = colors.danger, line = colors.danger, ink = if (isDark) colors.canvas else colors.dangerInk, weight = 600, height = 36.dp)
    }
}

private val CORNERS = 8.dp
private val SHAPE = RoundedCornerShape(CORNERS)

@Preview(name = "Light", showBackground = true, backgroundColor = 0xFFFFFFFF)
@Preview(name = "Dark", showBackground = true, backgroundColor = 0xFF202B2A, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun MultiButtonPreview() {
    MultiTheme {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(16.dp)) {
            MultiButton("Cancel", onClick = {})
            MultiButton("Save", onClick = {}, kind = ButtonKind.PRIMARY)
            MultiButton("Save", onClick = {}, kind = ButtonKind.PRIMARY, enabled = false)
            MultiButton("Log out and lose them", onClick = {}, kind = ButtonKind.DANGER)
            MultiButton("Delete", onClick = {}, kind = ButtonKind.DELETE, icon = R.drawable.ic_trash_2)
        }
    }
}
