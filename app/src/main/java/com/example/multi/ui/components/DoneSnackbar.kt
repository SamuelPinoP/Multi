package com.example.multi.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarData
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarVisuals
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.multi.R
import com.example.multi.ui.theme.MultiTheme

/** A message that something the person asked for is done, which [MultiSnackbarHost] shows with a check mark. */
class DoneMessage(override val message: String) : SnackbarVisuals {
    override val actionLabel: String? = null
    override val withDismissAction = false
    override val duration = SnackbarDuration.Long
}

/**
 * The app's messages over a page, one at a time: Material's own snackbar, or a [DoneMessage] as #893's design has it.
 *
 * @param isOverAiBar whether the AI bar is right under them, which has room above it already.
 */
@Composable
fun MultiSnackbarHost(state: SnackbarHostState, isOverAiBar: Boolean, modifier: Modifier = Modifier) = SnackbarHost(state, modifier) { data ->
    if (data.visuals is DoneMessage) DoneSnackbar(data, isOverAiBar) else Snackbar(data)
}

@Composable
private fun DoneSnackbar(data: SnackbarData, isOverAiBar: Boolean) {
    val colors = MultiTheme.colors
    Surface(
        color = colors.ink,
        contentColor = colors.canvas,
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier
            .padding(start = 12.dp, top = 12.dp, end = 12.dp, bottom = if (isOverAiBar) 0.dp else 12.dp)
            .fillMaxWidth(),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 13.dp),
        ) {
            Icon(painterResource(R.drawable.ic_circle_check), contentDescription = null, modifier = Modifier.size(19.dp))
            Text(
                data.visuals.message,
                style = MultiTheme.typography.body.copy(fontSize = 14.5.sp, lineHeight = 20.sp),
                modifier = Modifier.weight(1f),
            )
        }
    }
}
