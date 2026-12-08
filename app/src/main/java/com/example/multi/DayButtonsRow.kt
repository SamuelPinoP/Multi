package com.example.multi

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.example.multi.ui.theme.MultiColors
import com.example.multi.ui.theme.MultiTheme

@Composable
fun DayButtonsRow(states: String, onClick: (Int) -> Unit) {
    val labels = listOf("S", "M", "T", "W", "T", "F", "S")
    val colors = MultiTheme.colors
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceEvenly
    ) {
        labels.forEachIndexed { index, label ->
            val (container, content) = dayChipColors(states[index], colors)
            Button(
                onClick = { onClick(index) },
                colors = ButtonDefaults.buttonColors(containerColor = container, contentColor = content),
                contentPadding = PaddingValues(0.dp),
                modifier = Modifier.size(40.dp)
            ) {
                Text(label)
            }
        }
    }
}

/**
 * DESIGN.md's day chip: `success` when the day is done ('C'), `danger-soft`
 * when it was missed ('M') and `sunken` for days still to come. Returns the
 * circle's color, then the letter's, from DESIGN.md's contrast table.
 */
internal fun dayChipColors(state: Char, colors: MultiColors): Pair<Color, Color> = when (state) {
    'C' -> colors.success to colors.successInk
    'M' -> colors.dangerSoft to colors.danger
    else -> colors.sunken to colors.muted
}
