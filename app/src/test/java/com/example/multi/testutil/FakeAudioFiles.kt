package com.example.multi.testutil

import com.example.multi.data.AudioFiles
import kotlinx.coroutines.flow.MutableStateFlow
import java.io.File

/** Recordings for tests on the JVM: their names, with no files behind them. */
class FakeAudioFiles : AudioFiles {

    /** The recordings on the "phone", oldest first. */
    val names = linkedSetOf<String>()

    /** Every recording deleted, in order. */
    val deleted = mutableListOf<String>()

    /** When set, [create] fails, as on a full phone. */
    var failCreate = false

    private var next = 1

    override fun create(): String {
        check(!failCreate) { "No space left" }
        return "recording-${next++}.m4a".also { names += it }
    }

    override fun file(name: String): File = File("recordings", name)

    override fun exists(name: String): Boolean = name in names

    override fun delete(name: String) {
        if (names.remove(name)) deleted += name
    }

    override fun list(): List<String> = names.toList()

    /** How long each recording is, for [readLengths] to find. */
    var realLengths = emptyMap<String, Long>()

    override val lengths = MutableStateFlow(emptyMap<String, Long>())

    override fun readLengths(names: Collection<String>) {
        lengths.value += realLengths.filterKeys { it in names }
    }
}
