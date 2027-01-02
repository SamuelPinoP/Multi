package com.example.multi.ui.chats

import com.example.multi.data.attachments.Attachment
import com.example.multi.data.attachments.FileState
import com.example.multi.data.chats.ChatAvailability
import com.example.multi.data.chats.ChatFile
import com.example.multi.data.chats.ChatFileStates
import com.example.multi.data.chats.ChatMessage
import com.example.multi.data.chats.ChatProblem
import com.example.multi.data.chats.ChatsState
import com.example.multi.data.chats.ProjectChat
import com.example.multi.data.chats.ShownChat
import com.example.multi.testutil.FakeDraftStore
import com.example.multi.testutil.FakeProjectChats
import com.example.multi.testutil.UnreadableChats
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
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
import java.io.File

/** The page of a project's chat, and the Chats page (#858). */
@OptIn(ExperimentalCoroutinesApi::class)
class ChatViewModelTest {

    private val dispatcher = UnconfinedTestDispatcher()
    private val chats = FakeProjectChats()
    private val drafts = FakeDraftStore()

    private val mine = ChatMessage("m1", "sam", "Sam", isMine = true, text = "On my wya", createdAt = 1)
    private val photo = mine.copy(id = "m2", files = listOf(ChatFile("f", "home.png", "image/png", 1)))

    @Before
    fun setUp() = Dispatchers.setMain(dispatcher)

    @After
    fun tearDown() = Dispatchers.resetMain()

    private fun TestScope.page(): ChatViewModel =
        ChatViewModel("site", chats, drafts).also { it.uiState.launchIn(backgroundScope) }

    private fun test(block: suspend TestScope.() -> Unit) = runTest(dispatcher, testBody = block)

    @Test
    fun thePage_showsItsOwnChat() = test {
        val page = page()
        chats.chats.value = listOf(ProjectChat("site", "Website redesign", null))
        chats.messages.value = listOf(mine)

        page.show()
        chats.shown.value = ShownChat("site", problem = ChatProblem.Unreachable, news = 1L..2L)
        assertEquals("Website redesign", page.uiState.value.chat?.name)
        assertEquals(listOf(mine), page.uiState.value.messages)
        assertEquals(ChatProblem.Unreachable to 1L..2L, page.uiState.value.run { problem to news })

        chats.shown.value = ShownChat("trip", problem = ChatProblem.Gone)
        assertNull("Another chat's", page.uiState.value.problem)
        page.hide()
        assertEquals(listOf("show site", "hide site"), chats.asked)
    }

    @Test
    fun whatIsTyped_stays_untilItsSent() = test {
        page().type("On my")
        assertEquals("After the app closed", "On my", page().box.value.text)

        val page = page()
        page.type("  ")
        assertFalse("Blanks aren't a message", page.box.value.canSend)
        page.send()
        page.type("On my way")
        page.send()

        assertEquals("", page.box.value.text)
        assertEquals(listOf("send On my way"), chats.asked)
        assertEquals(emptyMap<String, Any>(), drafts.drafts)
        page.send()
        assertEquals("Only once", 1, chats.asked.size)
    }

    @Test
    fun editing_takesTheBox_andGivesItBack() = test {
        val page = page()
        page.type("Half a mess")

        page.edit(mine)
        assertEquals("On my wya", page.box.value.text)
        page.type("On my way")
        assertEquals("Also after the app closed", "On my way" to "m1", page().box.value.run { text to edit?.messageId })
        page.send()

        assertEquals(listOf("edit m1 to On my way"), chats.asked)
        assertEquals("Half a mess" to null, page.box.value.run { text to edit })

        page.edit(mine)
        page.cancelEdit()
        assertEquals("Half a mess", page.box.value.text)
        assertEquals(1, chats.asked.size)
    }

    @Test
    fun onlyAMessageWithFiles_canLoseItsText() = test {
        val page = page()
        page.edit(mine)
        page.type("")
        assertFalse(page.box.value.canSend)

        page.edit(photo)
        page.type("")
        assertTrue(page.box.value.canSend)
        assertTrue("Also after the app closed", page().box.value.canSend)
    }

