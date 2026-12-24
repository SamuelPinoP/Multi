package com.example.multi.ui.attachments

import android.content.Context
import android.graphics.Bitmap
import android.os.Looper
import androidx.compose.runtime.getValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.example.multi.data.attachments.Attachment
import com.example.multi.data.attachments.FileState
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.Base64
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/**
 * A file's pictures are read in the background, and the tile and the viewer change on the main thread, in a test too.
 * Compose can lose what the main thread changes while another thread changes something: now and then a tap on a video
 * opened nothing (#816).
 */
@RunWith(AndroidJUnit4::class)
class FilePicturesTest {

    @get:Rule
    val composeRule = createComposeRule()

    /** With a name of its own, as the app keeps a tile's picture by its file's path. */
    private val photo = File(ApplicationProvider.getApplicationContext<Context>().cacheDir, "${UUID.randomUUID()}.png")

    /** The threads that changed something Compose shows. */
    private val threads = ConcurrentHashMap.newKeySet<Thread>()
    private val changes = Snapshot.registerGlobalWriteObserver { threads += Thread.currentThread() }

    @Before
    fun setUp() {
        photo.writeBytes(picture(side = 200))
    }

    @After
    fun tearDown() {
        changes.dispose()
        photo.delete()
    }

    private fun picture(side: Int): ByteArray = ByteArrayOutputStream().also {
        Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888).compress(Bitmap.CompressFormat.PNG, 100, it)
    }.toByteArray()

    private fun file() = Attachment(
        uuid = photo.name,
        name = "roses.png",
        type = "image/png",
        size = photo.length(),
        state = FileState.Here(),
        file = photo,
        preview = Base64.getEncoder().encodeToString(picture(side = 10)),
    )

    @Test
    fun aTile_getsItsPictures_onTheMainThread() {
        var width: Int? = null
        composeRule.setContent {
            val picture by rememberTilePicture(file(), maxSide = 100)
            width = picture?.width
        }

        // The small one that stands in for it comes first.
        composeRule.waitUntil(TIMEOUT_MS) { width == 100 }
        assertEquals(setOf(Looper.getMainLooper().thread), threads)
    }

    @Test
    fun theViewer_getsItsPicture_onTheMainThread() {
        var shown: LargePicture? = null
        composeRule.setContent {
            val picture by rememberLargePicture(file(), maxSide = 100)
            shown = picture
        }

        composeRule.waitUntil(TIMEOUT_MS) { shown is LargePicture.Shown }
        assertEquals(setOf(Looper.getMainLooper().thread), threads)
    }

    private companion object {
        const val TIMEOUT_MS = 20_000L
    }
}
