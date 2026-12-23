package com.example.multi.data.attachments

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import java.io.File
import java.io.IOException

/** The files that the person picks in other apps (#865), from an app that says as much about them as each test has it say. */
@RunWith(RobolectricTestRunner::class)
class ContentPickedFilesTest {

    @get:Rule
    val temporary = TemporaryFolder()

    /** Another app with one file. */
    class OtherApp : ContentProvider() {
        var about: Map<String, Any?> = emptyMap()
        var type: String? = null
        var file: File? = null
        var lets = true

        override fun onCreate() = true

        override fun query(uri: Uri, projection: Array<String>?, selection: String?, args: Array<String>?, order: String?): Cursor {
            if (!lets) throw SecurityException("Not this app")
            return MatrixCursor(about.keys.toTypedArray()).apply { if (about.isNotEmpty()) addRow(about.values.toTypedArray()) }
        }

        override fun getType(uri: Uri) = type

        override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
            if (!lets) throw SecurityException("Not this app")
            return ParcelFileDescriptor.open(checkNotNull(file), ParcelFileDescriptor.MODE_READ_ONLY)
        }

        override fun insert(uri: Uri, values: ContentValues?): Uri? = null
        override fun delete(uri: Uri, selection: String?, args: Array<String>?) = 0
        override fun update(uri: Uri, values: ContentValues?, selection: String?, args: Array<String>?) = 0
    }

    private lateinit var app: OtherApp
    private val files = ContentPickedFiles(ApplicationProvider.getApplicationContext<Context>())
    private val uri = "content://photos/picked/1000001"

    @Before
    fun setUp() {
        app = Robolectric.buildContentProvider(OtherApp::class.java).create("photos").get()
    }

    @Test
    fun aFile_comesWithItsNameAndSize() {
        app.about = mapOf(OpenableColumns.DISPLAY_NAME to "roses.jpg", OpenableColumns.SIZE to 2_400_000L)
        assertEquals(PickedFile(uri, "roses.jpg", 2_400_000), files.look(uri))
    }

    @Test
    fun aNameWithoutAnExtension_getsTheTypes_andWithoutAName_theUrisEndIsOne() {
        app.type = "image/jpeg"
        app.about = mapOf(OpenableColumns.DISPLAY_NAME to "Garden")
        assertEquals("Garden.jpg", files.look(uri).name)
        app.about = emptyMap()
        assertEquals("1000001.jpg", files.look(uri).name)
    }

    @Test
    fun aSizeThatTheAppDoesntKnow_isNone() {
        app.about = mapOf(OpenableColumns.DISPLAY_NAME to "roses.jpg", OpenableColumns.SIZE to null)
        assertNull(files.look(uri).size)
        app.about = mapOf(OpenableColumns.DISPLAY_NAME to "roses.jpg", OpenableColumns.SIZE to 0L)
        assertNull(files.look(uri).size)
        app.about = mapOf(OpenableColumns.DISPLAY_NAME to "roses.jpg")
        assertNull(files.look(uri).size)
    }

    @Test
    fun theBytes_areTheFiles() {
        app.file = temporary.newFile().apply { writeText("Roses") }
        assertEquals("Roses", files.open(uri).use { it.reader().readText() })
    }

    @Test
    fun anAppThatDoesntLetThisOneReadTheFile_isAnIoException() {
        app.lets = false
        assertThrows(IOException::class.java) { files.look(uri) }
        assertThrows(IOException::class.java) { files.open(uri) }
    }

    @Test
    fun aFileThatIsGoneSinceItWasPicked_isAnIoException() {
        app.file = File(temporary.root, "gone.jpg")
        assertThrows(IOException::class.java) { files.open(uri) }
    }
}
