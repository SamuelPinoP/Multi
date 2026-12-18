package com.example.multi.ui.calendar

import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ChevronLeft
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.example.multi.ui.theme.MultiMotion
import com.example.multi.ui.theme.MultiTheme
import com.kizitonwose.calendar.compose.CalendarState
import com.kizitonwose.calendar.compose.HorizontalCalendar
import com.kizitonwose.calendar.compose.WeekCalendar
import com.kizitonwose.calendar.compose.rememberCalendarState
import com.kizitonwose.calendar.compose.weekcalendar.WeekCalendarState
import com.kizitonwose.calendar.compose.weekcalendar.rememberWeekCalendarState
import com.kizitonwose.calendar.core.DayPosition
import com.kizitonwose.calendar.core.OutDateStyle
import com.kizitonwose.calendar.core.daysOfWeek
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.drop
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale

/** What a day of the calendar shows under its number: [dots] for its events and tasks, [goals] for the goals done on it. */
data class DayMarks(val description: String, val dots: DayDots = DayDots(0, 0), val goals: Int = 0)

/** The calendar's pages, weeks or months, which a swipe turns: the days of the one in front, and how to turn to another. */
@Stable
internal sealed interface CalendarPages {
    /** The days of the page that shows [day]. */
    fun pageOf(day: LocalDate): ClosedRange<LocalDate>

    /** A day of the page in front. */
    val dayInFront: LocalDate

    val isTurning: Boolean

    suspend fun turnTo(day: LocalDate)
}

internal class WeekPages(val state: WeekCalendarState) : CalendarPages {
    override fun pageOf(day: LocalDate) = weekOf(day, state.firstDayOfWeek)
    override val dayInFront: LocalDate get() = state.firstVisibleWeek.days.first().date
    override val isTurning: Boolean get() = state.isScrollInProgress
    override suspend fun turnTo(day: LocalDate) = state.animateScrollToWeek(day)
}

internal class MonthPages(val state: CalendarState) : CalendarPages {
    override fun pageOf(day: LocalDate) = monthOf(day)
    override val dayInFront: LocalDate get() = state.firstVisibleMonth.yearMonth.atDay(1)
    override val isTurning: Boolean get() = state.isScrollInProgress
    override suspend fun turnTo(day: LocalDate) = state.animateScrollToMonth(YearMonth.from(day))
}

/** The pages that [view] turns, open at [selected]: the agenda's weeks, or the months of the other two. */
@Composable
internal fun rememberCalendarPages(
    view: CalendarView,
    range: ClosedRange<LocalDate>,
    selected: LocalDate,
    firstDayOfWeek: DayOfWeek,
): CalendarPages {
    val showsWeeks = view == CalendarView.AGENDA
    // Only as they open: the library would make them anew for another day, instead of turning to it.
    val opensOn = remember(showsWeeks) { selected }
    return if (showsWeeks) {
        val state = rememberWeekCalendarState(range.start, range.endInclusive, opensOn, firstDayOfWeek)
        remember(state) { WeekPages(state) }
    } else {
        val state = rememberCalendarState(
            startMonth = YearMonth.from(range.start),
            endMonth = YearMonth.from(range.endInclusive),
            firstVisibleMonth = YearMonth.from(opensOn),
            firstDayOfWeek = firstDayOfWeek,
            outDateStyle = OutDateStyle.EndOfRow,
        )
        remember(state) { MonthPages(state) }
    }
}

/**
 * The week strip or the month, as DESIGN.md draws them: the month and the
 * year of the day [selected], Today, the arrows, the weekdays' letters, and
 * the days with what [marks] says is on each.
 *
 * The page in front always has the day selected. Selecting a day turns to its
 * page; the arrows and a swipe select a day of the page they turn to: today,
 * or else its first.
 */
