package com.example.multi.data

import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test
import java.lang.reflect.Proxy
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import kotlin.concurrent.thread

/** A database that can't be opened says so once for every read that waits for it (#1018): each try takes half a second. */
class OpenTogetherTest {

    private val database = Proxy.newProxyInstance(javaClass.classLoader, arrayOf(SupportSQLiteDatabase::class.java)) { _, _, _ -> null }
        as SupportSQLiteDatabase

    @Volatile
    private var now = 0L

    @Volatile
    private var tries = 0

    private var fails = true

    /** What else happens while the phone tries. */
    private var meanwhile: () -> Unit = {}

    private val helper = object : SupportSQLiteOpenHelper {
        override val databaseName = "events.db"
        override val writableDatabase get() = open()
        override val readableDatabase get() = open()
        override fun setWriteAheadLoggingEnabled(enabled: Boolean) = Unit
        override fun close() = Unit

        private fun open(): SupportSQLiteDatabase {
            tries++
            meanwhile()
            now += 500
            if (fails) throw IllegalStateException("try $tries")
            return database
        }
    }

    private val together = OpenTogether(helper) { now }

    private fun failureOf(read: () -> SupportSQLiteDatabase): Exception? = runCatching(read).exceptionOrNull() as Exception?

    @Test
    fun theReadsThatWaited_failWithTheTryThatFailed() {
        val isTrying = CountDownLatch(1)
        val allWait = CountDownLatch(1)
        meanwhile = {
            isTrying.countDown()
            allWait.await()
        }
        val failures = CopyOnWriteArrayList<Exception?>()
        val first = thread { failures += failureOf { together.writableDatabase } }
        isTrying.await()
        val others = List(8) { thread { failures += failureOf { if (it % 2 == 0) together.writableDatabase else together.readableDatabase } } }
        while (others.any { it.state != Thread.State.BLOCKED }) Thread.sleep(1)
        allWait.countDown()
        (others + first).forEach { it.join() }

        assertEquals(1, tries)
        assertEquals(List(9) { "try 1" }, failures.map { it?.message })
    }

    @Test
    fun theReadsRightAfterIt_failWithItToo_andALaterOneTriesAgain() {
        val first = failureOf { together.writableDatabase }
        now += OpenTogether.SHARED_MS - 1
        assertSame(first, failureOf { together.readableDatabase })
        assertEquals(1, tries)

        now += 1
        assertEquals("try 2", failureOf { together.writableDatabase }?.message)
        fails = false
        now += OpenTogether.SHARED_MS
        assertSame(database, together.writableDatabase)
        assertSame("Nothing is left of the failure", database, together.readableDatabase)
    }
}
