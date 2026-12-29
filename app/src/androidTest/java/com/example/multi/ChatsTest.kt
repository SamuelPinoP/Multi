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
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import androidx.compose.ui.test.swipeLeft
import androidx.core.content.FileProvider
import androidx.room.Room
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry
import androidx.test.runner.lifecycle.Stage
import com.example.multi.data.EventDatabase
import com.example.multi.data.RoomEventsRepository
import com.example.multi.data.RoomTasksRepository
import com.example.multi.data.RoomWeeklyGoalsRepository
import com.example.multi.data.SharedDraftStore
import com.example.multi.data.attachments.ContentPickedFiles
import com.example.multi.data.attachments.fileType
import com.example.multi.data.attachments.formatFileSize
import com.example.multi.data.chats.ChatAvailability
import com.example.multi.data.chats.ChatBoxFiles
import com.example.multi.data.chats.ChatFile
import com.example.multi.data.chats.ChatFileStates
import com.example.multi.data.chats.ChatFiles
import com.example.multi.data.chats.ChatMessage
import com.example.multi.data.chats.ChatsState
import com.example.multi.data.chats.LastMessage
import com.example.multi.data.chats.ProjectChat
import com.example.multi.data.chats.ProjectChats
import com.example.multi.data.chats.ShownChat
import com.example.multi.di.ServiceLocator
import com.example.multi.ui.account.ONLY_ON_THIS_PHONE
import com.example.multi.ui.navigation.MenuPreferences
import com.example.multi.ui.navigation.Screen
import com.example.multi.ui.navigation.linkIntent
import com.example.multi.util.LastVisitedPreferences
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList

/**
 * The project chats (#858), from the menu, from Projects and from a
 * notification: what the others wrote shows, and what the person writes goes
 * out once and stays in the box until then. So do photos, videos and files
 * (#859). The chats are fake ones, so nothing leaves the phone. Android's
 * pickers and the apps that files open in only answer as they would. The files
 * are real, and so is where the app keeps them.
 */
@RunWith(AndroidJUnit4::class)
class ChatsTest {

    /** One project's chat, which takes at once what the person does with it. */
    private class FakeChats(private val projectId: String, private val files: ChatFiles, private val boxes: ChatBoxFiles) : ProjectChats {
        override val state = MutableStateFlow(ChatsState(ChatAvailability.ON, canWrite = true))
        override val shown = MutableStateFlow<ShownChat?>(null)
        val sent = mutableListOf<String>()

        /** The names of the files that came to the phone, as often as they did, and the bytes of the ones that can come. */
        val got = CopyOnWriteArrayList<String>()
        private val onAiMulti = ConcurrentHashMap<String, ByteArray>()
        private val messages = MutableStateFlow(List(30) { message(it, "Message $it") } + message(30, "Copy is ready"))
        private val unread = MutableStateFlow(1)
        private val hasOlder = MutableStateFlow(true)

        private fun message(number: Int, text: String, isMine: Boolean = false) =
            ChatMessage("m$number", if (isMine) "sam" else "ana", if (isMine) "Sam" else "Ana Ruiz", isMine, text, FIRST_SENT_AT + number * 60_000L)

        /** Someone else writes while the chat is on the screen. */
        fun receive(text: String, vararg sent: File) = messages.update { all ->
            val files = sent.mapIndexed { index, file ->
                val id = "on-ai-multi-${all.size}-$index"
                onAiMulti[id] = file.readBytes()
                ChatFile(id, file.name, fileType(file.name), file.length())
            }
            all + message(all.size, text).copy(files = files)
        }

        private val chat: Flow<ProjectChat> = combine(messages, unread, hasOlder) { messages, unread, hasOlder ->
            val last = messages.last()
            val preview = LastMessage(last.author, last.isMine, last.text, files = 0, at = last.createdAt)
            ProjectChat(projectId, "Website redesign", null, unread, preview, isOnPhone = true, hasOlder)
        }

        override fun observeChats() = chat.map { listOf(it) }
        override fun observeProjectsWithChat() = state.map { if (it.isOn) setOf(projectId) else emptySet() }
        override fun observeChat(projectId: String) = chat
        override fun observeMessages(projectId: String) = messages
        override fun observeFiles() = files.here.map { ChatFileStates(here = it) }.onStart { withContext(Dispatchers.IO) { files.list() } }
        override fun observeBoxFiles(projectId: String) = boxes.observe(projectId)
        override suspend fun addFiles(projectId: String, uris: List<String>) = boxes.add(projectId, uris)
        override suspend fun removeFile(projectId: String, id: String) = boxes.remove(projectId, id)

