package com.example.multi.ui.trash

import com.example.multi.Label
import com.example.multi.Project
import com.example.multi.Task
import com.example.multi.TrashedEvent
import com.example.multi.TrashedNote
import com.example.multi.TrashedTask
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** What the Trash (#764) lists, and what it says about it. */
class TrashItemTest {

    private val day = 24L * 60 * 60 * 1000
    private val hour = 60L * 60 * 1000

    private fun note(id: Long, deleted: Long = 0, header: String = "Note $id", content: String = "", recordingSeconds: Long? = null) =
        TrashedNote(id = id, header = header, content = content, created = 0, deleted = deleted, recordingSeconds = recordingSeconds)

    private fun event(id: Long, deleted: Long = 0) =
        TrashedEvent(id = id, title = "Event $id", description = "", date = null, deleted = deleted)

    private fun task(id: Long, deleted: Long = 0) = TrashedTask(Task(id = id, title = "Task $id"), deleted)

    @Test
    fun everyKind_isInOneList_theLastOneDeletedFirst() {
        val items = trashItems(
            notes = listOf(note(1, deleted = 500), note(2, deleted = 100)),
            events = listOf(event(1, deleted = 300)),
            tasks = listOf(task(1, deleted = 400), task(2, deleted = 200)),
        )

        assertEquals(listOf("Note 1", "Task 1", "Event 1", "Task 2", "Note 2"), items.map { it.title })
        assertEquals(listOf(500L, 400L, 300L, 200L, 100L), items.map { it.deleted })
    }

    @Test
    fun itemsOfDifferentKinds_withTheSameId_areToldApart() {
        val items = trashItems(notes = listOf(note(1)), events = listOf(event(1)), tasks = listOf(task(1)))

        assertEquals(listOf(1L, 1L, 1L), items.map { it.id })
        assertEquals(3, items.map { it.key }.toSet().size)
    }

    @Test
    fun aNote_isCalledWhatTheNotesListCallsIt() {
        fun title(note: TrashedNote) = DeletedNote(note).title

        assertEquals("Summer recipes", title(note(1, header = " Summer recipes ", content = "Gazpacho")))
        assertEquals("Gazpacho", title(note(1, header = "", content = "\n  Gazpacho\nPaella")))
        assertEquals("Voice note", title(note(1, header = "", recordingSeconds = 36)))
        assertEquals("Untitled note", title(note(1, header = " ", content = " \n ")))
    }

    @Test
    fun aTask_hasItsProjectAndLabels_withoutThoseThatAreGone() {
        val trip = Project(uuid = "p1", name = "Trip", color = null)
        val bookings = Label(uuid = "l1", name = "Bookings", color = "#0f9488", projectUuid = "p1")
        val other = Label(uuid = "l2", name = "Other", color = "#2563eb")
        fun deleted(task: Task) =
            trashItems(emptyList(), emptyList(), listOf(TrashedTask(task, deleted = 1)), listOf(trip), listOf(bookings, other)).single()

        val hotel = Task(id = 1, title = "Book the hotel", projectUuid = "p1", labelUuids = setOf("l1", "gone"))
        assertEquals(DeletedTask(hotel, deleted = 1, project = trip, labels = listOf(bookings)), deleted(hotel))

        val lost = Task(id = 2, title = "Lost", projectUuid = "gone")
        assertEquals(DeletedTask(lost, deleted = 1), deleted(lost))
        assertNull((deleted(Task(id = 3, title = "Personal")) as DeletedTask).project)
    }

    @Test
    fun theFilter_keepsOneKind_orAllOfThem() {
        val items = trashItems(listOf(note(1), note(2)), listOf(event(3)), emptyList())

        assertEquals(setOf(1L, 2L), items.ofKind(TrashKind.NOTE).map { it.id }.toSet())
        assertEquals(listOf(3L), items.ofKind(TrashKind.EVENT).map { it.id })
        assertEquals(emptyList<TrashItem>(), items.ofKind(TrashKind.TASK))
        assertEquals(items, items.ofKind(null))
    }

    @Test
    fun whatIsInTheTrash_isCountedByKind() {
        assertEquals("1 note", trashItems(listOf(note(1)), emptyList(), emptyList()).counted())
        assertEquals("2 events and 1 task", trashItems(emptyList(), listOf(event(1), event(2)), listOf(task(1))).counted())
        assertEquals(
            "2 notes, 1 event and 2 tasks",
            trashItems(listOf(note(1), note(2)), listOf(event(1)), listOf(task(1), task(2))).counted(),
        )
    }

    @Test
    fun theDaysLeft_goFrom30DownTo1_countingToday() {
        fun daysLeftAfter(time: Long) = daysLeft(deleted = 5 * day, now = 5 * day + time)

        assertEquals(30, daysLeftAfter(0))
        assertEquals(30, daysLeftAfter(hour))
        assertEquals(29, daysLeftAfter(day))
        assertEquals(29, daysLeftAfter(day + hour))
        assertEquals(1, daysLeftAfter(29 * day))
        assertEquals(1, daysLeftAfter(30 * day - hour))
        // It goes the next time the app opens: nothing has "0 days left", or fewer.
        assertEquals(1, daysLeftAfter(31 * day))
        // Another phone's clock can be a little ahead.
        assertEquals(30, daysLeftAfter(-hour))
    }

    @Test
    fun theDaysLeft_sayOneOrMany() {
        assertEquals("1 day left", daysLeftText(1))
        assertEquals("30 days left", daysLeftText(30))
    }
}
