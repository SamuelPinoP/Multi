package com.example.multi.ui.notes

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.multi.data.AudioFiles
import com.example.multi.data.AudioPlayer
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** What the player on an audio note shows. */
sealed interface PlayerState {

    /** The recording is opening. */
    data object Loading : PlayerState

    /** The recording isn't on this phone, as after a backup restored the note without it. */
    data object Missing : PlayerState

    /** The recording is there but can't be played. */
    data object Unplayable : PlayerState

    /** The recording is [duration] milliseconds long, and at [position], [playing] or not. */
    data class Ready(val duration: Long, val position: Long = 0L, val playing: Boolean = false) : PlayerState
}

/**
 * Plays an audio note's recording in the note editor (#737): play, pause and
 * seek. At the end it goes back to the start, ready to play again.
 */
class NotePlayerViewModel(
    private val audioFile: String,
    private val files: AudioFiles,
    newPlayer: () -> AudioPlayer,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) : ViewModel() {

    private val player = newPlayer()

    private val _state = MutableStateFlow<PlayerState>(PlayerState.Loading)
    val state: StateFlow<PlayerState> = _state.asStateFlow()

    private var following: Job? = null

    init {
        player.setOnCompletion { finished() }
        viewModelScope.launch { open() }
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

    override fun onCleared() {
        following?.cancel()
        player.release()
    }

    private suspend fun open() {
        if (!withContext(ioDispatcher) { files.exists(audioFile) }) {
            _state.value = PlayerState.Missing
            return
        }
        _state.value = try {
            PlayerState.Ready(duration = player.open(files.file(audioFile)))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            PlayerState.Unplayable
        }
    }

    private fun play(ready: PlayerState.Ready) {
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
        /** How often the position moves on while playing. */
        private const val FOLLOW_MS = 200L

        /**
         * Factory so the Activity can hand in the files and the player from the [com.example.multi.di.ServiceLocator].
         * Tests hand in [ioDispatcher] too, so no work outlives them on a real thread.
         */
        fun factory(
            audioFile: String,
            files: AudioFiles,
            ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
            newPlayer: () -> AudioPlayer,
        ): ViewModelProvider.Factory =
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T {
                    require(modelClass.isAssignableFrom(NotePlayerViewModel::class.java)) {
                        "Unknown ViewModel class: ${modelClass.name}"
                    }
                    return NotePlayerViewModel(audioFile, files, newPlayer, ioDispatcher) as T
                }
            }
    }
}
