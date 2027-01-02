package com.example.multi.ui.components

import android.content.res.Configuration
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CalendarToday
import androidx.compose.material.icons.outlined.Flag
import androidx.compose.material.icons.outlined.RadioButtonChecked
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.multi.ui.theme.MultiTheme

/**
 * DESIGN.md's property chip: 38 dp with 8 dp corners, an icon and a value,
 * such as a task's due date, priority or status. A [set] value shows its icon
 * in `accent`; a [tone] other than neutral colors the icon and the value, such
 * as a Medium priority in `warning`. A tap opens its picker, and the chip sits
 * in a 48 dp touch target. A value too long for the row ends with "…".
 *
 * @param contentDescription what TalkBack says, such as "Priority: Medium".
 * @param iconTint the icon's color instead, such as a project's color, which
 *   meets 3:1 on `surface` as DESIGN.md's Label colors table shows.
 */
@Composable
fun PropertyChip(
    icon: ImageVector,
    text: String,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    set: Boolean = true,
    tone: PillTone = PillTone.Neutral,
    iconTint: Color? = null,
) {
    val colors = MultiTheme.colors
    val shape = MaterialTheme.shapes.extraSmall
    val toneColor = when (tone) {
        PillTone.Warning -> colors.warning
        PillTone.Danger -> colors.danger
        PillTone.Accent -> colors.accent
        PillTone.Neutral -> null
    }
    val iconColor = iconTint ?: toneColor ?: if (set) colors.accent else colors.muted
    Row(
        modifier = modifier
            .minimumInteractiveComponentSize()
            .clip(shape)
            .border(1.dp, colors.line, shape)
            .background(colors.surface)
            .clickable(role = Role.Button, onClick = onClick)
            .semantics { this.contentDescription = contentDescription }
            .heightIn(min = 38.dp)
            .padding(horizontal = 12.dp)
            .clearAndSetSemantics {},
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(7.dp),
    ) {
        Icon(icon, contentDescription = null, tint = iconColor, modifier = Modifier.size(17.dp))
        Text(
            text = text,
            style = MultiTheme.typography.body.copy(fontSize = 14.sp, lineHeight = 20.sp, fontWeight = FontWeight(550)),
            color = toneColor ?: colors.ink,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Preview(name = "Light", showBackground = true, backgroundColor = 0xFFFFFFFF)
@Preview(name = "Dark", showBackground = true, backgroundColor = 0xFF202B2A, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun PropertyChipPreview() {
    MultiTheme {
        Row(Modifier.padding(16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PropertyChip(Icons.Outlined.CalendarToday, "Thu, Dec 10", "Due date: Thu, Dec 10", onClick = {})
            PropertyChip(Icons.Outlined.Flag, "Medium", "Priority: Medium", onClick = {}, tone = PillTone.Warning)
            PropertyChip(Icons.Outlined.RadioButtonChecked, "To do", "Status: To do", onClick = {}, set = false)
        }
    }
}