@Composable
internal fun PagedCalendar(
    pages: CalendarPages,
    selected: LocalDate,
    today: LocalDate,
    marks: (LocalDate) -> DayMarks,
    onSelect: (LocalDate) -> Unit,
    modifier: Modifier = Modifier,
) {
    KeepSelectedInFront(pages, selected, today, onSelect)
    Column(modifier.padding(start = 12.dp, end = 12.dp, top = 10.dp, bottom = 8.dp)) {
        CalendarHead(
            selected = selected,
            turns = if (pages is WeekPages) "week" else "month",
            onToday = { onSelect(today) },
            onPrevious = { onSelect(dayToSelect(pages.pageOf(pages.pageOf(selected).start.minusDays(1)), today)) },
            onNext = { onSelect(dayToSelect(pages.pageOf(pages.pageOf(selected).endInclusive.plusDays(1)), today)) },
        )
        when (pages) {
            is WeekPages -> {
                WeekdayLetters(pages.state.firstDayOfWeek)
                WeekCalendar(
                    state = pages.state,
                    dayContent = { day ->
                        CalendarDay(
                            day = day.date,
                            marks = marks(day.date),
                            isSelected = day.date == selected,
                            today = today,
                            onSelect = { onSelect(day.date) },
                        )
                    },
                )
            }
            is MonthPages -> {
                WeekdayLetters(pages.state.firstDayOfWeek)
                HorizontalCalendar(
                    state = pages.state,
                    dayContent = { day ->
                        CalendarDay(
                            day = day.date,
                            marks = marks(day.date),
                            isSelected = day.date == selected,
                            today = today,
                            isInMonth = day.position == DayPosition.MonthDate,
                            size = DaySize.MONTH,
                            onSelect = { onSelect(day.date) },
                        )
                    },
                    // A month has four to six weeks.
                    modifier = Modifier.animateContentSize(tween(MultiMotion.DurationFast)),
                )
            }
        }
    }
}

/** Turns to the page of the day selected, and selects a day of a page that the person, or TalkBack, turned to. */
@Composable
private fun KeepSelectedInFront(pages: CalendarPages, selected: LocalDate, today: LocalDate, onSelect: (LocalDate) -> Unit) {
    val currentSelected by rememberUpdatedState(selected)
    val currentToday by rememberUpdatedState(today)
    val currentOnSelect by rememberUpdatedState(onSelect)
    LaunchedEffect(pages) {
        snapshotFlow { pages.dayInFront.takeUnless { pages.isTurning } }.drop(1).collectLatest { day ->
            if (day == null) return@collectLatest
            // The day selected can be turning the page further, as when an arrow is tapped twice: that stops it and goes on.
            withFrameNanos {}
            val page = pages.pageOf(pages.dayInFront)
            if (!pages.isTurning && currentSelected !in page) currentOnSelect(dayToSelect(page, currentToday))
        }
    }
    LaunchedEffect(pages, selected) { pages.turnTo(selected) }
}

/** "December 2026", Today, and the arrows that go to the week or the month before and after, as [turns] says. */
@Composable
private fun CalendarHead(
    selected: LocalDate,
    turns: String,
    onToday: () -> Unit,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
) {
    val colors = MultiTheme.colors
    val locale = Locale.getDefault()
    val month = YearMonth.from(selected)
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(2.dp),
        modifier = Modifier.padding(start = 4.dp),
    ) {
        Text(
            text = remember(month, locale) {
                DateTimeFormatter.ofPattern("LLLL yyyy", locale).format(month).replaceFirstChar { it.titlecase(locale) }
            },
            style = MultiTheme.typography.cardTitle.copy(fontSize = 16.sp),
            color = colors.ink,
            modifier = Modifier
                .weight(1f)
                .semantics {
                    heading()
                    // TalkBack says the new month when the page turns to one.
                    liveRegion = LiveRegionMode.Polite
                },
        )
        QuietButton(onClick = onToday, height = 32.dp, corners = 16.dp) {
            Text("Today", style = MultiTheme.typography.body.copy(fontSize = 13.5.sp, fontWeight = FontWeight(550)))
        }
        IconButton(onClick = onPrevious) {
            Icon(Icons.Default.ChevronLeft, contentDescription = "Previous $turns", tint = colors.ink)
        }
        IconButton(onClick = onNext) {
            Icon(Icons.Default.ChevronRight, contentDescription = "Next $turns", tint = colors.ink)
        }
    }
}

