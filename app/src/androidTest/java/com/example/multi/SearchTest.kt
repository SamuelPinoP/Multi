package com.example.multi

import android.Manifest
import android.content.ContextWrapper
import android.content.SharedPreferences
import android.os.Build
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotFocused
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isHeading
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.room.Room
import androidx.room.withTransaction
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry
import androidx.test.runner.lifecycle.Stage
import com.example.multi.data.EventDatabase
import com.example.multi.data.PrivateAudioFiles
import com.example.multi.data.RoomEventsRepository
import com.example.multi.data.RoomNotesRepository
import com.example.multi.data.RoomTasksRepository
import com.example.multi.data.RoomWeeklyGoalsRepository
import com.example.multi.data.SharedDraftStore
import com.example.multi.data.SharedWeeklyGoalsPreferences
import com.example.multi.data.toEntity
import com.example.multi.di.ServiceLocator
import com.example.multi.util.LastVisitedPreferences
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.time.LocalDate

/**
 * Search in the whole app (#765): its button in the top bar, what it finds
 * while the person types, and the way to an item and back to the results.
 */
@RunWith(AndroidJUnit4::class)
class SearchTest {

    @get:Rule
    val composeRule = createEmptyComposeRule()

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private lateinit var database: EventDatabase
    private lateinit var notes: RoomNotesRepository
    private lateinit var events: RoomEventsRepository
    private lateinit var tasks: RoomTasksRepository
    private lateinit var goals: RoomWeeklyGoalsRepository
    private lateinit var goalsPreferences: SharedWeeklyGoalsPreferences
    private val today = LocalDate.now()

    /** Where the goals' descriptions and what was typed are kept: files of the test's own. */
    private val testFiles = object : ContextWrapper(context) {
        val names = mutableSetOf<String>()

        override fun getSharedPreferences(name: String, mode: Int): SharedPreferences {
            names += "$name-search-test"
            return super.getSharedPreferences("$name-search-test", mode)
        }
    }

    private val home = hasText("Good ", substring = true)
    private val searchButton = hasContentDescription("Search") and hasClickAction() and !hasSetTextAction()
    private val field = hasContentDescription("Search") and hasSetTextAction()
    private val nothingTyped = hasText("Search everything")
    private val titleBox = hasContentDescription("Title") and hasSetTextAction()
    private val nameBox = hasContentDescription("Name") and hasSetTextAction()

    /** What TalkBack says each time it changes: how many results there are. */
    private fun says(results: String) = hasText(results) and SemanticsMatcher.expectValue(SemanticsProperties.LiveRegion, LiveRegionMode.Polite)

    /** A result's row, as TalkBack reads it. */
    private fun result(words: String) = hasContentDescription(words, substring = true) and hasClickAction() and !hasSetTextAction()

