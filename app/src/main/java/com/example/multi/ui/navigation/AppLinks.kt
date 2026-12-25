package com.example.multi.ui.navigation

import android.content.Context
import android.content.Intent
import android.net.Uri
import com.example.multi.MainActivity
import com.example.multi.data.chats.isChatId
import com.example.multi.ui.calendar.CalendarView
import com.example.multi.util.toDayOrNull

private const val SCHEME = "multi"
private const val HOST = "open"
private const val CALENDAR = "calendar"

/**
 * Opens [screen] from outside the app's screens: the widget and the
 * notifications. [linkedScreen] says which screens can be opened this way.
 *
 * The screen is the intent's data, not an extra, because Android takes two
 * pending intents that differ only in their extras for the same one: an
 * event's reminder would then open Weekly Goals, or the other way round.
 *
 * @param startOver closes the screens that were open, as the reminders do;
 *   otherwise [screen] opens over the screens of its own section (#758). Back
 *   then goes to that section's first screen, then Home.
 */
fun linkIntent(context: Context, screen: Screen, startOver: Boolean = false): Intent {
    val link = Uri.Builder().scheme(SCHEME).authority(HOST).encodedPath(linkPath(screen)).build()
    check(linkedScreen(link) == screen) { "$screen can't be opened from outside the app" }
    return Intent(context, MainActivity::class.java)
        .setData(link)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        .addFlags(
            if (startOver) {
                Intent.FLAG_ACTIVITY_CLEAR_TASK
            } else {
                // The activity that is open gets the link, in onNewIntent.
                Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
            },
        )
}

/** What a link to [screen] has after its host: the screen's route, or the calendar and its day. */
private fun linkPath(screen: Screen): String =
    if (screen is Screen.Calendar && screen.day != null) "$CALENDAR/${screen.day}" else screen.route

/**
 * The screen a [linkIntent] asks for, or null when [link] isn't one. Other
 * apps can start [MainActivity] too, so a link only names a screen that shows
 * what the phone has, with an ID or a day at most: it can't fill anything in.
 */
internal fun linkedScreen(link: Uri?): Screen? {
    if (link == null || link.scheme != SCHEME || link.host != HOST) return null
    val path = link.pathSegments
    return when (path.firstOrNull()) {
        "notes" -> Screen.Notes
        "note" -> path.getOrNull(1)?.toLongOrNull()?.let { Screen.Note(it) }
        "audio-note" -> Screen.AudioNote()
        "chat" -> path.getOrNull(1)?.takeIf(::isChatId)?.let { Screen.Chat(it) }
        CALENDAR -> Screen.Calendar(day = path.getOrNull(1)?.toDayOrNull())
        // The reminders shown before #761 ask for the events list.
        "events" -> Screen.Calendar(view = CalendarView.AGENDA)
        "goals" -> Screen.WeeklyGoals()
        else -> null
    }
}
