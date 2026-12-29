package com.example.multi.ui.account

import com.example.multi.data.sync.FirstUpload
import com.example.multi.data.sync.ItemCounts
import com.example.multi.data.sync.RefusedItem
import com.example.multi.data.sync.SyncProblem
import com.example.multi.data.sync.SyncStatus
import com.example.multi.data.sync.WaitingItem
import com.example.multi.ui.account.SyncLine.Look
import org.junit.Assert.assertEquals
import org.junit.Test

/** What the account sheet says about sync (#900), and when there's more to read about it. */
class SyncLineTest {

    private val synced = SyncStatus(syncedAt = 5_000L)
    private val lastSynced = "Synced today at 9:41"

    private fun waiting(count: Int) = List(count) { WaitingItem("task", "Task $it") }
    private fun refused(count: Int) = List(count) { RefusedItem("Note $it", "It's too long to sync.") }

    private fun line(sync: SyncStatus, canWrite: Boolean = true, isPhoneFull: Boolean = false) =
        syncLine(sync, canWrite, isPhoneFull, lastSynced.takeIf { sync.syncedAt != null })

    @Test
    fun upToDate_whenEverythingIsInBothPlaces() {
        assertEquals(SyncLine(Look.DONE, "Up to date", "Same on this phone and on the web"), line(synced))
        assertEquals(line(synced), line(synced.copy(firstUpload = FirstUpload.Done(7))))
    }

    @Test
    fun syncing_whileItDoes_andWhenItWillInAMoment() {
        val syncing = SyncLine(Look.RUNNING, "Syncing…")
        assertEquals(syncing, line(synced.copy(running = true)))
        assertEquals("What just changed goes in a few seconds", syncing, line(synced.copy(waiting = waiting(2))))
        assertEquals("The first sync of all hasn't been yet", syncing, line(SyncStatus()))
        assertEquals("It tries again", syncing, line(synced.copy(running = true, problem = SyncProblem.Unreachable, waiting = waiting(2))))
    }

    @Test
    fun offline_saysHowManyChangesWait_andOpensThem() {
        val offline = synced.copy(problem = SyncProblem.Unreachable)
        assertEquals(SyncLine(Look.OFFLINE, "Offline", lastSynced, opensPage = true), line(offline))
        assertEquals(SyncLine(Look.OFFLINE, "Offline", opensPage = true), line(offline.copy(syncedAt = null)))
        val safe = "Safe on this phone until you're online"
        assertEquals(SyncLine(Look.OFFLINE, "Offline: 1 change waiting", safe, opensPage = true), line(offline.copy(waiting = waiting(1))))
        assertEquals(SyncLine(Look.OFFLINE, "Offline: 3 changes waiting", safe, opensPage = true), line(offline.copy(waiting = waiting(3))))
    }

    @Test
    fun anotherProblem_isNotCalledOffline() {
        val busy = synced.copy(problem = SyncProblem.Busy)
        assertEquals(SyncLine(Look.PROBLEM, "Couldn't sync", lastSynced, opensPage = true), line(busy))
        assertEquals(
            SyncLine(Look.PROBLEM, "Couldn't sync: 3 changes waiting", "Safe on this phone", opensPage = true),
            line(busy.copy(waiting = waiting(3))),
        )
        assertEquals(
            SyncLine(Look.PROBLEM, "Not syncing", "This AI Multi doesn't sync with the app yet", opensPage = true),
            line(SyncStatus(problem = SyncProblem.Unavailable)),
        )
    }

    @Test
    fun whatWasntAccepted_isCounted_onceNothingElseIsWrong() {
        val here = "Only on this phone"
        assertEquals(SyncLine(Look.PROBLEM, "1 change wasn't accepted", here, opensPage = true), line(synced.copy(refused = refused(1))))
        assertEquals(SyncLine(Look.PROBLEM, "2 changes weren't accepted", here, opensPage = true), line(synced.copy(refused = refused(2))))
        assertEquals("Offline", line(synced.copy(refused = refused(2), problem = SyncProblem.Unreachable)).title)
    }

    @Test
    fun whatTheAppMayOnlySee_neverWaits() {
        val onlySees = synced.copy(waiting = waiting(2))
        assertEquals(
            SyncLine(Look.DONE, "Up to date", "What you change here stays on this phone", opensPage = true),
            line(onlySees, canWrite = false),
        )
        assertEquals("Offline", line(onlySees.copy(problem = SyncProblem.Unreachable), canWrite = false).title)
    }

    @Test
    fun whatThePersonCanDoSomethingAbout_isUnderUpToDate() {
        assertEquals(
            SyncLine(Look.DONE, "Up to date", "This phone is almost full, so new files don't come", opensPage = true),
            line(synced, isPhoneFull = true),
        )
        val offered = synced.copy(firstUpload = FirstUpload.Offered(ItemCounts(notes = 212, events = 40, tasks = 18)))
        assertEquals(
            SyncLine(Look.DONE, "Up to date", "212 notes, 40 events and 18 tasks are only on this phone", opensPage = true),
            line(offered),
        )
        assertEquals("1 note is only on this phone", line(synced.copy(firstUpload = FirstUpload.Offered(ItemCounts(notes = 1)))).detail)
    }

    @Test
    fun theFirstUpload_saysHowFarItIs_andWaitsLikeAnyChange() {
        val started = synced.copy(firstUpload = FirstUpload.Started(ItemCounts(notes = 170), total = 270))
        val uploading = SyncLine(Look.RUNNING, "Syncing…", "100 of 270 uploaded", opensPage = true)
        assertEquals(uploading, line(started.copy(running = true)))
        assertEquals(uploading, line(started))
        assertEquals("Offline: 171 changes waiting", line(started.copy(problem = SyncProblem.Unreachable, waiting = waiting(1))).title)
    }

    @Test
    fun aWaitingChange_saysWhatHappened() {
        val task = WaitingItem("task", "Water the plants")
        assertEquals("Changed task", task.whatHappened())
        assertEquals("New task", task.copy(isNew = true).whatHappened())
        assertEquals("Deleted event", WaitingItem("event", "", isDeleted = true).whatHappened())
    }
}