    @Test
    fun anEditThatDoesntWork_staysInTheBox_andSaysWhy() = test {
        val page = page()
        page.edit(mine)
        page.type("On my way")
        val gate = CompletableDeferred<Unit>().also { chats.gate = it }
        chats.problem = ChatProblem.Unreachable

        page.send()
        assertFalse("One at a time", page.box.value.canSend)
        page.type("Something else")
        assertEquals("On my way", page.box.value.text)
        gate.complete(Unit)

        assertEquals("On my way", page.box.value.text)
        assertTrue(page.box.value.canSend)
        assertEquals("Couldn’t reach AI Multi. Check your connection and try again.", page.uiState.value.message)
        page.consumeMessage()
        assertNull(page.uiState.value.message)

        chats.problem = ChatProblem.Deleted
        page.send()
        assertNull("There's nothing to edit any more", page.box.value.edit)
        assertEquals("This message was deleted.", page.uiState.value.message)
    }

    @Test
    fun deletingTheMessageInTheBox_givesTheBoxBack() = test {
        val page = page()
        page.edit(mine)

        page.delete(mine)

        assertNull(page.box.value.edit)
        assertEquals(listOf("delete m1"), chats.asked)
        assertEquals(emptyMap<String, Any>(), drafts.drafts)
    }

    @Test
    fun theFilesInTheBox_goWithTheMessage_onceTheyAreAllThere() = test {
        val page = page()
        val roses = Attachment("1", "roses.jpg", "image/jpeg", 9, FileState.Here())
        chats.boxFiles.value = listOf(roses, roses.copy(uuid = "2", state = FileState.Adding(0.5f)))
        page.type("Have a look")
        assertFalse("One is still on its way into the app", page.box.value.canSend)
        page.send()
        assertEquals(emptyList<String>(), chats.asked)

        page.removeFile(chats.boxFiles.value.last())
        page.type("")
        assertEquals(listOf(roses), page.box.value.files)
        assertTrue("A message can be only files", page.box.value.canSend)
        page.send()
        assertEquals(listOf("remove 2", "send "), chats.asked)

        page.edit(mine)
        page.type("")
        assertFalse("They don't go with a message that's there already", page.box.value.canSend)
    }

    @Test
    fun aFileThatCantGo_saysWhy() = test {
        val page = page()
        page.addFiles(emptyList())
        page.addFiles(listOf("roses.jpg"))
        assertEquals("The person can go back without a file", listOf("add roses.jpg"), chats.asked)
        assertNull(page.uiState.value.message)

        chats.refusals = listOf("“scan.pdf” is too big.", "“setup.exe” can't be attached.")
        page.addFiles(listOf("scan.pdf", "setup.exe"))

        assertEquals("“scan.pdf” is too big. 1 more couldn't be attached either.", page.uiState.value.message)
    }

    @Test
    fun aFileOfAMessage_showsWhatThePhoneHasOfIt() = test {
        val page = page()
        val file = photo.files.single()
        chats.files.value = ChatFileStates(here = emptyMap(), coming = mapOf(file.id to 0.4f))
        assertEquals(FileState.Coming(0.4f), page.uiState.value.files.of(file).state)
        assertFalse(page.getFile(file))

        val stored = File(file.name)
        chats.files.value = ChatFileStates(here = mapOf(file.id to stored), going = mapOf(file.id to 0.7f))
        val shown = page.uiState.value.files.of(file)
        assertEquals(FileState.Here(sending = 0.7f) to stored, shown.state to shown.file)
        assertTrue(page.getFile(file))
        page.onFileOpened(shown)
        assertEquals(listOf("get ${file.id}", "get ${file.id}", "opened ${file.id}"), chats.asked)

        assertEquals("Before the phone has looked", FileState.Unknown, ChatFileStates().of(file).state)
    }

    @Test
    fun olderMessages_areAskedForOnce_andAgainAfterAProblem() = test {
        val page = page()
        chats.messages.value = listOf(mine)
        chats.problem = ChatProblem.Unreachable
        page.loadOlder()
        assertEquals(ChatProblem.Unreachable, page.uiState.value.olderProblem)

        chats.problem = null
        page.loadOlder()
        assertNull(page.uiState.value.olderProblem)
        page.loadOlder()
        assertEquals("The ones that came aren't on the page yet", listOf("older", "older"), chats.asked)

        chats.messages.value = listOf(mine.copy(id = "m0"), mine)
        page.loadOlder()
        assertEquals(3, chats.asked.size)
    }

