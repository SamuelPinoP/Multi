package com.example.multi.data

import android.media.AudioAttributes
import android.media.MediaPlayer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/** Plays a voice note's recording in the note editor (#737). */
interface AudioPlayer {

    /** Opens [file] to play from the start, and returns its length in milliseconds. Throws when it can't be played. */
    suspend fun open(file: File): Long

    fun play()

    fun pause()

    fun seekTo(millis: Long)

    /** Plays [speed] times as fast from now on, with the voice as high as it is (#905). */
    fun setSpeed(speed: Float)

    /** Where playback is, in milliseconds. */
    fun position(): Long

    /** [listener] runs, on the main thread, when playback reaches the end. */
    fun setOnCompletion(listener: () -> Unit)

    /** Lets the recording go. The player can't be used after. */
    fun release()
}

/** [AudioPlayer] on Android's [MediaPlayer]. */
class MediaAudioPlayer : AudioPlayer {

    private var player: MediaPlayer? = null
    private var speed = 1f
    private var onCompletion: () -> Unit = {}

    override suspend fun open(file: File): Long {
        val opened = withContext(Dispatchers.IO) {
            MediaPlayer().also { media ->
                try {
                    media.setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_MEDIA)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                            .build()
                    )
                    media.setDataSource(file.path)
                    media.prepare()
                } catch (e: Exception) {
                    media.release()
                    throw e
                }
            }
        }
        // Created off the main thread, which has no looper, so its callbacks come on the main thread.
        opened.setOnCompletionListener { onCompletion() }
        player?.release()
        player = opened
        return opened.duration.toLong().coerceAtLeast(0L)
    }

    override fun play() {
        player?.let {
            it.start()
            it.takeSpeed()
        }
    }

    override fun pause() {
        player?.takeIf { it.isPlaying }?.pause()
    }

    override fun seekTo(millis: Long) {
        player?.seekTo(millis.toInt())
    }

    override fun setSpeed(speed: Float) {
        this.speed = speed
        // A paused player would start with a new speed, so it gets it when it plays.
        player?.takeIf { it.isPlaying }?.takeSpeed()
    }

    private fun MediaPlayer.takeSpeed() {
        if (playbackParams.speed != speed) playbackParams = playbackParams.setSpeed(speed)
    }

    override fun position(): Long = player?.currentPosition?.toLong() ?: 0L

    override fun setOnCompletion(listener: () -> Unit) {
        onCompletion = listener
    }

    override fun release() {
        player?.release()
        player = null
    }
}
