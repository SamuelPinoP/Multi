package com.example.multi

import android.Manifest
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.KeyCharacterMap
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.BaseInputConnection
import android.view.inputmethod.ExtractedTextRequest
import android.view.inputmethod.InputConnection
import android.view.inputmethod.InputMethodManager
import android.view.inspector.WindowInspector
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.platform.InterceptPlatformTextInput
import androidx.compose.ui.platform.PlatformTextInputInterceptor
import androidx.compose.ui.platform.PlatformTextInputMethodRequest
import androidx.compose.ui.platform.PlatformTextInputSession
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getAllSemanticsNodes
import androidx.compose.ui.semantics.getOrNull
import androidx.core.view.descendants
import androidx.room.Room
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.multi.data.EventDatabase
import com.example.multi.data.PrivateAudioFiles
import com.example.multi.data.RoomNotesRepository
import com.example.multi.data.SharedDraftStore
import com.example.multi.di.ServiceLocator
import com.example.multi.ui.aibar.AiBarPlace
import com.example.multi.ui.aibar.AiBarPreferences
import com.example.multi.ui.aibar.AiBarViewModel
import com.example.multi.ui.home.QUICK_ADD_BOX
import com.example.multi.ui.navigation.FirstScreen
import com.example.multi.ui.navigation.MultiApp
import com.example.multi.ui.navigation.Screen
import com.example.multi.util.LastVisitedPreferences
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * Typing faster than the app draws loses no letter (#766), also in a note,
 * which starts its sentences with a capital that the keyboard didn't type
 * (#863). Compose's test rule has the app draw each letter before the next one
 * comes, which hides this, so these tests do without it. The notes are kept in
 * memory, not in the phone's database.
 */
@RunWith(AndroidJUnit4::class)
class TypingFastTest {

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val drafts = SharedDraftStore(context, DRAFTS_FILE)
    private lateinit var database: EventDatabase
    private lateinit var notes: RoomNotesRepository
    private lateinit var app: ActivityScenario<*>

    /** Where the phone has the bar, which the test puts back. */
    private val placeBefore = AiBarPreferences.place(context)

    @Before
    fun setUp() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            instrumentation.uiAutomation.grantRuntimePermission(context.packageName, Manifest.permission.POST_NOTIFICATIONS)
        }
        LastVisitedPreferences.forget(context)
        AiBarPreferences.setPlace(context, AiBarPlace.BAR)
        context.getSharedPreferences(DRAFTS_FILE, 0).edit().clear().commit()
        ServiceLocator.setDraftStore(drafts)
        database = Room.inMemoryDatabaseBuilder(context, EventDatabase::class.java).build()
        val recordings = PrivateAudioFiles(File(context.cacheDir, "typing-fast-test"))
        notes = RoomNotesRepository(database, recordings, ServiceLocator.provideAttachedFiles(context))
        ServiceLocator.setNotesRepository(notes)
        ServiceLocator.setAudioFiles(recordings)
        ServiceLocator.setAudioRecorder(null) // Makes the app's recorder again, with this folder.
    }

    @After
    fun tearDown() {
        app.close()
        ServiceLocator.setDraftStore(null)
        ServiceLocator.setNotesRepository(null)
        ServiceLocator.setAudioFiles(null)
        ServiceLocator.setAudioRecorder(null)
        AiBarPreferences.setPlace(context, placeBefore)
        LastVisitedPreferences.forget(context) // So the next test's app opens on the home screen.
        database.close()
    }

    /** Opens the app, and waits until a box is ready to type in: the one called [name], or the one that has the focus anyway. */
    private fun openOn(name: String? = null) {
        app = ActivityScenario.launch(MainActivity::class.java)
        if (name != null) {
            waitFor("\"$name\" isn't on the screen") {
                tap { name in it.config.getOrElse(SemanticsProperties.ContentDescription) { emptyList() } }
            }
        }
        val keyboard = context.getSystemService(InputMethodManager::class.java)
        waitFor("No box is ready to type in") { keyboard.isAcceptingText }
    }

    /**
     * Opens the app on [note], with a [TestKeyboard] in the place of the phone's own, and waits until that is in the
     * note's text. The note puts the cursor there just after it shows, and would take it back from a title that is
     * tapped before (#882).
     */
    @OptIn(ExperimentalComposeUiApi::class)
    private fun openOn(note: Note): TestKeyboard {
        val keyboard = TestKeyboard()
        val screen = Screen.Note(runBlocking { notes.insert(note) })
        app = ActivityScenario.launch(ComponentActivity::class.java).onActivity { activity ->
            activity.setContent {
                InterceptPlatformTextInput(keyboard) { MultiApp(FirstScreen(screen), links = emptyFlow(), onNotNow = {}) }
            }
        }
        waitFor("The keyboard isn't in the text") { keyboard.isIn(note.content) }
        return keyboard
    }

    /** Taps the first box that [isIt], and says whether it was there. */
    private fun tap(isIt: (SemanticsNode) -> Boolean): Boolean {
        var isThere = false
        instrumentation.runOnMainSync {
            isThere = nodes().firstOrNull(isIt)?.config?.getOrNull(SemanticsActions.OnClick)?.action?.invoke() == true
        }
        return isThere
    }

    /** What is on the screen. */
    private fun nodes(): List<SemanticsNode> = WindowInspector.getGlobalWindowViews()
        .flatMap { window -> (window as ViewGroup).descendants }
        .filterIsInstance<ViewRootForTest>()
        .flatMap { it.semanticsOwner.getAllSemanticsNodes(mergingEnabled = true) }

    private fun waitFor(what: String, condition: () -> Boolean) {
        val end = SystemClock.uptimeMillis() + TIMEOUT_MS
        while (!condition()) {
            if (SystemClock.uptimeMillis() > end) throw AssertionError(what)
            SystemClock.sleep(200)
        }
    }

    /**
     * Types [SENTENCE] without waiting for the app to show any of it, and returns what [box] has of it in the end.
     *
     * The keys go straight to the app's window. Through Android, they would go to the keyboard first, which is late on
     * a phone that has just started, and would leave the phone out of touch mode for the tests after this one.
     */
    private fun typeInto(box: String): String? {
        val keys = KeyCharacterMap.load(KeyCharacterMap.VIRTUAL_KEYBOARD).getEvents(SENTENCE.toCharArray())
        instrumentation.runOnMainSync {
            val window = WindowInspector.getGlobalWindowViews().first { it.hasWindowFocus() }
            // A letter is two of them, its key going down and up, so some letters come before the one before them shows.
            keys.forEachIndexed { index, key -> window.postDelayed({ window.dispatchKeyEvent(key) }, index * KEY_MS) }
        }
        return inTheEnd(SENTENCE) { drafts.draft(box)?.get("text") }
    }

    /** What [read] says once it's [expected], or when it still isn't after a long time. */
    private fun <T> inTheEnd(expected: T, read: () -> T): T {
        val end = SystemClock.uptimeMillis() + TIMEOUT_MS
        while (read() != expected && SystemClock.uptimeMillis() < end) SystemClock.sleep(200)
        return read()
    }

    /** What the boxes of the note that is open show: its title, then its text. */
    private fun shown(): List<String> {
        var texts = emptyList<String>()
        instrumentation.runOnMainSync { texts = nodes().mapNotNull { it.config.getOrNull(SemanticsProperties.EditableText)?.text } }
        return texts
    }

    /** The only note, as it is saved. */
    private fun saved(): Note = runBlocking { notes.getNotes() }.single()

    @Test
    fun theAiBar_keepsEachLetter() {
        drafts.keep(AiBarViewModel.BOX, mapOf("open" to "true")) // The person left it open.
        openOn()

        assertEquals(SENTENCE, typeInto(AiBarViewModel.BOX))
    }

    @Test
    fun theQuickAddLine_keepsEachLetter() {
        openOn("Quick add a task")

        assertEquals(SENTENCE, typeInto(QUICK_ADD_BOX))
    }

    @Test
    fun aNotesTitle_keepsEachSmallLetter_andStartsItsSentencesWithACapital() {
        val keyboard = openOn(Note(content = "Buy milk."))
        waitFor("The title isn't on the screen") { tap { it.config.getOrNull(SemanticsProperties.EditableText)?.text == "" } }
        waitFor("The keyboard isn't in the title") { keyboard.isIn("") }

        keyboard.type("hello there. next one")

        assertEquals("Hello there. Next one", inTheEnd("Hello there. Next one") { saved().header })
        assertEquals(listOf("Hello there. Next one", "Buy milk."), shown())
    }

    @Test
    fun aNotesText_keepsEachSmallLetter_andTheCursorInItsMiddle() {
        val keyboard = openOn(Note(header = "Plans", content = "Buy milk. Call Ana.", cursor = "Buy milk. ".length))

        keyboard.type("hello there. next one. ")

        val expected = "Buy milk. Hello there. Next one. Call Ana." to "Buy milk. Hello there. Next one. ".length
        assertEquals(expected, inTheEnd(expected) { saved().run { content to cursor } })
        assertEquals(listOf("Plans", expected.first), shown())
    }

    /**
     * A keyboard that types small letters only, in the place of the phone's own, which shows and types nothing.
     *
     * Like any keyboard, it isn't part of the app: Android tells it [LATE_MS] later that the box has a new connection for
     * it, and what it types on the old one until then is lost.
     */
    @OptIn(ExperimentalComposeUiApi::class)
    private inner class TestKeyboard : PlatformTextInputInterceptor {
        private val mainThread = Handler(Looper.getMainLooper())
        private var connection: InputConnection? = null

        override suspend fun interceptStartInputMethod(
            request: PlatformTextInputMethodRequest,
            nextHandler: PlatformTextInputSession,
        ): Nothing = nextHandler.startInputMethod { box ->
            val new = request.createInputConnection(box)
            mainThread.postDelayed({ connection = new }, LATE_MS)
            object : BaseInputConnection(View(context), true) {
                override fun closeConnection() {
                    super.closeConnection()
                    new.closeConnection()
                }
            }
        }

        /** Whether it types into the box that has this [text]. */
        fun isIn(text: String): Boolean {
            var read: CharSequence? = null
            instrumentation.runOnMainSync { read = connection?.getExtractedText(ExtractedTextRequest(), 0)?.text }
            return read?.toString() == text
        }

        /** Types [text] without waiting for the app to show any of it. */
        fun type(text: String) = text.forEachIndexed { index, letter ->
            mainThread.postDelayed({ connection?.commitText(letter.toString(), 1) }, index * LETTER_MS)
        }
    }

    private companion object {
        const val DRAFTS_FILE = "typing-fast-test"
        const val KEY_MS = 5L
        const val LETTER_MS = 10L
        const val LATE_MS = 50L
        const val SENTENCE = "The quick brown fox jumps over the lazy dog and then asks what else is due today"
    }
}