    @Test
    fun signingOut_orLeavingTheProject_emptiesTheBox() = test {
        val page = page()
        page.type("Half a mess")
        chats.state.value = ChatsState(ChatAvailability.NOT_CONNECTED, isEnded = true)
        assertEquals("AI Multi ended the sign-in, so the text waits for the person to be back", "Half a mess", page.box.value.text)

        chats.state.value = ChatsState(ChatAvailability.NOT_CONNECTED)
        assertEquals("" to emptyMap<String, Any>(), page.box.value.text to drafts.drafts)

        chats.state.value = ChatsState(ChatAvailability.ON, canWrite = true)
        page.type("Half a mess")
        chats.shown.value = ShownChat("site", problem = ChatProblem.Gone)
        assertEquals("", page.box.value.text)
        assertTrue(page.uiState.value.isGone)
    }

    @Test
    fun aBuildWithoutAiMulti_hasNoChats() = test {
        val page = ChatViewModel("site", null, drafts)
        page.show()
        page.type("Hello")
        page.send()
        assertEquals(ChatAvailability.NOT_CONNECTED, page.uiState.value.chats.availability)

        val list = ChatsViewModel(null).also { it.uiState.launchIn(backgroundScope) }
        list.refresh()
        assertEquals(ChatAvailability.NOT_CONNECTED, list.uiState.value.availability)
    }

    /** The app closed here (#1018). */
    @Test
    fun whatThePhoneCantRead_thePagesSay_andTryAgainReadsIt() = test {
        chats.chats.value = listOf(ProjectChat("site", "Website redesign", null))
        chats.messages.value = listOf(mine)
        var fails = true
        val unreadable = UnreadableChats(chats) { fails }
        val list = ChatsViewModel(unreadable).also { it.uiState.launchIn(backgroundScope) }
        val page = ChatViewModel("site", unreadable, drafts).also { it.uiState.launchIn(backgroundScope) }
        assertEquals(true to true, list.uiState.value.run { loadFailed to isWhole })
        assertEquals(true to true, page.uiState.value.run { loadFailed to isWhole })

        fails = false
        chats.asked.clear()
        list.retry()
        page.retry()
        assertEquals(listOf("chats", "retry"), chats.asked)
        assertEquals(false to chats.chats.value, list.uiState.value.run { loadFailed to this.chats })
        assertEquals(false to listOf(mine), page.uiState.value.run { loadFailed to messages })
        assertEquals("Website redesign", page.uiState.value.chat?.name)
    }

    @Test
    fun theList_showsWhatThePhoneHas_whileItAsks() = test {
        val website = ProjectChat("site", "Website redesign", null)
        chats.chats.value = listOf(website)
        val gate = CompletableDeferred<Unit>().also { chats.gate = it }
        val list = ChatsViewModel(chats).also { it.uiState.launchIn(backgroundScope) }

        list.refresh()
        list.refresh()
        assertEquals(ChatsUiState(ChatAvailability.ON, listOf(website), isLoading = true), list.uiState.value)
        chats.problem = ChatProblem.Unreachable
        gate.complete(Unit)

        assertEquals(ChatsUiState(ChatAvailability.ON, listOf(website), isLoading = false, ChatProblem.Unreachable), list.uiState.value)
        assertEquals("One request at a time", listOf("chats"), chats.asked)
        chats.problem = null
        list.refresh()
        assertNull(list.uiState.value.problem)
    }

    /** AI Multi's page sends the person back to this one before the phone has their account (#902). */
    @Test
    fun theList_comesOnceThePersonHasSignedIn_overThePage() = test {
        val website = ProjectChat("site", "Website redesign", null)
        fun signedOut() {
            chats.state.value = ChatsState(ChatAvailability.NOT_CONNECTED)
            chats.chats.value = emptyList()
            chats.problem = ChatProblem.Missing
        }
        fun signedIn() {
            chats.problem = null
            chats.chats.value = listOf(website)
            chats.state.value = ChatsState(ChatAvailability.ON, canWrite = true)
        }
        signedOut()
        val list = ChatsViewModel(chats).also { it.uiState.launchIn(backgroundScope) }
        list.refresh()

        signedIn()
        val whole = ChatsUiState(ChatAvailability.ON, listOf(website), isLoading = false)
        assertEquals(whole, list.uiState.value)
        assertEquals("Asked only when there was someone to ask for", listOf("chats"), chats.asked)

        // With Google the page never leaves the screen, so it doesn't come back to it either.
        signedOut()
        signedIn()
        assertEquals(whole, list.uiState.value)
        assertEquals(listOf("chats", "chats"), chats.asked)
    }
}
