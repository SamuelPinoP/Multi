package com.example.multi.data.sync

import com.example.multi.Note
import com.example.multi.data.RecordedWords
import com.example.multi.data.RecordingListener
import com.example.multi.data.WordsWriting
import com.example.multi.data.attachments.AttachmentsRepository
import com.example.multi.data.attachments.FilesOf
import com.example.multi.data.attachments.NewRecording
import com.example.multi.data.attachments.Previews
import com.example.multi.data.attachments.RecordingWords
import com.example.multi.data.attachments.RoomAttachmentsRepository
import com.example.multi.data.attachments.WordsEnd
import com.example.multi.data.attachments.WordsHere
import com.example.multi.data.attachments.WordsNews
import com.example.multi.data.newUuid
import com.example.multi.testutil.FakeMailbox
import com.example.multi.testutil.FakePickedFiles
import com.example.multi.testutil.FakeSyncServer
import com.example.multi.testutil.record
import com.example.multi.util.timeOfDay
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File
import java.time.Instant

/**
 * The recordings of voice notes on the person's devices (#907): one made on a phone plays on the web and on their other
 * phones, one made in a browser plays here, and their words are written once. How any file travels is in
 * `AiMultiFilesTest`.
 */
@RunWith(RobolectricTestRunner::class)
class RecordingSyncTest {

