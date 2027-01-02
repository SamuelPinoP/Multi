package com.example.multi.ui.navigation

import androidx.activity.OnBackPressedDispatcher
import androidx.activity.OnBackPressedDispatcherOwner
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imeAnimationTarget
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.Scaffold
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavController
import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.createGraph
import com.example.multi.AccountDestination
import com.example.multi.AccountSheetHost
import com.example.multi.AssistantDestination
import com.example.multi.AudioNoteDestination
import com.example.multi.CalendarDestination
import com.example.multi.ChatDestination
import com.example.multi.ChatsDestination
import com.example.multi.HomeDestination
import com.example.multi.NoteEditorDestination
import com.example.multi.NotesDestination
import com.example.multi.OnlyHereDestination
import com.example.multi.ProjectsDestination
import com.example.multi.RecordDestination
import com.example.multi.SearchDestination
import com.example.multi.SettingsDestination
import com.example.multi.SignInOfferDestination
import com.example.multi.TasksDestination
import com.example.multi.ThemeChoice
import com.example.multi.TrashDestination
import com.example.multi.WeeklyGoalsDestination
import com.example.multi.data.account.LogOutStep
import com.example.multi.di.ServiceLocator
import com.example.multi.ui.account.AddNews
import com.example.multi.ui.account.AddWorkSheet
import com.example.multi.ui.account.LogOutDialog
import com.example.multi.ui.account.SIGNED_OUT_BY_AI_MULTI
import com.example.multi.ui.account.SIGN_IN_TO_KEEP_SYNCING
import com.example.multi.ui.aibar.AiBarDock
import com.example.multi.ui.aibar.AiBarListening
import com.example.multi.ui.aibar.AiBarMicrophone
import com.example.multi.ui.aibar.AiBarPlace
import com.example.multi.ui.aibar.AiBarSheetHost
import com.example.multi.ui.aibar.AiBarViewModel
import com.example.multi.ui.aibar.AiBarWords
import com.example.multi.ui.aibar.LocalAiBarSpace
import com.example.multi.ui.aibar.rememberAiBarMicrophone
import com.example.multi.ui.aibar.space
import com.example.multi.ui.assistant.AssistantViewModel
import com.example.multi.ui.attachments.AttachmentsViewModel
import com.example.multi.ui.components.Message
import com.example.multi.ui.components.MessageGap
import com.example.multi.ui.components.MessageHost
import com.example.multi.ui.components.MessageKind
import com.example.multi.ui.components.Messages
import com.example.multi.ui.components.rememberMessages
import com.example.multi.ui.components.tapPutsBack
import com.example.multi.ui.notes.NOTE_TOOLS_HEIGHT
import com.example.multi.ui.projects.ProjectsViewModel
import com.example.multi.ui.search.startNewSearch
import com.example.multi.ui.tasks.TaskSheetHost
import com.example.multi.ui.tasks.TasksViewModel
import com.example.multi.ui.theme.MultiMotion
import com.example.multi.ui.theme.MultiTheme
import com.example.multi.ui.theme.behindMenu
import com.example.multi.ui.voice.DictationViewModel
import com.example.multi.util.LastVisitedPreferences
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.launch

/**
 * The whole app (#758): every [Screen], in one navigation graph that starts on
 * Home, inside the shell that every screen shares. The tabs at the bottom open
 * Home, Tasks, Calendar and Projects, each with the screens it had ([Sections]);
 * the + between them opens New task over the screen in front; and ☰ in a
 * section's first screen slides in the menu (#901), which reaches the others.
 * Above the tabs, the AI bar (#759) adds a task, an event or a note from
 * any screen, asks AI Multi's assistant once the phone is connected to it
 * (#766), and keeps what is typed in it.
 * The theme is the person's choice in Settings or the account sheet, or the phone's.
 *
 * The first time the app opens, the offer to sign in to AI Multi (#850) takes
 * the place of all of it.
 *
 * @param first the screen to open on ([MainViewModel.firstScreen]), in its
 *   section, over Home, so Back goes there. An app that Android brings back,
 *   or whose activity it makes again, still has its screens and stays on them.
 * @param links the screens asked for from outside while the app is open,
 *   each of which opens in its own section.
 * @param onNotNow closes the offer to sign in for good.
 */
