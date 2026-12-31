package com.example.multi.data.attachments

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * What a note's recordings are called and which number each has (#907): AI Multi's website has the same rules, in
 * `src/lib/voice-notes/core.ts`, and these are the cases of its tests.
 */
class RecordingsTest {

    @Test
    fun recordings_keepTheirNumbers_whenOneIsDeleted() {
        assertEquals(listOf(1, 2, 3), recordingNumbers(listOf("Voice note.webm", "Recording 2.webm", "Recording 3.m4a")))
        assertEquals(listOf(2, 4), recordingNumbers(listOf("Recording 2.webm", "Recording 4.webm")))
        // Two from before a note could have several, and one with a name of its own.
        assertEquals(listOf(1, 2, 3), recordingNumbers(listOf("Voice note.webm", "Voice note.webm", "20261230 081500.m4a")))
        assertEquals(emptyList<Int>(), recordingNumbers(emptyList()))
    }

    @Test
    fun aNewRecordingsNumber_isntOneThatTheNoteHadBefore() {
        fun next(text: String, vararg names: String) = nextRecordingNumber(names.toList(), text)

        assertEquals(1, next(""))
        assertEquals(1, next("My list"))
        assertEquals(2, next("We take the train.", "Voice note.webm"))
        assertEquals(6, next("", "Voice note.webm", "Recording 5.webm"))
        // The sound of the third one was deleted, and its words stayed.
        assertEquals(4, next("One\n\nRecording 2, 3:15 PM\nTwo\n\nRecording 3, 3:20 PM\nThree", "Voice note.webm", "Recording 2.webm"))
        assertEquals("Only a line of its own is a heading", 2, next("See Recording 9, please", "Voice note.webm"))
    }

    @Test
    fun aRecording_isCalledByItsNumber_fromTheSecondOneOn() {
        assertEquals(listOf("Voice note.webm", "Recording 2.m4a"), listOf(recordingFileName(1, ".webm"), recordingFileName(2)))
        assertNull(recordingHeading(1, "3:15 PM"))
        assertEquals("Recording 2, 3:15 PM", recordingHeading(2, "3:15 PM"))
    }

    /** A browser's MP4 is a video for any other file. */
    @Test
    fun aRecordingsType_isTheSoundInIt() {
        assertEquals(
            listOf("audio/webm", "audio/ogg", "audio/mp4", "audio/mp4"),
            listOf("Voice note.webm", "Recording 2.OGG", "Voice note.m4a", "Voice note.mp4").map(::soundType),
        )
    }
}
