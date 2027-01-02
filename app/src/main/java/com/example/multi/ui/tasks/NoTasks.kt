package com.example.multi.ui.tasks

import android.content.res.Configuration
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.multi.ui.aibar.LocalAiBarSpace
import com.example.multi.ui.components.CouldNotLoad
import com.example.multi.ui.components.EmptyWords
import com.example.multi.ui.components.Loading
import com.example.multi.ui.components.SegmentedControl
import com.example.multi.ui.components.bottomLine
import com.example.multi.ui.components.fading
import com.example.multi.ui.theme.MultiTheme

/** What the task list shows without tasks (#915): that they're loading, that they couldn't be, or that there are none. */
internal enum class NoTasks { LOADING, FAILED, NONE, NONE_IN_PROJECT, NONE_MATCH }

/**
 * The Tasks page without tasks, as on AI Multi: All, Active and Done where they are over the list too, then a line, and
 * `surface` down to the bottom of the page with what there is to say.
 *
 * @param filter which of All, Active and Done is chosen, or null on a page without them, such as a number's from Home.
 */
@Composable
internal fun NoTasksPage(
    what: NoTasks,
    filter: TaskFilter?,
    onFilter: (TaskFilter) -> Unit,
    onNewTask: () -> Unit,
    onClearFilters: () -> Unit,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier.fillMaxSize()) {
        if (filter != null) StatusTabs(filter, onFilter, Modifier.padding(start = 16.dp, end = 16.dp, top = 3.dp))
        when (what) {
            NoTasks.LOADING -> Loading("Loading tasks") { pulse -> Ground { LoadingRows(pulse) } }
            NoTasks.FAILED -> Ground { CouldNotLoad("Could not load tasks.", onRetry, isBand = true) }
            NoTasks.NONE -> Ground {
                EmptyWords("No tasks yet.", "Tap + at the bottom of the screen to add one.", AroundWords)
            }
            NoTasks.NONE_IN_PROJECT -> Ground {
                EmptyWords("No tasks yet.", "No tasks are assigned to this project yet.", AroundWords, action = "Add your first task", onAction = onNewTask)
            }
            NoTasks.NONE_MATCH -> Ground {
                // The web goes on with its search, which comes with #920.
                EmptyWords(
                    title = "No tasks match these filters.",
                    text = "Clear the filters or switch back to all tasks.",
                    modifier = AroundWords,
                    action = "Clear filters",
                    onAction = onClearFilters,
                )
            }
        }
    }
}

private val AroundWords = Modifier.padding(horizontal = 24.dp, vertical = 56.dp)

/** All, Active and Done. */
@Composable
internal fun StatusTabs(filter: TaskFilter, onFilter: (TaskFilter) -> Unit, modifier: Modifier = Modifier) {
    SegmentedControl(
        options = TaskFilter.entries,
        selected = filter,
        onSelect = onFilter,
        label = { it.label },
        modifier = modifier.padding(bottom = 12.dp),
    )
}

/** `surface` under a line, as far as the page goes, also behind the AI bar. What's on it scrolls when it doesn't fit. */
@Composable
private fun Ground(content: @Composable ColumnScope.() -> Unit) {
    val colors = MultiTheme.colors
    Column(
        modifier = Modifier
            .fillMaxSize()
            .ground(colors.surface, colors.line, past = LocalAiBarSpace.current)
            .verticalScroll(rememberScrollState())
            .padding(top = 1.dp),
        content = content,
    )
}

private fun Modifier.ground(color: Color, line: Color, past: Dp) = drawBehind {
    drawRect(color, size = Size(size.width, size.height + past.toPx()))
    drawRect(line, topLeft = Offset.Zero, size = Size(size.width, 1.dp.toPx()))
}

/** Six tasks to come, each as long as the web has it. */
@Composable
private fun LoadingRows(pulse: State<Float>) {
    val colors = MultiTheme.colors
    listOf(0.42f, 0.3f, 0.55f, 0.36f, 0.48f, 0.26f).forEach { length ->
        Box(
            contentAlignment = Alignment.CenterStart,
            modifier = Modifier
                .fillMaxWidth()
                .height(40.dp)
                .bottomLine(colors.line.copy(alpha = 0.6f))
                .padding(horizontal = 16.dp),
        ) {
            Box(
                Modifier
                    .fading(pulse)
                    .fillMaxWidth(length)
                    .height(12.dp)
                    .background(colors.sunken, RoundedCornerShape(4.dp)),
            )
        }
    }
}

@Preview(name = "Light", showBackground = true, backgroundColor = 0xFFF6F8F7, heightDp = 400)
@Preview(name = "Dark", showBackground = true, backgroundColor = 0xFF0A0F0E, uiMode = Configuration.UI_MODE_NIGHT_YES, heightDp = 400)
@Composable
private fun NoTasksPreview() {
    MultiTheme { NoTasksPage(NoTasks.NONE_MATCH, TaskFilter.DONE, {}, {}, {}, {}) }
}
