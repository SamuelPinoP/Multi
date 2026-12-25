package com.example.multi

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.multi.data.EventDatabase
import com.example.multi.data.RoomNotesRepository
import com.example.multi.data.attachments.AttachedFiles
import com.example.multi.data.attachments.FilesOf
import com.example.multi.data.attachments.PrivateAttachedFiles
import com.example.multi.testutil.FakeAudioFiles
import com.example.multi.testutil.UUID_V4
import com.example.multi.testutil.attach
import com.example.multi.testutil.row
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class RoomNotesRepositoryTest {

    private lateinit var db: EventDatabase
    private lateinit var repository: RoomNotesRepository
    private val files = FakeAudioFiles()
    private lateinit var attachedFiles: AttachedFiles
    private var clock = 1_000_000L

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, EventDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        attachedFiles = PrivateAttachedFiles(context)
        repository = RoomNotesRepository(
            database = db,
            audioFiles = files,
            attachedFiles = attachedFiles,
            ioDispatcher = Dispatchers.Unconfined,
            now = { clock },
        )
    }

    @After
    fun tearDown() = db.close()

    /** The note's row, with the uuid and updatedAt the models don't have. */
    private suspend fun saved(id: Long) = db.noteDao().getNote(id)!!

    /** What a deleted note keeps in its row. */
    private fun deletion(id: Long) = db.row("notes", id, "uuid", "updatedAt", "deletedAt", "purged")

    /** What a tombstone clears. */
    private fun content(id: Long) = db.row("notes", id, "header", "content", "attachmentUri", "audioFile", "scroll", "cursor")

    private val cleared =
        mapOf("header" to "", "content" to "", "attachmentUri" to null, "audioFile" to null, "scroll" to 0L, "cursor" to 0L)

    private suspend fun trash() = repository.observeTrash().first()

    @Test
    fun insert_thenRead_returnsNotesNewestFirst() = runBlocking {
        repository.insert(Note(header = "old", content = "a", created = 1, lastOpened = 1))
        repository.insert(Note(header = "new", content = "b", created = 2, lastOpened = 5))

        assertEquals(listOf("new", "old"), repository.getNotes().map { it.header })
    }

    @Test
    fun getNote_returnsTheNoteWithThatId_orNullOnceItIsInTheTrashOrGone() = runBlocking {
        val note = Note(header = "Book list", content = "Dune.", created = 1, lastOpened = 2, scroll = 40, cursor = 3)
        val id = repository.insert(note)
        val other = repository.insert(Note(header = "other", content = "b", created = 3, lastOpened = 4))

        assertEquals("With when it was last changed", note.copy(id = id, updatedAt = clock), repository.getNote(id))

        repository.delete(note.copy(id = id))
        repository.moveToTrash(listOf(repository.getNote(other)!!))

        assertNull(repository.getNote(id))
        assertNull(repository.getNote(other))
    }

    @Test
    fun observeNotes_emitsCurrentContents() = runBlocking {
        repository.insert(Note(header = "only", content = "a", created = 1, lastOpened = 1))

        val observed = repository.observeNotes().first()

        assertEquals(listOf("only"), observed.map { it.header })
    }

    @Test
    fun observeLastEdited_emitsTheNotesInUse_byWhenTheyChanged_notByWhenTheyWereOpened() = runBlocking {
        val ids = listOf("first", "second", "third", "trashed").map { title ->
            clock += 1_000
            repository.insert(Note(header = title, content = "a", created = 1, lastOpened = 1))
        }
        suspend fun edited(limit: Int) = repository.observeLastEdited(limit).first().map { it.header }
        repository.moveToTrash(listOf(repository.getNote(ids.last())!!))
        assertEquals(listOf("third", "second", "first"), edited(limit = 5))

        clock += 1_000
        val first = repository.getNote(ids.first())!!
        repository.update(first.copy(content = "b"), from = first)
        repository.markOpened(ids[1], time = clock + 1_000)

        assertEquals(listOf("first", "third"), edited(limit = 2))
    }

    @Test
    fun moveToTrash_marksTheNoteDeleted_soOnlyTheTrashShowsIt() = runBlocking {
        val id = repository.insert(Note(header = "doomed", content = "x", created = 1, lastOpened = 1))
        val uuid = saved(id).uuid
        clock = 2_000_000L

        repository.moveToTrash(listOf(repository.getNotes().single()))

        assertTrue(repository.getNotes().isEmpty())
        assertTrue(repository.observeNotes().first().isEmpty())
        assertEquals(0, repository.observeCount().first())
        assertEquals(
            listOf(TrashedNote(id = id, header = "doomed", content = "x", created = 1, deleted = 2_000_000L)),
            trash(),
        )
        assertEquals(
            mapOf("uuid" to uuid, "updatedAt" to 2_000_000L, "deletedAt" to 2_000_000L, "purged" to 0L),
            deletion(id),
        )
    }

    @Test
    fun moveToTrash_keepsTheTitleAndTextAsGiven() = runBlocking {
        val id = repository.insert(Note(header = "Groceries", content = "Milk", created = 1, lastOpened = 1))

        // As the editor moves a note, with what was typed since it last saved.
        repository.moveToTrash(listOf(Note(id = id, header = "Groceries", content = "Milk. Eggs ", created = 1, lastOpened = 1)))

        assertEquals("Milk. Eggs ", trash().single().content)
    }

    @Test
    fun moveToTrash_leavesANoteAlreadyDeletedAsItIs() = runBlocking {
        val id = repository.insert(Note(header = "twice", content = "x", created = 1, lastOpened = 1))
        val note = repository.getNotes().single()
        repository.moveToTrash(listOf(note))
        clock = 2_000_000L

        repository.moveToTrash(listOf(note.copy(content = "changed")))

        assertEquals(listOf("x" to 1_000_000L), trash().map { it.content to it.deleted })
        assertEquals(1_000_000L, deletion(id)["updatedAt"])
    }

    @Test
    fun purgeExpiredTrash_deletesForGoodOnlyNotesInTheTrashOver30Days() = runBlocking {
        val fresh = repository.insert(Note(header = "fresh", content = "1", created = 1, lastOpened = 1))
        val stale = repository.insert(
            Note(header = "stale", content = "2", created = 1, lastOpened = 1, attachmentUri = "content://docs/1")
        )
        val staleUuid = saved(stale).uuid

        // Trash "stale" 40 days ago, "fresh" just now.
        clock = 0L
        repository.moveToTrash(listOf(repository.getNotes().first { it.id == stale }))
        clock = 40L * 24 * 60 * 60 * 1000
        repository.moveToTrash(listOf(repository.getNotes().first { it.id == fresh }))

        repository.purgeExpiredTrash()

        assertEquals(listOf("fresh"), trash().map { it.header })
        assertEquals(cleared, content(stale))
        assertEquals(mapOf("uuid" to staleUuid, "updatedAt" to clock, "deletedAt" to 0L, "purged" to 1L), deletion(stale))
    }

    @Test
    fun observeCount_followsTheNotes() = runBlocking {
        assertEquals(0, repository.observeCount().first())
        val first = repository.insert(Note(header = "a", content = "1", created = 1, lastOpened = 1))
        repository.insert(Note(header = "b", content = "2", created = 1, lastOpened = 1))
        assertEquals(2, repository.observeCount().first())

        repository.delete(repository.getNotes().first { it.id == first })

        assertEquals(1, repository.observeCount().first())
    }

    @Test
    fun markOpened_setsLastOpened_soTheNoteComesFirst() = runBlocking {
        val first = repository.insert(Note(header = "first", content = "1", created = 1, lastOpened = 1))
        repository.insert(Note(header = "second", content = "2", created = 2, lastOpened = 2))

        repository.markOpened(first, time = 3)

        val notes = repository.getNotes()
        assertEquals(listOf("first", "second"), notes.map { it.header })
        assertEquals(3L, notes.first().lastOpened)
    }

    @Test
    fun update_savesTheEdits_withTheCursorAndScrollPositions() = runBlocking {
        val draft = Note(header = "draft", content = "a", created = 1, lastOpened = 1)
        val id = repository.insert(draft)
        val edited = Note(
            id = id, header = "Final", content = "Done.", created = 1, lastOpened = 2,
            scroll = 120, cursor = 4, attachmentUri = "content://docs/1",
        )

        val saved = edited.copy(updatedAt = clock) // When it was changed.
        assertEquals(saved, repository.update(edited, from = draft))

        assertEquals(listOf(saved), repository.getNotes())
    }

    @Test
    fun update_keepsWhatSyncSavedMeanwhile_whereThePersonChangedNothing() = runBlocking {
        val id = repository.insert(Note(header = "List", content = "milk. eggs", created = 1, lastOpened = 1))
        val opened = repository.getNote(id)!!
        repository.update(opened.copy(content = "milk. eggs. bread"), from = opened) // As sync writes it.

        // The editor starts sentences with a capital, which isn't a change the person made.
        val saved = repository.update(opened.copy(header = "Groceries", content = "Milk. Eggs", cursor = 3), from = opened)!!

        assertEquals("Groceries" to "milk. eggs. bread", saved.header to saved.content)
        assertEquals(3, saved.cursor)
        assertEquals(listOf(saved), repository.getNotes())
    }

    @Test
    fun update_ofATextThatSyncChangedToo_keepsTheOtherOneAsANoteOfItsOwn_rightUnderIt() = runBlocking {
        val id = repository.insert(Note(header = "List", content = "Milk.", created = 1, lastOpened = 100))
        repository.insert(Note(header = "Older", content = "x", created = 1, lastOpened = 90))
        val opened = repository.getNote(id)!!
        repository.update(opened.copy(content = "Milk. From AI Multi."), from = opened)

        val saved = repository.update(opened.copy(content = "Milk. From the editor."), from = opened)!!

        assertEquals(
            listOf("List" to "Milk. From the editor.", "List (conflict copy)" to "Milk. From AI Multi.", "Older" to "x"),
            repository.getNotes().map { it.header to it.content },
        )

        // Nothing of the other text is lost here: it's all in the new one.
        repository.update(saved.copy(content = "Milk. From the editor. Eggs."), from = saved)
        repository.update(saved.copy(content = "Milk. From the editor. Eggs. Bread."), from = saved)
        assertEquals(3, repository.getNotes().size)
    }

    @Test
    fun observeNote_emitsTheNoteAsItIsSaved_andNullOnceItIsDeleted() = runBlocking {
        val id = repository.insert(Note(header = "List", content = "Milk.", created = 1, lastOpened = 1))
        assertEquals("Milk.", repository.observeNote(id).first()!!.content)

        repository.moveToTrash(repository.getNotes())

        assertNull(repository.observeNote(id).first())
    }

    @Test
    fun update_andMarkOpened_leaveANoteInTheTrashAsItIs() = runBlocking {
        val id = repository.insert(Note(header = "trashed", content = "x", created = 1, lastOpened = 1))
        val opened = repository.getNotes().single()
        repository.moveToTrash(listOf(opened))
        val inTrash = trash()
        clock = 2_000_000L

        // As an editor that is still open on the note saves it.
        assertNull(repository.update(opened.copy(content = "edited"), from = opened))
        repository.markOpened(id, time = 5)

        assertEquals(inTrash, trash())
        assertTrue(repository.getNotes().isEmpty())
        assertEquals(1_000_000L, deletion(id)["updatedAt"])
    }

    @Test
    fun delete_deletesTheNoteForGood_withoutPuttingItInTheTrash() = runBlocking {
        val id = repository.insert(
            Note(header = "empty", content = "x", created = 1, lastOpened = 1, scroll = 3, cursor = 1, attachmentUri = "content://docs/1")
        )
        val uuid = saved(id).uuid
        clock = 2_000_000L

        repository.delete(repository.getNotes().single())

        assertTrue(repository.getNotes().isEmpty())
        assertTrue(trash().isEmpty())
        assertEquals(cleared, content(id))
        assertEquals(mapOf("uuid" to uuid, "updatedAt" to 2_000_000L, "deletedAt" to 2_000_000L, "purged" to 1L), deletion(id))
    }

    @Test
    fun observeTrash_listsTheMostRecentlyDeletedFirst_withEveryField() = runBlocking {
        val older = repository.insert(
            Note(header = "older", content = "1", created = 1, lastOpened = 1, attachmentUri = "content://docs/1")
        )
        val newer = repository.insert(Note(header = "newer", content = "2", created = 2, lastOpened = 2))
        clock = 10
        repository.moveToTrash(listOf(repository.getNotes().first { it.id == older }))
        clock = 20
        repository.moveToTrash(listOf(repository.getNotes().first { it.id == newer }))

        val trash = trash()

        assertEquals(listOf("newer", "older"), trash.map { it.header })
        assertEquals(
            TrashedNote(
                id = older, header = "older", content = "1", created = 1, deleted = 10,
                attachmentUri = "content://docs/1",
            ),
            trash[1],
        )
    }

    @Test
    fun restore_putsTheNoteBackAsTheMostRecentlyOpened_withItsIdAndEverythingElse() = runBlocking {
        repository.insert(Note(header = "other", content = "o", created = 1, lastOpened = 1_500_000L))
        val id = repository.insert(
            Note(
                header = "back", content = "again", created = 5, lastOpened = 5, scroll = 30, cursor = 2,
                attachmentUri = "content://docs/2",
            )
        )
        repository.moveToTrash(listOf(repository.getNotes().first { it.id == id }))
        clock = 2_000_000L

        repository.restore(trash().single())

        assertTrue(trash().isEmpty())
        assertEquals(
            Note(
                id = id, header = "back", content = "again", created = 5, lastOpened = 2_000_000L, scroll = 30,
                cursor = 2, attachmentUri = "content://docs/2", updatedAt = 2_000_000L,
            ),
            repository.getNotes().first(),
        )
    }

    @Test
    fun restore_leavesANoteDeletedForGoodAsItIs() = runBlocking {
        val id = repository.insert(Note(header = "gone", content = "x", created = 1, lastOpened = 1))
        repository.moveToTrash(listOf(repository.getNotes().single()))
        val trashed = trash().single()
        repository.deleteForever(trashed)

        repository.restore(trashed)

        assertTrue(repository.getNotes().isEmpty())
        assertEquals(1L, deletion(id)["purged"])
    }

    @Test
    fun deleteForever_deletesOnlyThatNote_leavingATombstoneThatNothingShows() = runBlocking {
        val keep = repository.insert(Note(header = "keep", content = "1", created = 1, lastOpened = 1))
        val drop = repository.insert(
            Note(header = "drop", content = "2", created = 1, lastOpened = 1, attachmentUri = "content://docs/3")
        )
        val dropUuid = saved(drop).uuid
        repository.moveToTrash(repository.getNotes().filter { it.id == keep || it.id == drop })
        clock = 2_000_000L

        repository.deleteForever(trash().first { it.header == "drop" })

        assertEquals(listOf("keep"), trash().map { it.header })
        assertTrue(repository.getNotes().isEmpty())
        assertEquals(cleared, content(drop))
        assertEquals(
            mapOf("uuid" to dropUuid, "updatedAt" to 2_000_000L, "deletedAt" to 1_000_000L, "purged" to 1L),
            deletion(drop),
        )
    }

    @Test
    fun deleteForever_leavesANoteRestoredMeanwhileAsItIs() = runBlocking {
        val id = repository.insert(Note(header = "back", content = "x", created = 1, lastOpened = 1))
        repository.moveToTrash(listOf(repository.getNotes().single()))
        val trashed = trash().single()
        repository.restore(trashed)

        repository.deleteForever(trashed)

        assertEquals(listOf(id), repository.getNotes().map { it.id })
    }

    @Test
    fun emptyTrash_deletesEverythingInTheTrashForGood_andKeepsTheNotes() = runBlocking {
        repository.insert(Note(header = "stays", content = "1", created = 1, lastOpened = 1))
        val trashed = repository.insert(Note(header = "goes", content = "2", created = 1, lastOpened = 1))
        val uuid = saved(trashed).uuid
        repository.moveToTrash(listOf(repository.getNotes().first { it.id == trashed }))
        clock = 2_000_000L

        repository.emptyTrash()

        assertTrue(trash().isEmpty())
        assertEquals(listOf("stays"), repository.getNotes().map { it.header })
        assertEquals(1, repository.observeCount().first())
        assertEquals(cleared, content(trashed))
        assertEquals(
            mapOf("uuid" to uuid, "updatedAt" to 2_000_000L, "deletedAt" to 1_000_000L, "purged" to 1L),
            deletion(trashed),
        )
    }

    @Test
    fun insert_givesEachNoteItsOwnUuid_andTheTimeItWasSaved() = runBlocking {
        val first = repository.insert(Note(header = "a", content = "1", created = 1, lastOpened = 1))
        clock = 2_000_000L
        val second = repository.insert(Note(header = "b", content = "2", created = 1, lastOpened = 1))

        val (a, b) = listOf(saved(first), saved(second))
        assertTrue(a.uuid, UUID_V4.matches(a.uuid))
        assertTrue(b.uuid, UUID_V4.matches(b.uuid))
        assertNotEquals(a.uuid, b.uuid)
        assertEquals(listOf(1_000_000L, 2_000_000L), listOf(a.updatedAt, b.updatedAt))
    }

    @Test
    fun update_keepsTheUuid_andSetsUpdatedAt_butOpeningANoteOrReadingOnIsNoChange() = runBlocking {
        val id = repository.insert(Note(header = "draft", content = "a", created = 1, lastOpened = 1))
        val uuid = saved(id).uuid

        clock = 2_000_000L
        // As the editor saves a note: a new Note with only the saved one's ID.
        repository.update(Note(id = id, header = "Final", content = "Done.", created = 1, lastOpened = 1), from = repository.getNote(id)!!)
        assertEquals(uuid to 2_000_000L, saved(id).let { it.uuid to it.updatedAt })

        // Sync keeps the later of two changes (#741), and these stay on the phone.
        clock = 3_000_000L
        repository.markOpened(id, time = 5)
        val opened = repository.getNote(id)!!
        repository.update(opened.copy(cursor = 4, scroll = 20), from = opened)
        assertEquals(listOf(uuid, 2_000_000L, 5L, 4, 20), saved(id).let { listOf(it.uuid, it.updatedAt, it.lastOpened, it.cursor, it.scroll) })
    }

    @Test
    fun moveToTrash_andRestore_keepTheNotesUuid_andSetUpdatedAt() = runBlocking {
        val id = repository.insert(Note(header = "back", content = "again", created = 1, lastOpened = 1))
        val uuid = saved(id).uuid

        clock = 2_000_000L
        // As the editor moves a note: a new Note with only the saved one's ID.
        repository.moveToTrash(listOf(Note(id = id, header = "back", content = "again", created = 1, lastOpened = 1)))
        assertEquals(listOf(uuid, 2_000_000L), deletion(id).let { listOf(it["uuid"], it["updatedAt"]) })

        clock = 3_000_000L
        repository.restore(trash().single())
        assertEquals(
            mapOf("uuid" to uuid, "updatedAt" to 3_000_000L, "deletedAt" to null, "purged" to 0L),
            deletion(id),
        )
    }

    @Test
    fun moveToTrash_movesEveryNoteOrNone() = runBlocking {
        repository.insert(Note(header = "first", content = "1", created = 1, lastOpened = 2))
        repository.insert(Note(header = "second", content = "2", created = 1, lastOpened = 1))
        // Moving the second note fails, after the first one moved.
        db.openHelper.writableDatabase.execSQL(
            "CREATE TRIGGER fail BEFORE UPDATE ON notes WHEN NEW.header = 'second' " +
                "BEGIN SELECT RAISE(ABORT, 'disk full'); END"
        )

        val moved = runCatching { repository.moveToTrash(repository.getNotes()) }

        assertTrue(moved.isFailure)
        assertEquals(listOf("first", "second"), repository.getNotes().map { it.header })
        assertTrue(trash().isEmpty())
    }

    // Voice notes (#737): a note keeps its recording until it is deleted for good, and the file goes with it.

    /** Makes a voice note whose recording is in [files], as the recorder saves one. */
    private suspend fun audioNote(header: String = "Memo"): Pair<Long, String> {
        val recording = files.create()
        val id = repository.insert(
            Note(header = header, content = "What was said", created = 1, lastOpened = 1, audioFile = recording)
        )
        return id to recording
    }

    @Test
    fun anAudioNote_keepsItsRecordingThroughEditsTheTrashAndBack() = runBlocking {
        val (id, recording) = audioNote()
        assertEquals(recording, repository.getNote(id)!!.audioFile)

        // Copies of the note that don't have the recording, as an editor opened without it saves them.
        repository.update(Note(id = id, header = "Memo", content = "Edited", created = 1, lastOpened = 1), from = repository.getNote(id)!!)
        assertEquals("Edited" to recording, repository.getNote(id)!!.let { it.content to it.audioFile })
        repository.moveToTrash(listOf(Note(id = id, header = "Memo", content = "Edited", created = 1, lastOpened = 1)))
        assertEquals(recording, trash().single().audioFile)
        repository.restore(trash().single())

        assertEquals(recording, repository.getNote(id)!!.audioFile)
        assertEquals(setOf(recording), files.names)
    }

    @Test
    fun recordings_areThoseOfTheNotesInUseAndInTheTrash() = runBlocking {
        val (_, inUse) = audioNote("In use")
        val (trashed, inTrash) = audioNote("Trashed")
        val (purged, _) = audioNote("Purged")
        repository.insert(Note(header = "Text", content = "No recording", created = 1, lastOpened = 1))
        repository.moveToTrash(listOf(repository.getNote(trashed)!!, repository.getNote(purged)!!))
        repository.deleteForever(trash().single { it.id == purged })

        assertEquals(setOf(inUse, inTrash), repository.recordings().toSet())
        assertEquals(2, repository.recordings().size)
    }

    @Test
    fun deleteForever_deletesTheRecording_andTheTombstoneForgetsIt() = runBlocking {
        val (id, _) = audioNote()
        val (other, otherRecording) = audioNote("Other")
        repository.moveToTrash(listOf(repository.getNote(id)!!, repository.getNote(other)!!))

        repository.deleteForever(trash().single { it.id == id })

        assertEquals(setOf(otherRecording), files.names)
        assertEquals(cleared, content(id))
        assertEquals(listOf(otherRecording), trash().map { it.audioFile })
    }

    @Test
    fun deleteForever_leavesTheRecordingOfANoteRestoredMeanwhile() = runBlocking {
        val (id, recording) = audioNote()
        repository.moveToTrash(listOf(repository.getNote(id)!!))
        val trashed = trash().single()
        repository.restore(trashed)

        repository.deleteForever(trashed)

        assertEquals(setOf(recording), files.names)
        assertEquals(recording, repository.getNote(id)!!.audioFile)
    }

    @Test
    fun emptyTrash_deletesTheRecordingsInTheTrash_andKeepsTheOthers() = runBlocking {
        val (kept, keptRecording) = audioNote("Kept")
        val (trashed, _) = audioNote("Trashed")
        val (alsoTrashed, _) = audioNote("Also trashed")
        repository.moveToTrash(listOf(repository.getNote(trashed)!!, repository.getNote(alsoTrashed)!!))

        repository.emptyTrash()

        assertEquals(setOf(keptRecording), files.names)
        assertEquals(keptRecording, repository.getNote(kept)!!.audioFile)
        assertEquals(cleared to cleared, content(trashed) to content(alsoTrashed))
    }

    @Test
    fun purgeExpiredTrash_deletesOnlyTheRecordingsOfNotesInTheTrashOver30Days() = runBlocking {
        val day = 24L * 60 * 60 * 1000
        val (stale, _) = audioNote("Stale")
        repository.moveToTrash(listOf(repository.getNote(stale)!!))
        clock += 20 * day
        val (fresh, freshRecording) = audioNote("Fresh")
        repository.moveToTrash(listOf(repository.getNote(fresh)!!))
        clock += 11 * day

        repository.purgeExpiredTrash()

        assertEquals(setOf(freshRecording), files.names)
        assertEquals(listOf(freshRecording), trash().map { it.audioFile })
    }

    @Test
    fun delete_deletesTheRecording_withTheNote() = runBlocking {
        val (id, recording) = audioNote()
        val (_, otherRecording) = audioNote("Other")

        repository.delete(repository.getNote(id)!!)

        assertEquals(listOf(recording), files.deleted)
        assertEquals(setOf(otherRecording), files.names)
        assertEquals(cleared, content(id))
    }

    // A voice note in a note there is already (#905).

    @Test
    fun aVoiceNote_joinsItsNote_atTheEndOfTheText_andIsAChangeForSync() = runBlocking {
        val id = repository.insert(Note(header = "Trip", content = "Pack the bags.", created = 1, lastOpened = 1))
        clock += 1_000

        val saved = repository.addVoiceNote(id, "Ask Leo", files.create())!!

        assertEquals("Trip" to "Pack the bags.\n\nAsk Leo", saved.header to saved.content)
        assertEquals(files.names.single(), saved.audioFile)
        assertEquals(clock, saved.updatedAt)
        assertEquals(saved, repository.getNote(id))

        clock += 1_000
        repository.finishWords(id, from = "Ask Leo", to = "Ask Leo about the apartment")

        val finished = repository.getNote(id)!!
        assertEquals("Pack the bags.\n\nAsk Leo about the apartment", finished.content)
        assertEquals(saved.audioFile to clock, finished.audioFile to finished.updatedAt)
    }

    @Test
    fun aRecordingWithoutWords_isNoChangeForSync() = runBlocking {
        val id = repository.insert(Note(header = "Trip", content = "Pack the bags.", created = 1, lastOpened = 1))
        val before = saved(id)
        clock += 1_000

        val recording = files.create()
        repository.addVoiceNote(id, "", recording)
        repository.finishWords(id, from = "", to = "")

        assertEquals(before.copy(audioFile = recording), saved(id))
    }

    @Test
    fun aVoiceNote_changesNothing_withoutItsNote_orWhenThatHasARecording() = runBlocking {
        val (withRecording, _) = audioNote()
        val trashed = repository.insert(Note(header = "Trashed", content = "x", created = 1, lastOpened = 1))
        repository.moveToTrash(listOf(repository.getNote(trashed)!!))
        val before = listOf(withRecording, trashed).map { content(it) }

        for (id in listOf(withRecording, trashed, 99L)) {
            assertNull("$id", repository.addVoiceNote(id, "Ask Leo", "new.m4a"))
        }
        repository.finishWords(trashed, from = "x", to = "xyz")

        assertEquals(before, listOf(withRecording, trashed).map { content(it) })
        // Words alone, from an older phone, fit in any note.
        assertEquals("What was said\n\nAsk Leo", repository.addVoiceNote(withRecording, "Ask Leo", null)!!.content)
    }

    @Test
    fun deleteRecording_deletesTheFile_andLeavesTheWords() = runBlocking {
        val (id, recording) = audioNote()
        val (_, otherRecording) = audioNote("Other")
        val before = saved(id)
        clock += 1_000

        repository.deleteRecording(id)
        repository.deleteRecording(id)
        repository.deleteRecording(99)

        assertEquals("Nothing changes for sync", before.copy(audioFile = null), saved(id))
        assertEquals(listOf(recording), files.deleted)
        assertEquals(setOf(otherRecording), files.names)
    }

    @Test
    fun deleteRecording_leavesThatOfANoteInTheTrash() = runBlocking {
        val (id, recording) = audioNote()
        repository.moveToTrash(listOf(repository.getNote(id)!!))

        repository.deleteRecording(id)

        assertEquals(recording, trash().single().audioFile)
        assertEquals(setOf(recording), files.names)
    }

    // Attached files (#864): a note keeps them until it is deleted for good, and AI Multi says when the ones it had can go.

    @Test
    fun attachedFiles_stayWhileTheNoteCanComeBack_andGoWithItForGood() = runBlocking {
        val id = repository.insert(Note(header = "Garden", content = "Roses", created = 1, lastOpened = 1))
        val uuid = saved(id).uuid
        val onlyHere = db.attach(attachedFiles, "note", uuid)
        val onAiMulti = db.attach(attachedFiles, "note", uuid, attached = true)
        val ofATask = db.attach(attachedFiles, "task", uuid)
        val other = db.attach(attachedFiles, "note", saved(repository.insert(Note(header = "Other", content = "2"))).uuid)

        repository.moveToTrash(listOf(repository.getNote(id)!!))
        assertEquals(setOf(onlyHere, onAiMulti, ofATask, other), attachedFiles.list())
        repository.deleteForever(trash().single())

        assertEquals(setOf(onAiMulti, ofATask, other), attachedFiles.list())
        assertEquals("Nothing here knows them any more", setOf(ofATask, other), db.attachmentDao().getKnown().toSet())
    }

    @Test
    fun attachedFiles_goWithEveryOtherWayOfDeletingForGood() = runBlocking {
        val deletions = listOf<suspend (Note) -> Unit>(
            { repository.delete(it) },
            {
                repository.moveToTrash(listOf(it))
                repository.emptyTrash()
            },
            {
                repository.moveToTrash(listOf(it))
                clock += 31L * 24 * 60 * 60 * 1000
                repository.purgeExpiredTrash()
            },
        )
        for ((index, deleteForGood) in deletions.withIndex()) {
            val id = repository.insert(Note(header = "Garden", content = "Roses", created = 1, lastOpened = 1))
            db.attach(attachedFiles, "note", saved(id).uuid)

            deleteForGood(repository.getNote(id)!!)

            assertEquals("$index", emptySet<String>(), attachedFiles.list())
        }
    }

    @Test
    fun aNotesFiles_goByItsUuid_alsoInTheTrash_untilItIsGoneForGood() = runBlocking {
        val id = repository.insert(Note(header = "Garden", content = "Roses"))
        val item = FilesOf.note(saved(id).uuid)
        assertEquals(item, repository.filesOf(id))

        repository.moveToTrash(repository.getNotes())
        assertEquals(item, repository.filesOf(id))

        repository.emptyTrash()
        assertNull(repository.filesOf(id))
        assertNull(repository.filesOf(99))
    }

    @Test
    fun howManyFilesEachNoteHas_followsEveryChange() = runBlocking {
        val garden = repository.insert(Note(header = "Garden", content = "Roses"))
        repository.insert(Note(header = "Shed", content = "Tools"))
        suspend fun fileOn(kind: String) = db.attach(attachedFiles, kind, saved(garden).uuid, attached = true)
        suspend fun counts() = repository.observeFileCounts().first()
        assertEquals(emptyMap<Long, Int>(), counts())

        val roses = fileOn("note")
        fileOn("note")
        fileOn("task")
        assertEquals(mapOf(garden to 2), counts())

        db.attachmentDao().setDeleted(roses)
        assertEquals(mapOf(garden to 1), counts())
    }

    @Test
    fun aNoteHasFiles_whenTheyAreHere_orOnAiMulti_orBeingAdded() = runBlocking {
        suspend fun addNote() = repository.insert(Note(header = "Garden", content = "Roses"))
        suspend fun fileOn(id: Long, attached: Boolean = false) = db.attach(attachedFiles, "note", saved(id).uuid, attached = attached)
        assertFalse(repository.hasFiles(addNote()))
        assertFalse(repository.hasFiles(99))

        val here = addNote()
        fileOn(here)
        assertTrue(repository.hasFiles(here))

        val elsewhere = addNote()
        attachedFiles.delete(fileOn(elsewhere, attached = true))
        assertTrue(repository.hasFiles(elsewhere))

        val deleted = addNote()
        db.attachmentDao().setDeleted(fileOn(deleted, attached = true))
        assertFalse(repository.hasFiles(deleted))

        val onItsWay = addNote()
        val file = fileOn(onItsWay)
        attachedFiles.delete(file)
        assertFalse("The app ended while it was being added", repository.hasFiles(onItsWay))
        attachedFiles.start(file)
        assertTrue(repository.hasFiles(onItsWay))
    }
}
