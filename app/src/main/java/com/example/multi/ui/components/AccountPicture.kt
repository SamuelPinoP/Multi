package com.example.multi.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Person
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.example.multi.ui.theme.MultiTheme
import com.example.multi.ui.theme.PictureColors

/**
 * Whoever is signed in to AI Multi, as the web shows them (#895): the initial
 * of their [name] in white on the color of their account, 32 dp wide. It's a
 * picture, so it keeps its size when the phone's text is bigger, and it looks
 * the same in light and dark. TalkBack skips it, unless [modifier] gives it
 * words: the name is beside it, or it's a button.
 *
 * @param name what AI Multi calls them, or null while the phone doesn't know it, when a person's outline stands for them.
 * @param accountId AI Multi's ID of their account ([pictureColor]).
 */
@Composable
fun AccountPicture(name: String?, accountId: String?, modifier: Modifier = Modifier) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .clearAndSetSemantics {}
            .size(32.dp)
            .background(pictureColor(accountId), CircleShape),
    ) {
        val initial = name?.let(::initialOf)
        if (initial == null) {
            Icon(Icons.Default.Person, contentDescription = null, tint = Color.White, modifier = Modifier.size(20.dp))
        } else {
            val density = LocalDensity.current
            Text(
                text = initial,
                color = Color.White,
                fontSize = with(density) { 14.dp.toSp() },
                lineHeight = with(density) { 20.dp.toSp() },
                fontWeight = FontWeight(650),
                maxLines = 1,
            )
        }
    }
}

private val LetterOrDigit = Regex("[\\p{L}\\p{N}]")

/**
 * The first letter or digit of [name], as a capital, or what the name starts
 * with when it has neither, such as an emoji: what AI Multi's
 * account-button.tsx shows. Null when there's no name.
 */
internal fun initialOf(name: String): String? {
    val shown = LetterOrDigit.find(name)?.value?.uppercase() ?: name.trim()
    // One character for the person can be two for Kotlin.
    return if (shown.isEmpty()) null else shown.substring(0, shown.offsetByCodePoints(0, 1))
}

/**
 * The color that AI Multi gives the account [accountId], so that it's the same
 * on both: its `avatarColor` in project-color.ts, whose sum over an ID is also
 * the hash code that Java gives it. Slate while the phone doesn't know the ID,
 * which AI Multi says with its first sync.
 */
internal fun pictureColor(accountId: String?): Color =
    if (accountId == null) PictureColors[3] else PictureColors[(accountId.hashCode().toUInt() % PictureColors.size.toUInt()).toInt()]

@Preview(showBackground = true)
@Composable
private fun AccountPicturePreview() {
    MultiTheme {
        Row {
            listOf("Ana Ruiz", "maya@example.com", "🦊", null).forEach { AccountPicture(it, it, Modifier.padding(8.dp)) }
        }
    }
}
