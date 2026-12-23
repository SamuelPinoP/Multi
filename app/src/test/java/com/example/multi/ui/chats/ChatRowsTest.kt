package com.example.multi.ui.chats

import com.example.multi.data.chats.ChatFile
import com.example.multi.data.chats.ChatMessage
import com.example.multi.data.chats.LastMessage
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.Locale

/** What a chat and the list of chats say (#858). */
class ChatRowsTest {

    private val zone = ZoneId.of("America/New_York")
    private val today = LocalDate.of(2026, 12, 23)
    private val now = today.atTime(16, 30).atZone(zone)

    private fun LocalDateTime.millis() = atZone(zone).toInstant().toEpochMilli()

    private fun message(id: String, author: String, at: LocalDateTime, isMine: Boolean = false) =
        ChatMessage(id, authorId = author, author = author, isMine = isMine, text = id, createdAt = at.millis())

    /** The rows in short: a day's date, "new", and each message's ID, with who wrote it when that is over it. */
    private fun rows(messages: List<ChatMessage>, news: LongRange = LongRange.EMPTY) = chatRows(messages, news, zone).map {
        when (it) {
            is ChatRow.Day -> it.date.toString()
            ChatRow.News -> "new"
            is ChatRow.Message -> if (it.isFirst) "${it.message.author}: ${it.message.id}" else it.message.id
        }
    }

    @Test
    fun messages_areUnderTheirDay_andTheirAuthor() {
        val yesterday = today.minusDays(1)
        val messages = listOf(
            message("a", "Ana", yesterday.atTime(23, 59)),
            message("b", "Ana", today.atTime(0, 1)),
            message("c", "Ana", today.atTime(9, 0)),
            message("d", "Leo", today.atTime(9, 1)),
            message("e", "Sam", today.atTime(9, 2), isMine = true),
            message("f", "", today.atTime(9, 3), isMine = true), // Not sent yet, so without a name.
            message("g", "Ana", today.atTime(9, 4)),
        )

        assertEquals(listOf("2026-12-22", "Ana: a", "2026-12-23", "Ana: b", "c", "Leo: d", "Sam: e", "f", "Ana: g"), rows(messages))
        assertEquals(emptyList<String>(), rows(emptyList()))
    }

    @Test
    fun twoPeopleWithOneName_areTwo() {
        val messages = listOf(
            message("a", "Ana", today.atTime(9, 0)),
            message("b", "Ana", today.atTime(9, 1)).copy(authorId = "another"),
        )
        assertEquals(listOf("2026-12-23", "Ana: a", "Ana: b"), rows(messages))
    }

    @Test
    fun theLine_isAboveTheFirstNewMessageOfSomeoneElse() {
        val messages = listOf(
            message("a", "Ana", today.atTime(9, 0)),
            message("b", "Sam", today.atTime(9, 1), isMine = true),
            message("c", "Ana", today.atTime(9, 2)),
            message("d", "Ana", today.atTime(9, 3)),
        )
        val news = messages[0].createdAt + 1..messages[3].createdAt

        assertEquals(listOf("2026-12-23", "Ana: a", "Sam: b", "new", "Ana: c", "d"), rows(messages, news))
        assertEquals("Only one's own", listOf("2026-12-23", "Sam: b"), rows(messages.subList(1, 2), news))
    }

    /** The clock of a phone can be wrong, and then a message that waits is on a day before the ones it comes after. */
    @Test
    fun eachDay_isThereOnce() {
        val messages = listOf(
            message("a", "Ana", today.minusDays(1).atTime(9, 0)),
            message("b", "Ana", today.atTime(9, 0)),
            message("c", "Sam", today.minusDays(1).atTime(9, 0), isMine = true),
        )
        val keys = chatRows(messages, LongRange.EMPTY, zone).map { it.key }
        assertEquals(keys.distinct(), keys)
    }

    @Test
    fun days_haveNames() {
        assertEquals("Today", dayText(today, today, Locale.US))
        assertEquals("Yesterday", dayText(today.minusDays(1), today, Locale.US))
        assertEquals("Monday, December 21", dayText(today.minusDays(2), today, Locale.US))
        assertEquals("Wednesday, December 31, 2025", dayText(LocalDate.of(2025, 12, 31), today, Locale.US))
    }

    @Test
    fun timesInTheList_areShort() {
        fun short(date: LocalDate, is24Hour: Boolean = false) = shortTime(date.atTime(16, 5).millis(), now, is24Hour, Locale.US)

        assertEquals("4:05 PM", short(today))
        assertEquals("16:05", short(today, is24Hour = true))
        assertEquals("Yesterday", short(today.minusDays(1)))
        assertEquals("Mon", short(today.minusDays(2)))
        assertEquals("Thu", short(today.minusDays(6)))
        assertEquals("Dec 16", short(today.minusDays(7)))
        assertEquals("Dec 23, 2025", short(today.minusYears(1)))
        assertEquals("A server's clock can be ahead", "4:05 PM", short(today.plusDays(1)))
    }

    @Test
    fun theListSaysWhoWroteWhat() {
        fun last(text: String, isMine: Boolean = false, files: Int = 0) = LastMessage("Ana Ruiz", isMine, text, files, at = 0).preview()

        assertEquals("Ana: Copy is ready", last("Copy is ready"))
        assertEquals("You: Copy is ready", last("Copy is ready", isMine = true, files = 1))
        assertEquals("Ana sent 1 file", last("", files = 1))
        assertEquals("You sent 2 files", last("", isMine = true, files = 2))
        assertEquals("New message", last(""))
        assertEquals("No messages yet", null.preview())
    }

    @Test
    fun talkBack_readsAMessageInOneGo() {
        val message = message("Copy is ready", "Ana Ruiz", today.atTime(16, 5))
        val files = List(2) { ChatFile("$it", "$it.png", "image/png", 1) }

        assertEquals("Ana Ruiz, 4:05 PM, Copy is ready", message.spoken("4:05 PM"))
        assertEquals("You, 4:05 PM, edited, 2 files", message.copy(isMine = true, isEdited = true, text = "", files = files).spoken("4:05 PM"))
    }
}
