package com.example.multi.ui.notes

import com.example.multi.Note
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.Locale

/** What the notes list and the note editor say about a note (#762). */
class NoteItemTest {

    private val zone = ZoneId.of("America/New_York")

    private fun at(date: String, time: String = "10:00"): Long =
        LocalDateTime.parse("${date}T$time").atZone(zone).toInstant().toEpochMilli()

    /** Monday, December 7, 2026, as in DESIGN.md's screens. */
    private val now = at("2026-12-07", "10:15")

    private fun edited(time: Long) = editedLabel(time, now, zone, Locale.US)

    @Test
    fun whenANoteWasEdited_isJustNow_today_yesterday_orItsDay_withTheYearWhenItIsAnotherOne() {
        assertEquals("Edited just now", edited(now - 30_000))
        assertEquals("Edited today", edited(now - 61_000))
        assertEquals("Edited today", edited(at("2026-12-07", "00:05")))
        assertEquals("Edited yesterday", edited(at("2026-12-06", "23:59")))
        assertEquals("Edited Dec 5", edited(at("2026-12-05")))
        assertEquals("Edited Nov 20, 2025", edited(at("2025-11-20")))
    }

    @Test
    fun aNoteEditedLaterTodayOnAnotherPhone_isEditedToday() {
        // Another phone's clock can be a little ahead.
        assertEquals("Edited today", edited(now + 5 * 60_000))
    }

    @Test
    fun countsOfNotesAndWords_sayOneOrMany() {
        assertEquals("1 note", notesCount(1))
        assertEquals("14 notes", notesCount(14))
        assertEquals("1 word", wordsLabel(1))
        assertEquals("72 words", wordsLabel(72))
        assertEquals("0 words", wordsLabel(0))
    }

    @Test
    fun aNoteWithATitle_showsIt_andItsTextOnOneLine_asItsPreview() {
        val item = noteItem(
            Note(
                header = "Lease renewal",
                content = "The letter:\n\n  the new rent starts in February.  \n",
                updatedAt = 42,
            ),
        )

        assertEquals("Lease renewal", item.title)
        assertEquals("The letter: the new rent starts in February.", item.preview)
        assertEquals(8, item.words)
        assertEquals(42L, item.edited)
    }

    @Test
    fun aNoteWithoutATitle_isNamedByItsFirstLine_whichItsPreviewLeavesOut() {
        val item = noteItem(Note(header = "  ", content = "\nGrocery staples\nOats\nEggs"))

        assertEquals("Grocery staples", item.title)
        assertEquals("Oats Eggs", item.preview)
    }

    @Test
    fun aNoteWithNoWords_isAnUntitledNote_orAnAudioNote() {
        assertEquals("Untitled note", noteItem(Note(content = " \n ")).title)
        assertEquals("Voice note", noteItem(Note(content = "", recordingSeconds = 36)).title)
        assertEquals("", noteItem(Note(content = "")).preview)
    }

    @Test
    fun aLongNotesPreview_isOnlyItsStart() {
        val item = noteItem(Note(header = "Diary", content = "word ".repeat(2_000)))

        assertTrue(item.preview.length <= PREVIEW_LENGTH)
        assertEquals(2_000, item.words)
    }

    @Test
    fun aNoteAttachedToAnEvent_showsThatEventsTitle_orNoneWhenTheEventIsGone() {
        val note = Note(header = "Dentist questions", content = "Is the night guard still needed?", attachmentUri = "event:4")

        assertEquals(LinkedEvent(4, "Dentist"), noteItem(note, mapOf(4L to "Dentist", 5L to "Yoga")).event)
        assertEquals(LinkedEvent(4, null), noteItem(note, mapOf(5L to "Yoga")).event)
        assertFalse(noteItem(note).isFile)
    }

    @Test
    fun anImportedFile_isAFile_andAnAudioNoteIsAudio() {
        val file = noteItem(Note(header = "report.pdf", content = "", attachmentUri = "content://docs/1"))
        val audio = noteItem(Note(content = "Call the plumber.", recordingSeconds = 36))
        val plain = noteItem(Note(header = "Reading list", content = "Two novels."))

        assertTrue(file.isFile)
        assertNull(file.event)
        assertTrue(audio.isAudio && !audio.isWriting)
        assertEquals(36_000L, audio.length)
        assertTrue(noteItem(audio.note.copy(isWriting = true)).isWriting)
        assertFalse(plain.isFile || plain.isAudio || plain.event != null)
        assertNull(plain.length)
    }

    /** One from before #907 whose length couldn't be read: its card says that it's a voice note, and not that it lasts 0:00. */
    @Test
    fun aRecordingWhoseLengthIsntKnown_isSoundAllTheSame() {
        val item = noteItem(Note(content = "", recordingSeconds = 0))

        assertTrue(item.isAudio)
        assertNull(item.length)
    }

    @Test
    fun aNoteWithFilesOnIt_saysHowMany_andOpensLikeAnyOther() {
        val item = noteItem(Note(header = "Garden", content = "Roses"), files = 2)

        assertEquals(2, item.files)
        assertFalse(item.isFile)
        assertEquals(0, noteItem(Note(header = "Garden", content = "Roses")).files)
    }
}
