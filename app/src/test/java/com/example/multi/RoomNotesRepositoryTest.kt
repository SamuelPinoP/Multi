package com.example.multi

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.multi.data.EventDatabase
import com.example.multi.data.RoomNotesRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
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
    private var clock = 1_000_000L

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, EventDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        repository = RoomNotesRepository(
            noteDao = db.noteDao(),
            trashedNoteDao = db.trashedNoteDao(),
            ioDispatcher = Dispatchers.Unconfined,
            now = { clock },
        )
    }

    @After
    fun tearDown() = db.close()

    @Test
    fun insert_thenRead_returnsNotesNewestFirst() = runBlocking {
        repository.insert(Note(header = "old", content = "a", created = 1, lastOpened = 1))
        repository.insert(Note(header = "new", content = "b", created = 2, lastOpened = 5))

        assertEquals(listOf("new", "old"), repository.getNotes().map { it.header })
    }

    @Test
    fun getNote_returnsTheNoteWithThatId_orNullOnceItIsGone() = runBlocking {
        val note = Note(header = "Book list", content = "Dune.", created = 1, lastOpened = 2, scroll = 40, cursor = 3)
        val id = repository.insert(note)
        repository.insert(Note(header = "other", content = "b", created = 3, lastOpened = 4))

        assertEquals(note.copy(id = id), repository.getNote(id))

        repository.delete(note.copy(id = id))

        assertNull(repository.getNote(id))
    }

    @Test
    fun observeNotes_emitsCurrentContents() = runBlocking {
        repository.insert(Note(header = "only", content = "a", created = 1, lastOpened = 1))

        val observed = repository.observeNotes().first()

        assertEquals(listOf("only"), observed.map { it.header })
    }

    @Test
    fun moveToTrash_removesFromNotes_andCopiesIntoTrashWithTimestamp() = runBlocking {
        val id = repository.insert(Note(header = "doomed", content = "x", created = 1, lastOpened = 1))
        val stored = repository.getNotes().first { it.id == id }

        repository.moveToTrash(listOf(stored))

        assertTrue(repository.getNotes().isEmpty())
        val trashed = db.trashedNoteDao().getNotes()
        assertEquals(1, trashed.size)
        assertEquals("doomed", trashed.first().header)
        assertEquals(clock, trashed.first().deleted)
    }

    @Test
    fun purgeExpiredTrash_onlyDeletesEntriesOlderThanRetention() = runBlocking {
        val fresh = repository.insert(Note(header = "fresh", content = "1", created = 1, lastOpened = 1))
        val stale = repository.insert(Note(header = "stale", content = "2", created = 1, lastOpened = 1))

        // Trash "stale" 40 days ago, "fresh" just now.
        clock = 0L
        repository.moveToTrash(listOf(repository.getNotes().first { it.id == stale }))
        clock = 40L * 24 * 60 * 60 * 1000
        repository.moveToTrash(listOf(repository.getNotes().first { it.id == fresh }))

        repository.purgeExpiredTrash()

        val remaining = db.trashedNoteDao().getNotes()
        assertEquals(listOf("fresh"), remaining.map { it.header })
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
        val id = repository.insert(Note(header = "draft", content = "a", created = 1, lastOpened = 1))
        val edited = Note(
            id = id, header = "Final", content = "Done.", created = 1, lastOpened = 2,
            scroll = 120, cursor = 4, attachmentUri = "content://docs/1",
        )

        repository.update(edited)

        assertEquals(listOf(edited), repository.getNotes())
    }

    @Test
    fun delete_removesTheNote_withoutPuttingItInTheTrash() = runBlocking {
        val id = repository.insert(Note(header = "empty", content = "x", created = 1, lastOpened = 1))

        repository.delete(repository.getNotes().first { it.id == id })

        assertTrue(repository.getNotes().isEmpty())
        assertTrue(repository.observeTrash().first().isEmpty())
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

        val trash = repository.observeTrash().first()

        assertEquals(listOf("newer", "older"), trash.map { it.header })
        assertEquals(
            TrashedNote(
                id = trash[1].id, header = "older", content = "1", created = 1, deleted = 10,
                attachmentUri = "content://docs/1",
            ),
            trash[1],
        )
    }

    @Test
    fun restore_putsTheNoteBackAsTheMostRecentlyOpened_andTakesItOutOfTheTrash() = runBlocking {
        repository.insert(Note(header = "other", content = "o", created = 1, lastOpened = 1_500_000L))
        val id = repository.insert(
            Note(header = "back", content = "again", created = 5, lastOpened = 5, attachmentUri = "content://docs/2")
        )
        repository.moveToTrash(listOf(repository.getNotes().first { it.id == id }))
        clock = 2_000_000L

        val restoredId = repository.restore(repository.observeTrash().first().single())

        assertTrue(repository.observeTrash().first().isEmpty())
        assertEquals(
            Note(
                id = restoredId, header = "back", content = "again", created = 5, lastOpened = 2_000_000L,
                attachmentUri = "content://docs/2",
            ),
            repository.getNotes().first(),
        )
    }

    @Test
    fun deleteForever_removesOnlyThatNote() = runBlocking {
        val keep = repository.insert(Note(header = "keep", content = "1", created = 1, lastOpened = 1))
        val drop = repository.insert(Note(header = "drop", content = "2", created = 1, lastOpened = 1))
        repository.moveToTrash(repository.getNotes().filter { it.id == keep || it.id == drop })

        repository.deleteForever(repository.observeTrash().first().first { it.header == "drop" })

        assertEquals(listOf("keep"), repository.observeTrash().first().map { it.header })
    }

    @Test
    fun emptyTrash_removesEverythingInTheTrash_andKeepsTheNotes() = runBlocking {
        repository.insert(Note(header = "stays", content = "1", created = 1, lastOpened = 1))
        val trashed = repository.insert(Note(header = "goes", content = "2", created = 1, lastOpened = 1))
        repository.moveToTrash(listOf(repository.getNotes().first { it.id == trashed }))

        repository.emptyTrash()

        assertTrue(repository.observeTrash().first().isEmpty())
        assertEquals(listOf("stays"), repository.getNotes().map { it.header })
    }
}
