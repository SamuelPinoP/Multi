package com.example.multi.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.multi.ui.theme.MultiTheme

/**
 * How many there are that the person hasn't seen (#858), in `accent-ink` on
 * `accent`, or nothing for none. TalkBack hears it from the row it's in, in
 * words.
 *
 * @param isInMenu whether it's one of the menu's (#901), which are smaller, as on the web.
 */
@Composable
fun UnreadBadge(count: Int, modifier: Modifier = Modifier, isInMenu: Boolean = false) {
    if (count <= 0) return
    val size = if (isInMenu) 18.dp else 22.dp
    val numbers = MultiTheme.typography.numbers
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .background(MultiTheme.colors.accent, CircleShape)
            .widthIn(min = size)
            .heightIn(min = size)
            .padding(horizontal = 6.dp)
            .clearAndSetSemantics {},
    ) {
        Text(
            text = if (count > MOST) "$MOST+" else count.toString(),
            style = if (isInMenu) numbers.copy(fontSize = 11.sp, lineHeight = 16.sp, fontWeight = FontWeight(700)) else numbers,
            color = MultiTheme.colors.accentInk,
        )
    }
}

private const val MOST = 99
