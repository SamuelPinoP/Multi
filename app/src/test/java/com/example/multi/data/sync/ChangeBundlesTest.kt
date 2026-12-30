package com.example.multi.data.sync

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * When what changes while the app is open goes to AI Multi, by a clock that
 * the test moves on. All times are in milliseconds since the app was opened.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class ChangeBundlesTest {

    private val changes = MutableSharedFlow<Unit>()

    /** When each request went out, and when it was over. */
    private val started = mutableListOf<Long>()
    private val ended = mutableListOf<Long>()

    /** When it said that something changed. */
    private val told = mutableListOf<Long>()

    /** The app is opened. Each request then takes [answerMs]. */
    private fun TestScope.open(bundles: ChangeBundles = ChangeBundles(backgroundScope), answerMs: Long = 500): ChangeBundles {
        bundles.start(changes, onChange = { told += currentTime }) {
            started += currentTime
            backgroundScope.launch {
                delay(answerMs)
                ended += currentTime
            }
        }
        runCurrent()
        return bundles
    }

    private fun TestScope.goTo(time: Long) {
        advanceTimeBy(time - currentTime)
        runCurrent()
    }

    private suspend fun TestScope.changeAt(vararg times: Long) = times.forEach { time ->
        goTo(time)
        changes.emit(Unit)
        runCurrent()
    }

    @Test
    fun withoutAChange_nothingGoesOut() = runTest {
        open()
        goTo(DAY)
        assertEquals(emptyList<Long>(), started)
    }

    @Test
    fun aChange_goesOutOnce_threeSecondsLater() = runTest {
        open()
        changeAt(1_000)
        goTo(3_999)
        assertEquals(emptyList<Long>(), started)
        goTo(4_000)
        assertEquals(listOf(4_000L), started)

        // Whatever became of the request, only another change leads to the next one.
        goTo(DAY)
        assertEquals(listOf(4_000L), started)
    }

    @Test
    fun changesCloseTogether_goOutTogether_threeSecondsAfterTheLast() = runTest {
        open()
        changeAt(0, 1_000, 3_500, 6_499, 9_000)
        goTo(DAY)
        assertEquals(listOf(12_000L), started)
        assertEquals("Each is heard of at once", listOf(0L, 1_000L, 3_500L, 6_499L, 9_000L), told)
    }

    @Test
    fun requests_areTenSecondsApart_howeverManyChangesThereAre() = runTest {
        open()
        changeAt(0, 3_100, 14_000, 60_000)
        goTo(DAY)
        assertEquals(
            "Ten seconds after the one before, but for the last, which had waited long enough",
            listOf(3_000L, 13_000L, 23_000L, 63_000L), started,
        )
    }

    @Test
    fun aChangeWhileARequestWaitsItsTurn_goesWithIt_andStillGetsItsThreeSeconds() = runTest {
        open()
        changeAt(0, 5_000, 9_000, 12_000)
        goTo(DAY)
        assertEquals(listOf(3_000L, 15_000L), started)
    }

    @Test
    fun aSlowRequest_isNeitherStoppedByAChange_norOvertaken() = runTest {
        open(answerMs = 30_000)
        changeAt(0, 4_000, 20_000)
        goTo(DAY)
        assertEquals(listOf(3_000L, 33_000L), started)
        assertEquals(listOf(33_000L, 63_000L), ended)
    }

    @Test
    fun aChangeWaits_untilItsRequestGoesOut_orThePersonLeaves() = runTest {
        val bundles = open()
        assertFalse(bundles.isWaiting)
        changeAt(0)
        assertTrue(bundles.isWaiting)
        goTo(3_000)
        assertFalse("The request is under way", bundles.isWaiting)

        changeAt(3_100)
        goTo(12_999)
        assertTrue("It waits its turn", bundles.isWaiting)
        goTo(13_000)
        assertFalse(bundles.isWaiting)

        changeAt(20_000)
        bundles.stop()
        assertFalse("It won't go out any more", bundles.isWaiting)
    }

    @Test
    fun onceThePersonLeaves_nothingGoesOut_untilTheyAreBackAndChangeSomething() = runTest {
        val bundles = open()
        changeAt(0)
        goTo(3_200) // The request is under way.
        bundles.stop()
        goTo(4_000)
        assertEquals("It isn't stopped", listOf(3_500L), ended)

        open(bundles)
        changeAt(5_000)
        goTo(6_000)
        bundles.stop()
        goTo(7_000)
        open(bundles)
        changeAt(8_000)
        goTo(DAY)
        assertEquals("Still ten seconds apart", listOf(3_000L, 13_000L), started)
    }

    private companion object {
        const val DAY = 86_400_000L
    }
}
