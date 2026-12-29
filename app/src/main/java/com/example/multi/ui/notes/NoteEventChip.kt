package com.example.multi.ui.notes

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.multi.Event
import com.example.multi.R
import com.example.multi.ui.calendar.dayToShow
import com.example.multi.ui.theme.MultiTheme
import com.example.multi.util.formatDate
import java.time.LocalDate
import java.time.format.TextStyle
import java.time.temporal.ChronoUnit
import java.util.Locale

/** The event that a note is for, under the note's title (#906): "Tram tour, Fri". A tap opens it. */
@Composable
internal fun NoteEventChip(event: Event, today: LocalDate, onOpen: () -> Unit, modifier: Modifier = Modifier) {
    val colors = MultiTheme.colors
    val shape = RoundedCornerShape(10.dp)
    val style = MultiTheme.typography.secondary.copy(fontWeight = FontWeight(550))
    val title = event.title.ifBlank { "Event" }
    val day = eventDay(event, today)
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier
            .clip(shape)
            .clickable(role = Role.Button, onClickLabel = "Open the event", onClick = onOpen)
            .semantics { contentDescription = listOfNotNull("Event: $title", day).joinToString(", ") }
            .background(colors.surface, shape)
            .border(1.dp, colors.line, shape)
            .heightIn(min = 30.dp)
            .padding(horizontal = 11.dp),
    ) {
        Icon(
            painter = painterResource(R.drawable.ic_calendar_days),
            contentDescription = null,
            tint = colors.muted,
            modifier = Modifier
                .padding(end = 6.dp)
                .size(15.dp),
        )
        // A long title ends in "…", so that the day always shows.
        Text(title, style = style, color = colors.muted, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
        if (day != null) Text(", $day", style = style, color = colors.muted, maxLines = 1)
    }
}

/**
 * The day of [event] in its chip on a note: "yesterday", "today", "tomorrow", the weekday for the rest of the next
 * seven days, such as "Fri", or "Dec 11", with the year when it isn't this one. An event that repeats has its next
 * day, and one without a date has none.
 */
internal fun eventDay(event: Event, today: LocalDate, locale: Locale = Locale.getDefault()): String? {
    val day = dayToShow(event, from = today) ?: return null
    return when (ChronoUnit.DAYS.between(today, day)) {
        -1L -> "yesterday"
        0L -> "today"
        1L -> "tomorrow"
        in 2L..6L -> day.dayOfWeek.getDisplayName(TextStyle.SHORT, locale)
        else -> formatDate(day, today, "MMM d", locale)
    }
}