@Composable
fun MultiApp(first: FirstScreen, links: Flow<Screen>, onNotNow: () -> Unit) {
    val context = LocalContext.current
    val shell: ShellViewModel = viewModel(factory = ShellViewModel.factory(context))
    val theme by shell.theme.collectAsStateWithLifecycle()
    val isDark = when (theme) {
        ThemeChoice.SYSTEM -> isSystemInDarkTheme()
        ThemeChoice.LIGHT -> false
        ThemeChoice.DARK -> true
    }
    MultiTheme(darkTheme = isDark) {
        if (first.offersSignIn) SignInOfferDestination(onNotNow) else Shell(first = first, links = links, shell = shell)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Shell(first: FirstScreen, links: Flow<Screen>, shell: ShellViewModel) {
    val context = LocalContext.current
    val colors = MultiTheme.colors
    // The app's one task list and sheet, which the + opens on every screen, and the sheet's microphone.
    val tasks: TasksViewModel = viewModel(
        factory = TasksViewModel.factory(ServiceLocator.provideTasksRepository(context), ServiceLocator.provideDraftStore(context)),
    )
    // The projects and their sheet, which the menu's + opens too.
    val projects: ProjectsViewModel = viewModel(
        factory = ProjectsViewModel.factory(
            repository = ServiceLocator.provideTasksRepository(context),
            drafts = ServiceLocator.provideDraftStore(context),
            chats = ServiceLocator.provideProjectChats(context),
        ),
    )
    val dictation: DictationViewModel = viewModel(
        key = "taskSheet",
        factory = DictationViewModel.factory(ServiceLocator.provideSpeechToText(context)),
    )
    // The AI bar's own microphone (#899), whose words go into the bar's text.
    val barDictation: DictationViewModel = viewModel(
        key = "aiBar",
        factory = DictationViewModel.factory(ServiceLocator.provideSpeechToText(context)),
    )
    val microphone = rememberAiBarMicrophone(barDictation)
    val activity = LocalActivity.current
    // What was said before leaving goes in when the app is back.
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) {
        dictation.stop()
        barDictation.stop()
        // Turning the phone makes the activity again, and the person is still here.
        if (activity?.isChangingConfigurations != true) shell.askAgain()
    }
    // The files on the task in the sheet.
    val taskFiles: AttachmentsViewModel = viewModel(
        factory = AttachmentsViewModel.factory(ServiceLocator.provideAttachmentsRepository(context)),
    )
    // The AI bar: one text for the whole app, and where the person put the bar.
    val aiBar: AiBarViewModel = viewModel(factory = AiBarViewModel.factory(context))
    val aiBarState by aiBar.uiState.collectAsStateWithLifecycle()
    val aiBarPlace by shell.aiBar.collectAsStateWithLifecycle()
    val assistant: AssistantViewModel = viewModel(factory = AssistantViewModel.factory(context))
    val chat by assistant.uiState.collectAsStateWithLifecycle()
    val taskSheetOpen = tasks.uiState.collectAsStateWithLifecycle().value.sheet != null

    val controller = rememberNavController()
    val pages = rememberPageSwitch(controller)
    // Saved with the controller's screens, as false: only an app that has none yet opens the first one.
    val isNew = rememberSaveable(saver = Saver<Boolean, Boolean>(save = { false }, restore = { it })) { true }
    val viewModelStoreOwner = checkNotNull(LocalViewModelStoreOwner.current)
    val lifecycleOwner = LocalLifecycleOwner.current
    val back = checkNotNull(LocalOnBackPressedDispatcherOwner.current)
    val noBack = remember(lifecycleOwner) { NoBack(lifecycleOwner) }
    val drawerState = rememberDrawerState(DrawerValue.Closed)
    val scope = rememberCoroutineScope()
    val messages = rememberMessages()
    // Tells the first screen of the section in front to go back to its top, when its tab is tapped again.
    val scrollToTop = remember { MutableSharedFlow<Unit>(extraBufferCapacity = 1) }
    // Saved with the controller's screens, so the app comes back to the same section.
    val section = rememberSaveable { mutableStateOf(Section.HOME) }
    // Whether the account sheet (#900) is open. Saved too: Android may end the app while AI Multi's sign-in page is over it.
    val isAccountOpen = rememberSaveable { mutableStateOf(false) }
    val sections = remember(controller) { Sections(controller, section) }
    val shellActions = remember(controller, sections) {
        ShellActions(
            controller = controller,
            back = back,
            sections = sections,
            pages = pages,
            tasks = tasks,
            projects = projects,
            aiBar = aiBar,
            assistant = assistant,
            microphone = microphone,
            shell = shell,
            isAccountOpen = isAccountOpen,
            openMenu = { scope.launch { drawerState.open() } },
            messages = messages,
            scrollToTop = scrollToTop,
            keep = { screen -> LastVisitedPreferences.setLastVisited(context, screen, sections.current) },
        )
    }
    val graph = remember(controller) {
        controller.createGraph(startDestination = ScreenTypes.home.pattern) { screens(shellActions) }.also { graph ->
            // Set here, before NavHost does it, so the app's first frame is already the first screen.
            controller.setViewModelStore(viewModelStoreOwner.viewModelStore)
            controller.graph = graph
            if (isNew) {
                sections.start(first.screen, first.section)
                // A link shows its screen, not the bar left open over another one.
                if (first.isLink) aiBar.close()
                // Nor the task sheet, which stays closed after a crash too, since it may be what crashed.
                if (!first.isReopened) tasks.leaveClosed()
            }
        }
    }
    LaunchedEffect(controller) {
        links.collect {
            tasks.leaveClosed() // In an app that Android brings back for the link, before the sheet comes back below.
            drawerState.snapTo(DrawerValue.Closed)
            aiBar.close()
            isAccountOpen.value = false
            shellActions.show(it)
        }
    }
    // The task sheet that was open when the app closed, over whatever screen the app is on now.
    LaunchedEffect(Unit) { tasks.reopen() }
    LaunchedEffect(controller) {
        controller.currentBackStackEntryFlow.collect { shellActions.keep(it.screen()) }
    }
    // A page gives up its focus, and its keyboard, as soon as another one comes in front. Compose doesn't say so when a
    // page that's gone still had the focus, and the tabs would step aside for the next sheet's keyboard.
    val focusManager = LocalFocusManager.current
    DisposableEffect(controller) {
        val inFrontChanged = NavController.OnDestinationChangedListener { _, _, _ ->
            focusManager.clearFocus()
            // Or they would stay spread out over the next page, when it comes without a tap, as with the back gesture or TalkBack.
            messages.putBack()
        }
        controller.addOnDestinationChangedListener(inFrontChanged)
        onDispose { controller.removeOnDestinationChangedListener(inFrontChanged) }
    }
    // AI Multi ended the sign-in, maybe while the app was closed (#895). The person hears it once: the account sheet and the
    // AI Multi page say it themselves.
    val signInEnded by shell.signInEnded.collectAsStateWithLifecycle()
    if (signInEnded) {
        LaunchedEffect(Unit) {
            shell.signInEndTold()
            if (!isAccountOpen.value && !shellActions.isOnAccountPage) {
                messages.say(Message(SIGN_IN_ENDED, kind = MessageKind.ERROR, action = "Sign in", millis = TO_READ_MS)) { shellActions.openAccount() }
            }
        }
    }
    // How adding what was only on the phone to the account went (#908), on whatever page the person is by then.
    val arrival by shell.arrival.collectAsStateWithLifecycle()
    arrival.news?.let { news ->
        LaunchedEffect(news) {
            shell.told(news)
            if (news.hasMore) {
                // What couldn't go yet is only late.
                val kind = if (news == AddNews.Unfinished) MessageKind.INFO else MessageKind.ERROR
                messages.say(Message(news.text, kind = kind, action = "See why", millis = TO_READ_MS)) { shellActions.openAccountPage() }
            } else {
                messages.say(Message(news.text, millis = TO_READ_MS))
            }
        }
    }
    val current = sections.current
    // Kept up to date while the menu is closed too, so that it opens with its numbers.
    val menu = shell.menu.collectAsStateWithLifecycle()
    // Whether a field of the page in front has the focus: then the keyboard, if it's up, is the page's own.
    var pageHasFocus by remember { mutableStateOf(false) }
    val inFront by controller.currentBackStackEntryAsState()
    // Also while the keyboard comes and goes. isImeVisible alone can be true with no keyboard at all: it's so until Android
    // first says where the keyboard is (#818, #908).
    val isTyping = WindowInsets.isImeVisible && pageHasFocus
    // The tabs and the AI bar step aside for the page's keyboard (DESIGN.md, rule 3), but only once it covers them: it comes
    // up over them and uncovers them as it goes, as in a phone's browser (#1005). A sheet or a dialog covers them with its own.
    val stepAside = isTyping && isKeyboardAllTheWayUp()
    val barPlace = if (stepAside) AiBarPlace.HIDDEN else aiBarPlace
    // The tabs and the AI bar come and go in the same frame as the page they're on. So they're there for the page in
    // front and for the one that's still on the screen, and show with that one.
    val hasTabs = inFront?.hasTabs != false || pages.shown?.hasTabs == true
    val hasAiBar = inFront?.hasAiBar != false || pages.shown?.hasAiBar == true

    ModalNavigationDrawer(
        modifier = Modifier.tapPutsBack(messages),
        drawerState = drawerState,
        // Only to close it: from the edge, the swipe is Android's Back.
        gesturesEnabled = drawerState.isOpen,
        scrimColor = colors.scrim,
        drawerContent = {
            // Drawn only while it shows, so that TalkBack never finds it off the screen.
            val shows = drawerState.isOpen || drawerState.isAnimationRunning
            ModalDrawerSheet(
                drawerShape = RectangleShape,
                drawerContainerColor = colors.sunken,
                drawerContentColor = colors.ink,
                modifier = Modifier.width(menuWidth()).then(if (shows) Modifier.menuEdge() else Modifier),
            ) {
                if (shows) {
                    fun closing(open: () -> Unit) {
                        scope.launch { drawerState.close() }
                        open()
                    }
                    AppMenu(
                        state = menu.value,
                        current = current,
                        openProjects = shell.openProjects.collectAsStateWithLifecycle().value,
                        offersAi = assistant.isOffered,
                        signedIn = shell.signedIn?.collectAsStateWithLifecycle()?.value,
                        actions = AppMenuActions(
                            onOpen = { closing { shellActions.open(it) } },
                            onNewTask = { closing { shellActions.newTask() } },
                            onNewProject = { closing { shellActions.newProject() } },
                            onOpenProject = { closing { shellActions.openFromMenu(Screen.Tasks(projectUuid = it)) } },
                            onOpenChat = { closing { shellActions.openFromMenu(Screen.Chat(it)) } },
                            onShowPages = { uuid, show -> shell.showPagesOf(uuid, show) },
                            onOpenAccount = { closing { shellActions.openAccount() } },
                            onClose = { closing {} },
                        ),
                    )
                }
            }
        },
    ) {
        Scaffold(
            modifier = Modifier.behindMenu(drawerState, context),
            contentWindowInsets = WindowInsets(0),
            containerColor = colors.canvas,
            bottomBar = {
                if (!stepAside && hasTabs) {
                    TabBar(
                        current = current,
                        onOpen = { shellActions.open(it) },
                        onNewTask = { shellActions.newTask() },
                        modifier = Modifier.takesRoomWhile { pages.shown?.hasTabs != false },
                    )
                }
            },
        ) { padding ->
            Box(
                Modifier
                    .padding(padding)
                    .consumeWindowInsets(padding),
            ) {
                // Each page ends above the AI bar, so the bar never covers its last row or a field.
                CompositionLocalProvider(LocalAiBarSpace provides barPlace.space(), LocalOnBackPressedDispatcherOwner provides noBack) {
                    NavHost(
                        navController = controller,
                        graph = graph,
                        modifier = Modifier.onFocusChanged { pageHasFocus = it.hasFocus }.then(pages.holdsPages),
                        enterTransition = { if (pages.slides(initialState, targetState)) comeIn(from = 1) else EnterTransition.None },
                        exitTransition = { if (pages.slides(initialState, targetState)) stayBelow(to = -1) else ExitTransition.None },
                        popEnterTransition = { if (pages.slides(initialState, targetState)) comeBack(from = -1) else EnterTransition.None },
                        popExitTransition = { if (pages.slides(initialState, targetState)) goOut(to = 1) else ExitTransition.None },
                    )
                }
                AiBarDock(
                    place = if (hasAiBar) barPlace else AiBarPlace.HIDDEN,
                    text = aiBarState.shownText,
                    words = AiBarWords.of(chat.assistant.availability),
                    microphone = microphone,
                    onOpen = { aiBar.open() },
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .drawWithContent { if (pages.shown?.hasAiBar != false) drawContent() },
                )
                // It has a box of its own because it goes as a page that shows the messages itself comes. In the pages' box, that had
                // the new page measured before the tabs were gone, and it moved down for a moment as it grew into their room.
                Box(Modifier.matchParentSize()) {
                    if (inFront?.showsMessages != true && !taskSheetOpen) {
                        // Over whatever is highest: the keyboard, a note's tools, the AI bar or the tabs, which this box is above.
                        val barRoom = if (inFront?.hasAiBar != false && barPlace != AiBarPlace.HIDDEN) OVER_AI_BAR else 0.dp
                        val under = WindowInsets.ime
                            .union(WindowInsets.navigationBars)
                            .union(WindowInsets(bottom = padding.calculateBottomPadding() + barRoom))
                        MessageHost(
                            messages = messages,
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .windowInsetsPadding(under)
                                .padding(bottom = (if (inFront?.hasNoteTools == true) NOTE_TOOLS_HEIGHT else 0.dp) + MessageGap),
                        )
                    }
                }
            }
        }
    }
    TaskSheetHost(
        viewModel = tasks,
        messages = messages,
        files = taskFiles,
        dictation = dictation.takeIf { it.available },
    )
    AiBarSheetHost(
        viewModel = aiBar,
        chat = assistant,
        microphone = microphone,
        place = aiBarPlace,
        messages = messages,
        onPlace = { shell.placeAiBar(it) },
        onEdit = { shellActions.show(it.editor()) },
        onOpenPage = { shellActions.show(Screen.Assistant) },
    )
    if (microphone != null) {
        AiBarListening(
            microphone = microphone,
            dictation = barDictation,
            onHeard = { aiBar.hear(it) },
            onProblem = { aiBar.notHeard(it) },
            // What was said goes on as a voice note (#905), unless one records already.
            voiceNote = {
                val recorder = ServiceLocator.provideAudioNoteRecorder(context)
                if (recorder.isMakingNote || recorder.modes.isEmpty()) {
                    null
                } else {
                    { said ->
                        aiBar.close()
                        recorder.startAtOnce(before = said)
                        shellActions.show(Screen.AudioNote(said))
                    }
                }
            },
        )
    }
    val theme by shell.theme.collectAsStateWithLifecycle()
    AccountSheetHost(
        isOpen = isAccountOpen.value,
        theme = theme,
        onTheme = { shell.choose(it) },
        onOpenPage = { shellActions.openAccountPage() },
        onOpenSettings = { shellActions.openSettings() },
        onSignedIn = {
            isAccountOpen.value = false
            // The person is back on a page that may still say that their sign-in ended.
            messages.takeAway(SIGN_IN_ENDED)
        },
        onClose = { isAccountOpen.value = false },
    )
    val logOutStep by shell.logOutStep.collectAsStateWithLifecycle()
    // What happens to the work that is only on this phone (#908), over the page in front. It waits while another sheet or
    // the menu is open, while the page's keyboard is up, while a voice note records, and while the person logs out.
    val isBusy = isAccountOpen.value || taskSheetOpen || aiBarState.isOpen || drawerState.isOpen || isTyping ||
        inFront?.destination?.route == ScreenTypes.audioNote.pattern || logOutStep != LogOutStep.None
    AddWorkSheet(
        question = arrival.question.takeUnless { isBusy },
        onAdd = { shell.addWork() },
        onLeaveOut = { shell.leaveWorkOut() },
        onLater = { shell.askLater() },
    )
    // Here and not on the account sheet, which the person may have closed by now (#909).
    (logOutStep as? LogOutStep.Asks)?.let {
        LogOutDialog(it.lost, onStay = { shell.stayLoggedIn() }, onLogOut = { shell.logOutAnyway() })
    }
    // Whoever listens for Back last hears it first. So the controller, which goes back a page, listens before anything on a
    // page does, and the menu only once it opens, since a page can want Back for itself too.
    DisposableEffect(controller) {
        controller.setLifecycleOwner(lifecycleOwner)
        controller.setOnBackPressedDispatcher(back.onBackPressedDispatcher)
        onDispose { controller.enableOnBackPressed(false) }
    }
    if (drawerState.targetValue == DrawerValue.Open) BackHandler { scope.launch { drawerState.close() } }
}

private const val SIGN_IN_ENDED = "$SIGNED_OUT_BY_AI_MULTI. $SIGN_IN_TO_KEEP_SYNCING"

/** How long the person has for a message that they didn't ask for, and that the web doesn't have. */
private const val TO_READ_MS = 10_000

/** From the tabs to where a message's distance to the AI bar starts, which is the web's for the bar and for the ✦. */
private val OVER_AI_BAR = 63.dp

/**
 * A Back that never comes, for NavHost, which goes back a page as well. But NavHost only learns in the next frame that
 * Home is the last page: a second Back before that took Home away, and left the app on an empty page (#976). The
 * controller always knows, so it hears Back instead.
 */
private class NoBack(lifecycleOwner: LifecycleOwner) : OnBackPressedDispatcherOwner, LifecycleOwner by lifecycleOwner {
    override val onBackPressedDispatcher = OnBackPressedDispatcher()
}

/** What the screens can ask of the shell: to move between sections, the menu, the task sheet, and the account sheet. */
private class ShellActions(
    val controller: NavHostController,
    /**
     * The phone's Back, for the pages in NavHost, which has [NoBack] itself. In a page's dialog, a BackHandler would
     * hear this one too, not the dialog's own.
     */
    val back: OnBackPressedDispatcherOwner,
    val sections: Sections,
    val pages: PageSwitch,
    val tasks: TasksViewModel,
    val projects: ProjectsViewModel,
    val aiBar: AiBarViewModel,
    val assistant: AssistantViewModel,
    val microphone: AiBarMicrophone?,
    val shell: ShellViewModel,
    private val isAccountOpen: MutableState<Boolean>,
    val openMenu: () -> Unit,
    val messages: Messages,
    val scrollToTop: MutableSharedFlow<Unit>,
    val keep: (Screen) -> Unit,
) {
    /** Opens [section], as its tab does, or goes back to its top when it's in front already. */
    fun open(section: Section) {
        if (sections.open(section)) scrollToTop.tryEmit(Unit)
    }

    val isOnAccountPage: Boolean get() = controller.currentDestination?.route == ScreenTypes.account.pattern

    /** Opens the account sheet over the screen in front, in place of another sheet, which keeps what was typed in it. */
    fun openAccount() {
        tasks.closeEditor()
        aiBar.close()
        isAccountOpen.value = true
    }

    /** Opens the AI Multi page over the screen in front, in place of the account sheet. */
    fun openAccountPage() {
        isAccountOpen.value = false
        if (!isOnAccountPage) controller.navigate(Screen.Account.route)
    }

    /** Opens Settings, in place of the account sheet. */
    fun openSettings() {
        isAccountOpen.value = false
        open(Section.SETTINGS)
    }

    /** Opens New task over the screen in front, in the project whose tasks that one lists, if any. */
    fun newTask() {
        val projectUuid = (controller.currentBackStackEntry?.screen() as? Screen.Tasks)?.projectUuid
        if (projectUuid != null) tasks.newTaskIn(projectUuid) else tasks.newTask()
    }

    /** Opens a project or its chat from the menu: over the list of its section, in place of another one that was open there. */
    fun openFromMenu(screen: Screen) {
        show(screen.section().root)
        show(screen)
    }

    /** Opens New project on the Projects page, whose sheet it is, and which then lists it. */
    fun newProject() {
        projects.startNewProject()
        show(Screen.Projects)
    }

    /**
     * Shows [screen] in its own section, as a link does. A new task, such as
     * the AI bar's, opens in the task sheet over the screen in front instead.
     */
    fun show(screen: Screen) {
        val newTask = (screen as? Screen.Tasks)?.newTask
        if (newTask != null) tasks.newTask(newTask) else sections.show(screen)
    }
}

private fun NavGraphBuilder.screens(shell: ShellActions) {
    screen(ScreenTypes.home, shell) { _, navigator ->
        HomeDestination(navigator, shell.tasks, shell.messages)
    }
    screen(ScreenTypes.search, shell) { _, navigator -> SearchDestination(navigator, shell.tasks, shell.messages) }

    screen(ScreenTypes.notes, shell) { _, navigator -> NotesDestination(navigator, shell.messages) }
    screen(ScreenTypes.note, shell) { screen, navigator -> NoteEditorDestination(screen, navigator, shell.messages) }
    screen(ScreenTypes.newNote, shell) { screen, navigator -> NoteEditorDestination(screen, navigator, shell.messages) }
    screen(ScreenTypes.trashedNote, shell) { screen, navigator -> NoteEditorDestination(screen, navigator, shell.messages) }
    screen(ScreenTypes.audioNote, shell) { screen, navigator -> AudioNoteDestination(screen as Screen.AudioNote, navigator, shell.messages) }

    screen(ScreenTypes.tasks, shell) { screen, navigator -> TasksDestination(screen as Screen.Tasks, navigator, shell.tasks) }
    screen(ScreenTypes.projects, shell) { _, navigator -> ProjectsDestination(navigator, shell.projects) }
    screen(ScreenTypes.chats, shell) { _, navigator -> ChatsDestination(navigator) }
    screen(ScreenTypes.chat, shell) { screen, navigator -> ChatDestination(screen as Screen.Chat, navigator, shell.messages) }

    screen(ScreenTypes.calendar, shell) { screen, navigator ->
        CalendarDestination(screen as Screen.Calendar, navigator, shell.tasks, shell.shell, shell.messages)
    }

    screen(ScreenTypes.weeklyGoals, shell) { screen, navigator ->
        WeeklyGoalsDestination(screen as Screen.WeeklyGoals, navigator, shell.messages)
    }
    screen(ScreenTypes.record, shell) { _, navigator -> RecordDestination(navigator, shell.messages) }

    screen(ScreenTypes.trash, shell) { screen, navigator -> TrashDestination(screen as Screen.Trash, navigator, shell.messages) }
    screen(ScreenTypes.settings, shell) { _, navigator -> SettingsDestination(navigator, shell.shell) }
    screen(ScreenTypes.account, shell) { _, navigator -> AccountDestination(navigator) }
    screen(ScreenTypes.onlyHere, shell) { _, navigator -> OnlyHereDestination(navigator, shell.shell, shell.messages) }
    screen(ScreenTypes.assistant, shell) { _, navigator ->
        AssistantDestination(
            navigator = navigator,
            bar = shell.aiBar,
            chat = shell.assistant,
            microphone = shell.microphone,
            onEdit = { shell.show(it.editor()) },
            messages = shell.messages,
        )
    }
}

/**
 * Adds the screens of one [type]. Each one's ViewModels live as long as it's
 * in the back stack, or saved with its section's screens while another
 * section is in front.
 */
private fun NavGraphBuilder.screen(
    type: ScreenType,
    shell: ShellActions,
    content: @Composable (Screen, Navigator) -> Unit,
) {
    composable(route = type.pattern, arguments = type.arguments) { entry ->
        val context = LocalContext.current
        val navigator = remember(shell, entry) {
            Navigator(shell.controller, entry, shell.sections, shell.keep, show = { shell.show(it) })
        }
        val chrome = remember(entry) {
            val isTopLevel = isTopLevel(entry, shell.controller)
            PageChrome(
                isTopLevel = isTopLevel,
                openMenu = shell.openMenu,
                openHome = { shell.open(Section.HOME) },
                openSearch = {
                    ServiceLocator.provideDraftStore(context).startNewSearch()
                    navigator.open(Screen.Search)
                },
                signedIn = shell.shell.signedIn,
                openAccount = { shell.openAccount() },
                comingWork = shell.shell.comingWork,
                getWork = { shell.shell.getWork() },
                scrollToTop = if (isTopLevel) shell.scrollToTop else emptyFlow(),
                isWhole = { shell.pages.isWhole(entry) },
            )
        }
        DisposableEffect(entry.id) {
            shell.pages.comes(entry)
            onDispose { shell.pages.goes(entry) }
        }
        CompositionLocalProvider(
            LocalPageChrome provides chrome,
            LocalAiBarSpace provides if (entry.hasAiBar) LocalAiBarSpace.current else 0.dp,
            LocalOnBackPressedDispatcherOwner provides shell.back,
        ) {
            Box(Modifier.drawWithContent { if (shell.pages.draws(entry)) drawContent() }, propagateMinConstraints = true) {
                content(remember(entry) { entry.screen() }, navigator)
            }
        }
    }
}

/** Whether the page shows the messages itself, above its own box or buttons. */
private val NavBackStackEntry.showsMessages: Boolean
    get() = hasOwnBox || destination.route == ScreenTypes.audioNote.pattern

/** Whether the page has a box of its own instead of the AI bar, as the AI page and a project's chat do. */
private val NavBackStackEntry.hasOwnBox: Boolean
    get() = destination.route == ScreenTypes.assistant.pattern || destination.route == ScreenTypes.chat.pattern

/** Whether the page is a note that can be changed, with its tools at the bottom. */
private val NavBackStackEntry.hasNoteTools: Boolean
    get() = destination.route == ScreenTypes.note.pattern || destination.route == ScreenTypes.newNote.pattern

/** Whether the tabs are under the page. A voice note while it records (#905) and a note (#906), also one in the trash, have the screen to themselves. */
private val NavBackStackEntry.hasTabs: Boolean
    get() = !hasNoteTools && destination.route != ScreenTypes.trashedNote.pattern && destination.route != ScreenTypes.audioNote.pattern

private val NavBackStackEntry.hasAiBar: Boolean
    get() = hasTabs && !hasOwnBox

/** Whether the keyboard is all the way up: not while it comes or goes, nor when it takes no room, as a floating one. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun isKeyboardAllTheWayUp(): Boolean {
    val keyboard = WindowInsets.ime
    val goesTo = WindowInsets.imeAnimationTarget // Android says so before the keyboard's first step.
    val density = LocalDensity.current
    return remember(keyboard, goesTo, density) {
        derivedStateOf { goesTo.getBottom(density) > 0 && keyboard.getBottom(density) >= goesTo.getBottom(density) }
    }.value
}

/** Takes no room, and isn't there, unless [isThere]. It's asked as the screen is laid out, so in the same frame as what it depends on changes. */
private fun Modifier.takesRoomWhile(isThere: () -> Boolean): Modifier = layout { measurable, constraints ->
    val placeable = measurable.measure(constraints)
    if (isThere()) layout(placeable.width, placeable.height) { placeable.place(0, 0) } else layout(0, 0) {}
}

// Inside a section, screens move as Android's own activities do: the new one slides in a little from the side while
// it appears, over the old one, and Back takes it away the same way. Between sections, as from tab to tab, nothing
// moves: the new one takes the old one's place from one frame to the next, once it's whole (PageSwitch).

private typealias ScreenChange = AnimatedContentTransitionScope<NavBackStackEntry>

private const val SLIDE_FRACTION = 10

private fun ScreenChange.comeIn(from: Int): EnterTransition =
    slideInHorizontally(tween(MultiMotion.DurationMedium, easing = MultiMotion.EasingEmphasized)) { from * it / SLIDE_FRACTION } +
        fadeIn(tween(MultiMotion.DurationFast))

private fun ScreenChange.stayBelow(to: Int): ExitTransition =
    slideOutHorizontally(tween(MultiMotion.DurationMedium, easing = MultiMotion.EasingEmphasized)) { to * it / SLIDE_FRACTION }

private fun ScreenChange.comeBack(from: Int): EnterTransition =
    slideInHorizontally(tween(MultiMotion.DurationMedium, easing = MultiMotion.EasingEmphasized)) { from * it / SLIDE_FRACTION }

private fun ScreenChange.goOut(to: Int): ExitTransition =
    slideOutHorizontally(tween(MultiMotion.DurationMedium, easing = MultiMotion.EasingEmphasized)) { to * it / SLIDE_FRACTION } +
        fadeOut(tween(MultiMotion.DurationFast))
