package com.example.multi.data

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.multi.Event
import com.example.multi.TrashedEvent
import com.example.multi.testutil.UUID_V4
import com.example.multi.testutil.row
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.LocalTime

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

    private fun event(title: String, reminderHour: Int? = null, startTime: LocalTime? = null) = Event(
        title = title,
        description = "About $title",
        date = "2026-12-20",
        address = "Main St",
        notificationHour = reminderHour,
        notificationMinute = reminderHour?.let { 30 },
        notificationEnabled = reminderHour != null,
        startTime = startTime,
    )

    private suspend fun trash() = repository.observeTrash().first()

    /** The event's row, with the uuid and updatedAt the models don't have. */
    private suspend fun saved(id: Long) = db.eventDao().getEvent(id)!!

    /** What a deleted event keeps in its row. */
    private fun deletion(id: Long) = db.row("events", id, "uuid", "updatedAt", "deletedAt", "purged")

    /** What a tombstone clears. */
    private fun content(id: Long) = db.row(
        "events", id, "title", "description", "date", "address",
        "notificationHour", "notificationMinute", "notificationEnabled", "startTime",
    )

    private val cleared = mapOf(
        "title" to "", "description" to "", "date" to null, "address" to null,
        "notificationHour" to null, "notificationMinute" to null, "notificationEnabled" to 0L, "startTime" to null,
    )

    @Test
    fun insert_keepsEveryField_andListsEventsInTheOrderAdded() = runBlocking {
        val dentistId = repository.insert(event("Dentist", reminderHour = 9, startTime = LocalTime.of(10, 5)))
        val gymId = repository.insert(event("Gym"))

        val expected = listOf(
            event("Dentist", reminderHour = 9, startTime = LocalTime.of(10, 5)).copy(id = dentistId),
            event("Gym").copy(id = gymId),
        )
        assertEquals(expected, repository.getEvents())
        assertEquals(expected, repository.observeEvents().first())
    }

    @Test
    fun update_savesTheChanges() = runBlocking {
        val id = repository.insert(event("Dentist"))

        repository.update(event("Doctor", reminderHour = 9, startTime = LocalTime.MIDNIGHT).copy(id = id), from = event("Dentist"))

        val saved = repository.getEvents().single()
        assertEquals("Doctor", saved.title)
        assertEquals(LocalTime.of(9, 30) to LocalTime.MIDNIGHT, saved.reminderTime to saved.startTime)

        repository.update(saved.copy(startTime = null), from = saved)
        assertEquals(saved.copy(startTime = null), repository.getEvents().single())
    }

    @Test
    fun update_keepsWhatSyncSavedMeanwhile_whereThePersonChangedNothing() = runBlocking {
        repository.insert(event("Dentist", reminderHour = 9))
        val opened = repository.getEvents().single()
        val synced = opened.copy(date = "2026-12-24", address = "1 Main Street", startTime = LocalTime.of(10, 0))
        repository.update(synced, from = opened) // As sync writes it.

        repository.update(opened.copy(title = "Doctor"), from = opened)

        val saved = repository.getEvents().single()
        assertEquals("Doctor" to "2026-12-24", saved.title to saved.date)
        assertEquals("1 Main Street" to LocalTime.of(9, 30), saved.address to saved.reminderTime)
        assertEquals(LocalTime.of(10, 0), saved.startTime)
    }

    @Test
    fun update_leavesAnEventInTheTrashAsItIs() = runBlocking {
        val id = repository.insert(event("Dentist"))
        repository.moveToTrash(repository.getEvents().single())
        val inTrash = trash()
        clock += day

        repository.update(event("Doctor", reminderHour = 9).copy(id = id), from = event("Dentist"))

        assertEquals(inTrash, trash())
        assertTrue(repository.getEvents().isEmpty())
        assertEquals(100 * day, deletion(id)["updatedAt"])
    }

    @Test
    fun delete_deletesTheEventForGood_withoutPuttingItInTheTrash() = runBlocking {
        val id = repository.insert(event("Dentist", reminderHour = 9, startTime = LocalTime.of(10, 0)))
        val uuid = saved(id).uuid
        clock += day

        repository.delete(event("Dentist").copy(id = id))

        assertTrue(repository.getEvents().isEmpty())
        assertTrue(trash().isEmpty())
        assertEquals(cleared, content(id))
        assertEquals(mapOf("uuid" to uuid, "updatedAt" to clock, "deletedAt" to clock, "purged" to 1L), deletion(id))
    }

    @Test
    fun moveToTrash_marksTheEventDeleted_soOnlyTheTrashShowsIt() = runBlocking {
        val id = repository.insert(event("Dentist", reminderHour = 9, startTime = LocalTime.of(10, 0)))
        val uuid = saved(id).uuid
        clock += day

        repository.moveToTrash(repository.getEvents().single())

        // Not listed, so a reboot doesn't set its reminder again either.
        assertTrue(repository.getEvents().isEmpty())
        assertTrue(repository.observeEvents().first().isEmpty())
        assertEquals(
            listOf(
                TrashedEvent(
                    id = id, title = "Dentist", description = "About Dentist", date = "2026-12-20",
                    address = "Main St", deleted = clock, startTime = LocalTime.of(10, 0),
                )
            ),
            trash(),
        )
        assertEquals(mapOf("uuid" to uuid, "updatedAt" to clock, "deletedAt" to clock, "purged" to 0L), deletion(id))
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
    fun restore_putsTheEventBackWithItsIdTimeAndReminder_andReturnsIt() = runBlocking {
        val id = repository.insert(event("Dentist", reminderHour = 9, startTime = LocalTime.of(10, 0)))
        repository.moveToTrash(repository.getEvents().single())

        val restored = repository.restore(trash().single())

        val expected = event("Dentist", reminderHour = 9, startTime = LocalTime.of(10, 0)).copy(id = id)
        assertEquals(expected, restored)
        assertEquals(listOf(expected), repository.getEvents())
        assertTrue(trash().isEmpty())
    }

    @Test
    fun restore_ofAnEventDeletedForGood_returnsNull_andLeavesItAsItIs() = runBlocking {
        val id = repository.insert(event("Dentist"))
        repository.moveToTrash(repository.getEvents().single())
        val trashed = trash().single()
        repository.deleteForever(trashed)

        assertNull(repository.restore(trashed))
        assertTrue(repository.getEvents().isEmpty())
        assertEquals(1L, deletion(id)["purged"])
    }

    @Test
    fun deleteForever_deletesOnlyThatEvent_leavingATombstoneThatNothingShows() = runBlocking {
        repository.insert(event("Keep"))
        val drop = repository.insert(event("Drop", reminderHour = 9, startTime = LocalTime.of(10, 0)))
        val uuid = saved(drop).uuid
        repository.getEvents().forEach { repository.moveToTrash(it) }
        val deletedAt = clock
        clock += day

        repository.deleteForever(trash().single { it.title == "Drop" })

        assertEquals(listOf("Keep"), trash().map { it.title })
        assertTrue(repository.getEvents().isEmpty())
        assertEquals(cleared, content(drop))
        assertEquals(mapOf("uuid" to uuid, "updatedAt" to clock, "deletedAt" to deletedAt, "purged" to 1L), deletion(drop))
    }

    @Test
    fun emptyTrash_deletesEverythingInTheTrashForGood_butNoEvents() = runBlocking {
        val trashed = repository.insert(event("Trashed"))
        repository.moveToTrash(repository.getEvents().single())
        repository.insert(event("Kept"))
        clock += day

        repository.emptyTrash()

        assertTrue(trash().isEmpty())
        assertEquals(listOf("Kept"), repository.getEvents().map { it.title })
        assertEquals(cleared, content(trashed))
        assertEquals(1L, deletion(trashed)["purged"])
    }

    @Test
    fun purgeExpiredTrash_deletesForGoodOnlyEventsDeletedMoreThan30DaysAgo() = runBlocking {
        repository.insert(event("Old"))
        repository.insert(event("Recent"))
        val (old, recent) = repository.getEvents()
        repository.moveToTrash(old)
        clock += 20 * day
        repository.moveToTrash(recent)
        clock += 11 * day // "Old" has been in the trash for 31 days, "Recent" for 11.

        repository.purgeExpiredTrash()

        assertEquals(listOf("Recent"), trash().map { it.title })
        assertEquals(cleared, content(old.id))
        assertEquals(listOf(clock, 100 * day, 1L), deletion(old.id).let { listOf(it["updatedAt"], it["deletedAt"], it["purged"]) })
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
    fun update_keepsTheUuid_andSetsUpdatedAt_butAReminderIsNoChangeThatSyncs() = runBlocking {
        val id = repository.insert(event("Dentist"))
        val uuid = saved(id).uuid
        clock += day

        repository.update(event("Doctor", reminderHour = 9).copy(id = id), from = event("Dentist"))

        assertEquals(uuid to clock, saved(id).let { it.uuid to it.updatedAt })

        val edited = clock
        clock += day
        val doctor = repository.getEvents().single()
        repository.update(doctor.copy(notificationHour = 10), from = doctor)
        assertEquals(edited to 10, saved(id).let { it.updatedAt to it.notificationHour })

        repository.update(doctor.copy(startTime = LocalTime.of(10, 0)), from = doctor)
        assertEquals("A start time syncs", clock to "10:00", saved(id).let { it.updatedAt to it.startTime })
    }

    @Test
    fun moveToTrash_andRestore_keepTheEventsUuid_andSetUpdatedAt() = runBlocking {
        val id = repository.insert(event("Dentist", reminderHour = 9))
        val uuid = saved(id).uuid

        clock += day
        repository.moveToTrash(repository.getEvents().single())
        assertEquals(listOf(uuid, clock), deletion(id).let { listOf(it["uuid"], it["updatedAt"]) })

        clock += day
        repository.restore(trash().single())
        assertEquals(mapOf("uuid" to uuid, "updatedAt" to clock, "deletedAt" to null, "purged" to 0L), deletion(id))
    }
}
