package com.example.multi.ui.onlyhere

import androidx.lifecycle.SavedStateHandle
import com.example.multi.Note
import com.example.multi.data.account.AccountStatus
import com.example.multi.data.sync.ApartDetails
import com.example.multi.data.sync.ApartItem
import com.example.multi.testutil.FakeAiMultiAccount
import com.example.multi.testutil.FakeAiMultiSync
import com.example.multi.testutil.FakeApartWork
import com.example.multi.testutil.UnreadableSync
import com.example.multi.ui.components.Message
import com.example.multi.ui.components.MessageKind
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
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** The "Only on this phone" page (#908). */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class OnlyHereViewModelTest {

    private val dispatcher = UnconfinedTestDispatcher()
    private val sync = FakeAiMultiSync()
    private val account = FakeAiMultiAccount().apply { status.value = AccountStatus.Connected(canWrite = true) }
    private val work = FakeApartWork()
    private val saved = SavedStateHandle()

    private val groceries = ApartItem("n1", "note", "Groceries", 2)
    private val ideas = ApartItem("n2", "note", "Ideas", 1)
    private val theirs = ApartItem("n3", "note", "Theirs", 3)

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
        sync.apart.value = listOf(groceries, ideas, theirs)
        work.details["n1"] = ApartDetails(note = Note(header = "Groceries", content = "Milk"))
    }

    @After
    fun tearDown() = Dispatchers.resetMain()

    private fun TestScope.page(): OnlyHereViewModel =
        OnlyHereViewModel(sync, account, work, saved).also { it.uiState.launchIn(backgroundScope) }

    @Test
    fun anotherAccountsWork_isApartFromThePersons() = runTest(dispatcher) {
        val state = page().uiState.value
        assertEquals(listOf(groceries, ideas) to listOf(theirs), state.mine to state.ofAnotherAccount)
        assertFalse(state.isLoading)
    }

    /** The app closed here (#1018). */
    @Test
    fun aListThatCantBeRead_saysSo_andTryAgainReadsIt() = runTest(dispatcher) {
        var fails = true
        val page = OnlyHereViewModel(UnreadableSync(sync) { fails }, account, work, saved).also { it.uiState.launchIn(backgroundScope) }
        assertTrue(page.uiState.value.loadFailed)
        assertFalse(page.uiState.value.isLoading)

        fails = false
        page.retry()
        assertFalse(page.uiState.value.loadFailed)
        assertEquals(listOf(groceries, ideas), page.uiState.value.mine)
    }

    @Test
    fun onlySomeoneWhoIsSignedIn_andMayChangeThingsThere_canAdd() = runTest(dispatcher) {
        val page = page()
        assertTrue(page.uiState.value.canAdd)
        listOf(AccountStatus.Connected(canWrite = false), AccountStatus.Disconnected, AccountStatus.SignedOut, null).forEach {
            account.status.value = it
            assertFalse("$it", page.uiState.value.canAdd)
        }
    }

    @Test
    fun anItem_opensToRead_alsoOnceAndroidEndedTheApp_untilItIsNoLongerOnlyHere() = runTest(dispatcher) {
        page().open(groceries)
        val page = page()
        assertEquals(OpenItem(groceries, work.details.getValue("n1")), page.uiState.value.open)

        page.close()
        assertNull(page.uiState.value.open)

        page.open(groceries)
        sync.apart.value = listOf(ideas)
        assertNull("It was added, or deleted", page.uiState.value.open)
    }

    @Test
    fun anItemThatCantBeRead_saysSo_andCanBeTriedAgain() = runTest(dispatcher) {
        val page = page()
        work.before = { throw IllegalStateException("The disk is full") }
        page.open(groceries)
        assertEquals(Message("Couldn’t open it. Try again.", kind = MessageKind.ERROR), page.uiState.value.message)
        page.consumeMessage()

        work.before = {}
        page.open(groceries)
        assertEquals(groceries, page.uiState.value.open?.item)
        assertNull(page.uiState.value.message)
    }

    @Test
    fun deleting_saysWhatIsGone_orThatItDidntWork() = runTest(dispatcher) {
        val page = page()
        page.delete(listOf(groceries))
        assertEquals(Message("Deleted from this phone."), page.uiState.value.message)
        page.consumeMessage()
        assertNull(page.uiState.value.message)
        page.delete(listOf(groceries, ideas))
        assertEquals(Message("Deleted 2 items from this phone."), page.uiState.value.message)
        assertEquals(listOf(listOf("n1"), listOf("n1", "n2")), work.deleted)

        work.before = { throw IllegalStateException("The disk is full") }
        page.delete(listOf(ideas))
        assertEquals(Message("Couldn’t delete that. Try again.", kind = MessageKind.ERROR), page.uiState.value.message)
    }
}
