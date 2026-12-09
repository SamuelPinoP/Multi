package com.example.multi.data

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.multi.Event
import com.example.multi.testutil.UUID_V4
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class RoomEventsRepositoryTest {

    private lateinit var db: EventDatabase
    private lateinit var repository: RoomEventsRepository
    private val day = 24L * 60 * 60 * 1000
    private var clock = 100 * day

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, EventDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        repository = RoomEventsRepository(
            database = db,
            ioDispatcher = Dispatchers.Unconfined,
            now = { clock },
        )
    }

    @After
    fun tearDown() = db.close()

    private fun event(title: String, reminderHour: Int? = null) = Event(
        title = title,
        description = "About $title",
        date = "2026-12-20",
        address = "Main St",
        notificationHour = reminderHour,
        notificationMinute = reminderHour?.let { 30 },
        notificationEnabled = reminderHour != null,
    )

    private suspend fun trash() = repository.observeTrash().first()

    /** The event's row, with the uuid and updatedAt the models don't have. */
    private suspend fun saved(id: Long) = db.eventDao().getEvent(id)!!

    @Test
    fun insert_keepsEveryField_andListsEventsInTheOrderAdded() = runBlocking {
        val dentistId = repository.insert(event("Dentist", reminderHour = 9))
        val gymId = repository.insert(event("Gym"))

        val expected = listOf(
            event("Dentist", reminderHour = 9).copy(id = dentistId),
            event("Gym").copy(id = gymId),
        )
        assertEquals(expected, repository.getEvents())
        assertEquals(expected, repository.observeEvents().first())
    }

    @Test
    fun update_savesTheChanges() = runBlocking {
        val id = repository.insert(event("Dentist"))

        repository.update(event("Doctor", reminderHour = 9).copy(id = id))

        val saved = repository.getEvents().single()
        assertEquals("Doctor", saved.title)
        assertEquals("09:30", saved.getFormattedNotificationTime())
    }

    @Test
    fun delete_removesTheEvent_withoutPuttingItInTheTrash() = runBlocking {
        val id = repository.insert(event("Dentist"))

        repository.delete(event("Dentist").copy(id = id))

        assertTrue(repository.getEvents().isEmpty())
        assertTrue(trash().isEmpty())
    }

    @Test
    fun moveToTrash_copiesTheEventWithTheTimeItWasDeleted_andRemovesIt() = runBlocking {
        repository.insert(event("Dentist", reminderHour = 9))

        repository.moveToTrash(repository.getEvents().single())

        assertTrue(repository.getEvents().isEmpty())
        val trashed = trash().single()
        assertEquals("Dentist", trashed.title)
        assertEquals("About Dentist", trashed.description)
        assertEquals("2026-12-20", trashed.date)
        assertEquals("Main St", trashed.address)
        assertEquals(clock, trashed.deleted)
    }

    @Test
    fun observeTrash_listsTheMostRecentlyDeletedFirst() = runBlocking {
        repository.insert(event("Older"))
        repository.insert(event("Newer"))
        val (older, newer) = repository.getEvents()

        repository.moveToTrash(older)
        clock += day
        repository.moveToTrash(newer)

        assertEquals(listOf("Newer", "Older"), trash().map { it.title })
    }

    @Test
    fun restore_putsTheEventBackWithoutItsReminder_andTakesItOutOfTheTrash() = runBlocking {
        repository.insert(event("Dentist", reminderHour = 9))
        repository.moveToTrash(repository.getEvents().single())

        val id = repository.restore(trash().single())

        assertEquals(listOf(event("Dentist").copy(id = id)), repository.getEvents())
        assertTrue(trash().isEmpty())
    }

    @Test
    fun deleteForever_removesOnlyThatEvent() = runBlocking {
        repository.insert(event("Keep"))
        repository.insert(event("Drop"))
        repository.getEvents().forEach { repository.moveToTrash(it) }

        repository.deleteForever(trash().single { it.title == "Drop" })

        assertEquals(listOf("Keep"), trash().map { it.title })
        assertTrue(repository.getEvents().isEmpty())
    }

    @Test
    fun emptyTrash_removesEverythingInTheTrash_butNoEvents() = runBlocking {
        repository.insert(event("Trashed"))
        repository.moveToTrash(repository.getEvents().single())
        repository.insert(event("Kept"))

        repository.emptyTrash()

        assertTrue(trash().isEmpty())
        assertEquals(listOf("Kept"), repository.getEvents().map { it.title })
    }

    @Test
    fun purgeExpiredTrash_removesOnlyEventsDeletedMoreThan30DaysAgo() = runBlocking {
        repository.insert(event("Old"))
        repository.insert(event("Recent"))
        val (old, recent) = repository.getEvents()
        repository.moveToTrash(old)
        clock += 20 * day
        repository.moveToTrash(recent)
        clock += 11 * day // "Old" has been in the trash for 31 days, "Recent" for 11.

        repository.purgeExpiredTrash()

        assertEquals(listOf("Recent"), trash().map { it.title })
    }

    @Test
    fun insert_givesEachEventItsOwnUuid_andTheTimeItWasSaved() = runBlocking {
        val first = repository.insert(event("Dentist"))
        clock += day
        val second = repository.insert(event("Gym"))

        val (a, b) = listOf(saved(first), saved(second))
        assertTrue(a.uuid, UUID_V4.matches(a.uuid))
        assertTrue(b.uuid, UUID_V4.matches(b.uuid))
        assertNotEquals(a.uuid, b.uuid)
        assertEquals(listOf(100 * day, 101 * day), listOf(a.updatedAt, b.updatedAt))
    }

    @Test
    fun update_keepsTheUuid_andSetsUpdatedAt() = runBlocking {
        val id = repository.insert(event("Dentist"))
        val uuid = saved(id).uuid
        clock += day

        repository.update(event("Doctor", reminderHour = 9).copy(id = id))

        assertEquals(uuid to clock, saved(id).let { it.uuid to it.updatedAt })
    }

    @Test
    fun moveToTrash_andRestore_keepTheEventsUuid_andSetUpdatedAt() = runBlocking {
        val id = repository.insert(event("Dentist", reminderHour = 9))
        val uuid = saved(id).uuid

        clock += day
        repository.moveToTrash(repository.getEvents().single())
        val trashed = db.trashedEventDao().getEvents().single()
        assertEquals(uuid to clock, trashed.uuid to trashed.updatedAt)

        clock += day
        val restoredId = repository.restore(trash().single())
        assertEquals(uuid to clock, saved(restoredId).let { it.uuid to it.updatedAt })
    }
}
