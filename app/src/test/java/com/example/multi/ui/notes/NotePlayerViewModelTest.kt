package com.example.multi.ui.notes

import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import com.example.multi.testutil.FakeAudioFiles
import com.example.multi.testutil.FakeAudioPlayer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File

/** The player on an audio note: opening the recording, play and pause, seeking, the end, and a recording that isn't there. */
@OptIn(ExperimentalCoroutinesApi::class)
class NotePlayerViewModelTest {

    private val files = FakeAudioFiles()
    private val player = FakeAudioPlayer(duration = 65_000L)
    private lateinit var name: String

    @Before
    fun setUp() {
        Dispatchers.setMain(StandardTestDispatcher())
        name = files.create()
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun TestScope.playerFor(audioFile: String = name) =
        NotePlayerViewModel(audioFile, files, { player }, StandardTestDispatcher(testScheduler))

    @Test
    fun opensTheRecording_readyToPlayFromTheStart() = runTest {
        val viewModel = playerFor()
        assertEquals(PlayerState.Loading, viewModel.state.value)

        advanceUntilIdle()

        assertEquals(PlayerState.Ready(duration = 65_000L), viewModel.state.value)
        assertEquals(File("recordings", name), player.opened)
    }

    @Test
    fun aRecordingNotOnThePhone_isMissing() = runTest {
        val viewModel = playerFor("gone.m4a")

        advanceUntilIdle()

        assertEquals(PlayerState.Missing, viewModel.state.value)
        assertNull(player.opened)
    }

    @Test
    fun aRecordingThatCantBePlayed_saysSo() = runTest {
        player.failOpen = true
        val viewModel = playerFor()

        advanceUntilIdle()

        assertEquals(PlayerState.Unplayable, viewModel.state.value)
    }

    @Test
    fun playAndPause_withThePositionFollowingWhilePlaying() = runTest {
        val viewModel = playerFor()
        advanceUntilIdle()

        viewModel.toggle()
        assertTrue(player.playing)
        assertEquals(PlayerState.Ready(65_000L, position = 0L, playing = true), viewModel.state.value)

        player.playTo(1_200L)
        advanceTimeBy(250)
        runCurrent()
        assertEquals(PlayerState.Ready(65_000L, position = 1_200L, playing = true), viewModel.state.value)

        player.playTo(1_500L)
        viewModel.toggle()
        assertFalse(player.playing)
        assertEquals(PlayerState.Ready(65_000L, position = 1_500L, playing = false), viewModel.state.value)

        // Paused, the position stays.
        player.playTo(9_000L)
        advanceTimeBy(1_000)
        runCurrent()
        assertEquals(1_500L, (viewModel.state.value as PlayerState.Ready).position)
    }

    @Test
    fun seekTo_staysWithinTheRecording() = runTest {
        val viewModel = playerFor()
        advanceUntilIdle()

        viewModel.seekTo(30_000L)
        assertEquals(30_000L, player.position())
        assertEquals(30_000L, (viewModel.state.value as PlayerState.Ready).position)

        viewModel.seekTo(-5L)
        assertEquals(0L, player.position())

        viewModel.seekTo(99_000L)
        assertEquals(65_000L, player.position())
    }

    @Test
    fun atTheEnd_itGoesBackToTheStart_readyToPlayAgain() = runTest {
        val viewModel = playerFor()
        advanceUntilIdle()
        viewModel.toggle()

        player.complete()

        assertEquals(PlayerState.Ready(65_000L, position = 0L, playing = false), viewModel.state.value)
        assertEquals(0L, player.position())
    }

    @Test
    fun beforeTheRecordingOpens_theButtonsDoNothing() = runTest {
        val viewModel = playerFor()

        viewModel.toggle()
        viewModel.seekTo(1_000L)

        assertFalse(player.playing)
        assertEquals(PlayerState.Loading, viewModel.state.value)
    }

    @Test
    fun closingTheEditor_letsTheRecordingGo() = runTest {
        val store = ViewModelStore()
        val viewModel = ViewModelProvider(
            store,
            NotePlayerViewModel.factory(name, files, StandardTestDispatcher(testScheduler)) { player },
        )[NotePlayerViewModel::class.java]
        advanceUntilIdle()
        viewModel.toggle()
        assertTrue(player.playing)

        store.clear()

        assertTrue(player.released)
    }
}
