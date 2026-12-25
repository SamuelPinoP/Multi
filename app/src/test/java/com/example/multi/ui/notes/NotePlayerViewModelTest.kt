package com.example.multi.ui.notes

import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import com.example.multi.data.AudioFiles
import com.example.multi.data.PrivateAudioFiles
import com.example.multi.data.RecordingWords
import com.example.multi.testutil.FakeAudioFiles
import com.example.multi.testutil.FakeAudioPlayer
import java.io.ByteArrayOutputStream
import kotlin.io.path.createTempDirectory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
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
import org.junit.Test
import java.io.File

/**
 * The player on a voice note: opening the recording, play and pause, seeking, the speed, the end, copies of the sound, and a
 * recording that isn't there.
 */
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

    private val words = MutableStateFlow(RecordingWords.WRITTEN)

    private fun TestScope.playerFor(audioFile: String = name, files: AudioFiles = this@NotePlayerViewModelTest.files) =
        NotePlayerViewModel(audioFile, files, { player }, words, StandardTestDispatcher(testScheduler))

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
            NotePlayerViewModel.factory(name, files, words, StandardTestDispatcher(testScheduler)) { player },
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
    fun itsWords_areAsTheRecorderSays() = runTest {
        words.value = RecordingWords.WRITING
        val viewModel = playerFor()
        advanceUntilIdle()
        assertEquals(RecordingWords.WRITING, viewModel.words.value)

        words.value = RecordingWords.MISSING
        advanceUntilIdle()

        assertEquals(RecordingWords.MISSING, viewModel.words.value)
    }

    @Test
    fun aCopyOfTheSound_goesWhereThePersonChose_andTheyAreTold() = runTest {
        val folder = createTempDirectory().toFile()
        try {
            val recordings = PrivateAudioFiles(folder) { null }
            val recording = recordings.create()
            recordings.file(recording).writeBytes(byteArrayOf(1, 2, 3))
            val viewModel = playerFor(recording, recordings)
            val copy = ByteArrayOutputStream()

            viewModel.saveCopy { copy }
            advanceUntilIdle()
            assertArrayEquals(byteArrayOf(1, 2, 3), copy.toByteArray())
            assertEquals("Sound saved", viewModel.message.value)

            viewModel.consumeMessage()
            assertNull(viewModel.message.value)

            // The folder it was to go to is gone.
            viewModel.saveCopy { null }
            advanceUntilIdle()
            assertEquals("The sound couldn’t be saved", viewModel.message.value)
        } finally {
            folder.deleteRecursively()
        }
    }

    @Test
    fun theSoundsName_isItsNotesTitle_withoutWhatAFilesNameCantHave() {
        assertEquals("Lisbon ideas", soundName("Lisbon ideas"))
        assertEquals("Call Ana or Leo 5 6", soundName(" Call Ana/or \\ Leo: 5*6? "))
        assertEquals("Voice note", soundName("...\n"))
        assertEquals(60, soundName("a".repeat(200)).length)
    }
}
