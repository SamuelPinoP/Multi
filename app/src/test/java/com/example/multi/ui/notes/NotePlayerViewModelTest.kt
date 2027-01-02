package com.example.multi.ui.notes

import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import com.example.multi.testutil.FakeAudioPlayer
import com.example.multi.ui.components.Message
import com.example.multi.ui.components.MessageKind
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
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.io.File

/** The player of a recording: opening it, play and pause, seeking, the speed, the end, copies of the sound, and one after the other. */
@OptIn(ExperimentalCoroutinesApi::class)
class NotePlayerViewModelTest {

    @get:Rule
    val folder = TemporaryFolder()

    private val recording = File("recordings", "3d2f6c1a-8b7e-4f5d-9a0b-1c2d3e4f5a6b")
    private val player = FakeAudioPlayer(duration = 65_000L)

    @Before
    fun setUp() {
        Dispatchers.setMain(StandardTestDispatcher())
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun TestScope.playerFor(file: File = recording, player: FakeAudioPlayer = this@NotePlayerViewModelTest.player) =
        NotePlayerViewModel(file, { player }, StandardTestDispatcher(testScheduler))

    @Test
    fun opensTheRecording_readyToPlayFromTheStart() = runTest {
        val viewModel = playerFor()
        assertEquals(PlayerState.Loading, viewModel.state.value)

        advanceUntilIdle()

        assertEquals(PlayerState.Ready(duration = 65_000L), viewModel.state.value)
        assertEquals(recording, player.opened)
    }

    /** A note can have several (#907). */
    @Test
    fun startingARecording_pausesTheOneThatPlays_whereItIs() = runTest {
        val otherPlayer = FakeAudioPlayer(duration = 5_000L)
        val first = playerFor()
        val second = playerFor(player = otherPlayer)
        advanceUntilIdle()
        first.toggle()
        player.playTo(1_200L)

        second.toggle()

        assertFalse(player.playing)
        assertTrue(otherPlayer.playing)
        assertEquals(PlayerState.Ready(65_000L, position = 1_200L), first.state.value)
        assertEquals(PlayerState.Ready(5_000L, playing = true), second.state.value)

        first.toggle()

        assertTrue(player.playing)
        assertFalse(otherPlayer.playing)
        first.pause()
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
            NotePlayerViewModel.factory(recording) { player },
        )[NotePlayerViewModel::class.java]
        advanceUntilIdle()
        viewModel.toggle()
        assertTrue(player.playing)

        store.clear()

        assertTrue(player.released)
    }

    @Test
    fun theSpeed_goesFromOneToTwice_andBack_alsoWhilePlaying() = runTest {
        val viewModel = playerFor()
        viewModel.changeSpeed() // Still opening: there's nothing to change.
        advanceUntilIdle()
        assertEquals(1f, (viewModel.state.value as PlayerState.Ready).speed)

        viewModel.changeSpeed()
        assertEquals(PlayerState.Ready(65_000L, speed = 1.5f), viewModel.state.value)
        assertEquals(1.5f, player.speed)
        assertFalse(player.playing)

        viewModel.toggle()
        player.playTo(3_000L)
        advanceTimeBy(250)
        runCurrent()
        viewModel.changeSpeed()
        assertEquals(PlayerState.Ready(65_000L, position = 3_000L, playing = true, speed = 2f), viewModel.state.value)
        assertEquals(2f, player.speed)

        viewModel.changeSpeed()
        assertEquals(1f, player.speed)
        viewModel.toggle()
        assertEquals(PlayerState.Ready(65_000L, position = 3_000L), viewModel.state.value)
    }

    @Test
    fun aCopyOfTheSound_goesWhereThePersonChose_andTheyAreTold() = runTest {
        val file = folder.newFile().apply { writeBytes(byteArrayOf(1, 2, 3)) }
        val viewModel = playerFor(file)
        val copy = ByteArrayOutputStream()

        viewModel.saveCopy(file) { copy }
        advanceUntilIdle()
        assertArrayEquals(byteArrayOf(1, 2, 3), copy.toByteArray())
        assertEquals(Message("Sound saved"), viewModel.message.value)

        viewModel.consumeMessage()
        assertNull(viewModel.message.value)

        // The folder it was to go to is gone.
        viewModel.saveCopy(file) { null }
        advanceUntilIdle()
        assertEquals(Message("The sound couldn’t be saved", kind = MessageKind.ERROR), viewModel.message.value)
    }

    @Test
    fun theSoundsName_isItsNotesTitle_withoutWhatAFilesNameCantHave() {
        assertEquals("Lisbon ideas", soundName("Lisbon ideas"))
        assertEquals("Call Ana or Leo 5 6", soundName(" Call Ana/or \\ Leo: 5*6? "))
        assertEquals("Voice note", soundName("...\n"))
        assertEquals(60, soundName("a".repeat(200)).length)
    }
}
