package com.example.multi.data.account

import android.util.Log
import com.example.multi.data.assistant.Assistant
import com.example.multi.data.attachments.AiMultiFiles
import com.example.multi.data.chats.ProjectChats
import com.example.multi.data.sync.AiMultiSync
import com.example.multi.data.sync.LostWork
import com.example.multi.data.sync.SyncedWork
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull

/** How far logging out is. */
sealed interface LogOutStep {

    /** Nobody is logging out. */
    data object None : LogOutStep

    /** AI Multi gets what it doesn't have yet, or the account's work leaves the phone. */
    data object UnderWay : LogOutStep

    /** The person has to say whether they log out all the same, since [lost] would be gone for good. All of it is still here. */
    data class Asks(val lost: LostWork) : LogOutStep
}

/**
 * Logging out of AI Multi (#909), one for the whole app, so that it goes on
 * when the sheet that it started on closes.
 *
 * What waits goes to AI Multi first. Then the account's work leaves the phone,
 * and what was only ever on the phone stays. Nothing leaves that AI Multi
 * doesn't have, unless the person says so. When AI Multi ends the sign-in by
 * itself, that isn't logging out: everything stays.
 */
interface LogOut {

    val step: StateFlow<LogOutStep>

    /** How often the person has logged out since the app started. Each time, the app opens as a new one does. */
    val times: StateFlow<Int>

    /** Logs out, or asks first if something would be lost ([LogOutStep.Asks]). */
    fun start()

    /** The person logs out all the same. */
    fun goOn()

    /** The person stays logged in. */
    fun stay()

    /** Whether AI Multi couldn't be told that the person logged out, so that it still lists the app. It says so once. */
    fun takeIsStillListed(): Boolean
}

/**
 * The same, but while the person logs out it stays as it was: for what the
 * screens say about the account. Its work has left the phone a moment before
 * the phone is signed out, and that looks as if they had just signed in.
 */
fun <T> Flow<T>.heldDuring(logOut: LogOut?): Flow<T> {
    val news = this
    return if (logOut == null) {
        news
    } else {
        flow {
            var isFirst = true
            combine(news, logOut.step, ::Pair).collect { (value, step) ->
                if (isFirst || step != LogOutStep.UnderWay) emit(value)
                isFirst = false
            }
        }
    }
}

/**
 * [LogOut] of the [account] that the phone is signed in to.
 *
 * If the app ends partway, the phone is still signed in, and whatever has left
 * it already comes back with the next sync.
 *
 * @param lock what a sync holds, so that none brings the work back before the phone is signed out.
 * @param forgetUse forgets what else the app keeps of whoever uses it, such as drafts and the last screen.
 * @param scope outlives the screens, and runs on the main thread.
 * @param sendingLimit how long what waits may take to reach AI Multi, before the person is asked instead.
 */
internal class AiMultiLogOut(
    private val account: AiMultiAccount,
    private val googleAccounts: GoogleAccounts,
    private val sync: AiMultiSync,
    private val files: AiMultiFiles,
    private val chats: ProjectChats,
    private val assistant: Assistant,
    private val work: SyncedWork,
    private val lock: Mutex,
    private val forgetUse: () -> Unit,
    private val scope: CoroutineScope,
    private val sendingLimit: Long = 20_000L,
) : LogOut {

    /** What logging out goes by once what waits has been sent: see [SyncedWork.remove]. */
    private class Sent(val canWrite: Boolean, val filesOnlyHere: List<String>?)

    private val _step = MutableStateFlow<LogOutStep>(LogOutStep.None)
    override val step: StateFlow<LogOutStep> = _step.asStateFlow()

    private val _times = MutableStateFlow(0)
    override val times: StateFlow<Int> = _times.asStateFlow()

    private var sent: Sent? = null
    private var sending: Job? = null
    private var isStillListed = false

    override fun start() {
        val status = account.status.value as? AccountStatus.Connected ?: return
        if (_step.value != LogOutStep.None) return
        take {
            val sending = scope.async { sendEverything(status.canWrite) }
            this.sending = sending
            // Null as well when AI Multi can't say it.
            val filesOnlyHere = withTimeoutOrNull(sendingLimit) { sending.await() }
            val sent = Sent(status.canWrite, filesOnlyHere)
            this.sent = sent
            // Something still goes, and holds the lock. What it is about counts as lost, so there's no need to wait for that.
            val lost = if (sending.isActive) work.lost(sent.canWrite, sent.filesOnlyHere) else LostWork()
            if (lost.isNothing) leave(sent, anyway = false) else LogOutStep.Asks(lost)
        }
    }

    override fun goOn() {
        val sent = sent
        if (_step.value is LogOutStep.Asks && sent != null) take { leave(sent, anyway = true) }
    }

    override fun stay() {
        if (_step.value is LogOutStep.Asks) _step.value = LogOutStep.None
    }

    override fun takeIsStillListed(): Boolean = isStillListed.also { isStillListed = false }

    /** Runs [step] to its end, and shows where it leads. */
    private fun take(step: suspend () -> LogOutStep) {
        _step.value = LogOutStep.UnderWay
        scope.launch {
            _step.value = try {
                step()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // Such as a full phone. The person can try again, once what has left it already is back. Not its message,
                // which could have what they wrote in it.
                Log.e(TAG, "Logging out failed: ${e.javaClass.name}")
                sync.onTryAgain()
                LogOutStep.None
            }
        }
    }

    /** Sends all that AI Multi doesn't have, and returns the files that no other device has, or null if AI Multi can't say. */
    private suspend fun sendEverything(canWrite: Boolean): List<String>? {
        if (canWrite) account.signedInAt()?.let { work.letTrashGo(since = it) }
        sync.sendChanges()
        // Also when AI Multi couldn't be reached before.
        files.onChanged()
        files.settle()
        chats.sendWaiting()
        return files.attachedOnlyHere()
    }

    private suspend fun leave(sent: Sent, anyway: Boolean): LogOutStep {
        // It would hold the lock for as long as it takes, and nothing counts on it any more.
        sending?.cancel()
        lock.withLock {
            work.remove(sent.canWrite, sent.filesOnlyHere, anyway)?.let { return LogOutStep.Asks(it) }
            chats.forgetAccount()
            assistant.forgetAccount()
            forgetUse()
            // On its own, so that logging out never waits for Google Play services.
            scope.launch { googleAccounts.forget() }
            isStillListed = !account.signOut()
        }
        sync.onSignOut()
        _times.update { it + 1 }
        return LogOutStep.None
    }

    private companion object {
        const val TAG = "AiMultiLogOut"
    }
}
