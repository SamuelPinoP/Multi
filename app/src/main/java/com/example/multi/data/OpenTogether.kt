package com.example.multi.data

import android.os.SystemClock
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper

/**
 * Opens the database once for every read that waits for it, also when it can't be opened (#1018).
 *
 * Room asks [helper] for the database at the start of each read, one after the other, and Android's helper tries for half a
 * second before it gives up. The app starts with more than 30 reads, so its pages said only after 15 seconds that they
 * couldn't load. Here the reads that waited for a try that failed fail with it, and so do those that come right after it. Try
 * again on a page comes later than that, so it really tries again.
 */
internal class OpenTogether(
    private val helper: SupportSQLiteOpenHelper,
    private val now: () -> Long = SystemClock::elapsedRealtime,
) : SupportSQLiteOpenHelper by helper {

    private var failure: Exception? = null
    private var failedAt = 0L

    override val writableDatabase: SupportSQLiteDatabase get() = open { helper.writableDatabase }

    override val readableDatabase: SupportSQLiteDatabase get() = open { helper.readableDatabase }

    private fun open(database: () -> SupportSQLiteDatabase): SupportSQLiteDatabase {
        val askedAt = now()
        return synchronized(this) {
            failure?.let { if (askedAt < failedAt + SHARED_MS) throw it }
            try {
                database().also { failure = null }
            } catch (e: Exception) {
                failure = e
                failedAt = now()
                throw e
            }
        }
    }

    companion object {
        /** How long a failure is the answer to the reads that come after it: only for the rest of those that came together. */
        const val SHARED_MS = 100L
    }
}
