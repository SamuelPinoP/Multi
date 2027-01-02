package com.example.multi.ui.notes

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.multi.data.AudioPlayer
import com.example.multi.ui.components.Message
import com.example.multi.ui.components.MessageKind
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.OutputStream

/** What the player of a recording that is on the phone shows. */
sealed interface PlayerState {

    /** The recording is opening. */
    data object Loading : PlayerState

    /** The recording is there but can't be played. */
    data object Unplayable : PlayerState

    /** The recording is [duration] milliseconds long, and at [position], [playing] or not, [speed] times as fast. */
    data class Ready(
        val duration: Long,
        val position: Long = 0L,
        val playing: Boolean = false,
        val speed: Float = 1f,
    ) : PlayerState
}

/**
 * Plays one of a note's recordings in the note editor (#737): play, pause,
 * seek and the speed (#905). At the end it goes back to the start, ready to
 * play again. One recording plays at a time (#907): starting one pauses the
 * other. It also saves copies of the sound.
 */
class NotePlayerViewModel(
    file: File,
    newPlayer: () -> AudioPlayer,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) : ViewModel() {

    private val player = newPlayer()

    private val _message = MutableStateFlow<Message?>(null)

    /** What came of [saveCopy], to tell the person. */
    val message: StateFlow<Message?> = _message.asStateFlow()

    private val _state = MutableStateFlow<PlayerState>(PlayerState.Loading)
    val state: StateFlow<PlayerState> = _state.asStateFlow()

    private var following: Job? = null

    init {
        player.setOnCompletion { finished() }
        viewModelScope.launch { open(file) }
    }

    /** Plays, or pauses while playing. */
    fun toggle() {
        val ready = _state.value as? PlayerState.Ready ?: return
        if (ready.playing) pause() else play(ready)
    }

    /** Pauses, as when the editor leaves the screen. */
    fun pause() {
        val ready = _state.value as? PlayerState.Ready ?: return
        if (!ready.playing) return
        following?.cancel()
        player.pause()
        _state.value = ready.copy(playing = false, position = player.position().coerceIn(0L, ready.duration))
    }

    /** Goes to [millis] into the recording, playing on if it was playing. */
    fun seekTo(millis: Long) {
        val ready = _state.value as? PlayerState.Ready ?: return
        val position = millis.coerceIn(0L, ready.duration)
        player.seekTo(position)
        _state.value = ready.copy(position = position)
    }

    /** Plays at the next of [SPEEDS] from now on, and after the fastest at the first again. */
    fun changeSpeed() {
        val ready = _state.value as? PlayerState.Ready ?: return
        val speed = SPEEDS[(SPEEDS.indexOf(ready.speed) + 1) % SPEEDS.size]
        player.setSpeed(speed)
        _state.value = ready.copy(speed = speed)
    }

    /** Saves a copy of the [recording] where the person chose, which [open] opens to write to. */
    fun saveCopy(recording: File, open: () -> OutputStream?) {
        viewModelScope.launch {
            _message.value = try {
                withContext(ioDispatcher + NonCancellable) {
                    recording.inputStream().use { sound -> checkNotNull(open()).use { sound.copyTo(it) } }
                }
                Message("Sound saved")
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                Message("The sound couldn’t be saved", kind = MessageKind.ERROR)
            }
        }
    }

    fun consumeMessage() {
        _message.value = null
    }

    override fun onCleared() {
        following?.cancel()
        if (playing === this) playing = null
        player.release()
    }

    private suspend fun open(file: File) {
        _state.value = try {
            PlayerState.Ready(duration = player.open(file))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            PlayerState.Unplayable
        }
    }

    private fun play(ready: PlayerState.Ready) {
        if (playing !== this) playing?.pause()
        playing = this
        player.play()
        _state.value = ready.copy(playing = true)
        following?.cancel()
        following = viewModelScope.launch {
            while (isActive) {
                delay(FOLLOW_MS)
                _state.update { (it as? PlayerState.Ready)?.copy(position = player.position().coerceIn(0L, it.duration)) ?: it }
            }
        }
    }

    private fun finished() {
        following?.cancel()
        val ready = _state.value as? PlayerState.Ready ?: return
        player.seekTo(0L)
        _state.value = ready.copy(playing = false, position = 0L)
    }

    companion object {
        /** How many times as fast the recording can play. */
        val SPEEDS = listOf(1f, 1.5f, 2f)

        /** How often the position moves on while playing. */
        private const val FOLLOW_MS = 200L

        /** The one that was started last. Only the main thread reads and writes it. */
        private var playing: NotePlayerViewModel? = null

        /** Factory so the screen can hand in the recording's [file] and a player from the [com.example.multi.di.ServiceLocator]. */
        fun factory(file: File, newPlayer: () -> AudioPlayer): ViewModelProvider.Factory = viewModelFactory {
            initializer { NotePlayerViewModel(file, newPlayer) }
        }
    }
}