        override suspend fun getFile(projectId: String, file: ChatFile): Boolean = withContext(Dispatchers.IO) {
            if (files.find(file.id) == null) {
                files.bring(projectId, file, isUnsent = false) { it.writeBytes(onAiMulti.getValue(file.id)) }
                got += file.name
            }
            true
        }

        override suspend fun onFileOpened(id: String) = withContext(Dispatchers.IO) { files.touch(id) }

        override fun show(projectId: String) {
            unread.value = 0
            shown.value = ShownChat(projectId)
        }

        override fun hide(projectId: String) {
            shown.value = null
        }

        override fun retry() = Unit

        override suspend fun send(projectId: String, text: String) {
            sent += text
            messages.update { it + message(it.size, text, isMine = true).copy(files = boxes.take(projectId)) }
        }

        override suspend fun loadOlder(projectId: String) {
            hasOlder.value = false
            messages.update { listOf(message(-1, "The very first one")) + it }
        }

        override suspend fun edit(messageId: String, text: String) =
            messages.update { all -> all.map { if (it.id == messageId) it.copy(text = text, isEdited = true) else it } }

        override suspend fun delete(messageId: String) = messages.update { all -> all.filter { it.id != messageId } }
        override suspend fun sendAgain(messageId: String) = Unit
        override suspend fun sendWaiting() = true
        override suspend fun onMessage(projectId: String, sentAt: Long) = Unit
        override suspend fun forgetAccount() = Unit
        override suspend fun refreshChats() = Unit
    }

    @get:Rule
    val composeRule = createEmptyComposeRule()

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private lateinit var database: EventDatabase
    private lateinit var project: String
    private lateinit var chats: FakeChats

    /** Beside the app's own, where the files can be shared with other apps too. */
    private val unsentFiles = File(context.filesDir, "${ChatFiles.DIRECTORY}/test")
    private val copies = File(context.cacheDir, "${ChatFiles.DIRECTORY}/test")
    private val otherFolder = File(context.cacheDir, "chats-test")

    /** What the person picks next, and what the app has asked other apps to open. */
    @Volatile
    private var toPick: Uri? = null

    @Volatile
    private var opened: Intent? = null
    private val provider = "${context.packageName}.fileprovider"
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

    private val aiBar = hasContentDescription("Ask AI Multi")
    private val box = hasContentDescription("Message") and hasSetTextAction()
    private val send = hasContentDescription("Send") and hasClickAction()

    /** A message in the chat, by what TalkBack says of it. */
    private fun message(text: String) = hasContentDescription(text, substring = true) and !hasSetTextAction()

