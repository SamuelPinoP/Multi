package com.example.multi.ui.events

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DatePicker
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.times
import com.example.multi.ui.components.MultiAlertDialog
import com.example.multi.ui.components.MultiDatePickerDialog
import com.example.multi.ui.components.SegmentedControl
import com.example.multi.ui.theme.MultiTheme
import com.example.multi.util.EventDate
import com.example.multi.util.formatDate
import com.example.multi.util.nextDay
import com.kizitonwose.calendar.core.daysOfWeek
import com.kizitonwose.calendar.core.firstDayOfWeekFromLocale
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneOffset
import java.time.format.TextStyle
import java.util.Locale

/**
 * Where an event's date is picked (#761): one day on a calendar, or the
 * weekdays it repeats on, every week or every other one. [onPick] gets [form]
 * with what was picked. It closes itself with [onDismiss].
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun EventDateDialog(form: EventForm, today: LocalDate, onPick: (EventForm) -> Unit, onDismiss: () -> Unit) {
    val opensOn = EventDate.of(form.shownDate).let { date -> (date as? EventDate.OneDay)?.day ?: date?.nextDay(today) } ?: today
    var repeats by rememberSaveable { mutableStateOf(form.repeats) }
    var everyOther by rememberSaveable { mutableStateOf(form.isEveryOther) }
    var days by rememberSaveable { mutableStateOf(form.days) }
    // The date picker counts days in UTC.
    val pickerState = rememberDatePickerState(
        initialSelectedDateMillis = opensOn.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli(),
        yearRange = minOf(opensOn.year, today.year - PICKER_YEARS)..maxOf(opensOn.year, today.year + PICKER_YEARS),
    )
    fun pickedDay(): LocalDate =
        pickerState.selectedDateMillis?.let { Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate() } ?: opensOn

    MultiDatePickerDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton(onClick = {
                onDismiss()
                onPick(if (repeats) form.repeating(days, everyOther) else form.on(pickedDay()))
            }) { Text("OK") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    ) {
        // A phone on its side is too short for all of it.
        Column(
            Modifier
                .weight(1f, fill = false)
                .verticalScroll(rememberScrollState()),
        ) {
            SegmentedControl(
                options = listOf(false, true),
                selected = repeats,
                onSelect = { chosen ->
                    repeats = chosen
                    // A repeat starts on the weekday of the day picked.
                    if (chosen && days.none { it }) days = days.with(pickedDay().dayOfWeek.value % DAYS_IN_WEEK, true)
                },
                label = { if (it) "Repeats" else "One day" },
                modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp),
            )
            // One size for both, so the choice between them stays where it was tapped. Android also cut
            // the dialog's window off, buttons and all, when it got smaller while it was open.
            Box(Modifier.heightIn(min = DATE_PICKER_HEIGHT)) {
                if (repeats) {
                    RepeatPicker(
                        days = days,
                        everyOther = everyOther,
                        today = today,
                        onDays = { days = it },
                        onEveryOther = { everyOther = it },
                    )
                } else {
                    DatePicker(state = pickerState, title = null, headline = null, showModeToggle = false)
                }
            }
        }
    }
}

/** How many years back and ahead the date dialog goes, as far as the calendar does. */
private const val PICKER_YEARS = 50

private const val DAYS_IN_WEEK = 7

/** How tall Material's date picker is without its title: the month's line, the weekdays and six weeks. */
private val DATE_PICKER_HEIGHT = 56.dp + 48.dp + 6 * 48.dp

private fun List<Boolean>.with(index: Int, value: Boolean): List<Boolean> = toMutableList().also { it[index] = value }

