package com.example.multi.ui.components

import android.content.res.Configuration
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.example.multi.R
import com.example.multi.ui.theme.MultiTheme

/**
 * AI Multi's mark, for the top bar, the menu and the sign-in offer: the logo,
 * then "AI Multi". TalkBack reads it once, as "AI Multi".
 *
 * The logo (#877) is five ribbon arrows woven together, in their own colors in both
 * themes, with nothing behind them. It's a picture, so it keeps its size when the
 * phone's text is bigger, and only the word grows, as far as there's room for it
 * ([shrinkToFit]).
 */
@Composable
fun MultiMark(modifier: Modifier = Modifier) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(9.dp),
        modifier = modifier.clearAndSetSemantics { contentDescription = "AI Multi" },
    ) {
        Image(painterResource(R.drawable.logo), contentDescription = null, modifier = Modifier.size(28.dp))
        Text(
            text = "AI Multi",
            color = MultiTheme.colors.ink,
            fontSize = 17.sp,
            lineHeight = 22.sp,
            fontWeight = FontWeight(650),
            letterSpacing = (-0.01).em,
            modifier = Modifier.shrinkToFit(),
        )
    }
}

@Preview(name = "Light", showBackground = true, backgroundColor = 0xFFF6F8F7)
@Preview(name = "Dark", showBackground = true, backgroundColor = 0xFF0A0F0E, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Preview(name = "Big text", showBackground = true, backgroundColor = 0xFFF6F8F7, fontScale = 2f)
@Composable
private fun MultiMarkPreview() {
    MultiTheme { MultiMark(Modifier.padding(16.dp)) }
}
