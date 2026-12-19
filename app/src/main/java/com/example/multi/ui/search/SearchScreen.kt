package com.example.multi.ui.search

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.ZeroCornerSize
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SearchOff
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.CheckBox
import androidx.compose.material.icons.outlined.CheckBoxOutlineBlank
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Flag
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.multi.data.SearchWords
import com.example.multi.ui.components.EmptyState
import com.example.multi.ui.tasks.LINE_BREAK
import com.example.multi.ui.tasks.TaskDetails
import com.example.multi.ui.tasks.rowDueLabel
import com.example.multi.ui.theme.MultiTheme
import kotlinx.coroutines.delay
import java.time.LocalDate

/** How much of what is typed or pasted Search's field takes: more than anyone looks for. */
internal const val SEARCH_LENGTH = 200

/**
 * DESIGN.md's search field (#765), in the top bar in place of a title. Its ×
 * empties it, and the keyboard's Search key only puts the keyboard away: the
 * results are there already.
 *
 * @param text what it starts with. [onType] gets what it has after each change.
 */
@Composable
internal fun SearchField(text: String, onType: (String) -> Unit, focus: FocusRequester, modifier: Modifier = Modifier) {
    val colors = MultiTheme.colors
    val shape = MaterialTheme.shapes.small
    val focusManager = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    val textStyle = MultiTheme.typography.rowTitle.copy(color = colors.ink)
    var value by remember { mutableStateOf(TextFieldValue(text, TextRange(text.length))) }
    fun change(typed: TextFieldValue) {
        val line = typed.text.take(SEARCH_LENGTH).replace(LINE_BREAK, ' ')
        value = typed.copy(text = line)
        onType(line)
    }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier
            .fillMaxWidth()
            .height(48.dp)
            .background(colors.surface, shape)
            .border(1.dp, colors.line, shape)
            .padding(start = 12.dp),
    ) {
        Icon(Icons.Default.Search, contentDescription = null, tint = colors.muted, modifier = Modifier.size(20.dp))
        BasicTextField(
            value = value,
            onValueChange = { change(it) },
            singleLine = true,
            textStyle = textStyle,
            cursorBrush = SolidColor(colors.accent),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { focusManager.clearFocus() }),
            decorationBox = { field ->
                Box(contentAlignment = Alignment.CenterStart) {
                    if (value.text.isEmpty()) {
                        // TalkBack would read it after the field's name, which already says it.
                        Text(
                            text = "Search tasks, events, notes, goals",
                            style = textStyle,
                            color = colors.muted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.clearAndSetSemantics {},
                        )
                    }
                    field()
                }
            },
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight()
                .padding(horizontal = 10.dp)
                .focusRequester(focus)
                .semantics { contentDescription = "Search" },
        )
        if (value.text.isNotEmpty()) {
            IconButton(
                onClick = {
                    change(TextFieldValue(""))
                    // To type other words, also when the keyboard was put away.
                    focus.requestFocus()
                    keyboard?.show()
                },
            ) {
                Icon(Icons.Default.Close, contentDescription = "Clear", tint = colors.muted, modifier = Modifier.size(20.dp))
            }
        }
    }
}

/**
 * Search's page, under its field (#765): how many results there are, then the
 * tasks, events, notes and goals found, each kind in a card with its first few
 * and a way to list them all.
 *
 * @param onOpen opens a result's item.
 * @param onShowAll lists every result of a kind.
 */
@Composable
internal fun SearchScreen(
    state: SearchUiState,
    onOpen: (SearchResult) -> Unit,
    onShowAll: (SearchKind) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier.fillMaxSize()) {
        ResultsLine(state)
        when {
            state.isLoading -> Unit
            state.words.isEmpty -> NothingListed(
                icon = Icons.Default.Search,
                title = "Search everything",
                subtitle = "Finds tasks, events, notes and goals by the words in them.",
            )
            state.groups.isNotEmpty() -> Results(state, onOpen, onShowAll)
            state.failed.isEmpty() -> NothingListed(
                icon = Icons.Default.SearchOff,
                title = "Nothing matches “${state.words}”",
                subtitle = "Check the spelling, or use fewer words.",
            )
        }
    }
}

/**
 * How many results there are. TalkBack says it once nothing has changed for a
 * moment, so it doesn't talk between the letters typed. At the same time as the
 * results it would often say nothing: every row that changes tells TalkBack too,
 * and it only listens to the last ones.
 */
