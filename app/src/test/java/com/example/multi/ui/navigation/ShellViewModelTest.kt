package com.example.multi.ui.navigation

import com.example.multi.Event
import com.example.multi.Project
import com.example.multi.Task
import com.example.multi.ThemeChoice
import com.example.multi.TrashedEvent
import com.example.multi.TrashedNote
import com.example.multi.TrashedTask
import com.example.multi.data.account.AccountStatus
import com.example.multi.data.account.AiMultiAccount
import com.example.multi.data.chats.ChatAvailability
import com.example.multi.data.chats.ChatsState
import com.example.multi.data.chats.ProjectChat
import com.example.multi.data.chats.ProjectChats
import com.example.multi.data.sync.AiMultiSync
import com.example.multi.data.sync.FirstUpload
import com.example.multi.data.sync.ItemCounts
import com.example.multi.data.sync.SyncStatus
import com.example.multi.testutil.FakeAiMultiAccount
import com.example.multi.testutil.FakeAiMultiSync
import com.example.multi.testutil.FakeEventsRepository
import com.example.multi.testutil.FakeNotesRepository
import com.example.multi.testutil.FakeProjectChats
import com.example.multi.testutil.FakeTasksRepository
import com.example.multi.ui.aibar.AiBarPlace
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test

/** The shell around every screen (#758): the theme, what the menu lists and counts (#901), and who is signed in. */
@OptIn(ExperimentalCoroutinesApi::class)
class ShellViewModelTest {

    private val dispatcher = StandardTestDispatcher()
    private val notes = FakeNotesRepository(
        initialTrash = listOf(
            TrashedNote(id = 1, header = "Old", content = "", created = 1, deleted = 2),
            TrashedNote(id = 2, header = "Older", content = "", created = 1, deleted = 1),
        ),
    )
    private val dentist = Event(id = 3, title = "Dentist", description = "", date = null)
    private val events = FakeEventsRepository(
        initialEvents = listOf(dentist),
        initialTrash = listOf(TrashedEvent(id = 4, title = "Party", description = "", date = null, deleted = 1)),
    )
    private val tasks = FakeTasksRepository(
        initial = listOf(Task(id = 5, title = "Book the hotel", projectUuid = "trip")),
        projects = listOf(Project("trip", "Trip", null), Project("site", "Website", null)),
        initialTrash = listOf(TrashedTask(Task(id = 6, title = "Buy milk"), deleted = 1)),
    )

    /** The themes kept, in order. */
    private val saved = mutableListOf<ThemeChoice>()

    /** Where the AI bar was put, in order. */
    private val placed = mutableListOf<AiBarPlace>()

    /** Whether the calendar was to show tasks, in order. */
    private val calendarTasks = mutableListOf<Boolean>()

    /** The projects whose pages the menu was to show, in order. */
    private val openProjects = mutableListOf<Set<String>>()

    /** What sync says of two notes that were on the phone before the person signed in. */
    private val offered = FirstUpload.Offered(ItemCounts(notes = 2))

    private fun shell(
        theme: ThemeChoice = ThemeChoice.SYSTEM,
        aiBar: AiBarPlace = AiBarPlace.BAR,
        showsCalendarTasks: Boolean = true,
        openProjects: Set<String> = emptySet(),
        chats: ProjectChats? = null,
        account: AiMultiAccount? = null,
        sync: AiMultiSync? = null,
    ) = ShellViewModel(
        { theme }, { saved += it }, notes, events, tasks, { aiBar }, { placed += it }, { showsCalendarTasks },
        { calendarTasks += it }, { openProjects }, { this.openProjects += it }, chats, account, sync,
    )

    /** What the menu of [shell] shows once everything is read. */
    private fun TestScope.menuOf(shell: ShellViewModel): () -> MenuState {
        shell.menu.launchIn(backgroundScope)
        return { advanceUntilIdle().let { shell.menu.value } }
    }

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun theTheme_isTheOneKept() {
        assertEquals(ThemeChoice.DARK, shell(ThemeChoice.DARK).theme.value)
        assertEquals(ThemeChoice.SYSTEM, shell().theme.value)
    }

    @Test
    fun aThemeChosen_showsAtOnce_andIsKept() {
        val shell = shell()
        shell.choose(ThemeChoice.LIGHT)

        assertEquals(ThemeChoice.LIGHT, shell.theme.value)
        assertEquals(listOf(ThemeChoice.LIGHT), saved)
    }

