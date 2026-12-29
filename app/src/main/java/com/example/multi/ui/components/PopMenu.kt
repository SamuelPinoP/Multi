package com.example.multi.ui.components

import androidx.annotation.DrawableRes
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.multi.R
import com.example.multi.ui.theme.MultiTheme

private val MENU_SHAPE = RoundedCornerShape(18.dp)

/** A row as wide as the menu. A press shows with round corners. */
private val ROW = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))

/** The menu that ⋯ opens, as AI Multi draws it (#905, #906): 286 dp wide on `raised`, with 18 dp corners. */
@Composable
internal fun PopMenu(expanded: Boolean, onDismiss: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    val colors = MultiTheme.colors
    MaterialTheme(
        colorScheme = MaterialTheme.colorScheme.copy(surface = colors.raised, surfaceContainer = colors.raised, surfaceTint = colors.raised),
        shapes = MaterialTheme.shapes.copy(extraSmall = MENU_SHAPE),
    ) {
        DropdownMenu(
            expanded = expanded,
            onDismissRequest = onDismiss,
            modifier = Modifier
                .border(1.dp, colors.line, MENU_SHAPE)
                .width(286.dp)
                .padding(horizontal = 6.dp),
            content = content,
        )
    }
}

/** What a tap on a row of a [PopMenu] does: [text] says it, after its [icon] and over a [detail]. [trailing] is at the row's end. */
@Composable
internal fun PopMenuItem(
    text: String,
    @DrawableRes icon: Int,
    onClick: () -> Unit,
    color: Color = MultiTheme.colors.ink,
    detail: String? = null,
    trailing: @Composable RowScope.() -> Unit = {},
) = PopMenuRow(ROW.clickable(role = Role.Button, onClick = onClick)) {
    Icon(painterResource(icon), contentDescription = null, tint = color, modifier = Modifier.size(19.dp))
    Column(Modifier.weight(1f)) {
        PopMenuText(text, color)
        if (detail != null) {
            Text(detail, style = MultiTheme.typography.small.copy(lineHeight = 16.sp), color = MultiTheme.colors.muted)
        }
    }
    trailing()
}

/** One of a few things to choose from in a [PopMenu], with a check at its end when it's the one [selected]. */
@Composable
internal fun PopMenuChoice(text: String, selected: Boolean, onClick: () -> Unit) =
    PopMenuRow(ROW.selectable(selected, role = Role.RadioButton, onClick = onClick)) {
        PopMenuText(text, MultiTheme.colors.ink, Modifier.weight(1f))
        if (selected) {
            Icon(painterResource(R.drawable.ic_check), contentDescription = null, tint = MultiTheme.colors.accent, modifier = Modifier.size(19.dp))
        }
    }

@Composable
private fun PopMenuRow(modifier: Modifier, content: @Composable RowScope.() -> Unit) = Row(
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.spacedBy(12.dp),
    modifier = modifier
        .heightIn(min = 48.dp)
        .padding(horizontal = 12.dp, vertical = 4.dp),
    content = content,
)

@Composable
private fun PopMenuText(text: String, color: Color, modifier: Modifier = Modifier) =
    Text(text, style = MultiTheme.typography.body.copy(fontWeight = FontWeight(500)), color = color, modifier = modifier)
