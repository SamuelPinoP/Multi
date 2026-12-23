package com.example.multi.ui.chats

import com.example.multi.data.chats.ChatMessage
import com.example.multi.data.chats.ChatProblem
import com.example.multi.data.chats.LastMessage
import com.example.multi.data.chats.ProjectChat
import com.example.multi.util.formatDate
import com.example.multi.util.formatTime
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

/** A row of a chat, from its top down. */
internal sealed interface ChatRow {

    /** Tells it apart from the chat's other rows. */
    val key: String

    /** The day that the messages under it were sent on. */
    data class Day(val date: LocalDate) : ChatRow {
        override val key get() = "day-$date"
    }

    /** The line above the messages that were new as the chat opened. */
    data object News : ChatRow {
        override val key get() = "news"
    }

    /** @property isFirst whether it starts what one person wrote in a row, so that their name goes above it. */
    data class Message(val message: ChatMessage, val isFirst: Boolean) : ChatRow {
        override val key get() = message.id
    }
}

/**
 * The rows of a chat with these [messages], the oldest first.
 *
 * @param news when the ones were sent that were new as the chat opened.
 * @param zone the phone's time zone, which says when a day starts.
 */
internal fun chatRows(messages: List<ChatMessage>, news: LongRange, zone: ZoneId): List<ChatRow> = buildList {
    val firstNew = messages.firstOrNull { !it.isMine && it.createdAt in news }
    var before: ChatMessage? = null
    val days = mutableSetOf<LocalDate>()
    messages.forEach { message ->
        val day = Instant.ofEpochMilli(message.createdAt).atZone(zone).toLocalDate()
        // Once each: the phone's clock may put a message that isn't sent yet on a day before the others.
        val isNewDay = days.add(day)
        if (isNewDay) add(ChatRow.Day(day))
        if (message === firstNew) add(ChatRow.News)
        val isFirst = isNewDay || message === firstNew || message.isMine != before?.isMine ||
            (!message.isMine && message.authorId != before?.authorId)
        add(ChatRow.Message(message, isFirst))
        before = message
    }
}

/** "Today", "Yesterday" or "Monday, December 21", above the messages of a day. */
internal fun dayText(date: LocalDate, today: LocalDate, locale: Locale = Locale.getDefault()): String = when (date) {
    today -> "Today"
    today.minusDays(1) -> "Yesterday"
    else -> formatDate(date, today, "EEEE, MMMM d", locale)
}

/** When a chat's last message was sent, as short as its row needs it: "4:05 PM" today, "Yesterday", "Mon", or "Dec 3". */
internal fun shortTime(at: Long, now: ZonedDateTime, is24Hour: Boolean, locale: Locale = Locale.getDefault()): String {
    val time = Instant.ofEpochMilli(at).atZone(now.zone)
    val date = time.toLocalDate()
    val today = now.toLocalDate()
    return when {
        date >= today -> formatTime(time.toLocalTime(), is24Hour, locale)
        date == today.minusDays(1) -> "Yesterday"
        date > today.minusDays(7) -> DateTimeFormatter.ofPattern("EEE", locale).format(date)
        else -> formatDate(date, today, "MMM d", locale)
    }
}

/** When a message was sent, on its day: "4:05 PM". */
internal fun timeText(at: Long, zone: ZoneId, is24Hour: Boolean, locale: Locale = Locale.getDefault()): String =
    formatTime(Instant.ofEpochMilli(at).atZone(zone).toLocalTime(), is24Hour, locale)

/** "1 file" or "3 files". */
internal fun filesText(count: Int): String = if (count == 1) "1 file" else "$count files"

/** A project's name over its chat. The phone doesn't have it yet when it only knows of a new message there. */
internal val ProjectChat.title: String get() = name.ifBlank { "Project chat" }

/** What a chat's row says under its name, such as "Ana: Homepage copy is ready", "You sent 2 files" or "No messages yet". */
internal fun LastMessage?.preview(): String {
    val message = this ?: return "No messages yet"
    val who = if (message.isMine) "You" else message.author.substringBefore(' ')
    return when {
        message.text.isNotEmpty() -> "$who: ${message.text}"
        message.files > 0 -> "$who sent ${filesText(message.files)}"
        // A push message says that there's one, and not what's in it.
        else -> "New message"
    }
}

/** A message as TalkBack reads it, in one go. */
internal fun ChatMessage.spoken(time: String): String = buildList {
    add(if (isMine) "You" else author)
    add(time)
    if (isEdited) add("edited")
    if (text.isNotEmpty()) add(text)
    if (files.isNotEmpty()) add(filesText(files.size))
}.joinToString(", ")

/** What went wrong, for the person. AI Multi's own words when it has some. */
internal fun ChatProblem.words(): String = when (this) {
    ChatProblem.Unreachable -> "Couldn’t reach AI Multi. Check your connection and try again."
    is ChatProblem.Busy -> message ?: "Something went wrong. Try again in a moment."
    ChatProblem.Missing -> "AI Multi’s project chats aren’t available right now."
    ChatProblem.Gone -> "You’re not in this project any more, so its chat isn’t on this phone."
    ChatProblem.Deleted -> "This message was deleted."
    is ChatProblem.Refused -> message
    ChatProblem.Unauthorized, ChatProblem.FilesLost -> "Something went wrong. Try again in a moment."
}