    /** The menu always has Chats, as the web's does, unless this AI Multi has none: signed out, the page says how to get them. */
    @Test
    fun theMenusChats_countTheOnesWithNews_whileThePhoneIsConnected() = runTest(dispatcher) {
        val chats = FakeProjectChats()
        val menu = menuOf(shell(chats = chats))
        assertEquals(0, menu().unreadChats)

        chats.projectsWithChat.value = setOf("site", "trip")
        chats.chats.value = listOf(ProjectChat("site", "Website", null, unread = 3), ProjectChat("trip", "Trip", null))
        assertEquals(1, menu().unreadChats)
        assertEquals(mapOf("trip" to 0, "site" to 3), menu().projects?.associate { it.uuid to it.unreadChat })

        listOf(ChatAvailability.NOT_CONNECTED to 0, ChatAvailability.MISSING to null, ChatAvailability.UNKNOWN to 0).forEach { (availability, unread) ->
            chats.state.value = ChatsState(availability)
            assertEquals("$availability", unread, menu().unreadChats)
        }
        assertNull("A build without AI Multi's address", menuOf(shell())().unreadChats)
    }

    @Test
    fun aProjectsPages_showInTheMenu_orNot_asThePersonLeftThem() = runTest(dispatcher) {
        val shell = shell(openProjects = setOf("trip", "gone"))
        assertEquals(setOf("trip", "gone"), shell.openProjects.value)
        menuOf(shell)()

        shell.showPagesOf("site", true)
        assertEquals("One that is gone isn't kept", setOf("trip", "site"), shell.openProjects.value)
        shell.showPagesOf("trip", false)
        assertEquals(setOf("site"), shell.openProjects.value)
        assertEquals(listOf(setOf("trip", "site"), setOf("site")), openProjects)
    }

    /** The top bar's picture, or its Sign in button (#895). */
    @Test
    fun whoIsSignedIn_isAsTheAccountSays_withTheColorOfWhatSynced() = runTest(dispatcher) {
        val account = FakeAiMultiAccount()
        val sync = FakeAiMultiSync()
        val signedIn = checkNotNull(shell(account = account, sync = sync).signedIn)
        signedIn.launchIn(backgroundScope)
        fun shown() = advanceUntilIdle().let { signedIn.value }
        assertEquals("Not read yet", WhoIsSignedIn.Unknown, shown())

        account.status.value = AccountStatus.SignedOut
        assertEquals(WhoIsSignedIn.Nobody, shown())

        account.status.value = AccountStatus.Connected(canWrite = true)
        assertEquals("An AI Multi that says nothing about them", WhoIsSignedIn.Person(null, null), shown())
        account.status.value = AccountStatus.Connected(canWrite = true, email = "ana@example.com")
        assertEquals(WhoIsSignedIn.Person("ana@example.com", null), shown())
        account.status.value = AccountStatus.Connected(canWrite = true, email = "ana@example.com", name = "Ana Ruiz")
        sync.accountId.value = "ana-1"
        assertEquals(WhoIsSignedIn.Person("Ana Ruiz", "ana-1"), shown())

        account.status.value = AccountStatus.Disconnected
        assertEquals(WhoIsSignedIn.SignedOutByAiMulti, shown())
        assertNull("A build without AI Multi's address", shell().signedIn)
    }

    /** The account sheet's line says it too, but signing in closes the sheet (#902). */
    @Test
    fun whatWasOnThePhoneBefore_isToldOnce_whenSigningInLeftItOut() = runTest(dispatcher) {
        val account = FakeAiMultiAccount().apply { status.value = AccountStatus.SignedOut }
        val sync = FakeAiMultiSync()
        val shell = shell(account = account, sync = sync)
        shell.leftOut.launchIn(backgroundScope)
        fun leftOut() = advanceUntilIdle().let { shell.leftOut.value }

        account.status.value = AccountStatus.Connected(canWrite = true)
        shell.signedInOnSheet()
        assertNull("Nothing was", leftOut())
        sync.status.value = SyncStatus(running = true, firstUpload = offered)
        assertNull("AI Multi may turn out to have some of it already", leftOut())
        sync.status.value = SyncStatus(syncedAt = 5_000L, firstUpload = offered)
        assertEquals(offered.items, leftOut())

        shell.leftOutTold()
        assertNull(leftOut())
        sync.status.value = SyncStatus(syncedAt = 6_000L, firstUpload = FirstUpload.Offered(ItemCounts(notes = 1)))
        assertNull("They know", leftOut())

        account.status.value = AccountStatus.SignedOut
        advanceUntilIdle()
        account.status.value = AccountStatus.Connected(canWrite = true)
        shell.signedInOnSheet()
        assertEquals("They signed in again", ItemCounts(notes = 1), leftOut())
        account.status.value = AccountStatus.SignedOut
        assertNull(leftOut())
    }

