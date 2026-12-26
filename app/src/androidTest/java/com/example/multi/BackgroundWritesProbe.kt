package com.example.multi

import android.os.Looper
import android.util.Log
import androidx.compose.runtime.snapshots.Snapshot
import org.junit.runner.Description
import org.junit.runner.notification.RunListener
import java.util.concurrent.ConcurrentHashMap

/**
 * Never committed (#816): logs, as P816W, each test in which something changes what Compose shows from another thread than
 * the main one, and where. Copy it into app/src/androidTest/java/com/example/multi, build, and run any tests with
 * `-e listener com.example.multi.BackgroundWritesProbe` (with SlowBackgroundWork: both, with a comma between them).
 */
class BackgroundWritesProbe : RunListener() {
    @Volatile private var test = ""
    private val seen = ConcurrentHashMap.newKeySet<String>()
    override fun testRunStarted(description: Description) {
        Log.i("P816W", "watching")
        Snapshot.registerGlobalWriteObserver {
            if (Looper.myLooper() != Looper.getMainLooper()) {
                val places = Throwable().stackTrace.map { it.toString() }
                val own = places.filter { "com.example.multi" in it && "BackgroundWritesProbe" !in it }.take(4)
                val key = own.joinToString(" < ").ifEmpty { places.drop(2).take(14).joinToString(" < ") }
                if (seen.add("$test $key")) Log.w("P816W", "$test | ${Thread.currentThread().name} | $key")
            }
        }
    }
    override fun testStarted(description: Description) { test = description.displayName }
}
