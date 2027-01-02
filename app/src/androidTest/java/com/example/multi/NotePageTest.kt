package com.example.multi

import android.Manifest
import android.os.Build
import android.view.View
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.isSelected
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.sp
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.room.Room
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.multi.data.EventDatabase
import com.example.multi.data.RoomEventsRepository
import com.example.multi.data.RoomNotesRepository
import com.example.multi.data.attachments.AttachmentEntity
import com.example.multi.data.attachments.ContentPickedFiles
import com.example.multi.data.attachments.PrivateAttachedFiles
import com.example.multi.data.attachments.RoomAttachmentsRepository
import com.example.multi.data.attachments.SmallPreviews
import com.example.multi.data.newUuid
import com.example.multi.di.ServiceLocator
import com.example.multi.testutil.FakeAiMultiFiles
import com.example.multi.testutil.record
import com.example.multi.ui.events.eventBox
import com.example.multi.ui.navigation.Screen
import com.example.multi.ui.navigation.linkIntent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.time.LocalDate
import kotlin.math.abs

/**
 * The note page as AI Multi has it on the web (#906): what its bar, ⋯ and the row of tools have, where they are, also
 * while the keyboard is up, and the note's event. Notes, recordings and events are the test's own, not the phone's.
 */
@RunWith(AndroidJUnit4::class)
class NotePageTest {

    @get:Rule
    val composeRule = createEmptyComposeRule()

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val folder = File(context.cacheDir, "note-page-test")
    private val files = PrivateAttachedFiles(folder)
    private val background = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private lateinit var database: EventDatabase
    private lateinit var notes: RoomNotesRepository
    private lateinit var events: RoomEventsRepository

    private val addFiles = hasContentDescription("Add files")
    private val more = hasContentDescription("More options")
    private val voiceNote = hasText("Voice note") and hasClickAction()

