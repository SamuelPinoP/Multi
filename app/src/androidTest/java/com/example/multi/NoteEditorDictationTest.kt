package com.example.multi

import android.Manifest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isNotEnabled
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performTextInput
import androidx.room.Room
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.multi.data.EventDatabase
import com.example.multi.data.PrivateAudioFiles
import com.example.multi.data.RoomNotesRepository
import com.example.multi.data.SpeechEvent
import com.example.multi.data.SpeechToText
import com.example.multi.di.ServiceLocator
import com.example.multi.ui.navigation.Screen
import com.example.multi.ui.navigation.linkIntent
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * Speaking in the note editor, through its ViewModel, with a recognizer the
 * test speaks into: the words show while the person speaks, and what was said
 * goes in at the cursor. The notes are kept in memory and in the test's own
 * folder, not in the phone's database or among its recordings.
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
class NoteEditorDictationTest {

    @get:Rule
    val composeRule = createEmptyComposeRule()

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private lateinit var database: EventDatabase
    private lateinit var notes: RoomNotesRepository
    private val speech = TestSpeechToText()

    @Before
    fun setUp() {
        instrumentation.uiAutomation.grantRuntimePermission(context.packageName, Manifest.permission.RECORD_AUDIO)
        database = Room.inMemoryDatabaseBuilder(context, EventDatabase::class.java).build()
        val recordings = PrivateAudioFiles(File(context.cacheDir, "audio"))
        notes = RoomNotesRepository(database, recordings, ServiceLocator.provideAttachedFiles(context))
        ServiceLocator.setNotesRepository(notes)
        ServiceLocator.setAudioFiles(recordings)
        ServiceLocator.setAudioRecorder(null) // Makes the app's recorder again, with this folder.
        ServiceLocator.setSpeechToText(speech)
    }

    @After
    fun tearDown() {
        ServiceLocator.setNotesRepository(null)
        ServiceLocator.setAudioFiles(null)
        ServiceLocator.setAudioRecorder(null)
        ServiceLocator.setSpeechToText(null)
        database.close()
    }

    private fun openNotes() = ActivityScenario.launch<MainActivity>(linkIntent(context, Screen.Notes))

    private fun openNewNote() = openNotes().also {
        waitFor("No notes yet")
        composeRule.onNodeWithText("New note").tap()
        waitFor("Start writing")
    }

    private fun waitFor(text: String) = composeRule.waitUntilAtLeastOneExists(hasText(text), TIMEOUT_MS)

    /** Taps the microphone and lets the recognizer start. */
    private fun speak() {
        composeRule.onNodeWithContentDescription("Speak to type").tap()
        composeRule.waitForIdle()
    }

    @Test
    fun theWordsShowWhileSpeaking_thenGoInTheNote() {
        openNewNote().use {
            speak()
            speech.hear(SpeechEvent.Ready)
            speech.hear(SpeechEvent.Partial("buy milk"))

            composeRule.onNodeWithText("buy milk").assertIsDisplayed()
            composeRule.onNodeWithContentDescription("Stop listening").assertIsDisplayed()

            speech.hear(SpeechEvent.Final("buy milk and eggs"))

            composeRule.onNodeWithText("Buy milk and eggs").assertIsDisplayed()
            composeRule.onNodeWithContentDescription("Speak to type").assertIsDisplayed()
        }
    }

    @Test
    fun theWordsGoInTheTitle_whenItWasLastTypedIn() {
        openNewNote().use {
            composeRule.onNodeWithText("Title").tap()
            speak()
            speech.hear(SpeechEvent.Final("groceries"))

            composeRule.onNodeWithText("Groceries").assertIsDisplayed()
            composeRule.onNodeWithText("Start writing").assertIsDisplayed()
        }
    }

    @Test
    fun theWordsGoWhereTheCursorIs_inTheMiddleOfTheText_andTheCursorFollowsThem() {
        val text = "Buy milk. Call the plumber."
        val id = runBlocking { notes.insert(Note(header = "Today", content = text, cursor = "Buy milk".length)) }
        ActivityScenario.launch<MainActivity>(linkIntent(context, Screen.Note(id))).use {
            waitFor(text)
            speak()
            speech.hear(SpeechEvent.Final("and eggs"))
            waitFor("Buy milk and eggs. Call the plumber.")

            composeRule.onNode(hasSetTextAction() and hasText("Call the plumber", substring = true)).performTextInput(", six")

            waitFor("Buy milk and eggs, six. Call the plumber.")
        }
    }

    /** The widget opens the note again before the recognizer has said what it heard in the first editor (#799). */
    @Test
    fun theWordsGoInAfterWhatWasTypedInAnotherEditorOfTheNote() {
        openNewNote().use { scenario ->
            composeRule.onAllNodes(hasSetTextAction())[1].performTextInput("Buy milk.")
            composeRule.waitUntil(TIMEOUT_MS) { runBlocking { notes.getNotes() }.isNotEmpty() }
            val note = runBlocking { notes.getNotes() }.single().id
            speak()
            speech.hear(SpeechEvent.Ready)

            composeRule.openLink(Screen.Note(note))
            speech.hear(SpeechEvent.Final("call Ana"))
            waitFor("Buy milk.")
            composeRule.onAllNodes(hasSetTextAction())[1].performTextInput(" Buy eggs.")
            scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }

            waitFor("Buy milk. Buy eggs. Call Ana")
        }
    }

    @Test
    fun aNoteInTheTrash_hasNoMicrophone() {
        runBlocking {
            val id = notes.insert(Note(header = "Old list", content = "Milk"))
            notes.moveToTrash(listOf(checkNotNull(notes.getNote(id))))
        }
        openNotes().use {
            composeRule.onNodeWithContentDescription("More options").tap()
            composeRule.onNodeWithText("Trash").tap()
            val trashed = hasText("Old list")
            composeRule.waitUntilAtLeastOneExists(trashed, TIMEOUT_MS) // The trash opens before it has read its notes.
            composeRule.onNode(trashed).tap()
            composeRule.waitUntilAtLeastOneExists(hasText("Old list") and isNotEnabled(), TIMEOUT_MS)
            composeRule.onNodeWithText("Old list").assertIsDisplayed()
            composeRule.onNodeWithContentDescription("Speak to type").assertDoesNotExist()
        }
    }

    @Test
    fun aPhoneWithoutSpeechToText_hasNoMicrophone() {
        ServiceLocator.setSpeechToText(TestSpeechToText(available = false))

        openNewNote().use {
            composeRule.onNodeWithText("Start writing").assertIsDisplayed()
            composeRule.onNodeWithContentDescription("Speak to type").assertDoesNotExist()
        }
    }

    /** A recognizer that reports what the test [hear]s. */
    private class TestSpeechToText(private val available: Boolean = true) : SpeechToText {
        @Volatile
        private var session: Channel<SpeechEvent>? = null

        override fun isAvailable() = available

        override fun listen(): Flow<SpeechEvent> = flow {
            val events = Channel<SpeechEvent>(Channel.UNLIMITED)
            session = events
            for (event in events) {
                emit(event)
                if (event is SpeechEvent.Final || event is SpeechEvent.Failed) break
            }
        }

        override fun stop() = Unit

        fun hear(event: SpeechEvent) {
            checkNotNull(session) { "Not listening" }.trySend(event)
        }
    }
}