    private val server = FakeSyncServer().apply { knows = knows + setOf(FakeSyncServer.ATTACHMENTS, FakeSyncServer.RECORDINGS) }
    private val mailbox = server.mailbox
    private val phones = SyncedPhones(server, withFiles = true)
    private val phone = phones.add()
    private val other = phones.add()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)

    private val fromABrowser = ByteArray(40_000) { (it % 251).toByte() }
    private val madeAt = Instant.parse("2026-12-28T15:15:00Z").toEpochMilli()
    private val time = timeOfDay(madeAt, is24Hour = false)

    @After
    fun tearDown() = phones.close()

    /** A voice note that was made in a browser that writes no words, or some, and is on AI Multi. */
    private fun recordOnTheWeb(note: String = "n1", text: String? = null, words: String = "PENDING", name: String = "Voice note.webm"): String {
        if (server.item("note", note) == null) server.put("note", note, "title" to "Voice note", "content" to text)
        val id = newUuid()
        server.record(note, id, name, fromABrowser, FakeMailbox.Recording(24, "2026-12-28T15:15:00.000Z", words))
        return id
    }

    private suspend fun SyncedPhone.row(recording: String) = checkNotNull(db.attachmentDao().getFile(recording))
    private suspend fun SyncedPhone.noteNow() = notes.getNotes().single()
    private fun SyncedPhone.uuidOfNote() = uuid("notes", runBlocking { noteNow() }.id)

    /** The person opens the app, which stays open. */
    private suspend fun SyncedPhone.open() {
        sync.onOpen()
        settle()
    }

    /** Records a voice note on this phone, on the note [on] or a new one, and has it go where it can. */
    private suspend fun SyncedPhone.record(words: String, on: Long? = null, end: WordsEnd = WordsEnd.ALL_IN): String =
        notes.record(attachedFiles, words, on, madeAt = madeAt, end = end).also {
            files.onChanged()
            syncAll()
        }

    /** The files on the note as its page has them. */
    private fun SyncedPhone.page(): AttachmentsRepository {
        val previews = object : Previews {
            override fun of(file: File, type: String): ByteArray? = null
        }
        return RoomAttachmentsRepository(db, attachedFiles, FakePickedFiles(), previews, files, scope)
    }

    /** What the app does when the person taps Write the words, on a phone that [hears] this. */
    private suspend fun SyncedPhone.writeWords(recording: String, hears: String): RecordedWords {
        val listener = object : RecordingListener {
            override fun isAvailable() = true
            override suspend fun listenTo(recording: File) = hears
        }
        val words = RecordedWords(listener, notes, scope, check = { sync.sync() }, onWritten = { files.onChanged() })
        words.write(recording, attachedFiles.file(recording))
        words.progress.first { it[recording] != WordsWriting.WRITING }
        settle()
        wait(5_000) // The app sees that the note changed, and sends it by itself.
        return words
    }

    private val patches get() = server.requests.filter { "recordingWords" in it.body && "checksum" !in it.body }

    // From a phone to the other devices.

    @Test
    fun aRecordingFromAPhone_isOnTheWeb_withWhatItIs_andPlaysOnTheOtherPhone() = runBlocking {
        phone.syncAll()
        other.syncAll()

        val recording = phone.record("Ask Leo")

        assertEquals("Ask Leo", server.inUse("note").single()["content"])
        val file = mailbox.files.getValue(recording)
        assertEquals("Voice note.m4a" to "audio/mp4", file.name to file.type)
        assertEquals(listOf(36L, madeAt, "WRITTEN"), file.recording!!.run { listOf(seconds, Instant.parse(this.madeAt).toEpochMilli(), words) })
        assertArrayEquals("On its way", phone.attachedFiles.file(recording).readBytes(), server.storage.files.getValue(recording))

        other.syncAll()
        val note = other.noteNow()
        assertEquals("Ask Leo" to 36L, note.content to note.recordingSeconds)
        assertArrayEquals(phone.stored().getValue(recording), other.stored().getValue(recording))
        val theirs = other.page().observeFilesOn(FilesOf.note(other.uuidOfNote())).first().single()
        assertEquals(madeAt to null, theirs.recording!!.run { this.madeAt to news })
        assertEquals("Not one more file on the note's card", emptyMap<Long, Int>(), other.notes.observeFileCounts().first())
    }

    /** AI Multi keeps no note without a title or a text. */
    @Test
    fun aRecordingWithoutWords_makesItsNoteCalledVoiceNote_onEveryDevice() = runBlocking {
        val recording = phone.record("", end = WordsEnd.NOT_ASKED)

        assertEquals("Voice note", server.inUse("note").single()["title"])
        assertEquals("PENDING", mailbox.files.getValue(recording).recording!!.words)
        other.syncAll()
        assertEquals("Voice note" to "", other.noteNow().run { header to content })
        assertTrue(recording in other.stored())
    }

    /** What only the phone that made it knows. */
    @Test
    fun wordsThatStopped_areMissingOnItsPhone_andNotWrittenOnTheOthers() = runBlocking {
        suspend fun SyncedPhone.news() = page().observeFilesOn(FilesOf.note(uuidOfNote())).first().single().recording!!.news
        phone.record("Ask", end = WordsEnd.STOPPED)
        phone.syncAll()
        other.syncAll()

        assertEquals(WordsNews.SOME_MISSING, phone.news())
        assertEquals(WordsNews.NOT_WRITTEN, other.news())
    }

    @Test
    fun whileItsWordsComeIn_aRecordingStaysHere_andItsNoteCanGo() = runBlocking {
        phone.syncAll()
        val recording = NewRecording(newUuid(), seconds = 36, madeAt)
        phone.attachedFiles.start(recording.uuid).writeText("sound")
        val note = phone.notes.addVoiceNote(null, "Ask", recording)
        phone.attachedFiles.finish(recording.uuid)
        phone.files.onChanged()
        phone.syncAll()
        assertEquals("Ask", server.inUse("note").single()["content"])
        assertTrue(mailbox.files.isEmpty())

        phone.notes.finishWords(note.id, recording.uuid, from = "Ask", to = "Ask Leo", end = WordsEnd.ALL_IN)
        phone.files.onChanged()
        phone.settle()
        assertTrue("Its text goes first", mailbox.files.isEmpty())
        phone.syncAll()
        assertEquals("Ask Leo", server.inUse("note").single()["content"])
        assertEquals("WRITTEN", mailbox.files.getValue(recording.uuid).recording!!.words)
    }

    /** One from before would take it for any other file. */
    @Test
    fun anAiMultiThatDoesntKnowRecordingsYet_getsTheWords_andTheSoundOnceItDoes() = runBlocking {
        server.knows = server.knows - FakeSyncServer.RECORDINGS
        val recording = phone.record("Ask Leo")
        assertEquals("Ask Leo", server.inUse("note").single()["content"])
        assertTrue(mailbox.files.isEmpty())
        assertTrue(phone.noteNow().hasRecording)

        server.knows = server.knows + FakeSyncServer.RECORDINGS
        phone.syncAll()
        assertEquals(36L, mailbox.files.getValue(recording).recording!!.seconds)
    }

    /** The one that the web made reads as a file while AI Multi or the phone doesn't know better. */
    @Test
    fun aRecordingFromBeforeAiMultiSaidWhichOnesAre_isOneOnceItDoes() = runBlocking {
        server.knows = server.knows - FakeSyncServer.RECORDINGS
        val recording = recordOnTheWeb()
        phone.syncAll()
        assertNull(phone.row(recording).recordingSeconds)

        server.knows = server.knows + FakeSyncServer.RECORDINGS
        phone.syncAll()
        assertEquals(24L to RecordingWords.PENDING, phone.row(recording).run { recordingSeconds to recordingWords })
        assertEquals(24L, phone.noteNow().recordingSeconds)
    }

    // From the web to a phone.

    @Test
    fun aRecordingFromABrowser_playsOnEveryPhone_andItsWordsCanBeWritten() = runBlocking {
        val recording = recordOnTheWeb()
        for (each in listOf(phone, other)) {
            each.syncAll()
            if (recording !in each.stored()) {
                mailbox.bring(recording, fromABrowser)
                each.syncAll()
            }

            assertEquals(24L, each.noteNow().recordingSeconds)
            assertArrayEquals(fromABrowser, each.stored().getValue(recording))
            val file = each.page().observeFilesOn(FilesOf.note("n1")).first().single()
            assertEquals("Voice note.webm" to "audio/webm", file.name to file.type)
            assertEquals(WordsNews.NOT_WRITTEN, file.recording!!.news)
        }
    }

    @Test
    fun severalRecordings_haveTheSameNamesOnEveryDevice_whoeverMadeThem() = runBlocking {
        recordOnTheWeb(text = "Pack the bags.", words = "WRITTEN")
        phone.syncAll()

        val second = phone.record("Ask Leo", on = phone.noteNow().id)
        assertEquals("Recording 2.m4a", mailbox.files.getValue(second).name)
        assertEquals("Pack the bags.\n\nRecording 2, $time\nAsk Leo", server.item("note", "n1")!!["content"])

        recordOnTheWeb(words = "NONE_HEARD", name = "Recording 3.webm")
        other.syncAll()
        val fourth = other.record("Buy milk", on = other.noteNow().id)
        assertEquals("Recording 4.m4a", mailbox.files.getValue(fourth).name)
        phone.syncAll()
        assertEquals("Pack the bags.\n\nRecording 2, $time\nAsk Leo\n\nRecording 4, $time\nBuy milk", phone.noteNow().content)
        assertEquals(24L + 36 + 24 + 36, phone.noteNow().recordingSeconds)
    }

    // The words that a phone writes later.

    @Test
    fun wordsThatAPhoneWrites_goToAiMulti_withTheirTextFirst_andNobodyWritesThemAgain() = runBlocking {
        val recording = recordOnTheWeb()
        phone.open()
        mailbox.bring(recording, fromABrowser)
        other.open()
        server.requests.clear()

        phone.writeWords(recording, hears = "ask Leo")

        assertEquals("Ask Leo", server.item("note", "n1")!!["content"])
        assertEquals("WRITTEN", mailbox.files.getValue(recording).recording!!.words)
        val withText = server.requests.indexOfFirst { "Ask Leo" in it.body }
        assertTrue("The text goes before it's said to be there", withText in 0 until server.requests.indexOf(patches.single()))
        assertEquals("/api/mobile/attachments/$recording" to """{"recordingWords":"WRITTEN"}""", patches.single().run { path to JSONObject(body).toString() })
        assertNull(phone.row(recording).wordsHere)

        // The other phone was asked too, and hears that they're there before it saves its own.
        assertEquals(WordsNews.NOT_WRITTEN, other.page().observeFilesOn(FilesOf.note("n1")).first().single().recording!!.news)
        other.writeWords(recording, hears = "ask Theo")
        for (each in listOf(phone, other)) {
            each.syncAll()
            assertEquals("Ask Leo", each.noteNow().content)
            assertEquals(RecordingWords.WRITTEN, each.row(recording).recordingWords)
        }
        assertEquals("And there's nothing to say", 1, patches.size)
    }

    @Test
    fun aRecordingThatNothingIsHeardIn_isntListenedToAgain_onAnyDevice() = runBlocking {
        val recording = recordOnTheWeb()
        phone.open()

        val words = phone.writeWords(recording, hears = "")

        assertEquals(mapOf(recording to WordsWriting.NONE_HEARD), words.progress.value)
        assertEquals("NONE_HEARD", mailbox.files.getValue(recording).recording!!.words)
        other.syncAll()
        assertNull(other.page().observeFilesOn(FilesOf.note("n1")).first().single().recording!!.news)
        assertEquals("Voice note" to "", phone.noteNow().run { header to content })
    }

    /** A sync can say meanwhile that they aren't written: AI Multi doesn't know it yet. */
    @Test
    fun wordsWrittenOffline_stay_andAiMultiHearsOfThemOnceItCan() = runBlocking {
        val recording = recordOnTheWeb()
        phone.open()
        server.isReachable = false
        phone.writeWords(recording, hears = "ask Leo")
        assertEquals("Ask Leo", phone.noteNow().content)
        assertEquals(WordsHere.UNSAID, phone.row(recording).wordsHere)

        server.isReachable = true
        server.broken["/api/mobile/attachments/$recording"] = 503 to ""
        phone.syncAll()
        server.put("note", "n1", "title" to "Leo")
        phone.syncAll()
        assertEquals("Leo" to "Ask Leo", phone.noteNow().run { header to content })
        assertEquals("PENDING", mailbox.files.getValue(recording).recording!!.words)
        assertEquals(RecordingWords.WRITTEN to WordsHere.UNSAID, phone.row(recording).run { recordingWords to wordsHere })

        server.broken.clear()
        phone.restart()
        phone.files.goOn()
        assertEquals("WRITTEN", mailbox.files.getValue(recording).recording!!.words)
        assertNull(phone.row(recording).wordsHere)
    }

    /** The person can write in the note while the phone listens, here and on another device. */
    @Test
    fun theWords_goAtTheEnd_ofWhatWasWrittenMeanwhile() = runBlocking {
        val recording = recordOnTheWeb()
        phone.open()
        phone.edit(phone.noteNow()) { copy(content = "Typed here.") }
        phone.syncAll()
        server.put("note", "n1", "content" to "Typed here, and there.")

        phone.writeWords(recording, hears = "ask Leo")

        assertEquals("Typed here, and there.\n\nAsk Leo", server.item("note", "n1")!!["content"])
        assertEquals(1, phone.notes.getNotes().size)
    }

    // Part of the note.

    @Test
    fun aRecordingDeletedOnOneDevice_isGoneOnAll_andItsWordsStay() = runBlocking {
        val recording = phone.record("Ask Leo")
        other.syncAll()

        other.page().delete(recording)
        other.settle()
        phone.syncAll()

        assertTrue(mailbox.files.isEmpty())
        for (each in listOf(phone, other)) {
            assertEquals("Ask Leo" to null, each.noteNow().run { content to recordingSeconds })
            assertEquals(emptySet<String>(), each.stored().keys)
        }

        // The number stays with the words, as on the web: the next one's is another.
        val web = recordOnTheWeb(phone.uuidOfNote())
        phone.syncAll()
        assertEquals("Ask Leo" to 24L, phone.noteNow().run { content to recordingSeconds })
        assertTrue(web in phone.stored())
    }

    @Test
    fun theTrash_takesTheRecordingsAlong_onEveryDevice_andSoDoesEmptyingIt() = runBlocking {
        val recording = phone.record("Ask Leo")
        other.syncAll()

        phone.notes.moveToTrash(listOf(phone.noteNow()))
        phone.syncAll()
        other.syncAll()
        for (each in listOf(phone, other)) {
            assertTrue(each.notes.getNotes().isEmpty())
            assertEquals(36L, each.notes.observeTrash().first().single().recordingSeconds)
            assertTrue(recording in each.stored())
        }

        other.notes.restore(other.notes.observeTrash().first().single())
        other.syncAll()
        phone.syncAll()
        assertEquals("Ask Leo" to 36L, phone.noteNow().run { content to recordingSeconds })
        assertTrue(recording in phone.stored())

        val note = phone.uuidOfNote()
        for (each in listOf(phone, other)) {
            each.notes.getNotes().ifEmpty { null }?.let { each.notes.moveToTrash(it) }
            each.syncAll()
            other.syncAll()
            each.notes.emptyTrash()
            each.syncAll()
        }
        assertEquals("AI Multi has a trash of its own, from which it can come back", setOf(recording), mailbox.files.keys)
        server.purge("note", note)
        for (each in listOf(phone, other)) {
            each.syncAll()
            assertEquals(emptySet<String>(), each.stored().keys)
        }
    }

    // The recordings from before #907, which only their phone has.

    /** Puts a voice note on the phone as the update leaves it: its recording is a file that nobody has looked at yet. */
    private suspend fun SyncedPhone.putOldVoiceNote(text: String): String {
        val note = uuid("notes", notes.insert(Note(content = text)))
        val recording = newUuid()
        attachedFiles.start(recording).writeText("sound of $text")
        attachedFiles.finish(recording)
        db.openHelper.writableDatabase.execSQL(
            "INSERT INTO attachments (uuid, kind, itemUuid, position, name, type, size, checksum, recordedAt, recordingSeconds) " +
                "VALUES (?, 'note', ?, 0, 'Voice note.m4a', 'audio/mp4', 0, '', $madeAt, 0)",
            arrayOf(recording, note),
        )
        return recording
    }

    @Test
    fun aRecordingFromBefore_goesAlongWithItsNote_whichIsInTheAccountAlready() = runBlocking {
        phone.syncAll()
        val recording = phone.putOldVoiceNote("Ask Leo")
        phone.syncAll()
        assertTrue("Nobody has looked at it yet", mailbox.files.isEmpty())

        assertTrue(phone.notes.finishRecordings(withoutWords = emptySet(), writesWords = true))
        phone.files.onChanged()
        phone.settle()

        assertEquals("WRITTEN", mailbox.files.getValue(recording).recording!!.words)
        assertEquals("Ask Leo", server.inUse("note").single()["content"])
        other.syncAll()
        assertTrue(recording in other.stored())
    }

    /** It could never go to AI Multi, so the person hasn't been asked about it: now they are, as about other work (#908). */
    @Test
    fun aVoiceNoteFromBeforeWithoutWords_isAskedAbout_beforeItGoes() = runBlocking {
        server.put("project", "p1", "name" to "Theirs")
        phone.syncAll()
        val (first, second) = List(2) { phone.putOldVoiceNote("") }
        phone.syncAll()
        phone.notes.finishRecordings(withoutWords = setOf("$first.m4a"), writesWords = true)

        phone.syncAll()

        assertEquals(FirstUpload.Offered(ItemCounts(notes = 2)), phone.status().firstUpload)
        assertTrue(server.inUse("note").isEmpty() && mailbox.files.isEmpty())

        phone.upload()
        phone.syncAll()
        assertEquals(listOf("Voice note", "Voice note"), server.inUse("note").map { it["title"] })
        assertEquals(mapOf(first to "PENDING", second to "NONE_HEARD"), mailbox.files.mapValues { it.value.recording!!.words })
    }

    @Test
    fun aVoiceNoteThatIsLeftOut_keepsItsRecordingHere_andOnlyHere() = runBlocking {
        server.put("project", "p1", "name" to "Theirs")
        val recording = phone.notes.record(phone.attachedFiles, "Ask Leo", madeAt = madeAt)
        phone.syncAll()
        assertTrue(phone.status().firstUpload is FirstUpload.Offered)

        phone.leaveOut()
        phone.syncAll()
        assertTrue(mailbox.files.isEmpty())
        assertEquals(setOf(recording), phone.stored().keys)
        assertFalse(phone.notes.getNotes().any { it.hasRecording })
    }
}
