package com.example.multi.ui.components

import android.content.res.Configuration
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.example.multi.ui.theme.MultiTheme

/**
 * Multi's mark, for the top bar and the menu: an "M" on a 26 dp teal square,
 * then "Multi". TalkBack reads it once, as "Multi".
 *
 * The word grows with the phone's font size. The "M" is part of the picture,
 * so it stays as big as at 100%, with a line height of its own: the one around
 * it is made for a title, and pushed the "M" down out of its square (#830).
 */
@Composable
fun MultiMark(modifier: Modifier = Modifier) {
    val colors = MultiTheme.colors
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = modifier.clearAndSetSemantics { contentDescription = "Multi" },
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(26.dp)
                .background(colors.accent, RoundedCornerShape(8.dp)),
        ) {
            Text(
                text = "M",
                style = MultiTheme.typography.body.copy(
                    fontSize = with(LocalDensity.current) { 14.dp.toSp() },
                    lineHeight = 1.2.em,
                    fontWeight = FontWeight.Bold,
                ),
                color = colors.accentInk,
            )
        }
        Text("Multi", color = colors.ink, fontSize = 17.sp, fontWeight = FontWeight(650))
    }
}

@Preview(name = "Light", showBackground = true, backgroundColor = 0xFFF6F8F7)
@Preview(name = "Dark", showBackground = true, backgroundColor = 0xFF0A0F0E, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Preview(name = "Big text", showBackground = true, backgroundColor = 0xFFF6F8F7, fontScale = 2f)
@Composable
private fun MultiMarkPreview() {
    MultiTheme { MultiMark(Modifier.padding(16.dp)) }
}