/** The weekdays an event repeats on, whether that's every week, and the next day it's on. */
@Composable
private fun RepeatPicker(
    days: List<Boolean>,
    everyOther: Boolean,
    today: LocalDate,
    onDays: (List<Boolean>) -> Unit,
    onEveryOther: (Boolean) -> Unit,
) {
    val colors = MultiTheme.colors
    val locale = Locale.getDefault()
    Column(
        verticalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 16.dp),
    ) {
        Row {
            daysOfWeek(firstDayOfWeekFromLocale()).forEach { weekday ->
                val index = weekday.value % DAYS_IN_WEEK
                val isChecked = days[index]
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .clip(CircleShape)
                        // An event that repeats has a weekday: the last one stays.
                        .toggleable(value = isChecked, role = Role.Checkbox) { on ->
                            if (on || days.count { it } > 1) onDays(days.with(index, on))
                        },
                ) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(40.dp)
                            .clip(CircleShape)
                            .then(
                                if (isChecked) {
                                    Modifier.background(colors.accent)
                                } else {
                                    Modifier.border(1.dp, colors.line, CircleShape)
                                },
                            )
                            .clearAndSetSemantics { contentDescription = weekday.getDisplayName(TextStyle.FULL, locale) },
                    ) {
                        Text(
                            text = weekday.getDisplayName(TextStyle.NARROW, locale),
                            style = MultiTheme.typography.body.copy(fontWeight = FontWeight(600)),
                            color = if (isChecked) colors.accentInk else colors.ink,
                        )
                    }
                }
            }
        }
        SegmentedControl(
            options = listOf(false, true),
            selected = everyOther,
            onSelect = onEveryOther,
            label = { if (it) "Every other week" else "Every week" },
        )
        EventForm().repeating(days, everyOther).dateDetail(today, locale)?.let { next ->
            Text(
                text = next,
                style = MultiTheme.typography.secondary,
                color = colors.muted,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

/** Where an event's start time is picked (#769), open at [time]. It closes itself with [onDismiss]. */
@Composable
internal fun StartTimeDialog(time: LocalTime, is24Hour: Boolean, onPick: (LocalTime) -> Unit, onDismiss: () -> Unit) =
    TimeDialog("Starts at", time, is24Hour, onPick, onDismiss)

/** Where a reminder's time is picked, open at [time]. It closes itself with [onDismiss]. */
@Composable
internal fun ReminderTimeDialog(time: LocalTime, is24Hour: Boolean, onPick: (LocalTime) -> Unit, onDismiss: () -> Unit) =
    TimeDialog("Remind me at", time, is24Hour, onPick, onDismiss)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TimeDialog(title: String, time: LocalTime, is24Hour: Boolean, onPick: (LocalTime) -> Unit, onDismiss: () -> Unit) {
    val state = rememberTimePickerState(initialHour = time.hour, initialMinute = time.minute, is24Hour = is24Hour)
    MultiAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
            ) { TimePicker(state = state) }
        },
        confirmButton = {
            TextButton(onClick = {
                onDismiss()
                onPick(LocalTime.of(state.hour, state.minute))
            }) { Text("OK") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

/**
 * When a new reminder of [form]'s event starts out, and so does a new start
 * time: in the morning, or at the next full hour when the event is today.
 */
internal fun suggestedReminder(form: EventForm, now: LocalDateTime): LocalTime {
    val isToday = EventDate.of(form.shownDate) == EventDate.OneDay(now.toLocalDate())
    return when {
        !isToday -> LocalTime.of(MORNING, 0)
        now.hour == LAST_HOUR -> LocalTime.of(LAST_HOUR, 59)
        else -> LocalTime.of(now.hour + 1, 0)
    }
}

private const val MORNING = 9
private const val LAST_HOUR = 23

/** The sheet's date line: "Monday, December 7", "Every Monday", or what to do when there is no date yet. */
internal fun EventForm.dateText(today: LocalDate, locale: Locale = Locale.getDefault()): String =
    eventDateText(shownDate, today, locale) ?: "Add a date"

/** An event's saved [date] in words: "Monday, December 7", or "Every Monday" as it was saved. Null without one. */
internal fun eventDateText(date: String?, today: LocalDate, locale: Locale = Locale.getDefault()): String? =
    when (val day = EventDate.of(date)) {
        is EventDate.OneDay -> formatDate(day.day, today, DAY_PATTERN, locale)
        else -> date?.takeIf { it.isNotBlank() }
    }

/** What's under the date line: "Doesn't repeat", or the next day of an event that does. */
internal fun EventForm.dateDetail(today: LocalDate, locale: Locale = Locale.getDefault()): String? =
    when (val date = EventDate.of(shownDate)) {
        is EventDate.OneDay -> "Doesn't repeat"
        is EventDate.Weekly -> date.nextDay(today)?.let { "Next on " + formatDate(it, today, DAY_PATTERN, locale) }
        null -> null
    }

private const val DAY_PATTERN = "EEEE, MMMM d"