    @Test
    fun whatWasOnThePhoneBefore_isNotTold_whenThePersonWasSignedInAlready_orCantUploadIt() = runTest(dispatcher) {
        val sync = FakeAiMultiSync().apply { status.value = SyncStatus(syncedAt = 5_000L, firstUpload = offered) }
        val account = FakeAiMultiAccount()
        val shell = shell(account = account, sync = sync)
        shell.leftOut.launchIn(backgroundScope)
        fun leftOut() = advanceUntilIdle().let { shell.leftOut.value }
        assertNull("Not read yet", leftOut())
        account.status.value = AccountStatus.Connected(canWrite = true)
        assertNull("Since before the app opened", leftOut())

        account.status.value = AccountStatus.Connected(canWrite = false)
        shell.signedInOnSheet()
        assertNull("This app may only see their work there", leftOut())
        assertNull("A build without AI Multi's address", shell().leftOut.value)
    }

    @Test
    fun thatAiMultiEndedTheSignIn_isToldUntilItWas() {
        val account = FakeAiMultiAccount()
        val shell = shell(account = account, sync = FakeAiMultiSync())
        assertEquals(false, shell.signInEnded.value)

        account.endToTell.value = true
        assertEquals(true, shell.signInEnded.value)
        shell.signInEndTold()
        assertEquals(false, shell.signInEnded.value)
        assertEquals("A build without AI Multi's address", false, shell().signInEnded.value)
    }

    @Test
    fun theAiBar_isWhereThePersonPutIt() {
        assertEquals(AiBarPlace.BUTTON, shell(aiBar = AiBarPlace.BUTTON).aiBar.value)
        assertEquals(AiBarPlace.BAR, shell().aiBar.value)
    }

    @Test
    fun theAiBarPut_showsAtOnce_andIsKept() {
        val shell = shell()

        shell.placeAiBar(AiBarPlace.HIDDEN)
        shell.placeAiBar(AiBarPlace.BUTTON)

        assertEquals(AiBarPlace.BUTTON, shell.aiBar.value)
        assertEquals(listOf(AiBarPlace.HIDDEN, AiBarPlace.BUTTON), placed)
    }

    @Test
    fun theCalendarsTasks_showOrNot_asThePersonChose_andThatIsKept() {
        assertEquals(false, shell(showsCalendarTasks = false).calendarTasks.value)
        val shell = shell()
        assertEquals(true, shell.calendarTasks.value)

        shell.showCalendarTasks(false)

        assertEquals(false, shell.calendarTasks.value)
        assertEquals(listOf(false), calendarTasks)
    }

    @Test
    fun theMenu_countsTheOpenTasks_andTheDeletedNotesEventsAndTasks_asTheyChange() = runTest(dispatcher) {
        val menu = menuOf(shell())
        assertEquals(1, menu().openTasks)
        assertEquals(4, menu().trash)
        assertEquals(mapOf("trip" to 1, "site" to 0), menu().projects?.associate { it.uuid to it.openTasks })

        events.moveToTrash(dentist)
        assertEquals(5, menu().trash)

        tasks.moveToTrash(5)
        assertEquals(6, menu().trash)
        assertEquals(0, menu().openTasks)
    }

    @Test
    fun aKindThatCannotBeRead_countsNothing_andTheOthersStill() = runTest(dispatcher) {
        notes.failObserve = true
        assertEquals(2, menuOf(shell())().trash)

        tasks.failObserve = true
        val menu = menuOf(shell())()
        assertEquals("Only the event", 1, menu.trash)
        assertEquals(0, menu.openTasks)
        assertEquals(listOf("Trip", "Website"), menu.projects?.map { it.name })
    }
}
