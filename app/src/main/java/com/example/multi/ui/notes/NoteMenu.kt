package com.example.multi.ui.notes

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import com.example.multi.R
import com.example.multi.ui.components.PopMenu
import com.example.multi.ui.components.PopMenuChoice
import com.example.multi.ui.components.PopMenuItem
import com.example.multi.ui.theme.MultiTheme

/**
 * The text sizes that a note can be read in, in sp, with their names. The first is AI Multi's, which every note opens
 * with. The app's own text size takes their place (#912).
 */
internal val NOTE_TEXT_SIZES = listOf(16.5f to "Small", 20f to "Medium", 24f to "Large", 28f to "Larger", 32f to "Largest")

/**
 * ⋯ in the note page's bar (#906): when the note was edited and how many words it has, its text size, and what else
 * can be done with it.
 *
 * @param about the line about the note at the top. It's asked for each time the menu opens.
 * @param textSize one of [NOTE_TEXT_SIZES].
 * @param onDelete moves the note to the trash, or null for one that is there.
 * @param onRestore puts the note back, or null for one that isn't in the trash. So is [onDeleteForever].
 */
@Composable
internal fun NoteMenu(
    about: () -> String?,
    textSize: Float,
    onTextSize: (Float) -> Unit,
    onDelete: (() -> Unit)?,
    onRestore: (() -> Unit)?,
    onDeleteForever: (() -> Unit)?,
) {
    val colors = MultiTheme.colors
    var expanded by remember { mutableStateOf(false) }
    fun choose(action: () -> Unit) {
        expanded = false
        action()
    }
    Box {
        IconButton(onClick = { expanded = true }, modifier = Modifier.size(48.dp)) {
            Icon(painterResource(R.drawable.ic_ellipsis), contentDescription = "More options", tint = colors.ink, modifier = Modifier.size(21.dp))
        }
        PopMenu(expanded = expanded, onDismiss = { expanded = false }) {
            var choosesSize by remember { mutableStateOf(false) }
            if (choosesSize) {
                NOTE_TEXT_SIZES.forEach { (size, name) ->
                    PopMenuChoice(name, selected = size == textSize, onClick = { choose { onTextSize(size) } })
                }
                return@PopMenu
            }
            remember { about() }?.let { line ->
                Text(
                    text = line,
                    style = MultiTheme.typography.secondary,
                    color = colors.muted,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                )
            }
            PopMenuItem("Text size", R.drawable.ic_a_large_small, onClick = { choosesSize = true }) {
                Text(NOTE_TEXT_SIZES.first { it.first == textSize }.second, style = MultiTheme.typography.secondary, color = colors.muted)
                Icon(painterResource(R.drawable.ic_chevron_right), contentDescription = null, tint = colors.muted, modifier = Modifier.size(16.dp))
            }
            if (onRestore != null) PopMenuItem("Restore", R.drawable.ic_rotate_ccw, onClick = { choose(onRestore) })
            if (onDelete != null) PopMenuItem("Delete", R.drawable.ic_trash_2, color = colors.danger, onClick = { choose(onDelete) })
            if (onDeleteForever != null) {
                PopMenuItem("Delete forever", R.drawable.ic_trash_2, color = colors.danger, onClick = { choose(onDeleteForever) })
            }
        }
    }
}
