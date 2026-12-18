package com.example.multi.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.multi.ui.theme.MultiTheme

/**
 * A small button with a `line` border on `surface`, [height] tall in its 48 dp
 * target, such as Today, + Event and + Note (DESIGN.md's quiet button).
 */
@Composable
fun QuietButton(
    onClick: () -> Unit,
    height: Dp,
    corners: Dp,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val colors = MultiTheme.colors
    OutlinedButton(
        onClick = onClick,
        shape = RoundedCornerShape(corners),
        border = BorderStroke(1.dp, colors.line),
        colors = ButtonDefaults.outlinedButtonColors(containerColor = colors.surface, contentColor = colors.ink),
        contentPadding = PaddingValues(horizontal = 12.dp),
        modifier = modifier.heightIn(min = height),
    ) { content() }
}
