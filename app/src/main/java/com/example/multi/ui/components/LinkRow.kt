package com.example.multi.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.example.multi.ui.theme.MultiTheme

/**
 * A list row that opens a page, at least 56 dp: an [icon] in `muted`, the
 * [title] and an optional [detail] under it, a [count] in the numbers style
 * when there is one, and ›. TalkBack reads the count with its noun, as in
 * "Notes, 3 items".
 */
@Composable
fun LinkRow(
    icon: ImageVector,
    title: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    detail: String? = null,
    count: Int? = null,
) {
    val colors = MultiTheme.colors
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .clickable(role = Role.Button, onClick = onClick)
            .semantics(mergeDescendants = true) {
                if (count != null) contentDescription = listOfNotNull(title, detail, itemsText(count)).joinToString(", ")
            }
            .padding(horizontal = 16.dp, vertical = 10.dp),
    ) {
        Icon(icon, contentDescription = null, tint = colors.muted, modifier = Modifier.size(22.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MultiTheme.typography.rowTitle, color = colors.ink)
            if (detail != null) Text(detail, style = MultiTheme.typography.secondary, color = colors.muted)
        }
        if (count != null) {
            Text(
                text = count.toString(),
                style = MultiTheme.typography.numbers,
                color = colors.muted,
                modifier = Modifier.clearAndSetSemantics {},
            )
        }
        Icon(Icons.Default.ChevronRight, contentDescription = null, tint = colors.muted)
    }
}

/** "no items", "1 item" or "3 items", as TalkBack reads a count. */
fun itemsText(count: Int): String = when (count) {
    0 -> "no items"
    1 -> "1 item"
    else -> "$count items"
}