    private fun tab(name: String) = hasText(name) and SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Tab)

    @Before
    fun setUp() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            instrumentation.uiAutomation.grantRuntimePermission(context.packageName, Manifest.permission.POST_NOTIFICATIONS)
        }
        LastVisitedPreferences.forget(context)
        database = Room.inMemoryDatabaseBuilder(context, EventDatabase::class.java).build()
        val recordings = PrivateAudioFiles(File(context.cacheDir, "search-test"))
        notes = RoomNotesRepository(database, recordings)
        events = RoomEventsRepository(database)
        tasks = RoomTasksRepository(database)
        goals = RoomWeeklyGoalsRepository(database)
        goalsPreferences = SharedWeeklyGoalsPreferences(testFiles)
        ServiceLocator.setNotesRepository(notes)
        ServiceLocator.setAudioFiles(recordings)
        ServiceLocator.setAudioRecorder(null) // Makes the app's recorder again, with this folder.
        ServiceLocator.setEventsRepository(events)
        ServiceLocator.setTasksRepository(tasks)
        ServiceLocator.setWeeklyGoalsRepository(goals)
        ServiceLocator.setWeeklyGoalsPreferences(goalsPreferences)
        ServiceLocator.setDraftStore(SharedDraftStore(testFiles, "drafts"))
    }

    @After
    fun tearDown() {
        instrumentation.runOnMainSync {
            val monitor = ActivityLifecycleMonitorRegistry.getInstance()
            Stage.entries.flatMap { monitor.getActivitiesInStage(it) }.forEach { it.finish() }
        }
        ServiceLocator.setNotesRepository(null)
        ServiceLocator.setAudioFiles(null)
        ServiceLocator.setAudioRecorder(null)
        ServiceLocator.setEventsRepository(null)
        ServiceLocator.setTasksRepository(null)
        ServiceLocator.setWeeklyGoalsRepository(null)
        ServiceLocator.setWeeklyGoalsPreferences(null)
        ServiceLocator.setDraftStore(null)
        testFiles.names.forEach { context.deleteSharedPreferences(it) }
        LastVisitedPreferences.forget(context) // So the next test's app opens on the home screen.
        database.close()
    }

    private fun waitFor(node: SemanticsMatcher) = composeRule.waitUntil(TIMEOUT_MS) {
        try {
            composeRule.onAllNodes(node).fetchSemanticsNodes().isNotEmpty()
        } catch (e: IllegalStateException) {
            false // One activity has closed and the next hasn't drawn yet.
        }
    }

    private fun look(at: String) {
        val list = composeRule.onNode(hasScrollToIndexAction()).fetchSemanticsNode()
        val window = (list.root as androidx.compose.ui.platform.ViewRootForTest).view
        var says = ""
        instrumentation.runOnMainSync {
            val i = androidx.core.view.ViewCompat.getRootWindowInsets(window)!!
            says = "ime=${i.getInsets(androidx.core.view.WindowInsetsCompat.Type.ime()).bottom} shown=${i.isVisible(androidx.core.view.WindowInsetsCompat.Type.ime())} bars=${i.getInsets(androidx.core.view.WindowInsetsCompat.Type.systemBars())} windowFocus=${window.hasWindowFocus()}"
        }
        val rows = list.children.map { "${it.boundsInWindow.top.toInt()}-${it.boundsInWindow.bottom.toInt()}" }
        val tabs = composeRule.onAllNodes(tab("Home")).fetchSemanticsNodes().size
        val focused = composeRule.onAllNodes(field and androidx.compose.ui.test.isFocused()).fetchSemanticsNodes().size
        android.util.Log.i("LOOK", "$at list=${list.boundsInWindow.top.toInt()}-${list.boundsInWindow.bottom.toInt()} rows=$rows all=${composeRule.onAllNodes(hasText("Show all 500 notes")).fetchSemanticsNodes().size} tabs=$tabs focused=$focused $says")
        java.io.FileInputStream(instrumentation.uiAutomation.executeShellCommand("dumpsys window displays").fileDescriptor).bufferedReader().readLines()
            .filter { "InsetsSource id" in it }.distinct().forEach { android.util.Log.i("LOOK", "$at ${it.trim()}") }
        File(context.externalCacheDir, "look-$at.png").outputStream().use { instrumentation.uiAutomation.takeScreenshot().compress(android.graphics.Bitmap.CompressFormat.PNG, 90, it) }
    }

    private fun waitUntilGone(node: SemanticsMatcher) = composeRule.waitUntil(TIMEOUT_MS) {
        composeRule.onAllNodes(node).fetchSemanticsNodes().isEmpty()
    }

    /** One item of each kind with "milk" in its title or its text, and one in the Trash of each that has it. */
    private fun saveItems() = runBlocking {
        tasks.insert(Task(title = "Buy MILK", dueDate = today))
        tasks.insert(Task(title = "Pay the rent"))
        tasks.moveToTrash(tasks.insert(Task(title = "Old milk")))
        events.insert(Event(title = "Milk tasting", description = "", date = today.plusDays(1).toString()))
        val oldEvent = events.insert(Event(title = "Old milk round", description = ""))
        events.moveToTrash(events.getEvents().first { it.id == oldEvent })
        notes.insert(Note(header = "Groceries", content = "Eggs, bread and milk"))
        val oldNote = notes.insert(Note(header = "Old milk prices", content = ""))
        notes.moveToTrash(listOf(checkNotNull(notes.getNote(oldNote))))
        val goal = goals.insert(WeeklyGoal(header = "Drink water", frequency = 3))
        goalsPreferences.setGoalDescription(goal, "Instead of milk")
    }

    /** Opens the app from its icon, on the screen it was left on. */
    private fun openApp() {
        ActivityScenario.launch(MainActivity::class.java)
    }

    /** Closes the app for good, as swiping it away from Recents does: Android keeps none of its screens or their state. */
    private fun closeApp() {
        composeRule.waitForTheKeyboard()
        val activity = activityInFront()
        instrumentation.runOnMainSync { activity.finishAndRemoveTask() }
        composeRule.waitUntil(TIMEOUT_MS) { activity.isDestroyed }
    }

    private fun openSearch() {
        waitFor(searchButton)
        composeRule.onNode(searchButton).performClick()
        waitFor(nothingTyped)
    }

    private fun type(words: String) = composeRule.onNode(field).performTextInput(words)

    private fun open(result: String) {
        waitFor(result(result))
        composeRule.onNode(result(result)).performClick()
    }

    private fun tap(button: String) = composeRule.onNode(hasText(button) and hasClickAction()).performClick()

    private fun pressBack() {
        composeRule.waitForIdle()
        val activity = activityInFront()
        instrumentation.runOnMainSync { activity.onBackPressedDispatcher.onBackPressed() }
    }

    @Test
    fun theWordsTyped_areFoundInEveryKind_andNothingInTheTrashIs() {
        saveItems()
        openApp()
        openSearch()
        composeRule.onNode(says("")).assertExists()
        composeRule.waitUntil(TIMEOUT_MS) { runCatching { composeRule.onNode(field).assertIsFocused() }.isSuccess }

        type("milk")

        waitFor(says("4 results for milk"))
        val headings = composeRule.onAllNodes(isHeading()).fetchSemanticsNodes().map { it.config[SemanticsProperties.ContentDescription] }
        assertEquals(listOf("Tasks", "Events", "Notes", "Goals").map { listOf(it, "1 result") }, headings)
        listOf("Buy MILK, due today", "Milk tasting, tomorrow", "Groceries", "Drink water, 0 of 3 days done. Instead of milk").forEach {
            composeRule.onNode(result(it)).assertExists()
        }
        composeRule.onNode(result("Old milk")).assertDoesNotExist()

        type(" eggs")
        waitFor(says("1 result for milk eggs"))
        composeRule.onNode(result("Groceries")).assertExists()

        // What is deleted meanwhile, as sync can, leaves the results.
        runBlocking { notes.moveToTrash(notes.getNotes()) }
        waitFor(says("No results for milk eggs"))
        waitFor(hasText("Nothing matches “milk eggs”"))

        composeRule.onNode(hasContentDescription("Clear")).performClick()
        waitFor(nothingTyped)
        composeRule.onNode(field).assertTextEquals("")
        composeRule.onNode(field).assertIsFocused()
    }

    @Test
    fun aNoteFound_opens_andBackReturnsToTheSameResults() {
        saveItems()
        openApp()
        waitFor(tab("Notes"))
        composeRule.onNode(tab("Notes")).performClick()
        waitFor(hasText("Groceries"))
        openSearch()
        type("milk")

        open("Groceries")
        waitFor(hasText("Eggs, bread and milk") and hasSetTextAction())
        pressBack()

        waitFor(says("4 results for milk"))
        composeRule.onNode(field).assertTextEquals("milk")
        composeRule.onNode(field).assertIsNotFocused()
        waitFor(tab("Notes"))
        composeRule.onNode(tab("Notes")).assertIsSelected()

        pressBack()
        waitFor(hasText("Groceries"))
        waitUntilGone(field)
        composeRule.onNode(searchButton).assertExists()
    }

    @Test
    fun aTask_anEvent_andAGoal_openOverTheResults_whichFollowWhatIsSaved() {
        saveItems()
        openApp()
        openSearch()
        type("milk")

        open("Buy MILK")
        waitFor(titleBox and hasText("Buy MILK"))
        composeRule.onNode(titleBox).performTextReplacement("Buy oat milk")
        tap("Save")
        waitUntilGone(titleBox)

        open("Milk tasting")
        waitFor(titleBox and hasText("Milk tasting"))
        composeRule.onNode(titleBox).performTextReplacement("Cheese and milk tasting")
        tap("Save event")
        waitUntilGone(titleBox)

        open("Drink water")
        waitFor(nameBox and hasText("Drink water"))
        composeRule.onNode(nameBox).performTextReplacement("Drink tea")
        tap("Save")
        waitUntilGone(nameBox)

        listOf("Buy oat milk", "Cheese and milk tasting", "Drink tea").forEach { waitFor(result(it)) }
        composeRule.onNode(says("4 results for milk")).assertExists()
        composeRule.onNode(field).assertTextEquals("milk")

        pressBack()
        waitFor(home)
        waitUntilGone(field)
    }

    /** As on any other page, what was on screen comes back when the app opens again (DESIGN.md, rule 1). */
    @Test
    fun theAppReopensOnTheSearch_withTheSheetThatWasOpen_andTheNextSearchStartsEmpty() {
        saveItems()
        openApp()
        openSearch()
        type("milk")
        open("Milk tasting")
        waitFor(titleBox)
        composeRule.onNode(titleBox).performTextReplacement("Milk and cheese")

        closeApp()
        openApp()

        waitFor(titleBox and hasText("Milk and cheese"))
        waitFor(says("4 results for milk"))
        composeRule.onNode(field).assertTextEquals("milk")
        composeRule.onNode(hasContentDescription("Close") and hasClickAction()).performClick()
        waitUntilGone(titleBox)

        pressBack()
        waitFor(home)
        openSearch()
        composeRule.onNode(field).assertTextEquals("")
    }

    /** The phone's work for a letter never holds up the next ones, and a card of hundreds draws only the rows on screen. */
    @Test
    fun withFiveThousandNotes_theResultsKeepUpWithTyping_andAllOfThemCanBeListed() {
        val text = "Water the plants, call the bank about the card, then plan the week. ".repeat(20)
        runBlocking {
            database.withTransaction {
                repeat(5_000) { i ->
                    // Every tenth has the word, deep in its text.
                    val note = Note(header = "Note $i", content = if (i % 10 == 0) text + "The Lighthouse, at $i" else text)
                    database.noteDao().insert(note.toEntity(uuid = "note-$i", updatedAt = i.toLong()))
                }
            }
        }
        openApp()
        openSearch()

        "lighthouse".forEach { type(it.toString()) }

        waitFor(says("500 results for lighthouse"))
        look("before")
        try { waitFor(hasText("Show all 500 notes")) } catch (e: Throwable) { look("timeout"); throw e }
        composeRule.onNode(hasScrollToIndexAction()).performTouchInput { swipeUp() }
        // The keyboard makes room for the results, and the tabs are back.
        waitFor(tab("Home"))
        composeRule.onNode(field).assertIsNotFocused()

        tap("Show all 500 notes")
        waitUntilGone(hasText("Show all 500 notes"))
        composeRule.onNode(hasScrollToIndexAction()).performScrollToIndex(500) // After the heading, the last of them.
        waitFor(result("The Lighthouse, at"))
        composeRule.onNode(says("500 results for lighthouse")).assertIsDisplayed()
    }
}
