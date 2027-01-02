package com.example.multi.ui.navigation

import com.example.multi.Event
import com.example.multi.Project
import com.example.multi.Task
import com.example.multi.ThemeChoice
import com.example.multi.TrashedEvent
import com.example.multi.TrashedNote
import com.example.multi.TrashedTask
import com.example.multi.data.TasksRepository
import com.example.multi.data.account.AccountStatus
import com.example.multi.data.account.AiMultiAccount
import com.example.multi.data.account.LogOut
import com.example.multi.data.account.LogOutStep
import com.example.multi.data.chats.ChatAvailability
import com.example.multi.data.chats.ChatsState
import com.example.multi.data.chats.ProjectChat
import com.example.multi.data.chats.ProjectChats
import com.example.multi.data.sync.AiMultiSync
import com.example.multi.data.sync.ApartItem
import com.example.multi.data.sync.FirstUpload
import com.example.multi.data.sync.ItemCounts
import com.example.multi.data.sync.LostWork
import com.example.multi.data.sync.SyncProblem
import com.example.multi.data.sync.SyncStatus
import com.example.multi.testutil.FakeAiMultiAccount
import com.example.multi.testutil.FakeAiMultiSync
import com.example.multi.testutil.FakeEventsRepository
import com.example.multi.testutil.FakeLogOut
import com.example.multi.testutil.FakeNotesRepository
import com.example.multi.testutil.FakeProjectChats
import com.example.multi.testutil.FakeTasksRepository
import com.example.multi.testutil.UnreadableChats
import com.example.multi.testutil.UnreadableSync
import com.example.multi.testutil.UnreadableTasks
import com.example.multi.ui.Reading
import com.example.multi.ui.account.AddNews
import com.example.multi.ui.account.Arrival
import com.example.multi.ui.account.ComingWork
import com.example.multi.ui.account.WorkQuestion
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
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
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
        logOut: LogOut? = null,
        tasks: TasksRepository = this.tasks,
        reading: Reading = Reading(),
    ) = ShellViewModel(
        { theme }, { saved += it }, notes, events, tasks, { aiBar }, { placed += it }, { showsCalendarTasks },
        { calendarTasks += it }, { openProjects }, { this.openProjects += it }, chats, account, sync, logOut, reading,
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

    /** The app closed here (#1018). The pages say what's wrong, and the shell has no Try again of its own. */
    @Test
    fun withADatabaseThatCantBeRead_theShellStays_andTheTryAgainOfAPageBringsEverythingBack() = runTest(dispatcher) {
        var fails = true
        fun fail(now: Boolean) {
            fails = now
            notes.failObserve = now
            events.failObserve = now
        }
        val account = FakeAiMultiAccount().apply { status.value = AccountStatus.Connected(canWrite = true, name = "Ana Ruiz") }
        val sync = FakeAiMultiSync().apply {
            status.value = SyncStatus(firstUpload = offered)
            accountId.value = "ana-1"
            apart.value = listOf(ApartItem("n1", "note", "Groceries", 1))
        }
        val chats = FakeProjectChats().apply {
            chats.value = listOf(ProjectChat("trip", "Trip", null, unread = 2))
            projectsWithChat.value = setOf("trip")
        }
        val reading = Reading()
        val shell = shell(
            chats = UnreadableChats(chats) { fails }, account = account, sync = UnreadableSync(sync) { fails },
            tasks = UnreadableTasks(tasks) { fails }, reading = reading,
        )
        fail(true)
        val menu = menuOf(shell)
        listOf(shell.arrival, shell.signedIn!!, shell.apart).forEach { it.launchIn(backgroundScope) }

        assertEquals(MenuState(unreadChats = 0, projects = emptyList()), menu())
        assertEquals(Arrival(), shell.arrival.value)
        assertEquals(WhoIsSignedIn.Person("Ana Ruiz", null), shell.signedIn!!.value)
        assertEquals(0, shell.apart.value)

        fail(false)
        reading.again()

        val whole = menu()
        assertEquals(listOf("Trip", "Website"), whole.projects?.map { it.name })
        assertEquals(listOf(1, 1, 4), listOf(whole.openTasks, whole.unreadChats, whole.trash))
        assertEquals(WorkQuestion("Ana Ruiz", null, "ana-1", ItemCounts(notes = 2)), shell.arrival.value.question)
        assertEquals(WhoIsSignedIn.Person("Ana Ruiz", "ana-1"), shell.signedIn!!.value)
        assertEquals(1, shell.apart.value)
    }

    @Test
    fun theTheme_isTheOneKept() {
        assertEquals(ThemeChoice.DARK, shell(ThemeChoice.DARK).theme.value)
        assertEquals(ThemeChoice.SYSTEM, shell().theme.value)
    }

    /** The sheet that they log out on may have closed by then (#909). */
    @Test
    fun whenLoggingOutWouldLoseSomething_thePersonAnswersHere() {
        val logOut = FakeLogOut()
        val shell = shell(logOut = logOut)
        assertEquals(LogOutStep.None, shell.logOutStep.value)
        val asks = LogOutStep.Asks(LostWork(changes = 3))
        logOut.step.value = asks
        assertEquals(asks, shell.logOutStep.value)

        shell.stayLoggedIn()
        shell.logOutAnyway()

        assertEquals(listOf("stay", "go on"), logOut.asked)
        assertEquals("Nor in a build without an account", LogOutStep.None, shell().logOutStep.value)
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

    private val account = FakeAiMultiAccount().apply { status.value = AccountStatus.Connected(canWrite = true, email = "ana@example.com", name = "Ana Ruiz") }
    private val sync = FakeAiMultiSync()

    private fun TestScope.arrivalOf(shell: ShellViewModel): () -> Arrival {
        shell.arrival.launchIn(backgroundScope)
        return { advanceUntilIdle().let { shell.arrival.value } }
    }

    /** After any sign-in, on whatever page the person is (#908). */
    @Test
    fun signingIn_saysThatTheWorkIsComing_thenAsksAboutWhatIsOnlyOnThePhone() = runTest(dispatcher) {
        account.status.value = AccountStatus.SignedOut
        sync.accountId.value = "ana-1"
        val shell = shell(account = account, sync = sync)
        val arrival = arrivalOf(shell)
        assertEquals(Arrival(), arrival())

        account.status.value = AccountStatus.Connected(canWrite = true, email = "ana@example.com", name = "Ana Ruiz")
        sync.status.value = SyncStatus(running = true, isArriving = true, firstUpload = offered)
        assertEquals("Some of it may be there already", Arrival(work = ComingWork.COMING), arrival())
        sync.status.value = SyncStatus(problem = SyncProblem.Unreachable, isArriving = true)
        assertEquals(Arrival(work = ComingWork.FAILED), arrival())
        shell.getWork()
        sync.status.value = SyncStatus(problem = SyncProblem.Unavailable, isArriving = true)
        assertEquals("This AI Multi has nothing for the app", Arrival(), arrival())

        sync.status.value = SyncStatus(syncedAt = 5_000L, firstUpload = offered)
        val question = WorkQuestion("Ana Ruiz", "ana@example.com", "ana-1", offered.items)
        assertEquals(Arrival(question = question), arrival())
        shell.leaveWorkOut()
        assertEquals(listOf("try again", "leave out"), sync.asked)

        account.status.value = AccountStatus.Connected(canWrite = false)
        assertEquals("This app may only see their work there", Arrival(), arrival())
        assertEquals("A build without AI Multi's address", Arrival(), arrivalOf(shell())())
    }

    /** Until the phone is signed out too, it looks as if they had just signed in (#909). */
    @Test
    fun loggingOut_neverSaysThatTheWorkIsComing() = runTest(dispatcher) {
        sync.status.value = SyncStatus(syncedAt = 5_000L)
        sync.accountId.value = "ana-1"
        val logOut = FakeLogOut()
        val shell = shell(account = account, sync = sync, logOut = logOut)
        val arrival = arrivalOf(shell)
        val signedIn = checkNotNull(shell.signedIn).apply { launchIn(backgroundScope) }
        assertEquals(Arrival(), arrival())

        logOut.step.value = LogOutStep.UnderWay
        sync.status.value = SyncStatus(isArriving = true)
        sync.accountId.value = null
        assertEquals("The account's work has left the phone", Arrival(), arrival())
        assertEquals("With the picture's color", WhoIsSignedIn.Person("Ana Ruiz", "ana-1"), signedIn.value)

        account.status.value = AccountStatus.SignedOut
        logOut.step.value = LogOutStep.None
        assertEquals(Arrival(), arrival())
        assertEquals(WhoIsSignedIn.Nobody, signedIn.value)
    }

    @Test
    fun theQuestion_closedWithoutAnAnswer_comesBackWithTheNextVisit_orTheNextSignIn() = runTest(dispatcher) {
        sync.status.value = SyncStatus(syncedAt = 5_000L, firstUpload = offered)
        val shell = shell(account = account, sync = sync)
        val arrival = arrivalOf(shell)
        assertEquals(offered.items, arrival().question?.items)

        shell.askLater()
        assertNull(arrival().question)
        assertTrue("It's no answer", sync.asked.isEmpty())
        shell.askAgain()
        assertEquals(offered.items, arrival().question?.items)

        shell.askLater()
        sync.status.value = SyncStatus(running = true, isArriving = true)
        assertNull(arrival().question)
        sync.status.value = SyncStatus(syncedAt = 6_000L, firstUpload = offered)
        assertEquals(offered.items, arrival().question?.items)
    }

    @Test
    fun whatWasAdded_isToldOnce_whenItIsAllThere() = runTest(dispatcher) {
        val shell = shell(account = account, sync = sync)
        val arrival = arrivalOf(shell)
        shell.addWork()
        assertEquals(listOf("upload"), sync.asked)
        sync.status.value = SyncStatus(syncedAt = 5_000L, running = true, firstUpload = FirstUpload.Started(ItemCounts(notes = 3), total = 7))
        assertNull(arrival().news)
        sync.status.value = SyncStatus(syncedAt = 6_000L, running = true, firstUpload = FirstUpload.Done(7))
        assertNull("Not before the sync is over", arrival().news)

        sync.status.value = SyncStatus(syncedAt = 6_000L, firstUpload = FirstUpload.Done(7))
        val news = checkNotNull(arrival().news)
        assertEquals("Added 7 items. This phone and the web now match.", news.text)
        assertFalse(news.hasMore)
        shell.told(news)
        assertEquals(listOf("upload", "added told"), sync.asked)
    }

    @Test
    fun whatWasAdded_isSaidAsItIs_whenSomethingIsStillOnlyHere() = runTest(dispatcher) {
        val shell = shell(account = account, sync = sync)
        val arrival = arrivalOf(shell)
        shell.addWork("n1")
        assertEquals(listOf("upload n1"), sync.asked)
        sync.apart.value = listOf(ApartItem("n2", "note", "Ideas", 2))
        sync.status.value = SyncStatus(syncedAt = 5_000L, firstUpload = FirstUpload.Done(1))
        assertEquals("Added 1 item.", arrival().news?.text)
        sync.apart.value = listOf(ApartItem("n3", "note", "Theirs", 3))
        assertEquals("What is another account's isn't theirs", "Added 1 item. This phone and the web now match.", arrival().news?.text)

        sync.status.value = SyncStatus(syncedAt = 5_000L, firstUpload = FirstUpload.Done(6, refused = 1))
        val refused = checkNotNull(arrival().news)
        assertEquals("Added 6 items. AI Multi couldn’t take 1 other.", refused.text)
        assertTrue(refused.hasMore)
        sync.status.value = SyncStatus(syncedAt = 5_000L, firstUpload = FirstUpload.Done(1, refused = 2))
        assertEquals("Added 1 item. AI Multi couldn’t take 2 others.", arrival().news?.text)
        sync.status.value = SyncStatus(syncedAt = 5_000L, firstUpload = FirstUpload.Done(0, refused = 1))
        assertEquals("AI Multi couldn’t take 1 item.", arrival().news?.text)
    }

    @Test
    fun anUploadThatStops_isToldRightAfterTheTap_andNotOnEachVisit() = runTest(dispatcher) {
        val stopped = SyncStatus(syncedAt = 5_000L, problem = SyncProblem.Unreachable, firstUpload = FirstUpload.Started(ItemCounts(notes = 3), total = 7))
        sync.status.value = stopped
        val shell = shell(account = account, sync = sync)
        val arrival = arrivalOf(shell)
        assertNull("They heard it before", arrival().news)

        shell.addWork()
        assertEquals(AddNews.Unfinished, arrival().news)
        shell.told(AddNews.Unfinished)
        assertNull(arrival().news)
        assertEquals("The sync goes on by itself", listOf("upload"), sync.asked)
    }

    /** What Settings says of it. */
    @Test
    fun whatIsOnlyOnThePhone_isCounted() = runTest(dispatcher) {
        val shell = shell(account = account, sync = sync)
        shell.apart.launchIn(backgroundScope)
        assertEquals(0, advanceUntilIdle().let { shell.apart.value })
        sync.apart.value = List(7) { ApartItem("$it", "note", "Note $it", 2) }
        assertEquals(7, advanceUntilIdle().let { shell.apart.value })
        assertEquals(0, shell().apart.value)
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