    @Before
    fun setUp() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            instrumentation.uiAutomation.grantRuntimePermission(context.packageName, Manifest.permission.POST_NOTIFICATIONS)
        }
        folder.deleteRecursively()
        database = Room.inMemoryDatabaseBuilder(context, EventDatabase::class.java).build()
        notes = RoomNotesRepository(database, files)
        events = RoomEventsRepository(database)
        ServiceLocator.setAttachedFiles(files)
        ServiceLocator.setAiMultiFiles(FakeAiMultiFiles()) // The app's own deletes the files that aren't in the app's own database.
        ServiceLocator.setAttachmentsRepository(
            RoomAttachmentsRepository(database, files, ContentPickedFiles(context), SmallPreviews(), sync = null, background)
        )
        ServiceLocator.setNotesRepository(notes)
        ServiceLocator.setEventsRepository(events)
        ServiceLocator.setSpeechToText(ScriptedSpeech())
        ServiceLocator.setAudioRecorder(ScriptedAudioRecorder())
    }

    @After
    fun tearDown() {
        ServiceLocator.reset()
        background.cancel()
        database.close()
        folder.deleteRecursively()
    }

    private fun insert(note: Note): Long = runBlocking { notes.insert(note) }

    /** The same, with a recording. */
    private fun insertVoiceNote(note: Note): Long = insert(note).also { runBlocking { notes.record(files, on = it) } }

    private fun open(screen: Screen) = ActivityScenario.launch<MainActivity>(linkIntent(context, screen))

    /** Whether [node] is there, and false while one page has closed and the next hasn't drawn yet. */
    private fun shows(node: SemanticsMatcher): Boolean = try {
        composeRule.onAllNodes(node).fetchSemanticsNodes().isNotEmpty()
    } catch (e: IllegalStateException) {
        false
    }

    private fun waitFor(node: SemanticsMatcher) = composeRule.waitUntil(TIMEOUT_MS) { shows(node) }

    private fun tap(node: SemanticsMatcher) {
        waitFor(node)
        composeRule.onNode(node).tap()
    }

    private fun node(matcher: SemanticsMatcher): SemanticsNode = composeRule.onNode(matcher).fetchSemanticsNode()

    /**
     * Where [matchers] are on the page, in dp, from the end of Android's bar at the top. It looks at all of them at the
     * same moment: the keyboard comes up at its own time, and between two looks it would move only the second one.
     */
    private fun places(vararg matchers: SemanticsMatcher): List<Rect> {
        val nodes = matchers.map { node(it) }
        return composeRule.runOnIdle {
            nodes.map { node ->
                val top = insets(node, WindowInsetsCompat.Type.statusBars()).top
                val density = node.layoutInfo.density.density
                node.boundsInRoot.translate(0f, -top.toFloat()).run { Rect(left / density, this.top / density, right / density, bottom / density) }
            }
        }
    }

    private fun window(node: SemanticsNode): View = (node.root as ViewRootForTest).view

    /** Only on the main thread. */
    private fun insets(node: SemanticsNode, type: Int) = checkNotNull(ViewCompat.getRootWindowInsets(window(node))).getInsets(type)

    /** How far over the keyboard, or over Android's bar at the bottom without one, the page's tools end, in dp. */
    private fun underTheTools(): Float {
        val button = node(addFiles)
        return composeRule.runOnIdle {
            val covered = insets(button, WindowInsetsCompat.Type.ime() or WindowInsetsCompat.Type.navigationBars()).bottom
            (window(button).height - covered - button.boundsInRoot.bottom) / button.layoutInfo.density.density
        }
    }

    /** The paperclip is 46 dp tall, in the middle of a row of 51. */
    private fun waitForTheToolsAtTheBottom() = composeRule.waitUntil(TIMEOUT_MS) { abs(underTheTools() - 2.5f) < 1f }

    private fun layoutOf(text: SemanticsNode): TextLayoutResult = mutableListOf<TextLayoutResult>().also { results ->
        composeRule.runOnIdle { text.config[SemanticsActions.GetTextLayoutResult].action?.invoke(results) }
    }.single()

    /** Whether the line that the cursor is in shows whole, between the bar and the tools. */
    private fun showsTheCursor(): Boolean {
        val text = node(isFocused() and hasSetTextAction())
        val cursor = layoutOf(text).getCursorRect(text.config[SemanticsProperties.TextSelectionRange].start)
        val line = cursor.translate(text.positionInRoot)
        return line.top >= node(more).boundsInRoot.bottom && line.bottom <= node(addFiles).boundsInRoot.top
    }

    @Test
    fun whileTyping_theToolsAreRightAboveTheKeyboard_andTheLineIsAboveThem() {
        val lines = (1..80).joinToString("\n") { "Line $it" }
        val id = insert(Note(header = "Plan", content = lines, cursor = lines.length))
        open(Screen.Note(id)).use {
            waitFor(hasText(lines))
            composeRule.waitForTheKeyboard()
            waitForTheToolsAtTheBottom()
            composeRule.onNode(isFocused() and hasSetTextAction()).performTextInput("\nOne more")
            composeRule.waitUntil(TIMEOUT_MS) { showsTheCursor() }

            // The biggest letters take more room, and the line is still there.
            tap(more)
            tap(hasText("Text size"))
            tap(hasText("Largest"))
            composeRule.waitForTheKeyboard()
            composeRule.onNode(isFocused() and hasSetTextAction()).performTextInput("\nThe last one")
            waitForTheToolsAtTheBottom()
            composeRule.waitUntil(TIMEOUT_MS) { showsTheCursor() }
        }
        // The page saves what was typed last as it closes, so that comes a moment later.
        composeRule.waitUntil(TIMEOUT_MS) { runBlocking { notes.getNote(id) }?.content == "$lines\nOne more\nThe last one" }
    }

    /** Sync brings another title while the person types at the end: the page goes on following them. */
    @Test
    fun aNoteThatSyncChangesWhileTyping_stillShowsTheLine() {
        val lines = (1..80).joinToString("\n") { "Line $it" }
        val id = insert(Note(header = "Plan", content = lines, cursor = lines.length))
        open(Screen.Note(id)).use {
            waitFor(hasText(lines))
            composeRule.waitForTheKeyboard()
            composeRule.waitUntil(TIMEOUT_MS) { showsTheCursor() }

            runBlocking {
                val saved = checkNotNull(notes.getNote(id))
                notes.update(saved.copy(header = "Our plan"), from = saved)
            }
            waitFor(hasText("Our plan"))
            composeRule.onNode(isFocused() and hasSetTextAction()).performTextInput("\nOne more\nAnd another\nAnd the last")
            composeRule.waitUntil(TIMEOUT_MS) { showsTheCursor() }
        }
    }

    /** Once its text has come from another device, what is over the text goes on showing what changes there (#907). */
    @Test
    fun afterSyncChangedTheText_theTitleAndTheFiles_goOnShowingWhatChanges() {
        val id = insert(Note(header = "Plan", content = "Ask Leo."))
        open(Screen.Note(id)).use {
            waitFor(hasText("Ask Leo."))
            runBlocking {
                val saved = checkNotNull(notes.getNote(id))
                notes.update(saved.copy(content = "Ask Leo and Ana."), from = saved)
            }
            waitFor(hasText("Ask Leo and Ana."))

            composeRule.onNode(hasText("Plan") and hasSetTextAction()).performTextReplacement("Our plan")
            waitFor(hasText("Our plan"))

            val note = checkNotNull(runBlocking { database.noteDao().getNote(id) }).note.uuid
            val map = AttachmentEntity(newUuid(), "note", note, position = 0, name = "map.pdf", type = "application/pdf", size = 5, checksum = "c0ffee", attached = true)
            runBlocking { database.attachmentDao().save(listOf(map)) }
            waitFor(hasText("map.pdf", substring = true))
            runBlocking { database.attachmentDao().forget(map.uuid) }
            composeRule.waitUntil(TIMEOUT_MS) { !shows(hasText("map.pdf", substring = true)) }
        }
    }

    /** A note with a recording opens to be heard, without the keyboard, and can have another one (#907). */
    @Test
    fun withoutTheKeyboard_theToolsAreAtTheBottom_andANoteWithARecordingHasVoiceNoteToo() {
        val id = insertVoiceNote(Note(header = "Ideas", content = "Ask Leo."))
        open(Screen.Note(id)).use {
            waitFor(hasText("Ask Leo."))
            waitForTheToolsAtTheBottom()
            composeRule.onNode(hasContentDescription("Speak to type")).assertExists()
            composeRule.onNode(voiceNote).assertExists()
        }
    }

    /** Its words were corrected far down last time: it still opens to be heard. */
    @Test
    fun aLongVoiceNote_opensAtItsTop_withItsPlayer() {
        val lines = (1..80).joinToString("\n") { "Line $it" }
        val id = insertVoiceNote(Note(header = "Ideas", content = lines, scroll = 1_500, cursor = lines.length))
        open(Screen.Note(id)).use {
            waitFor(hasText(lines))
            composeRule.waitForIdle()
            assertEquals("Where the title starts", 64f, places(hasText("Ideas")).single().top, 0.6f)
        }
    }

    /** The places and sizes of the design that the owner chose, on a phone of any width. */
    @Test
    fun theBarAndTheTools_haveTheWebsPlacesAndSizes() {
        val id = insert(Note(header = "Groceries", content = "Milk"))
        open(Screen.Note(id)).use {
            waitFor(hasText("Saved"))
            val width = node(more).run { window(this).width / layoutInfo.density.density }

            val (back, saved, share, dots) = places(hasContentDescription("Back"), hasText("Saved"), hasContentDescription("Share"), more)
            assertPlace("Back", Rect(4f, 4f, 52f, 52f), back)
            assertEquals("The space after Saved", 6f, width - 102 - saved.right, 0.6f)
            assertPlace("Share", Rect(width - 102, 4f, width - 54, 52f), share)
            assertPlace("⋯", Rect(width - 52, 4f, width - 4, 52f), dots)

            val (title, text) = places(hasText("Groceries"), hasText("Milk"))
            assertEquals("Where the title starts", 64f, title.top, 0.6f)
            assertEquals("The space over the text", 16f, text.top - title.bottom, 0.6f)

            val (paperclip, microphone, pill) = places(addFiles, hasContentDescription("Speak to type"), voiceNote)
            assertPlace("The paperclip", Rect(6f, paperclip.top, 52f, paperclip.top + 46), paperclip)
            assertPlace("The microphone", Rect(52f, paperclip.top, 98f, paperclip.top + 46), microphone)
            assertEquals("The space after Voice note", 12f, width - pill.right, 0.6f)
        }
    }

    private fun assertPlace(name: String, expected: Rect, place: Rect) {
        listOf(expected.left to place.left, expected.top to place.top, expected.right to place.right, expected.bottom to place.bottom)
            .forEach { (one, other) -> assertEquals("$name: $place in place of $expected", one, other, 1f) }
    }

    @Test
    fun more_saysWhenTheNoteWasEdited_andHasItsTextSizesAndDelete() {
        val id = insert(Note(header = "Groceries", content = "Milk and eggs"))
        open(Screen.Note(id)).use {
            val text = hasText("Milk and eggs") and hasSetTextAction()
            waitFor(text)
            assertEquals(16.5.sp, layoutOf(node(text)).layoutInput.style.fontSize)

            tap(more)
            waitFor(hasText("Edited just now · 3 words"))
            tap(hasText("Text size"))
            waitFor(hasText("Small") and isSelected())
            tap(hasText("Large"))
            composeRule.waitUntil(TIMEOUT_MS) { layoutOf(node(text)).layoutInput.style.fontSize == 24.sp }

            tap(more)
            tap(hasText("Delete note"))
            composeRule.waitUntil(TIMEOUT_MS) { runBlocking { notes.getNotes() }.isEmpty() }
        }
    }

    /** As on AI Multi, which says so on the list that it goes back to. */
    @Test
    fun aNoteDeletedOnItsPage_comesBackWithUndo_asItWasTyped() {
        val id = insert(Note(header = "Groceries", content = "Milk and eggs"))
        open(Screen.Note(id)).use {
            val text = hasText("Milk and eggs") and hasSetTextAction()
            waitFor(text)
            composeRule.onNode(text).performTextReplacement("Milk, eggs and bread")
            tap(more)
            tap(hasText("Delete note"))
            waitFor(hasText("Moved to Trash") and hasText("Groceries"))
            composeRule.waitUntil(TIMEOUT_MS) { runBlocking { notes.getNotes() }.isEmpty() }

            tap(hasText("Undo") and hasClickAction())
            waitFor(hasText("Groceries") and hasText("Milk, eggs and bread", substring = true))
            assertEquals(listOf("Milk, eggs and bread"), runBlocking { notes.getNotes() }.map { it.content })
        }
    }

    @Test
    fun theNotesEvent_isUnderItsTitle_andOpensInTheCalendar_untilItsGone() {
        val tour = runBlocking {
            val event = Event(title = "Tram tour", description = "Bring water", date = LocalDate.now().toString())
            event.copy(id = events.insert(event))
        }
        val id = insert(Note(header = "Ideas for the trip", content = "Ask Leo.", attachmentUri = eventBox(tour.id)))
        val chip = hasContentDescription("Event: Tram tour, today") and hasClickAction()
        open(Screen.Note(id)).use { scenario ->
            waitFor(chip)
            val (title, event) = places(hasText("Ideas for the trip"), chip)
            assertEquals("The space over it", 10f, event.top - title.bottom, 0.6f)
            assertEquals("Its height", 30f, event.height, 0.6f)

            tap(chip)
            waitFor(hasText("Bring water")) // The event's own sheet, in the calendar.
            runBlocking { events.moveToTrash(tour) }
            composeRule.openLink(Screen.Note(id))
            waitFor(hasText("Ask Leo."))
            composeRule.waitUntil(TIMEOUT_MS) { !shows(chip) }
            scenario.onActivity { it.finish() }
        }
    }
}