@Composable
private fun ResultsLine(state: SearchUiState) {
    val summary = spokenSummary(state)
    var said by rememberSaveable { mutableStateOf("") }
    LaunchedEffect(summary) {
        delay(SAY_AFTER_MS)
        said = summary
    }
    Text(
        text = resultsSummary(state),
        style = MultiTheme.typography.body.copy(fontSize = 14.sp, lineHeight = 20.sp),
        color = MultiTheme.colors.muted,
        modifier = Modifier
            .padding(horizontal = 20.dp, vertical = 4.dp)
            // As wide as the page whatever it says: TalkBack would say it again each time its size changes.
            .fillMaxWidth()
            // Always there, also while it's empty: TalkBack says what a text changes to, but not a text that comes in.
            .clearAndSetSemantics {
                text = AnnotatedString(said)
                liveRegion = LiveRegionMode.Polite
            },
    )
}

/** What the page says with nothing to list. It scrolls, since large letters need more room than the keyboard leaves. */
@Composable
private fun NothingListed(icon: ImageVector, title: String, subtitle: String) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        EmptyState(icon = icon, title = title, subtitle = subtitle)
    }
}

@Composable
private fun Results(state: SearchUiState, onOpen: (SearchResult) -> Unit, onShowAll: (SearchKind) -> Unit) {
    // One state for all of them: a list given another one no longer tells TalkBack that it scrolls, and TalkBack then
    // goes from the last row on the screen back to the top bar, and never to the rows below.
    val listState = rememberLazyListState()
    val words = state.words.toString()
    var listed by rememberSaveable { mutableStateOf(words) }
    // Other words start from the top. The same ones, as on the way back from a note, stay where they were.
    SideEffect {
        if (words != listed) {
            listed = words
            listState.requestScrollToItem(0)
        }
    }
    LaunchedEffect(listState) {
        androidx.compose.runtime.snapshotFlow {
            listState.layoutInfo.let { "list end=${it.viewportEndOffset} items=${it.visibleItemsInfo.map { i -> "${i.key}@${i.offset}+${i.size}" }} of ${it.totalItemsCount} first=${listState.firstVisibleItemIndex}+${listState.firstVisibleItemScrollOffset}" }
        }.collect { android.util.Log.i("LOOK", it) }
    }
    val focusManager = LocalFocusManager.current
    val dragged by listState.interactionSource.collectIsDraggedAsState()
    // The keyboard makes room for the results once the person looks through them.
    LaunchedEffect(dragged) { if (dragged) focusManager.clearFocus() }

    LazyColumn(
        state = listState,
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = MultiTheme.spacing.xl),
        modifier = Modifier.fillMaxSize(),
    ) {
        state.groups.forEach { group ->
            val hasMore = group.count > group.results.size
            item(key = "header-${group.kind}", contentType = "header") { GroupHeader(group) }
            // Each row draws its part of the card, so a card of thousands draws only the ones on screen.
            itemsIndexed(group.results, key = { _, result -> "${group.kind}-${result.id}" }, contentType = { _, _ -> "result" }) { index, result ->
                CardPart(isFirst = index == 0, isLast = index == group.results.lastIndex && !hasMore) {
                    ResultRow(result, state.words, state.today, state.now, onOpen = { onOpen(result) })
                }
            }
            if (hasMore) {
                item(key = "all-${group.kind}", contentType = "all") {
                    CardPart(isFirst = false, isLast = true) { ShowAllRow(group, onClick = { onShowAll(group.kind) }) }
                }
            }
        }
    }
}

/** A kind's label, such as NOTES 23, in capitals. TalkBack reads "Notes, 23 results". */
@Composable
private fun GroupHeader(group: SearchGroup) {
    val colors = MultiTheme.colors
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 44.dp)
            .padding(start = 4.dp, top = 10.dp)
            .semantics(mergeDescendants = true) { heading() },
    ) {
        Text(
            text = group.kind.title.uppercase(),
            style = MultiTheme.typography.label,
            color = colors.muted,
            modifier = Modifier
                .padding(end = 8.dp)
                .semantics { contentDescription = group.kind.title },
        )
        Text(
            text = group.count.toString(),
            style = MultiTheme.typography.numbers,
            color = colors.muted,
            modifier = Modifier.semantics { contentDescription = resultsCount(group.count) },
        )
    }
}

/**
 * DESIGN.md's search result: its kind's icon, then its title, its details and
 * the part of its text with the words, which are in `accent` wherever they
 * show. A tap opens the item.
 */
