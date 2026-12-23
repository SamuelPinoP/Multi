package com.example.multi.data

import android.content.Context
import androidx.room.Room
import androidx.room.withTransaction
import androidx.test.core.app.ApplicationProvider
import com.example.multi.Event
import com.example.multi.Note
import com.example.multi.Task
import com.example.multi.TaskStatus
import com.example.multi.data.attachments.PrivateAttachedFiles
import com.example.multi.testutil.FakeAudioFiles
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.yield
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import kotlin.system.measureTimeMillis

/** What Search finds in the database (#765): notes, tasks and events by the words in their titles and texts. */
@RunWith(RobolectricTestRunner::class)
class RoomSearchTest {

    private lateinit var db: EventDatabase
    private lateinit var notes: RoomNotesRepository
    private lateinit var events: RoomEventsRepository
    private lateinit var tasks: RoomTasksRepository
    private var clock = 1_000_000L

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, EventDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        val attachedFiles = PrivateAttachedFiles(context)
        notes = RoomNotesRepository(db, FakeAudioFiles(), attachedFiles, ioDispatcher = Dispatchers.Unconfined, now = { clock })
        events = RoomEventsRepository(db, ioDispatcher = Dispatchers.Unconfined, now = { clock })
        tasks = RoomTasksRepository(db, attachedFiles, ioDispatcher = Dispatchers.Unconfined, now = { clock })
    }

    @After
    fun tearDown() = db.close()

    private suspend fun found(typed: String, limit: Int = 8): FoundNotes = notes.search(SearchWords.of(typed), limit).first()

    /** The titles of the notes that [typed] finds, in order. */
    private suspend fun titles(typed: String): List<String> = found(typed).notes.map { it.header }

    private suspend fun taskTitles(typed: String): Set<String> = tasks.search(SearchWords.of(typed)).first().map { it.title }.toSet()

    private suspend fun eventTitles(typed: String): Set<String> = events.search(SearchWords.of(typed)).first().map { it.title }.toSet()

    /** Saves a note edited one moment after the last one. */
    private suspend fun note(title: String, text: String = ""): Long {
        clock++
        return notes.insert(Note(header = title, content = text, lastOpened = clock))
    }

    @Test
    fun notes_areFoundByTheirTitleAndTheirText_whateverTheCase() = runBlocking {
        note("Groceries", "Milk, eggs and bread")
        note("Book list", "Dune, then The Milkman")
        note("MILK delivery", "Every Tuesday")
        note("Gym", "Three times a week")

        assertEquals(listOf("MILK delivery", "Book list", "Groceries"), titles("milk"))
        assertEquals(listOf("MILK delivery", "Book list", "Groceries"), titles("mILk"))
        assertEquals(listOf("Groceries"), titles("EGGS"))
        assertEquals(emptyList<String>(), titles("butter"))
    }

    @Test
    fun severalWords_allHaveToBeThere_inAnyOrder_inTheTitleOrTheText() = runBlocking {
        note("Groceries", "Milk, eggs and bread")
        note("Bread recipe", "Flour, water, salt")
        note("Milk")

        assertEquals(listOf("Groceries"), titles("bread milk"))
        assertEquals(listOf("Groceries"), titles("eggs groc"))
        assertEquals(listOf("Bread recipe"), titles("salt BREAD"))
        assertEquals(emptyList<String>(), titles("milk salt"))
    }

    @Test
    fun theNotesWithTheWordsInTheirTitle_comeFirst_thenTheLastEdited() = runBlocking {
        val old = note("Budget", "Rent and food")
        note("Trip", "The budget is 900")
        note("Budget for the trip")
        note("Flat", "Rent, and a budget")

        assertEquals(listOf("Budget for the trip", "Budget", "Flat", "Trip"), titles("budget"))

        clock++
        val saved = notes.getNote(old)!!
        notes.update(saved.copy(content = "Rent, food and fun"), from = saved)
        assertEquals(listOf("Budget", "Budget for the trip", "Flat", "Trip"), titles("budget"))
    }

    @Test
    fun lettersWithAccents_areFoundWhateverTheirCase_andAreNotOtherLetters() = runBlocking {
        note("Café Ñandú", "El menú del día")
        note("ÉCOLE", "ΑΘΗΝΑ и МОСКВА")
        note("Cafe", "El menu")

        assertEquals(listOf("Café Ñandú"), titles("café"))
        assertEquals(listOf("Café Ñandú"), titles("CAFÉ ñandÚ"))
        assertEquals(listOf("Café Ñandú"), titles("DÍA menÚ"))
        assertEquals(listOf("ÉCOLE"), titles("école"))
        assertEquals(listOf("ÉCOLE"), titles("αθηνα москва"))
        assertEquals("An accent isn't left out", listOf("Cafe"), titles("cafe"))
    }

    @Test
    fun signs_areLookedForAsTheyAre() = runBlocking {
        note("100% cotton", "a_b c\\d 50*2 why? [x] ^top 'it' \"so\"")
        note("1000 cotton", "axb cd 5002 whyn x top it so")

        listOf("100%", "a_b", "c\\d", "50*2", "why?", "[x]", "^top", "'it'", "\"so\"").forEach { sign ->
            assertEquals(sign, listOf("100% cotton"), titles(sign))
        }
        // With a letter that isn't one of SQLite's A to Z, they go through another kind of pattern.
        note("é100%", "éa_b éc\\d é50*2 éwhy? é[x] é^top é'it' é]-é")
        note("é1000", "éaxb écd é5002 éwhyn éx étop éit")
        listOf("É100%", "Éa_b", "Éc\\d", "É50*2", "Éwhy?", "É[x]", "É^top", "É'it'", "É]-É").forEach { sign ->
            assertEquals(sign, listOf("é100%"), titles(sign))
        }
    }

    @Test
    fun deletedNotes_neverShow_untilTheyComeBack() = runBlocking {
        val trashed = note("Milk, deleted")
        val gone = note("Milk, deleted for good")
        note("Milk")
        notes.moveToTrash(listOf(notes.getNote(trashed)!!))
        notes.delete(notes.getNote(gone)!!)

        assertEquals(FoundNotes(listOf(notes.getNotes().single()), count = 1), found("milk"))

        notes.restore(notes.observeTrash().first().single())
        assertEquals(2, found("milk").count)

        notes.moveToTrash(notes.getNotes())
        notes.emptyTrash()
        assertEquals(FoundNotes(emptyList(), count = 0), found("milk"))
    }

    @Test
    fun aNoteFound_hasEverythingItWasSavedWith() = runBlocking {
        val id = notes.insert(Note(header = "Call", content = "Milk", created = 5, scroll = 3, cursor = 2, audioFile = "a.m4a", attachmentUri = "event:4"))

        assertEquals(notes.getNote(id), found("milk").notes.single())
    }

    @Test
    fun theResults_followEveryChange() = runBlocking {
        val id = note("Groceries", "Eggs")
        val seen = mutableListOf<Int>()
        val results = launch(Dispatchers.Default) { notes.search(SearchWords.of("milk"), limit = 8).take(3).toList().mapTo(seen) { it.count } }

        // Each change waits for the one before it to be seen, as changes close together come as one.
        suspend fun seen(count: Int) = withTimeout(10_000) { while (found("milk").count != count) yield() }
        Thread.sleep(300)
        val saved = notes.getNote(id)!!
        notes.update(saved.copy(content = "Eggs and milk"), from = saved)
        seen(1)
        Thread.sleep(300)
        notes.delete(saved)
        seen(0)
        withTimeout(10_000) { results.join() }

        assertEquals(listOf(0, 1, 0), seen)
    }

    @Test
    fun tasks_areFoundByTheirTitleAndDescription_withTheirLabels_andNotOnceDeleted() = runBlocking {
        val label = tasks.createLabel("Bills", projectUuid = null)
        val bill = tasks.insert(Task(title = "Pay the bill", description = "To the ÉNERGIE company", labelUuids = setOf(label.uuid)))
        tasks.insert(Task(title = "Call mom", description = "About the bill", status = TaskStatus.DONE))
        val deleted = tasks.insert(Task(title = "Old bill"))
        tasks.insert(Task(title = "Buy milk"))
        tasks.moveToTrash(deleted)

        assertEquals(setOf("Pay the bill", "Call mom"), taskTitles("BILL"))
        assertEquals(setOf("Pay the bill"), taskTitles("énergie pay"))
        assertEquals(listOf(tasks.getTask(bill)), tasks.search(SearchWords.of("énergie")).first())
        assertEquals(setOf(label.uuid), tasks.search(SearchWords.of("pay")).first().single().labelUuids)
        assertEquals(emptySet<String>(), taskTitles("old"))
    }

    @Test
    fun events_areFoundByTheirTitleDescriptionAndAddress_andNotOnceDeleted() = runBlocking {
        events.insert(Event(title = "Dentist", description = "Bring the card", date = "2026-12-20", address = "12 Elm Street"))
        events.insert(Event(title = "Team standup", description = "", date = "Every Monday"))
        val deleted = events.insert(Event(title = "Old dentist", description = ""))
        events.moveToTrash(events.getEvents().first { it.id == deleted })

        assertEquals(setOf("Dentist"), eventTitles("dentist"))
        assertEquals(setOf("Dentist"), eventTitles("elm card"))
        assertEquals("One without an address is found too", setOf("Team standup"), eventTitles("STAND"))
        assertEquals(events.getEvents().first { it.title == "Dentist" }, events.search(SearchWords.of("card")).first().single())
    }

    @Test
    fun aHundredWords_canBeLookedForAtOnce() = runBlocking {
        val letters = ('a'..'z').toList() + ('à'..'ö') + ('0'..'9') + ('α'..'ρ') + ('а'..'п')
        note("Letters", letters.joinToString(""))
        note("Some of them", "abc")

        assertTrue("${letters.size} words", letters.size > 90)
        assertEquals(listOf("Letters"), titles(letters.joinToString(" ")))
    }

    /**
     * The test the issue asks for: whether plain LIKE queries are quick enough
     * with 5,000 notes, instead of an index. A phone is slower than the PC
     * that runs this, so what it measures says little by itself: [SearchTest]
     * types with as many notes on an emulator.
     */
    @Test
    fun aWordInsideTheTextOfFiveThousandNotes_isFoundQuickly() = runBlocking {
        val text = "Water the plants, call the bank about the card, then plan the week. ".repeat(20)
        db.withTransaction {
            // Every tenth has the word, deep in its text.
            repeat(5_000) { i -> note("Note $i", if (i % 10 == 0) text + "The Lighthouse, at $i" else text) }
        }
        val words = SearchWords.of("lighthouse")

        var result: FoundNotes? = null
        val millis = measureTimeMillis { result = notes.search(words, limit = 8).first() }

        assertEquals(500, result!!.count)
        assertEquals((0 until 8).map { "Note ${4_990 - it * 10}" }, result!!.notes.map { it.header })
        assertEquals("All of them, when asked", 500, notes.search(words, limit = Int.MAX_VALUE).first().notes.size)
        assertTrue("It took $millis ms", millis < 2_000)
    }
}
