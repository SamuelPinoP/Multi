package com.example.multi.ui.components

import android.content.res.Configuration
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.TaskAlt
import androidx.compose.material3.Icon
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.example.multi.ui.theme.MultiTheme

/**
 * A row that turns something on and off, at least 56 dp: an [icon] in
 * `muted`, the [title] and an optional [detail] under it, and the switch. A
 * tap anywhere on it changes it, and TalkBack reads it as one switch.
 */
@Composable
fun SwitchRow(
    icon: ImageVector,
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    detail: String? = null,
) {
    val colors = MultiTheme.colors
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .toggleable(value = checked, role = Role.Switch, onValueChange = onCheckedChange)
            .padding(horizontal = 16.dp, vertical = 10.dp),
    ) {
        Icon(icon, contentDescription = null, tint = colors.muted, modifier = Modifier.size(22.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MultiTheme.typography.rowTitle, color = colors.ink)
            if (detail != null) Text(detail, style = MultiTheme.typography.secondary, color = colors.muted)
        }
        Switch(checked = checked, onCheckedChange = null)
    }
}

@Preview(name = "Light", showBackground = true, backgroundColor = 0xFFFFFFFF)
@Preview(name = "Dark", showBackground = true, backgroundColor = 0xFF111918, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun SwitchRowPreview() {
    MultiTheme {
        SwitchRow(
            icon = Icons.Outlined.TaskAlt,
            title = "Show tasks on the calendar",
            detail = "On their due day",
            checked = true,
            onCheckedChange = {},
        )
    }
}