@Composable
private fun ResultRow(result: SearchResult, words: SearchWords, today: LocalDate, now: Long, onOpen: () -> Unit) {
    val colors = MultiTheme.colors
    val typography = MultiTheme.typography
    val foundStyle = SpanStyle(color = colors.accent, fontWeight = FontWeight(650))
    val isDone = result is TaskResult && result.task.isDone
    val description = resultDescription(result, today, now)
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .clickable(onClickLabel = "Open", onClick = onOpen)
            .padding(horizontal = RowPadding, vertical = 9.dp),
    ) {
        Icon(result.icon, contentDescription = null, tint = colors.muted, modifier = Modifier.size(RowIconSize))
        Column(
            verticalArrangement = Arrangement.spacedBy(1.dp),
            modifier = Modifier
                .weight(1f)
                .padding(start = RowIconGap)
                .clearAndSetSemantics { contentDescription = description },
        ) {
            Text(
                text = remember(result, words, foundStyle) { highlighted(result.title, words, foundStyle) },
                style = typography.rowTitle,
                color = if (isDone) colors.muted else colors.ink,
                textDecoration = if (isDone) TextDecoration.LineThrough else null,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (result is TaskResult) {
                TaskDetails(result.task, rowDueLabel(result.task, today), result.project)
            } else {
                val details = resultDetails(result, today, now)
                Text(
                    // The words aren't looked for in a date, but an event's address has them too.
                    text = if (result is EventResult) highlighted(details, words, foundStyle) else AnnotatedString(details),
                    style = typography.secondary,
                    color = colors.muted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            result.excerpt?.let { excerpt ->
                Text(
                    text = remember(excerpt, words, foundStyle) { highlighted(excerpt, words, foundStyle) },
                    style = typography.secondary,
                    color = colors.muted,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/** The last row of a kind with more results than it lists. */
@Composable
private fun ShowAllRow(group: SearchGroup, onClick: () -> Unit) {
    Box(
        contentAlignment = Alignment.CenterStart,
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(start = RowTextStart, end = RowPadding),
    ) {
        Text(
            text = "Show all ${group.count} ${group.kind.title.lowercase()}",
            style = MultiTheme.typography.body.copy(fontSize = 14.sp, lineHeight = 20.sp, fontWeight = FontWeight(550)),
            color = MultiTheme.colors.accent,
        )
    }
}

/**
 * A row of a lazy list that is one part of a card, which together look as a
 * `MultiCard`: the first has its top corners, the last its bottom ones, and a
 * line sets each one apart from the one over it.
 */
@Composable
private fun CardPart(isFirst: Boolean, isLast: Boolean, content: @Composable () -> Unit) {
    val colors = MultiTheme.colors
    val whole = MaterialTheme.shapes.medium
    val shape = whole.copy(
        topStart = if (isFirst) whole.topStart else ZeroCornerSize,
        topEnd = if (isFirst) whole.topEnd else ZeroCornerSize,
        bottomStart = if (isLast) whole.bottomStart else ZeroCornerSize,
        bottomEnd = if (isLast) whole.bottomEnd else ZeroCornerSize,
    )
    Column(
        Modifier
            .clip(shape)
            .background(colors.surface)
            .drawWithContent {
                drawContent()
                val stroke = 1.dp.toPx()
                val corner = whole.topStart.toPx(size, this)
                // Where the card goes on, so does its border, out of the part that shows.
                val top = if (isFirst) 0f else -2 * corner
                val bottom = if (isLast) size.height else size.height + 2 * corner
                drawRoundRect(
                    color = colors.line,
                    topLeft = Offset(stroke / 2, top + stroke / 2),
                    size = Size(size.width - stroke, bottom - top - stroke),
                    cornerRadius = CornerRadius(corner - stroke / 2),
                    style = Stroke(stroke),
                )
            },
    ) {
        if (!isFirst) HorizontalDivider(color = colors.line, modifier = Modifier.padding(start = RowTextStart))
        content()
    }
}

private val SearchResult.icon: ImageVector
    get() = when (this) {
        is TaskResult -> if (task.isDone) Icons.Outlined.CheckBox else Icons.Outlined.CheckBoxOutlineBlank
        is EventResult -> Icons.Outlined.CalendarMonth
        is NoteResult -> if (isAudio) Icons.Outlined.Mic else Icons.Outlined.Description
        is GoalResult -> Icons.Outlined.Flag
    }

/** [text] with the [words] in [style] wherever they are. */
private fun highlighted(text: String, words: SearchWords, style: SpanStyle): AnnotatedString = buildAnnotatedString {
    append(text)
    // Only in what can show: a note without a title can have a whole page as its first line.
    words.placesIn(text.take(MOST_SHOWN)).forEach { addStyle(style, it.first, it.last + 1) }
}

private const val MOST_SHOWN = 300

/** How long the results stay as they are before TalkBack says how many there are: longer than between two letters. */
private const val SAY_AFTER_MS = 1_000L

private val RowPadding = 14.dp
private val RowIconSize = 20.dp
private val RowIconGap = 12.dp
private val RowTextStart = RowPadding + RowIconSize + RowIconGap