    @Before
    fun setUp() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            instrumentation.uiAutomation.grantRuntimePermission(context.packageName, Manifest.permission.POST_NOTIFICATIONS)
        }
        LastVisitedPreferences.forget(context)
        database = Room.inMemoryDatabaseBuilder(context, EventDatabase::class.java).build()
        val tasks = RoomTasksRepository(database, ServiceLocator.provideAttachedFiles(context))
        project = runBlocking {
            tasks.insertProject(Project(uuid = "", name = "Website redesign", color = null))
            tasks.observeProjects().first().single().uuid
        }
        listOf(unsentFiles, copies, otherFolder).forEach { it.deleteRecursively() }
        otherFolder.mkdirs()
        context.getSharedPreferences(DRAFTS_FILE, 0).edit().clear().commit()
        val drafts = SharedDraftStore(context, DRAFTS_FILE)
        val files = ChatFiles(unsentFiles, copies)
        chats = FakeChats(project, files, ChatBoxFiles(files, ContentPickedFiles(context), drafts, Dispatchers.IO))
        ServiceLocator.setTasksRepository(tasks)
        ServiceLocator.setEventsRepository(RoomEventsRepository(database))
        ServiceLocator.setWeeklyGoalsRepository(RoomWeeklyGoalsRepository(database))
        ServiceLocator.setDraftStore(drafts)
        ServiceLocator.setProjectChats(chats)
        MenuPreferences.setOpenProjects(context, emptySet())
        instrumentation.addMonitor(otherApps)
    }

    @After
    fun tearDown() {
        instrumentation.removeMonitor(otherApps)
        instrumentation.runOnMainSync {
            val monitor = ActivityLifecycleMonitorRegistry.getInstance()
            Stage.entries.flatMap { monitor.getActivitiesInStage(it) }.forEach { it.finish() }
        }
        ServiceLocator.setTasksRepository(null)
        ServiceLocator.setEventsRepository(null)
        ServiceLocator.setWeeklyGoalsRepository(null)
        ServiceLocator.setDraftStore(null)
        ServiceLocator.setProjectChats(null)
        LastVisitedPreferences.forget(context)
        database.close()
        listOf(unsentFiles, copies, otherFolder).forEach { it.deleteRecursively() }
    }

    private fun shows(node: SemanticsMatcher) = try {
        composeRule.onAllNodes(node).fetchSemanticsNodes().isNotEmpty()
    } catch (e: IllegalStateException) {
        false // One activity has closed and the next hasn't drawn yet.
    }

    private fun waitFor(node: SemanticsMatcher) = composeRule.waitUntil(TIMEOUT_MS) { shows(node) }

    private fun waitUntilGone(node: SemanticsMatcher) = composeRule.waitUntil(TIMEOUT_MS) {
        composeRule.onAllNodes(node).fetchSemanticsNodes().isEmpty()
    }

    private fun tap(node: SemanticsMatcher) {
        waitFor(node)
        composeRule.onNode(node).tap()
    }

    private fun tap(text: String) = tap(hasText(text) and hasClickAction())

    private fun onMain(change: () -> Unit) = instrumentation.runOnMainSync(change)

    private fun openApp() {
        ActivityScenario.launch(MainActivity::class.java)
    }

    /** Opens the app on the chat, as a tap on its notification does. */
    private fun openChat() {
        openApp()
        waitFor(home)
        composeRule.openLink(Screen.Chat(project))
        waitFor(message("Copy is ready"))
    }

    /** Closes the app for good, as swiping it away from Recents does. */
    private fun closeApp() {
        composeRule.waitForTheKeyboard()
        val activity = activityInFront()
        onMain { activity.finishAndRemoveTask() }
        composeRule.waitUntil(TIMEOUT_MS) { activity.isDestroyed }
    }

    private fun photo(name: String, color: Int) = File(otherFolder, name).also { file ->
        val picture = Bitmap.createBitmap(1_200, 900, Bitmap.Config.ARGB_8888).apply { eraseColor(color) }
        file.outputStream().use { picture.compress(Bitmap.CompressFormat.JPEG, 90, it) }
    }

    /** A photo, a video or another file in a message, by what TalkBack says of it, which starts with its [name]. */
    private fun file(name: String) = hasContentDescription("$name, ", substring = true) and hasClickAction()

    /** Puts [file] in the box, with one of Android's [pickers][picker]. */
    private fun add(file: File, picker: String) {
        toPick = FileProvider.getUriForFile(context, provider, file)
        tap(hasContentDescription("Add files"))
        tap(picker)
        waitFor(hasContentDescription("Remove ${file.name}"))
    }

    /** They're picked, one is taken out again, and the other waits in the box while the app is closed. */
    @Test
    fun aPhoto_goesWithAMessage_opens_andIsDeletedWithIt() {
        openChat()
        add(photo("roses.jpg", Color.RED), picker = "Photos and videos")
        add(File(otherFolder, "Contract.pdf").apply { writeText("%PDF-1.4 Rent") }, picker = "Files")
        tap(hasContentDescription("Remove Contract.pdf"))
        waitUntilGone(hasContentDescription("Remove Contract.pdf"))
        composeRule.waitUntil(TIMEOUT_MS) { unsentFiles.walk().count { it.isFile } == 1 }
        closeApp()
        openApp()
        waitFor(hasContentDescription("Remove roses.jpg"))

        // Without a word.
        tap(send)
        waitFor(message("You, ") and hasContentDescription("1 file", substring = true))
        waitUntilGone(hasContentDescription("Remove roses.jpg"))
        assertEquals(listOf(""), chats.sent)

        tap(file("roses.jpg"))
        waitFor(hasText("roses.jpg"))
        composeRule.pressBackIn(hasText("roses.jpg"))
        waitUntilGone(hasText("roses.jpg"))
        composeRule.onNode(file("roses.jpg")).performTouchInput { longClick() }
        tap("Delete")
        tap("Delete message")
        waitUntilGone(file("roses.jpg"))
    }

    /** Photos come as they show, and a video or another file once it's tapped. */
    @Test
    fun filesFromOthers_comeOnce_andOpen() {
        openChat()
        val video = File(otherFolder, "garden.mp4")
        instrumentation.context.assets.open("garden.mp4").use { from -> video.outputStream().use(from::copyTo) }
        val contract = File(otherFolder, "Contract.pdf").apply { writeText("%PDF-1.4 Rent") }
        val roses = photo("roses.jpg", Color.RED)
        chats.receive("Have a look", roses, photo("lake.jpg", Color.BLUE), video, contract)

        composeRule.waitUntil(TIMEOUT_MS) { chats.got.size == 2 }
        assertEquals(setOf("roses.jpg", "lake.jpg"), chats.got.toSet())
        tap(file("roses.jpg"))
        waitFor(hasText("1 of 2"))
        composeRule.onNode(hasContentDescription("JPG image · ${formatFileSize(roses.length())}")).performTouchInput { swipeLeft() }
        waitFor(hasText("2 of 2"))
        waitFor(hasText("lake.jpg"))
        composeRule.pressBackIn(hasText("lake.jpg"))
        waitUntilGone(hasText("lake.jpg"))

        // It starts by itself, and once it's over it's back at the start.
        tap(file("garden.mp4"))
        waitFor(hasContentDescription("Position in the video"))
        waitFor(hasContentDescription("Play the video"))
        composeRule.pressBackIn(hasContentDescription("Play the video"))
        waitUntilGone(hasContentDescription("Play the video"))

        tap(file("Contract.pdf"))
        composeRule.waitUntil(TIMEOUT_MS) { opened != null }
        val shared = checkNotNull(opened)
        assertEquals("application/pdf", shared.type)
        val bytes = context.contentResolver.openInputStream(checkNotNull(shared.data))!!.use { it.readBytes() }
        assertEquals("%PDF-1.4 Rent", String(bytes))
        assertEquals("Each came once", listOf("Contract.pdf", "garden.mp4", "lake.jpg", "roses.jpg"), chats.got.sorted())
    }

    @Test
    fun fromTheMenu_aChatIsRead_andAMessageSent() {
        openApp()
        waitFor(home)
        tap(hasContentDescription("Open the menu"))
        tap(hasContentDescription("Chats, 1 with new messages"))
        tap(hasText("Website redesign") and hasText("Ana: Copy is ready") or hasContentDescription("Ana: Copy is ready, 1 new"))

        waitFor(message("Copy is ready"))
        composeRule.onNode(aiBar).assertDoesNotExist()
        composeRule.onNode(box).performTextInput("On my way")
        waitFor(box and hasText("On my way"))
        assertEquals("Only Send sends", emptyList<String>(), chats.sent)
        tap(send)

        waitFor(message("You, "))
        waitUntilGone(box and hasText("On my way"))
        assertEquals(listOf("On my way"), chats.sent)
        tap(hasContentDescription("Back"))
        waitFor(hasText("You: On my way"))
        tap(hasContentDescription("Open the menu"))
        waitFor(menuRow("Chats") and !hasContentDescription("Chats, ", substring = true)) // Nothing new.
    }

    /** Each project in the menu has its pages under it, as on the web (#901): for now, its chat. */
    @Test
    fun fromItsProjectInTheMenu_aChatOpens_andItsPagesStayAsThePersonLeftThem() {
        val pages = hasContentDescription("Website redesign pages")
        openApp()
        waitFor(home)
        tap(hasContentDescription("Open the menu"))
        waitFor(hasContentDescription("Website redesign, 1 unread chat message"))
        composeRule.onNode(hasText("Chat")).assertDoesNotExist()
        tap(pages)
        tap(hasContentDescription("Chat, 1 unread"))
        waitFor(message("Copy is ready"))

        tap(hasContentDescription("Back"))
        waitFor(hasText("Ana: Copy is ready") or hasContentDescription("Ana: Copy is ready")) // The list of chats.
        tap(hasContentDescription("Open the menu"))
        waitFor(hasText("Chat") and !hasContentDescription("Chat, ", substring = true)) // Still open, and read.
        assertEquals(setOf(project), MenuPreferences.openProjects(context))
        tap(pages)
        waitUntilGone(hasText("Chat"))
        assertEquals(emptySet<String>(), MenuPreferences.openProjects(context))
    }

    @Test
    fun aNotification_opensItsChat_whereTheNextMessageComesByItself() {
        openChat()

        onMain { chats.receive("Can we launch on Friday?") }

        waitFor(message("Can we launch on Friday?"))
        // Back goes to where the person was.
        tap(hasContentDescription("Back"))
        waitUntilGone(box)
    }

    @Test
    fun whatIsTyped_isThereAgain_afterTheAppCloses() {
        openChat()
        composeRule.onNode(box).performTextInput("Half a mess")
        waitFor(box and hasText("Half a mess"))

        closeApp()
        openApp()

        waitFor(box and hasText("Half a mess"))
        assertEquals(emptyList<String>(), chats.sent)
    }

    @Test
    fun aMessageOfOnesOwn_isEdited_andDeleted() {
        openChat()
        composeRule.onNode(box).performTextInput("On my wya")
        tap(send)
        waitFor(message("On my wya"))
        composeRule.waitForTheKeyboard()

        composeRule.onNode(message("On my wya")).performTouchInput { longClick() }
        tap("Edit")
        val editBox = hasContentDescription("Your message") and hasSetTextAction()
        waitFor(editBox and hasText("On my wya"))
        composeRule.onNode(editBox).performTextReplacement("On my way")
        tap(hasContentDescription("Save") and hasClickAction())
        waitFor(message("edited, On my way"))
        waitFor(box)

        composeRule.onNode(message("On my way")).performTouchInput { longClick() }
        tap("Delete")
        waitFor(hasText("Delete message?"))
        composeRule.onNode(message("On my way")).assertExists("It asks first")
        tap("Delete message")
        waitUntilGone(message("On my way"))
        composeRule.onNode(message("Copy is ready")).assertExists()
    }

    /** Android makes the activity again when the phone turns dark or light (#979). */
    @Test
    fun theQuestionBeforeAMessageIsDeleted_isStillThere_whenAndroidMakesTheActivityAgain() {
        runBlocking { chats.send(project, "On my way") }
        val app = ActivityScenario.launch<MainActivity>(linkIntent(context, Screen.Chat(project)))
        waitFor(message("On my way"))
        composeRule.onNode(message("On my way")).performTouchInput { longClick() }
        tap("Delete")
        waitFor(hasText("Delete message?"))

        app.recreate()

        tap("Delete message")
        waitUntilGone(message("On my way"))
        composeRule.onNode(message("Copy is ready")).assertExists()
    }

    @Test
    fun olderMessages_comeWhileScrollingUp() {
        openChat()
        composeRule.onNode(message("The very first one")).assertDoesNotExist()

        composeRule.waitUntil(TIMEOUT_MS) {
            composeRule.onNode(hasScrollToIndexAction()).performTouchInput { swipeDown() }
            shows(message("The very first one"))
        }

        tap(hasContentDescription("Go to the newest message"))
        waitFor(message("Copy is ready"))
    }

    @Test
    fun fromProjects_aChatOpens_andSigningOutTakesItAway() {
        openApp()
        waitFor(home)
        val projectsTab = hasText("Projects") and SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Tab)
        tap(projectsTab)
        tap(hasContentDescription("Open the chat of Website redesign"))
        waitFor(message("Copy is ready"))
        composeRule.onNode(projectsTab).assertIsSelected() // A project's chat is a page of Projects, as on the web (#897).

        onMain { chats.state.value = ChatsState(ChatAvailability.NOT_CONNECTED) }

        waitFor(hasText(ONLY_ON_THIS_PHONE))
        composeRule.onNode(box).assertDoesNotExist()
        tap(hasContentDescription("Back"))
        waitFor(hasText("Website redesign"))
        composeRule.onNode(hasContentDescription("Open the chat of Website redesign")).assertDoesNotExist()
        tap(hasContentDescription("Open the menu"))
        tap(menuRow("Chats")) // Still there, as on the web, and it says how to get them.
        waitFor(hasText(ONLY_ON_THIS_PHONE))
    }

    private companion object {
        const val DRAFTS_FILE = "chats-test"

        /** The photo picker, on phones that have it, and the one for files, which stands in for it on the others. */
        val PICKERS = setOf("android.provider.action.PICK_IMAGES", Intent.ACTION_OPEN_DOCUMENT)

        /** December 21, 2026, noon in UTC. */
        const val FIRST_SENT_AT = 1_797_854_400_000L
    }
}
