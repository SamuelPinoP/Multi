package com.example.multi.ui.search

import com.example.multi.Event
import com.example.multi.Note
import com.example.multi.Project
import com.example.multi.Task
import com.example.multi.TaskPriority
import com.example.multi.TaskStatus
import com.example.multi.WeeklyGoal
import com.example.multi.data.FoundNotes
import com.example.multi.data.SearchWords
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.util.Locale

/** What Search shows of the items it found (#765): their order, their excerpts and their words. Today is Wednesday, December 9, 2026. */
class SearchResultsTest {

    private val today = LocalDate.of(2026, 12, 9)
    private val now = today.atTime(12, 0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
    private val day = 24 * 60 * 60 * 1000L

    private fun words(typed: String) = SearchWords.of(typed)

    private fun titles(group: SearchGroup) = group.results.map { it.title }

    // Their order

    @Test
    fun tasksWithTheWordsInTheirTitle_comeFirst_eachPartInTheListsOrder() {
        val tasks = listOf(
            Task(id = 1, title = "Call mom", description = "About the bill", dueDate = today.minusDays(3)),
            Task(id = 2, title = "Bill, done", status = TaskStatus.DONE, completedAt = now),
            Task(id = 3, title = "Pay the bill", dueDate = today.plusDays(1)),
            Task(id = 4, title = "Bill the client", dueDate = today, priority = TaskPriority.LOW),
            Task(id = 5, title = "Urgent bill", dueDate = today, priority = TaskPriority.URGENT),
        )

        val group = taskGroup(tasks, emptyList(), words("bill"), today, limit = 10)

        assertEquals(listOf("Urgent bill", "Bill the client", "Pay the bill", "Bill, done", "Call mom"), titles(group))
    }

    @Test
    fun events_goFromTheNextOneOn_thenBackFromTheLast_thenTheOnesWithoutADay() {
        val events = listOf(
            Event(id = 1, title = "Gym, someday", description = ""),
            Event(id = 2, title = "Gym last week", description = "", date = "2026-12-02"),
            Event(id = 3, title = "Gym yesterday", description = "", date = "2026-12-08"),
            Event(id = 4, title = "Gym next month", description = "", date = "2027-01-09"),
            Event(id = 5, title = "Gym", description = "", date = "Every Friday"),
            Event(id = 6, title = "Gym today", description = "", date = "2026-12-09"),
            Event(id = 7, title = "Dinner", description = "After the gym", date = "2026-12-09"),
        )

        val group = eventGroup(events, words("gym"), today, limit = 10)

        assertEquals(
            listOf("Gym today", "Gym", "Gym next month", "Gym yesterday", "Gym last week", "Gym, someday", "Dinner"),
            titles(group),
        )
    }

    @Test
    fun eventsOnOneDay_goByTheirStartTime_afterTheOnesThatLastAllOfIt() {
        fun gym(id: Long, startTime: LocalTime?, date: String? = "2026-12-11") =
            Event(id = id, title = "Gym $id", description = "", date = date, startTime = startTime)
        val events = listOf(
            gym(1, LocalTime.of(18, 0)), gym(2, null), gym(3, LocalTime.of(7, 30), date = "Every Friday"), gym(4, null),
            gym(5, LocalTime.of(6, 0), date = "2026-12-12"),
        )

        assertEquals(listOf("Gym 2", "Gym 4", "Gym 3", "Gym 1", "Gym 5"), titles(eventGroup(events, words("gym"), today, limit = 10)))
    }

    @Test
    fun goals_areFoundByTheirNameAndByWhyTheyMatter_theirNameFirst() {
        val goals = listOf(
            WeeklyGoal(id = 1, header = "Read", frequency = 3, weekNumber = 50, dayStates = "C-C----"),
            WeeklyGoal(id = 2, header = "Gym", frequency = 4, weekNumber = 50),
            WeeklyGoal(id = 3, header = "Read the news", frequency = 2, weekNumber = 49, dayStates = "CCCCCCC"),
            WeeklyGoal(id = 4, header = "Sleep", frequency = 7, weekNumber = 50),
        )
        val descriptions = mapOf(2L to "To READ less about running, and run", 4L to "To rest")

        val group = goalGroup(goals, { descriptions[it].orEmpty() }, words("read"), today, limit = 10)

        assertEquals(listOf("Read", "Read the news", "Gym"), titles(group))
        assertEquals(listOf(null, null, "To READ less about running, and run"), group.results.map { it.excerpt })
        assertEquals("A goal from another week has no days done yet", listOf(2, 0, 0), group.results.map { (it as GoalResult).daysDone })
        assertEquals("To READ less about running, and run", (group.results.last() as GoalResult).description)
    }

    @Test
    fun onlyTheFirstFew_areListed_andAllAreCounted() {
        val tasks = List(7) { Task(id = it + 1L, title = "Bill $it", createdAt = it.toLong()) }
        val events = List(7) { Event(id = it + 1L, title = "Bill $it", description = "") }
        val goals = List(7) { WeeklyGoal(id = it + 1L, header = "Bill $it", frequency = 1) }

        listOf(
            taskGroup(tasks, emptyList(), words("bill"), today, limit = 2),
            eventGroup(events, words("bill"), today, limit = 2),
            goalGroup(goals, { "" }, words("bill"), today, limit = 2),
        ).forEach { group ->
            assertEquals(listOf("Bill 0", "Bill 1"), titles(group))
            assertEquals(7, group.count)
        }
    }

    @Test
    fun aTask_hasItsProject() {
        val home = Project(uuid = "home", name = "Home", color = null)
        val tasks = listOf(Task(id = 1, title = "Bill", projectUuid = "home"), Task(id = 2, title = "Other bill", projectUuid = "gone"))

        val group = taskGroup(tasks, listOf(home), words("bill"), today, limit = 5)

        assertEquals(setOf(home, null), group.results.map { (it as TaskResult).project }.toSet())
    }

    @Test
    fun aNote_isCalledAsInTheNotesList_andAFileOpensAsOne() {
        val notes = listOf(
            Note(id = 1, header = "Groceries", content = "Milk", updatedAt = 5),
            Note(id = 2, header = " ", content = "\n Milk and eggs\nBread"),
            Note(id = 3, content = "", audioFile = "milk.m4a"),
            Note(id = 4, header = "milk.pdf", content = "", attachmentUri = "content://files/4"),
            Note(id = 5, header = "Milkman", content = "", attachmentUri = "event:4"),
        )

        val group = noteGroup(FoundNotes(notes, count = 30), words("milk"))

        assertEquals(listOf("Groceries", "Milk and eggs", "Voice note", "milk.pdf", "Milkman"), titles(group))
        assertEquals(30, group.count)
        val results = group.results.map { it as NoteResult }
        assertEquals(listOf(5L, 0L, 0L, 0L, 0L), results.map { it.edited })
        assertEquals(listOf(false, false, true, false, false), results.map { it.isAudio })
        assertEquals(listOf(null, null, null, "content://files/4", null), results.map { it.fileUri })
    }

    // The part of the text with the words

    @Test
    fun anExcerpt_showsTheWordsThatTheTitleDoesnt() {
        assertNull("The title says it", excerpt("Milk and more milk", words("milk"), "Buy MILK"))
        assertNull("The address says the rest", excerpt("", words("dentist elm"), "Dentist", "12 Elm Street"))
        assertEquals("Milk, eggs and bread", excerpt("Milk, eggs and bread", words("milk"), "Groceries"))
        assertEquals("For the word that isn't in the title", "Eggs. Milk", excerpt("Eggs. Milk", words("groceries milk"), "Groceries"))
    }

    @Test
    fun anExcerpt_isOneLineAroundTheWord_fromTheStartOfAnotherOne() {
        val text = "Monday: water the plants.\n\nTuesday:  call the bank about the card.\nWednesday: buy a lighthouse. " + "Rest. ".repeat(60)

        val found = excerpt(text, words("lighthouse"), "Plan")!!

        assertTrue(found, found.startsWith("…the card. Wednesday: buy a lighthouse. Rest. Rest."))
        assertTrue(found, found.endsWith("…"))
        assertTrue("${found.length} characters", found.length in 120..170)
    }

    @Test
    fun anExcerptFromTheStartOrToTheEnd_isntCutThere() {
        assertEquals("Milk " + "and eggs ".repeat(3).trim(), excerpt("Milk " + "and eggs ".repeat(3), words("milk")))
        assertEquals("…of a long list of what to buy: milk", excerpt("Here is the start of a long list of what to buy: milk\n\n", words("milk")))
    }

    @Test
    fun anExcerpt_neverCutsACharacterInTwo() {
        // Each emoji is two chars, and the word is after an odd number of them or an even one.
        listOf("\uD83D\uDE00".repeat(100), "a" + "\uD83D\uDE00".repeat(100)).forEach { before ->
            val found = excerpt(before + "milk" + before, words("milk"))!!
            val inside = found.trim('…')
            assertTrue(found, inside.first().isHighSurrogate() && inside.last().isLowSurrogate())
            assertTrue(found, "milk" in found)
        }
    }

    @Test
    fun aWordFarInALongTitle_isInTheExcerptToo() {
        val line = "A note without a title, with one long paragraph as its first line, which the row can only show the start of, says lighthouse here."
        val group = noteGroup(FoundNotes(listOf(Note(id = 1, content = line)), count = 1), words("lighthouse"))

        assertEquals("…only show the start of, says lighthouse here.", group.results.single().excerpt)
    }

    @Test
    fun theExcerptOfANoteWithoutATitle_isWhatComesAfterItsFirstLine() {
        val note = Note(id = 1, content = "Groceries\nMilk and eggs")

        val result = noteGroup(FoundNotes(listOf(note), count = 1), words("groceries eggs")).results.single()

        assertEquals("Groceries" to "Milk and eggs", result.title to result.excerpt)
    }

    // What they say

    private fun found(count: Int, vararg failed: SearchKind, typed: String) = SearchUiState(
        today = today,
        now = now,
        words = words(typed),
        groups = if (count == 0) emptyList() else listOf(SearchGroup(SearchKind.TASKS, emptyList(), count)),
        failed = failed.toList(),
    )

    @Test
    fun theLineOverTheResults_countsThem_andSaysWhatCouldntBeSearched() {
        fun summary(count: Int, vararg failed: SearchKind, typed: String = "milk") = resultsSummary(found(count, *failed, typed = typed))

        assertEquals("", summary(0, typed = ""))
        assertEquals("No results", summary(0))
        assertEquals("1 result", summary(1))
        assertEquals("12 results", summary(12))
        assertEquals("12 results · Couldn't search your notes", summary(12, SearchKind.NOTES))
        assertEquals(
            "It doesn't say there are none",
            "Couldn't search your events, notes and goals",
            summary(0, SearchKind.EVENTS, SearchKind.NOTES, SearchKind.GOALS),
        )
    }

    /** So that it changes, and TalkBack says it, also when other words are in as many items. */
    @Test
    fun talkBack_saysHowManyThereAre_withTheWords() {
        fun spoken(count: Int, vararg failed: SearchKind, typed: String = " oat  milk") = spokenSummary(found(count, *failed, typed = typed))

        assertEquals("", spoken(0, typed = ""))
        assertEquals("No results for oat milk", spoken(0))
        assertEquals("12 results for oat milk", spoken(12))
        assertEquals("1 result for oat milk. Couldn't search your notes", spoken(1, SearchKind.NOTES))
        assertEquals("Couldn't search your notes", spoken(0, SearchKind.NOTES))
    }

    @Test
    fun eachKind_hasItsOwnDetails() {
        fun event(date: String?, address: String? = null) = EventResult(Event(id = 1, title = "Gym", description = "", date = date, address = address), null)
        fun note(edited: Long, isAudio: Boolean = false, fileUri: String? = null) = NoteResult(1, "Gym", edited, isAudio, fileUri, null)
        fun details(result: SearchResult) = resultDetails(result, today, now, Locale.US)

        assertEquals("Tomorrow · 2 Elm St", details(event("2026-12-10", "2 Elm St")))
        assertEquals("Fri, Dec 18", details(event("2026-12-18", " ")))
        assertEquals("Every Monday and Friday", details(event("Every Monday and Friday")))
        assertEquals("No date", details(event(null)))
        assertEquals("Edited yesterday", details(note(now - day)))
        assertEquals("Edited today · Voice note", details(note(now - 3_600_000, isAudio = true)))
        assertEquals("File", details(note(0, fileUri = "content://files/4")))
        assertEquals("2 of 3 days done", details(GoalResult(WeeklyGoal(id = 1, header = "Gym", frequency = 3), "", daysDone = 2, excerpt = null)))
    }

    @Test
    fun talkBack_saysTheTitle_theDetailsInWords_andTheExcerpt() {
        fun spoken(result: SearchResult) = resultDescription(result, today, now, Locale.US)

        assertEquals(
            "Pay the bill, overdue, due yesterday, high priority, in progress, in Home. To the energy company",
            spoken(
                TaskResult(
                    Task(id = 1, title = "Pay the bill", dueDate = today.minusDays(1), priority = TaskPriority.HIGH, status = TaskStatus.IN_PROGRESS),
                    Project(uuid = "home", name = "Home", color = null),
                    excerpt = "To the energy company",
                ),
            ),
        )
        assertEquals(
            "Dentist, Friday, December 18, at 2 Elm St",
            spoken(EventResult(Event(id = 1, title = "Dentist", description = "", date = "2026-12-18", address = "2 Elm St"), null)),
        )
        assertEquals("Gym, every Monday", spoken(EventResult(Event(id = 1, title = "Gym", description = "", date = "Every Monday"), null)))
        assertEquals("Gym, today", spoken(EventResult(Event(id = 1, title = "Gym", description = "", date = "2026-12-09"), null)))
        assertEquals("Gym, no date", spoken(EventResult(Event(id = 1, title = "Gym", description = ""), null)))
        assertEquals(
            "The marks of where it's cut aren't said",
            "Groceries, edited yesterday. eggs, milk",
            spoken(NoteResult(1, "Groceries", now - day, isAudio = false, fileUri = null, excerpt = "…eggs, milk…")),
        )
        assertEquals("Call, voice note", spoken(NoteResult(1, "Call", 0, isAudio = true, fileUri = null, excerpt = null)))
        assertEquals("bill.pdf, file", spoken(NoteResult(1, "bill.pdf", 0, isAudio = false, fileUri = "content://4", excerpt = null)))
        assertEquals(
            "Read, 4 of 3 days done, 1 over the target",
            spoken(GoalResult(WeeklyGoal(id = 1, header = "Read", frequency = 3), "", daysDone = 4, excerpt = null)),
        )
    }
}
