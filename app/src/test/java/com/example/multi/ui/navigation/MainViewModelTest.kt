package com.example.multi.ui.navigation

import com.example.multi.Note
import com.example.multi.Task
import com.example.multi.TrashedEvent
import com.example.multi.TrashedNote
import com.example.multi.data.EventsRepository
import com.example.multi.data.NotesRepository
import com.example.multi.data.TasksRepository
import com.example.multi.data.account.AccountStatus
import com.example.multi.data.account.AiMultiAccount
import com.example.multi.data.account.LogOut
import com.example.multi.testutil.FakeAiMultiAccount
import com.example.multi.testutil.FakeEventsRepository
import com.example.multi.testutil.FakeLogOut
import com.example.multi.testutil.FakeNotesRepository
import com.example.multi.testutil.FakeTasksRepository
import com.example.multi.ui.calendar.CalendarView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.LocalDate

/**
 * The screen the app opens on (#756), the offer to sign in before it (#850),
 * and the trash it empties then. Coroutines start at once here, as they do on
 * the phone's main thread, so a screen that is there without waiting is there
 * for the app's first frame.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class MainViewModelTest {

    private val dispatcher = UnconfinedTestDispatcher()
    private val day = 24L * 60 * 60 * 1000
    private val now = 100 * day

    private val groceries = Note(id = 5, header = "Groceries", content = "Milk", created = 1, lastOpened = 2)
    private val oldNote = TrashedNote(id = 6, header = "Old", content = "", created = 1, deleted = now - day)
    private val account = FakeAiMultiAccount()

    /** Whether the person has answered the offer to sign in, which the phone keeps from one start to the next. */
    private var isOfferAnswered = true

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun open(
        lastRoute: String?,
        link: Screen? = null,
        lastSection: Section? = null,
        notes: NotesRepository = FakeNotesRepository(listOf(groceries), listOf(oldNote), now = { now }),
        events: EventsRepository = FakeEventsRepository(),
        tasks: TasksRepository = FakeTasksRepository(),
        isMakingAudioNote: Boolean = false,
        account: AiMultiAccount? = this.account,
        logOut: LogOut? = null,
    ) = MainViewModel(
        link, lastRoute, lastSection, notes, events, tasks, { isMakingAudioNote },
        account, isOfferAnswered, answerOffer = { isOfferAnswered = true }, logOut = logOut,
    )

    /** The screen the app opens on, without its section. */
    private val MainViewModel.first: Screen? get() = firstScreen.value?.screen

    /** The activity starts over then, and the one after it isn't told of the same time again (#909). */
    @Test
    fun loggingOut_isSaidOnce_toTheAppThatWasOpenThen() = runTest(dispatcher) {
        val logOut = FakeLogOut()
        val said = mutableListOf<Int>()
        fun openAndListen() = open(lastRoute = null, logOut = logOut).also { backgroundScope.launch { it.loggedOut.toList(said) } }
        openAndListen()
        assertEquals(emptyList<Int>(), said)

        logOut.times.value = 1
        assertEquals(listOf(1), said)

        openAndListen()
        assertEquals(listOf(1), said)
    }

    @Test
    fun theFirstTime_opensHome() {
        assertEquals(Screen.Home, open(lastRoute = null).first)
    }

    @Test
    fun theScreenThePersonLeft_opensAgain_withoutWaiting() {
        listOf(
            Screen.Home, Screen.Notes, Screen.Tasks(), Screen.Projects, Screen.Calendar(), Screen.WeeklyGoals(),
            Screen.Record, Screen.Account, Screen.Assistant, Screen.Trash(), Screen.Settings, Screen.Chats, Screen.Chat("site"),
        ).forEach { assertEquals(it, open(lastRoute = it.route).first) }
    }

    @Test
    fun aScreenThatTheCalendarTabReplaced_opensItsView() {
        assertEquals(Screen.Calendar(view = CalendarView.AGENDA), open(lastRoute = "events").first)
        assertEquals(Screen.Calendar(view = CalendarView.GOALS), open(lastRoute = "goals-calendar").first)
    }

    @Test
    fun aTrashOfOneKind_fromBeforeThereWasOneTrash_opensTheTrash() {
        assertEquals(Screen.Trash(), open(lastRoute = "note-trash").first)
        assertEquals(Screen.Trash(), open(lastRoute = "event-trash").first)
    }

    @Test
    fun aScreenThatNoLongerExists_opensHome() {
        listOf("", "statistics", "note", "note/", "note/five", "note/5/6", "notes/5").forEach {
            assertEquals(it, Screen.Home, open(lastRoute = it).first)
        }
    }

    @Test
    fun theAiMultiPage_inABuildWithoutIt_opensSettings() {
        assertEquals(Screen.Settings, open(lastRoute = "account", account = null).first)
        assertEquals(Screen.Home, open(lastRoute = "assistant", account = null).first)
        assertEquals(Screen.Home, open(lastRoute = "chat/site", account = null).first)
    }

    @Test
    fun theFirstTime_theOfferToSignInComesFirst_untilNotNow() = runTest(dispatcher) {
        isOfferAnswered = false
        account.status.value = AccountStatus.SignedOut
        val viewModel = open(lastRoute = "notes")
        assertEquals(FirstScreen(Screen.Notes, isReopened = true, offersSignIn = true), viewModel.firstScreen.value)
        assertFalse("Closing the app isn't an answer", isOfferAnswered)

        viewModel.declineOffer()
        assertEquals(FirstScreen(Screen.Notes, isReopened = true), viewModel.firstScreen.value)
        assertTrue(isOfferAnswered)
        assertEquals("Never again", FirstScreen(Screen.Notes, isReopened = true), open(lastRoute = "notes").firstScreen.value)
    }

    @Test
    fun theOffer_waitsUntilThePhoneKnowsWhetherItIsSignedIn_butNotForLong() = runTest(dispatcher) {
        isOfferAnswered = false
        val viewModel = open(lastRoute = null)
        assertNull(viewModel.firstScreen.value)
        account.status.value = AccountStatus.SignedOut
        assertEquals(FirstScreen(Screen.Home, offersSignIn = true), viewModel.firstScreen.value)

        account.status.value = null
        val slow = open(lastRoute = null)
        advanceTimeBy(3_001)
        assertEquals("The app opens as it always has", FirstScreen(Screen.Home), slow.firstScreen.value)
        assertFalse("The next start can make the offer", isOfferAnswered)
    }

    @Test
    fun aPhoneThatIsSignedIn_orThatAiMultiSignedOut_neverSeesTheOffer() = runTest(dispatcher) {
        listOf(AccountStatus.Connected(canWrite = true), AccountStatus.Disconnected).forEach {
            isOfferAnswered = false
            account.status.value = it
            assertEquals("$it", FirstScreen(Screen.Home), open(lastRoute = null).firstScreen.value)
            assertTrue("Not after logging out either", isOfferAnswered)
        }
    }

    @Test
    fun aBuildWithoutAiMulti_offersNothing_andWaitsForNothing() {
        isOfferAnswered = false
        assertEquals(FirstScreen(Screen.Home), open(lastRoute = null, account = null).firstScreen.value)
    }

    @Test
    fun signingInThere_opensTheAppsFirstScreen() = runTest(dispatcher) {
        isOfferAnswered = false
        account.status.value = AccountStatus.SignedOut
        val viewModel = open(lastRoute = null, notes = FakeNotesRepository())

        account.status.value = AccountStatus.Connected(canWrite = true)

        assertEquals(FirstScreen(Screen.Home), viewModel.firstScreen.value)
        assertTrue(isOfferAnswered)
    }

    @Test
    fun signingInThere_opensTheScreenThePersonLeft_whateverIsOnThePhone() = runTest(dispatcher) {
        isOfferAnswered = false
        account.status.value = AccountStatus.SignedOut
        val viewModel = open(lastRoute = "tasks", notes = FakeNotesRepository(listOf(groceries)))
        assertEquals(FirstScreen(Screen.Tasks(), isReopened = true, offersSignIn = true), viewModel.firstScreen.value)

        account.status.value = AccountStatus.Connected(canWrite = true)

        assertEquals("The question about it comes over that screen", FirstScreen(Screen.Tasks(), isReopened = true), viewModel.firstScreen.value)
    }

    @Test
    fun whatIsOnlyOnThePhone_opensAgain_inABuildWithAiMulti() {
        assertEquals(FirstScreen(Screen.OnlyHere, Section.SETTINGS, isReopened = true), open(lastRoute = "only-here").firstScreen.value)
        assertEquals(Screen.Settings, open(lastRoute = "only-here", account = null).first)
    }

    @Test
    fun aLink_comesBeforeTheOffer_whichTheNextStartMakes() = runTest(dispatcher) {
        isOfferAnswered = false
        account.status.value = AccountStatus.SignedOut
        val opened = open(lastRoute = null, link = Screen.Note(5))
        assertEquals(FirstScreen(Screen.Note(5), isLink = true), opened.firstScreen.value)

        val offering = open(lastRoute = null)
        offering.hideOffer() // A link arrived while it showed.
        assertEquals(FirstScreen(Screen.Home), offering.firstScreen.value)
        assertFalse(isOfferAnswered)

        account.status.value = AccountStatus.Connected(canWrite = true) // In Settings.
        assertTrue(isOfferAnswered)
        assertEquals("Nobody is taken anywhere", FirstScreen(Screen.Home), offering.firstScreen.value)
    }

    @Test
    fun aNote_opensAgain_onceThePhoneHasFoundIt() = runTest(dispatcher) {
        val viewModel = open(lastRoute = "note/5")
        assertNull(viewModel.first)

        advanceUntilIdle()

        assertEquals(Screen.Note(5), viewModel.first)
    }

    @Test
    fun aNoteThatWasDeleted_opensTheNotesList() = runTest(dispatcher) {
        val gone = open(lastRoute = "note/4")
        val inTheTrash = open(lastRoute = "note/6")
        advanceUntilIdle()

        assertEquals(Screen.Notes, gone.first)
        assertEquals(Screen.Notes, inTheTrash.first)
    }

    @Test
    fun aNoteInTheTrash_opensAgain_orTheTrashOnceItIsGone() = runTest(dispatcher) {
        val there = open(lastRoute = "trashed-note/6")
        val broughtBack = open(lastRoute = "trashed-note/5")
        advanceUntilIdle()

        assertEquals(Screen.TrashedNote(6), there.first)
        assertEquals(Screen.Trash(), broughtBack.first)
    }

    @Test
    fun aScreenThatMakesSomethingNew_opensItsList() {
        assertEquals(Screen.Notes, open(lastRoute = "new-note").first)
        assertEquals(Screen.Notes, open(lastRoute = "audio-note").first)
    }

    @Test
    fun aRecordingThatWentOnWithoutItsPage_opensItsPage() {
        assertEquals(Screen.AudioNote(), open(lastRoute = "audio-note", isMakingAudioNote = true).first)
        assertEquals(Screen.Notes, open(lastRoute = "new-note", isMakingAudioNote = true).first)
    }

    @Test
    fun aLink_opensItsScreen_notTheOneThePersonLeft() {
        val reminder = Screen.Calendar(day = LocalDate.of(2026, 12, 7))
        assertEquals(reminder, open(lastRoute = "notes", link = reminder).first)
        assertEquals(Screen.Note(9), open(lastRoute = "note/5", link = Screen.Note(9)).first)
    }

    @Test
    fun theScreenThePersonLeft_opensInTheSectionItWasIn() = runTest(dispatcher) {
        // A note opened from an event, in the Calendar tab (#758).
        val viewModel = open(lastRoute = "note/5", lastSection = Section.CALENDAR)
        advanceUntilIdle()

        assertEquals(FirstScreen(Screen.Note(5), Section.CALENDAR, isReopened = true), viewModel.firstScreen.value)
        assertEquals(FirstScreen(Screen.Tasks(), Section.TASKS, isReopened = true), open(lastRoute = "tasks", lastSection = Section.TASKS).firstScreen.value)
    }

    @Test
    fun aScreenWithoutItsSection_opensInItsOwn() = runTest(dispatcher) {
        val viewModel = open(lastRoute = "note/5")
        advanceUntilIdle()

        assertEquals(FirstScreen(Screen.Note(5), Section.NOTES, isReopened = true), viewModel.firstScreen.value)
        assertEquals(FirstScreen(Screen.Account, Section.SETTINGS, isReopened = true), open(lastRoute = "account").firstScreen.value)
    }

    @Test
    fun whatOpensInPlaceOfAScreen_opensInItsOwnSection() = runTest(dispatcher) {
        val viewModel = open(lastRoute = "note/4", lastSection = Section.CALENDAR)
        advanceUntilIdle()

        assertEquals(FirstScreen(Screen.Notes, Section.NOTES, isReopened = true), viewModel.firstScreen.value)
    }

    @Test
    fun aLink_opensInItsOwnSection() {
        assertEquals(
            FirstScreen(Screen.Note(9), Section.NOTES, isLink = true),
            open(lastRoute = "calendar", link = Screen.Note(9), lastSection = Section.CALENDAR).firstScreen.value,
        )
    }

    @Test
    fun theScreenThePersonLeft_isNoLink() = runTest(dispatcher) {
        val viewModel = open(lastRoute = "calendar", lastSection = Section.CALENDAR)
        advanceUntilIdle()

        assertEquals(FirstScreen(Screen.Calendar(), Section.CALENDAR, isLink = false, isReopened = true), viewModel.firstScreen.value)
    }

    /** The task sheet left open comes back over the first of these, and not over the others (#816). */
    @Test
    fun whereThePersonLeftOff_isReopened_butNoLink_andNotHomeAfterACrash() {
        fun isReopened(lastRoute: String?, link: Screen? = null) = open(lastRoute, link).firstScreen.value?.isReopened
        assertEquals(true, isReopened(lastRoute = "home"))
        assertEquals(true, isReopened(lastRoute = "settings"))
        assertEquals(false, isReopened(lastRoute = "notes", link = Screen.Note(5)))
        assertEquals("A crash forgets where the person was", false, isReopened(lastRoute = null))
    }

    @Test
    fun notesThatCannotBeRead_openHome() = runTest(dispatcher) {
        val notes = FakeNotesRepository(listOf(groceries), listOf(oldNote)).apply {
            failReads = true
            failObserve = true
        }
        val note = open(lastRoute = "note/5", notes = notes)
        val trashed = open(lastRoute = "trashed-note/6", notes = notes)
        advanceUntilIdle()

        assertEquals(Screen.Home, note.first)
        assertEquals(Screen.Home, trashed.first)
    }

    @Test
    fun opening_dropsWhatHasBeenInTheNotesEventsAndTasksTrashForOver30Days() = runTest(dispatcher) {
        val notes = FakeNotesRepository(
            initialTrash = listOf(
                TrashedNote(id = 1, header = "old", content = "", created = 0, deleted = now - 31 * day),
                TrashedNote(id = 2, header = "recent", content = "", created = 0, deleted = now - day),
            ),
            now = { now },
        )
        val events = FakeEventsRepository(
            initialTrash = listOf(
                TrashedEvent(id = 1, title = "old", description = "", date = null, deleted = now - 31 * day),
                TrashedEvent(id = 2, title = "recent", description = "", date = null, deleted = now - day),
            ),
            now = { now },
        )

        var time = now - 31 * day
        val tasks = FakeTasksRepository(listOf(Task(id = 1, title = "old"), Task(id = 2, title = "recent")), now = { time })
        tasks.moveToTrash(1)
        time = now - day
        tasks.moveToTrash(2)
        time = now

        // Whatever screen the app opens on.
        open(lastRoute = "goals", notes = notes, events = events, tasks = tasks)
        advanceUntilIdle()

        assertEquals(listOf(2L), notes.currentTrash.map { it.id })
        assertEquals(listOf(2L), events.currentTrash.map { it.id })
        assertEquals(listOf(2L), tasks.currentTrash.map { it.task.id })
    }

    @Test
    fun theFirstScreen_doesNotWaitForTheTrash() = runTest(dispatcher) {
        val slow = object : NotesRepository by FakeNotesRepository(listOf(groceries)) {
            override suspend fun purgeExpiredTrash(retentionMillis: Long) = awaitCancellation()
        }
        val viewModel = open(lastRoute = "note/5", notes = slow)
        advanceUntilIdle()

        assertEquals(Screen.Note(5), viewModel.first)
    }
}
