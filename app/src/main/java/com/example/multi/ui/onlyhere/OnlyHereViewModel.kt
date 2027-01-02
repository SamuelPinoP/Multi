package com.example.multi.ui.onlyhere

import android.content.Context
import android.util.Log
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.multi.data.account.AccountStatus
import com.example.multi.data.account.AiMultiAccount
import com.example.multi.data.sync.AiMultiSync
import com.example.multi.data.sync.ApartDetails
import com.example.multi.data.sync.ApartItem
import com.example.multi.data.sync.ApartWork
import com.example.multi.di.ServiceLocator
import com.example.multi.ui.Reading
import com.example.multi.ui.components.Message
import com.example.multi.ui.components.MessageKind
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** An item of the list that is open to read, with all there is to read of it. */
data class OpenItem(val item: ApartItem, val details: ApartDetails)

/** Immutable snapshot the "Only on this phone" page renders from. */
data class OnlyHereUiState(
    /** What the person can add to their account. */
    val mine: List<ApartItem> = emptyList(),
    /** What is in the account that the phone synced with before. */
    val ofAnotherAccount: List<ApartItem> = emptyList(),
    /** Whether anything can go to the account now: someone is signed in, and this app may change their work there. */
    val canAdd: Boolean = false,
    val open: OpenItem? = null,
    val isLoading: Boolean = true,
    /** Whether the phone's database couldn't be read: then nobody knows what is only here. */
    val loadFailed: Boolean = false,
    val message: Message? = null,
)

/**
 * Owns the "Only on this phone" page (#908): what is on the phone but not in
 * the account, one of its items to read, and deleting any of it. Adding goes
 * through the app's shell, which says how that went on whatever page is in front.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class OnlyHereViewModel(
    sync: AiMultiSync,
    account: AiMultiAccount,
    private val work: ApartWork,
    private val state: SavedStateHandle,
    private val reading: Reading = Reading(),
) : ViewModel() {

    private val openUuid = state.getStateFlow<String?>(OPEN, null)
    private val message = MutableStateFlow<Message?>(null)

    private val details: Flow<Pair<String, ApartDetails>?> = openUuid.mapLatest { uuid ->
        try {
            uuid?.let { work.read(it) }?.let { uuid to it }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Can't read an item: ${e.javaClass.name}")
            message.value = Message("Couldn’t open it. Try again.", kind = MessageKind.ERROR)
            state[OPEN] = null
            null
        }
    }

    val uiState: StateFlow<OnlyHereUiState> =
        combine(reading.of { sync.apart }, account.status, details, message) { read, status, details, message ->
            val items = read.getOrDefault(emptyList())
            val (ofAnotherAccount, mine) = items.partition { it.isOfAnotherAccount }
            OnlyHereUiState(
                mine = mine,
                ofAnotherAccount = ofAnotherAccount,
                canAdd = (status as? AccountStatus.Connected)?.canWrite == true,
                // Gone as soon as it isn't only on this phone any more, whoever added or deleted it.
                open = details?.let { (uuid, details) -> items.firstOrNull { it.uuid == uuid }?.let { OpenItem(it, details) } },
                isLoading = false,
                loadFailed = read.isFailure,
                message = message,
            )
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), OnlyHereUiState())

    /** Reads the list again, after it couldn't be. */
    fun retry() = reading.again()

    fun open(item: ApartItem) {
        state[OPEN] = item.uuid
    }

    fun close() {
        state[OPEN] = null
    }

    /** Deletes [items] from this phone for good. */
    fun delete(items: List<ApartItem>) {
        viewModelScope.launch {
            message.value = try {
                work.delete(items.map { it.uuid })
                Message(if (items.size == 1) "Deleted from this phone." else "Deleted ${items.size} items from this phone.")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Can't delete items: ${e.javaClass.name}")
                Message("Couldn’t delete that. Try again.", kind = MessageKind.ERROR)
            }
        }
    }

    fun consumeMessage() {
        message.value = null
    }

    companion object {
        private const val STOP_TIMEOUT_MS = 5_000L
        private const val OPEN = "open"
        private const val TAG = "OnlyHere"

        /** Null in a build without AI Multi's address, which has no such page. */
        fun factory(context: Context): ViewModelProvider.Factory? {
            val appContext = context.applicationContext
            val account = ServiceLocator.provideAiMultiAccount(appContext) ?: return null
            val sync = ServiceLocator.provideAiMultiSync(appContext) ?: return null
            return viewModelFactory {
                initializer {
                    OnlyHereViewModel(
                        sync, account, ServiceLocator.provideApartWork(appContext), createSavedStateHandle(), ServiceLocator.reading,
                    )
                }
            }
        }
    }
}
