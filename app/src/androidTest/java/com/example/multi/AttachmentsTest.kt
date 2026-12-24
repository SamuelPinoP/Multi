package com.example.multi

import android.Manifest
import android.app.Activity
import android.app.Instrumentation
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import android.net.Uri
import android.os.Build
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.performScrollTo
import androidx.core.content.FileProvider
import androidx.room.Room
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.multi.data.EventDatabase
import com.example.multi.data.PrivateAudioFiles
import com.example.multi.data.RoomNotesRepository
import com.example.multi.data.RoomTasksRepository
import com.example.multi.data.SharedDraftStore
import com.example.multi.data.attachments.AttachmentEntity
import com.example.multi.data.attachments.ContentPickedFiles
import com.example.multi.data.attachments.FilesOf
import com.example.multi.data.attachments.PrivateAttachedFiles
import com.example.multi.data.attachments.RoomAttachmentsRepository
import com.example.multi.data.attachments.SmallPreviews
import com.example.multi.di.ServiceLocator
import com.example.multi.ui.navigation.Screen
import com.example.multi.ui.navigation.linkIntent
import com.example.multi.util.LastVisitedPreferences
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * Photos, videos and files on tasks and notes (#865), in the whole app: they're added with Android's pickers, opened and
 * deleted. The pickers and the apps that other files open in only answer as they would. The files are real, and so is
 * where the app keeps them.
 */
@RunWith(AndroidJUnit4::class)
class AttachmentsTest {

    @get:Rule
    val composeRule = createEmptyComposeRule()

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext

    /** Beside the app's own, where the files can be shared with other apps too. */
    private val folder = File(context.filesDir, "${PrivateAttachedFiles.DIRECTORY}/test")
    private val files = PrivateAttachedFiles(folder) { Long.MAX_VALUE }
    private val otherFolder = File(context.cacheDir, "attachments-test")
    private val background = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private lateinit var database: EventDatabase
    private lateinit var tasks: RoomTasksRepository
    private lateinit var notes: RoomNotesRepository
    private var app: ActivityScenario<MainActivity>? = null

    /** What the person picks next, and what the app has asked other apps to open. */
    @Volatile
    private var toPick: Uri? = null

    @Volatile
    private var opened: Intent? = null

    private val otherApps = object : Instrumentation.ActivityMonitor() {
        override fun onStartActivity(intent: Intent): Instrumentation.ActivityResult? = when {
            intent.action in PICKERS -> Instrumentation.ActivityResult(Activity.RESULT_OK, Intent().setData(toPick))
            intent.action == Intent.ACTION_VIEW && intent.data?.authority == provider -> {
                opened = intent
                Instrumentation.ActivityResult(Activity.RESULT_OK, null)
            }
            else -> null
        }
    }
    private val provider = "${context.packageName}.fileprovider"

    private val addFiles = (hasText("Add files") or hasContentDescription("Add files")) and hasClickAction()

    @Before
    fun setUp() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            instrumentation.uiAutomation.grantRuntimePermission(context.packageName, Manifest.permission.POST_NOTIFICATIONS)
        }
        LastVisitedPreferences.forget(context)
        folder.deleteRecursively()
        otherFolder.deleteRecursively()
        otherFolder.mkdirs()
        database = Room.inMemoryDatabaseBuilder(context, EventDatabase::class.java).build()
        tasks = RoomTasksRepository(database, files)
        notes = RoomNotesRepository(database, PrivateAudioFiles(File(otherFolder, "audio")), files)
        ServiceLocator.setTasksRepository(tasks)
        context.getSharedPreferences(DRAFTS_FILE, 0).edit().clear().commit()
        ServiceLocator.setDraftStore(SharedDraftStore(context, DRAFTS_FILE))
        ServiceLocator.setNotesRepository(notes)
        ServiceLocator.setAttachmentsRepository(
            RoomAttachmentsRepository(database, files, ContentPickedFiles(context), SmallPreviews(), sync = null, background)
        )
        instrumentation.addMonitor(otherApps)
    }

    @After
    fun tearDown() {
        instrumentation.removeMonitor(otherApps)
        app?.close()
        ServiceLocator.setTasksRepository(null)
        ServiceLocator.setDraftStore(null)
        ServiceLocator.setNotesRepository(null)
        ServiceLocator.setAttachmentsRepository(null)
        background.cancel()
        database.close()
        folder.deleteRecursively()
        otherFolder.deleteRecursively()
    }

    private fun shows(node: SemanticsMatcher): Boolean = try {
        composeRule.onAllNodes(node).fetchSemanticsNodes().isNotEmpty()
    } catch (e: IllegalStateException) {
        false // The app hasn't drawn yet.
    }

    private fun waitFor(node: SemanticsMatcher) = composeRule.waitUntil(TIMEOUT_MS) { shows(node) }

    private fun waitUntilGone(node: SemanticsMatcher) = composeRule.waitUntil(TIMEOUT_MS) { !shows(node) }

    /** Taps the node once it's there, and where it is in something that scrolls, brings it on screen first. */
    private fun tap(node: SemanticsMatcher) {
        waitFor(node)
        if (shows(node and hasAnyAncestor(hasScrollAction()))) composeRule.onNode(node).performScrollTo()
        composeRule.onNode(node).tap()
    }

    /** The picture of the photo or the video called [name], which can be opened: it's all on the phone. */
    private fun picture(name: String) = hasContentDescription("$name, ", substring = true) and hasClickAction()

    /** Any other file called [name], which can be opened, or a note with that title in the notes list. */
    private fun card(name: String) = hasText(name) and hasClickAction() and !hasSetTextAction()

    /** Adds [file] to the page in front, with one of Android's [pickers][picker]. */
    private fun add(file: File, picker: String) {
        toPick = FileProvider.getUriForFile(context, provider, file)
        tap(addFiles)
        tap(hasText(picker) and hasClickAction())
    }

    /** Opens the sheet of a new task, from the list on the Tasks tab. */
    private fun openNewTask(title: String): FilesOf {
        val task = runBlocking { checkNotNull(tasks.getTask(tasks.insert(Task(title = title)))) }
        app = ActivityScenario.launch(MainActivity::class.java)
        tap(hasText("Tasks") and SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Tab))
        tap(hasContentDescription("$title, ", substring = true) and hasClickAction())
        waitFor(addFiles)
        return FilesOf.task(task.uuid)
    }

    private fun saved(item: FilesOf): List<AttachmentEntity> =
        runBlocking { database.attachmentDao().getFilesOf(item.kind, item.uuid) }

    private fun pressBack() {
        composeRule.waitForIdle()
        val activity = activityInFront()
        instrumentation.runOnMainSync { activity.onBackPressedDispatcher.onBackPressed() }
    }

    @Test
    fun aPhotoOnATask_isAdded_opened_andDeleted() {
        val photo = File(otherFolder, "roses.jpg")
        val roses = Bitmap.createBitmap(1_200, 900, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.RED) }
        photo.outputStream().use { roses.compress(Bitmap.CompressFormat.JPEG, 90, it) }
        val item = openNewTask("Plan the garden")

        add(photo, picker = "Photos and videos")
        waitFor(picture("roses.jpg"))
        waitFor(hasContentDescription("Attachments") and hasContentDescription("1 file"))
        val file = saved(item).single()
        assertEquals("roses.jpg" to photo.length(), file.name to file.size)
        assertNotEquals("It has a small picture for other devices", null, file.preview)
        assertArrayEquals(photo.readBytes(), files.file(file.uuid).readBytes())

        // Over the whole screen, with its name on top.
        tap(picture("roses.jpg"))
        waitFor(hasText("roses.jpg"))
        composeRule.pressBackIn(hasText("roses.jpg"))
        waitUntilGone(hasText("roses.jpg"))

        tap(hasContentDescription("More actions for roses.jpg"))
        tap(hasText("Delete") and hasClickAction())
        waitFor(hasText("Delete this attachment?"))
        tap(hasText("Delete") and hasClickAction() and hasAnyAncestor(isDialog()))
        waitUntilGone(picture("roses.jpg"))
        composeRule.waitUntil(TIMEOUT_MS) { saved(item).isEmpty() && files.list().isEmpty() }
        composeRule.onNode(hasText("Plan the garden") and hasSetTextAction()).assertExists()
    }

    @Test
    fun aVideoOnATask_playsInTheApp() {
        val video = File(otherFolder, "garden.mp4")
        instrumentation.context.assets.open("garden.mp4").use { from -> video.outputStream().use(from::copyTo) }
        openNewTask("Plan the garden")

        add(video, picker = "Photos and videos")
        tap(picture("garden.mp4"))
        // Android has opened it. It starts by itself, and once it's over it's back at the start.
        waitFor(hasContentDescription("Position in the video"))
        waitFor(hasContentDescription("Play the video"))
        composeRule.pressBackIn(hasContentDescription("Play the video"))

        waitUntilGone(hasContentDescription("Play the video"))
        waitFor(picture("garden.mp4"))
    }

    @Test
    fun probe816() {
        val video = File(otherFolder, "garden.mp4")
        instrumentation.context.assets.open("garden.mp4").use { from -> video.outputStream().use(from::copyTo) }
        val item = openNewTask("Plan the garden")
        var lost = 0
        val rounds = InstrumentationRegistry.getArguments().getString("rounds", "10").toInt()
        for (round in 1..rounds) {
            android.util.Log.i("P816", "ROUND $round")
            add(video, picker = "Photos and videos")
            tap(picture("garden.mp4"))
            val opened = try {
                composeRule.waitUntil(6_000) { shows(hasContentDescription("Position in the video")) }
                true
            } catch (e: androidx.compose.ui.test.ComposeTimeoutException) {
                false
            }
            android.util.Log.i("P816", "RESULT $round " + if (opened) "opened" else "LOST")
            if (opened) {
                composeRule.pressBackIn(hasContentDescription("Position in the video"))
                waitUntilGone(hasContentDescription("Position in the video"))
            } else {
                lost++
            }
            runBlocking { saved(item).forEach { ServiceLocator.provideAttachmentsRepository(context).delete(it.uuid) } }
            waitUntilGone(picture("garden.mp4"))
        }
        assertEquals("Lost taps", 0, lost)
    }

    @Test
    fun aFileOnANewNote_opensInItsApp_andTheNoteIsCalledAfterIt() {
        val contract = File(otherFolder, "Contract.pdf").apply { writeText("%PDF-1.4 Rent") }
        app = ActivityScenario.launch(linkIntent(context, Screen.Notes))
        tap(hasText("New note") and hasClickAction())

        add(contract, picker = "Files")
        waitFor(card("Contract.pdf"))
        // The keyboard closed, so the file shows on a low screen too.
        composeRule.onAllNodes(isFocused() and hasSetTextAction()).assertCountEquals(0)
        tap(card("Contract.pdf"))
        composeRule.waitUntil(TIMEOUT_MS) { opened != null }
        val shared = checkNotNull(opened)
        assertEquals("application/pdf", shared.type)
        assertNotEquals("Only this file, and only to read", 0, shared.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION)
        val bytes = context.contentResolver.openInputStream(checkNotNull(shared.data))!!.use { it.readBytes() }
        assertEquals("%PDF-1.4 Rent", String(bytes))

        // Nothing is typed in the note, which stays for the file on it.
        pressBack()
        waitUntilGone(addFiles)
        tap(card("Contract"))
        waitFor(addFiles)
        waitFor(card("Contract.pdf"))
        waitFor(hasText("Contract") and hasSetTextAction())
        assertEquals(listOf("Contract" to ""), runBlocking { notes.getNotes() }.map { it.header to it.content })
    }

    @Test
    fun aNotesFiles_stay_whileItsKeyboardIsUp() {
        // Where the keyboard leaves less room than this, they step aside for the text.
        assumeTrue("The screen is low", context.resources.configuration.screenHeightDp >= 800)
        val contract = File(otherFolder, "Contract.pdf").apply { writeText("%PDF-1.4 Rent") }
        val note = runBlocking {
            val id = notes.insert(Note(header = "Rent", content = "Sign it"))
            val item = checkNotNull(notes.filesOf(id))
            val picked = FileProvider.getUriForFile(context, provider, contract).toString()
            assertEquals(emptyList<String>(), ServiceLocator.provideAttachmentsRepository(context).add(item, listOf(picked)))
            id
        }
        app = ActivityScenario.launch(linkIntent(context, Screen.Note(note)))
        waitFor(card("Contract.pdf"))

        composeRule.waitForTheKeyboard()

        composeRule.onNode(isFocused() and hasSetTextAction()).assertExists()
        composeRule.onNode(card("Contract.pdf")).assertIsDisplayed()
    }

    private companion object {
        const val DRAFTS_FILE = "attachments-test"
        /** The photo picker, on phones that have it, and the one for files, which stands in for it on the others. */
        val PICKERS = setOf("android.provider.action.PICK_IMAGES", Intent.ACTION_OPEN_DOCUMENT)
    }
}
