package com.example.multi.testutil

import com.example.multi.data.AudioPlayer
import java.io.File
import java.io.IOException

/** A player for tests on the JVM: a recording [duration] milliseconds long that plays as far as the test says. */
class FakeAudioPlayer(private val duration: Long = 65_000L) : AudioPlayer {

    /** The file opened, if any. */
    var opened: File? = null
        private set

    /** When set, [open] fails, as with a file that isn't audio. */
    var failOpen = false

    var playing = false
        private set

    var speed = 1f
        private set

    var released = false
        private set

    private var position = 0L
    private var onCompletion: () -> Unit = {}

    override suspend fun open(file: File): Long {
        if (failOpen) throw IOException("Not audio")
        opened = file
        return duration
    }

    override fun play() {
        playing = true
    }

    override fun pause() {
        playing = false
    }

    override fun seekTo(millis: Long) {
        position = millis
    }

    override fun setSpeed(speed: Float) {
        this.speed = speed
    }

    override fun position(): Long = position

    override fun setOnCompletion(listener: () -> Unit) {
        onCompletion = listener
    }

    override fun release() {
        released = true
    }

    /** Playback reaches [millis]. */
    fun playTo(millis: Long) {
        position = millis
    }

    /** Playback reaches the end. */
    fun complete() {
        playing = false
        position = duration
        onCompletion()
    }
}
