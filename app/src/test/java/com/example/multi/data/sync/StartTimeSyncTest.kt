package com.example.multi.data.sync

import com.example.multi.Event
import com.example.multi.testutil.FakeSyncServer
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.LocalTime

/**
 * When events start (#769): AI Multi's times always arrive, and the phone's go
 * to an AI Multi that takes them. One from before goes on with its own, and the
 * phone keeps the ones set here until AI Multi does.
 */
@RunWith(RobolectricTestRunner::class)
class StartTimeSyncTest {

    private val server = FakeSyncServer()
    private val phones = SyncedPhones(server)
    private val phone = phones.add()

    @After
    fun tearDown() = phones.close()

    /** The fields of each change that the phone has sent, in order. */
    private fun sent(): List<Set<String>> = server.syncs.map { it.getJSONArray("changes") }
        .flatMap { changes -> (0 until changes.length()).map { changes.getJSONObject(it) } }
        .map { it.getJSONObject("fields").keys().asSequence().toSet() }

    private suspend fun add(title: String, startTime: LocalTime?): Long =
        phone.events.insert(Event(title = title, description = "", date = "2026-12-21", startTime = startTime))

    private suspend fun startTime(title: String): LocalTime? = phone.event(title).startTime
    private suspend fun setTime(title: String, time: LocalTime?) = phone.edit(phone.event(title)) { copy(startTime = time) }
    private fun onAiMulti(id: Long) = checkNotNull(server.item("event", phone.uuid("events", id)))

    @Test
    fun aTimeOnAiMulti_arrives_changes_andGoes() = runBlocking {
        for (time in listOf("09:05", "16:30", null)) {
            server.put("event", "e1", "title" to "Dentist", "startTime" to time)
            phone.sync.sync()
            assertEquals(time, startTime("Dentist")?.toString())
        }
        assertNull(phone.problem())
        assertEquals("The phone changed nothing", emptyList<Set<String>>(), sent())
    }

    @Test
    fun aTimeSetOnThePhone_goesToAiMulti_andSoDoesChangingOrClearingIt() = runBlocking {
        server.knows += FakeSyncServer.START_TIMES
        phone.sync.sync()
        val id = add("Dentist", LocalTime.of(16, 30))
        phone.sync.sync()
        assertEquals("16:30", onAiMulti(id)["startTime"])

        for (time in listOf(LocalTime.MIDNIGHT, null)) {
            setTime("Dentist", time)
            phone.sync.sync()
            assertEquals(time?.toString(), onAiMulti(id)["startTime"])
            assertEquals("Only the time goes", setOf("startTime"), sent().last())
        }
        assertNull(phone.problem())
    }

    @Test
    fun aTimeChangedOnBothSides_isTheLaterOne() = runBlocking {
        server.knows += FakeSyncServer.START_TIMES
        server.put("event", "e1", "title" to "Dentist", "startTime" to "09:00")
        server.put("event", "e2", "title" to "Lunch", "startTime" to "13:00")
        phone.sync.sync()
        setTime("Dentist", LocalTime.of(10, 0))
        server.put("event", "e1", "startTime" to "11:00")
        server.put("event", "e2", "startTime" to "14:00")
        setTime("Lunch", null)

        phone.sync.sync()

        assertEquals(LocalTime.of(11, 0) to null, startTime("Dentist") to startTime("Lunch"))
        assertEquals("11:00" to null, server.item("event", "e1")!!["startTime"] to server.item("event", "e2")!!["startTime"])
    }

    // An AI Multi that says its own times, but doesn't take the phone's yet.

    @Test
    fun anAiMultiFromBefore_goesOnWithItsOwnTimes_andThePhoneKeepsTheOnesSetHere() = runBlocking {
        server.put("event", "e1", "title" to "Dentist", "startTime" to "09:00")
        phone.sync.sync()
        setTime("Dentist", LocalTime.of(10, 0))
        phone.sync.onLeave()
        phone.settle()
        assertEquals("It isn't worth a request", 1, server.syncs.size)

        val yoga = add("Yoga", LocalTime.of(18, 15))
        phone.sync.sync()

        assertEquals(listOf(setOf("title", "description", "location", "date")), sent())
        assertEquals("09:00" to null, server.item("event", "e1")!!["startTime"] to onAiMulti(yoga)["startTime"])
        assertEquals(LocalTime.of(10, 0) to LocalTime.of(18, 15), startTime("Dentist") to startTime("Yoga"))

        server.put("event", "e1", "title" to "Dr. Lee")
        phone.sync.sync()
        assertEquals("AI Multi's time didn't change", LocalTime.of(10, 0), startTime("Dr. Lee"))
        server.put("event", "e1", "startTime" to "11:00")
        phone.sync.sync()
        assertEquals("Now it did", LocalTime.of(11, 0), startTime("Dr. Lee"))
        assertEquals("None of that is anything to send", 1, sent().size)
    }

    @Test
    fun anEventDeletedOnAiMulti_goesHereToo_whateverItsTimeIsHere() = runBlocking {
        server.put("event", "e1", "title" to "Dentist", "startTime" to "09:00")
        server.put("event", "e2", "title" to "Lunch")
        phone.sync.sync()
        setTime("Dentist", LocalTime.of(10, 0))
        setTime("Lunch", LocalTime.of(13, 0))
        phone.sync.sync()

        server.trash("event", "e1")
        server.purge("event", "e2")
        phone.sync.sync()

        assertEquals(emptyList<Event>(), phone.events.getEvents())
        assertEquals(setOf("Dentist", "Lunch"), phone.events.observeTrash().first().map { it.title }.toSet())
        assertNotNull(server.item("event", "e1")!!.deletedAt)
        assertNull(server.item("event", "e2"))
        assertEquals("Its time doesn't bring it back", emptyList<Set<String>>(), sent())

        server.restore("event", "e1")
        phone.sync.sync()
        assertEquals(LocalTime.of(10, 0), startTime("Dentist"))
    }

    @Test
    fun onceAiMultiTakesTimes_theOnesSetBeforeGoUp() = goUpOnce(cursorExpires = false)

    /** AI Multi's cursors say what the phone knows too, so they stop working once it knows more. */
    @Test
    fun onceAiMultiTakesTimes_theOnesSetBeforeGoUp_alsoWhenThePhoneHasToReadEverythingAgain() = goUpOnce(cursorExpires = true)

    private fun goUpOnce(cursorExpires: Boolean) = runBlocking {
        server.put("event", "e1", "title" to "Dentist", "startTime" to "09:00")
        server.put("event", "e2", "title" to "Holiday")
        phone.sync.sync()
        setTime("Dentist", LocalTime.of(10, 0))
        val yoga = add("Yoga", LocalTime.of(18, 15))
        phone.sync.sync()
        val before = sent().size

        server.knows += FakeSyncServer.START_TIMES
        if (cursorExpires) server.forgetOldChanges()
        phone.sync.sync()

        assertNull(phone.problem())
        assertEquals("Nothing else of them goes", setOf(setOf("startTime")), sent().drop(before).toSet())
        assertEquals("10:00" to "18:15", server.item("event", "e1")!!["startTime"] to onAiMulti(yoga)["startTime"])
        assertEquals(LocalTime.of(10, 0) to LocalTime.of(18, 15), startTime("Dentist") to startTime("Yoga"))

        val requests = server.syncs.size
        val changes = sent().size
        phone.sync.sync()
        assertEquals("That was all", listOf(requests + 1, changes), listOf(server.syncs.size, sent().size))
    }
}