/** A small button with a `line` border on `surface`, [height] tall in its 48 dp target, such as Today and + Event. */
@Composable
internal fun QuietButton(
    onClick: () -> Unit,
    height: Dp,
    corners: Dp,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val colors = MultiTheme.colors
    OutlinedButton(
        onClick = onClick,
        shape = RoundedCornerShape(corners),
        border = BorderStroke(1.dp, colors.line),
        colors = ButtonDefaults.outlinedButtonColors(containerColor = colors.surface, contentColor = colors.ink),
        contentPadding = PaddingValues(horizontal = 12.dp),
        modifier = modifier.heightIn(min = height),
    ) { content() }
}

/** S M T W T F S, in the order of the week. TalkBack says each day's weekday with the day. */
@Composable
private fun WeekdayLetters(firstDayOfWeek: DayOfWeek) {
    val locale = Locale.getDefault()
    Row(
        Modifier
            .padding(vertical = 4.dp)
            .clearAndSetSemantics {},
    ) {
        daysOfWeek(firstDayOfWeek).forEach { day ->
            Text(
                text = day.getDisplayName(TextStyle.NARROW, locale),
                style = MultiTheme.typography.label.copy(letterSpacing = 0.em),
                color = MultiTheme.colors.muted,
                textAlign = TextAlign.Center,
                modifier = Modifier.weight(1f),
            )
        }
    }
}

/** A day's measures: in the week strip, or a little smaller in the month. */
private enum class DaySize(val circle: Dp, val number: TextUnit, val top: Dp) {
    WEEK(circle = 38.dp, number = 15.sp, top = 0.dp),
    MONTH(circle = 34.dp, number = 14.5.sp, top = 3.dp),
}

/**
 * DESIGN.md's calendar day: its number in a circle, which is filled with
 * `accent` when it's selected and has a ring today, over its dots. TalkBack
 * reads [marks]' description and whether it's selected.
 */
@Composable
private fun CalendarDay(
    day: LocalDate,
    marks: DayMarks,
    isSelected: Boolean,
    today: LocalDate,
    onSelect: () -> Unit,
    isInMonth: Boolean = true,
    size: DaySize = DaySize.WEEK,
) {
    val colors = MultiTheme.colors
    val isToday = day == today
    // With a big font, it grows to keep the number inside.
    val circle = with(LocalDensity.current) { maxOf(size.circle, (size.number * 1.7f).toDp()) }
    Box(
        contentAlignment = Alignment.TopCenter,
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .selectable(selected = isSelected, onClick = onSelect)
            .heightIn(min = 50.dp),
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(4.dp),
            modifier = Modifier
                .padding(top = size.top, bottom = 2.dp)
                .clearAndSetSemantics { contentDescription = marks.description },
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(circle)
                    .then(
                        when {
                            isSelected -> Modifier.background(colors.accent, CircleShape)
                            isToday -> Modifier.border(1.5.dp, colors.accent, CircleShape)
                            else -> Modifier
                        },
                    ),
            ) {
                Text(
                    text = day.dayOfMonth.toString(),
                    style = MultiTheme.typography.body.copy(
                        fontSize = size.number,
                        lineHeight = 1.2.em,
                        fontWeight = FontWeight(if (isSelected || isToday) 650 else 500),
                        fontFeatureSettings = "tnum",
                    ),
                    color = when {
                        isSelected -> colors.accentInk
                        isToday -> colors.accent
                        !isInMonth || day < today -> colors.muted
                        else -> colors.ink
                    },
                    maxLines = 1,
                    softWrap = false,
                    modifier = Modifier.alpha(if (isInMonth || isSelected) 1f else 0.55f),
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(3.dp), modifier = Modifier.height(6.dp)) {
                repeat(marks.dots.events) { Dot(colors.accent, isFilled = true) }
                repeat(marks.dots.tasks) { Dot(colors.muted, isFilled = false) }
                repeat(marks.goals) { Dot(colors.success, isFilled = true) }
            }
        }
    }
}

/** A dot under a day: filled for an event or a goal done, a ring for a task, so color is never the only cue. */
@Composable
private fun Dot(color: Color, isFilled: Boolean) {
    Box(
        Modifier
            .size(6.dp)
            .then(if (isFilled) Modifier.background(color, CircleShape) else Modifier.border(1.5.dp, color, CircleShape)),
    )
}
