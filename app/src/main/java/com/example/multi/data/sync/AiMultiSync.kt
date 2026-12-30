package com.example.multi.data.sync

import android.util.Log
import androidx.room.withTransaction
import com.example.multi.Event
import com.example.multi.data.EventDatabase
import com.example.multi.data.EventReminders
import com.example.multi.data.account.AccountStatus
import com.example.multi.data.account.AiMultiAccount
import com.example.multi.data.account.AuthServerException
import com.example.multi.data.attachments.AiMultiFiles
import com.example.multi.data.isReminderPast
import com.example.multi.data.toModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.transform
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject

/**
 * How sync with AI Multi is going.
 *
 * @property running whether a sync is under way.
 * @property syncedAt when one last finished, or null if none has.
 * @property problem why the last one didn't finish, or null if it did.
 * @property isArriving whether the person has signed in, and what AI Multi has isn't all here yet (#908).
 * @property waiting what the person changed here that goes to AI Multi with the next one, the latest change first (#900).
 * @property refused what AI Multi can't have as it is here, with the reason. It stays on the phone.
 * @property firstUpload what was on the phone before the person signed in, or null when there is nothing to say about it.
 * @property push whether AI Multi tells the phone when something changes there, so that it syncs then too (#742).
 * @property files whether AI Multi has the files on tasks and notes too (#864).
 */
data class SyncStatus(
    val running: Boolean = false,
    val syncedAt: Long? = null,
    val problem: SyncProblem? = null,
    val isArriving: Boolean = false,
    val waiting: List<WaitingItem> = emptyList(),
    val refused: List<RefusedItem> = emptyList(),
    val firstUpload: FirstUpload? = null,
    val push: Boolean = false,
    val files: Boolean = false,
)

/** What was on the phone before the person signed in, which goes to AI Multi once and only if they say yes (#743). */
sealed interface FirstUpload {

    /** [items] are only on the phone, and in none of its lists until the person says whether they go to their account (#908). */
    data class Offered(val items: ItemCounts) : FirstUpload

    /** The person said yes, and [left] aren't on AI Multi yet, of [total]. Every sync goes on with them. */
    data class Started(val left: ItemCounts, val total: Int) : FirstUpload

    /** AI Multi has the [added] items, until the app has told the person. It can't have [refused] others: [SyncStatus.refused]. */
    data class Done(val added: Int, val refused: Int = 0) : FirstUpload
}

/**
 * Keeps the phone's notes, tasks, labels, projects and one-day events the same
 * as AI Multi's (#741), while the phone is connected. It never runs on a timer:
 * it runs when the person opens the app, a few seconds after they change
 * something in it (#856), when they leave it with something to send, right
 * after they connect, when they let what was on the phone before go up (#743),
 * when AI Multi says something changed there (#742), and when there's a
 * connection again for what couldn't go (#998), or the app has ended before it
 * sent something (#1002).
 *
 * What is on the phone but not in the account, such as what the person leaves
 * out of it, is [apart] from the account's work: the app's lists don't have it
 * while the phone is signed in (#908).
 */
interface AiMultiSync {

    val status: Flow<SyncStatus>

    /** AI Multi's ID of the account that the phone last synced with, or null before the first sync. */
    val accountId: Flow<String?>

    /** What is on the phone but not in the account (#908). */
    val apart: Flow<List<ApartItem>>

    /**
     * The app is on screen. Syncs once for each visit, however often the screen
     * is made again, and sends what the person changes until [onLeave] (#856).
     */
    fun onOpen()

    /** The app went off screen. Syncs if the phone has something that AI Multi doesn't. */
    fun onLeave()

    /** The person connected the phone. */
    fun onConnect()

    /** The person tries again after a sync that didn't finish. */
    fun onTryAgain()

    /**
     * The person adds what is only on the phone to their account (#743): the item [uuid], with what it needs there, or all
     * of it when that's null.
     */
    fun onUpload(uuid: String? = null)

    /** The person leaves what was on the phone before they signed in out of their account (#908). */
    fun onLeaveOut()

    /** The app has told the person how many items they added: [FirstUpload.Done]. */
    fun onAddedTold()

    /** The person signed out. AI Multi's messages stop coming. */
    fun onSignOut()

    /** Firebase says where AI Multi can send this phone's messages. AI Multi hears of a new [address] at once. */
    fun onPushAddress(address: String)

    /**
     * AI Multi says that something changed there, in a message that Firebase
     * got at [sentAt], or 0 if it doesn't say when. Syncs unless the phone has
     * synced since, and returns once that's over.
     */
    suspend fun onChanged(sentAt: Long)

    /** Syncs now, once the sync under way is over if there is one. */
    suspend fun sync()

    /**
     * Syncs if the phone has something that AI Multi doesn't, so its assistant
     * knows about that too (#766). Returns once that's over, with why it didn't
     * work, or null if it did or there was nothing to send.
     */
    suspend fun sendChanges(): SyncProblem?

    /**
     * There's a connection for what waits here ([SyncOutbox], #998). Sends it, and returns once that's over, with whether
     * nothing waits any more. If something does, Android calls this again later. While the app is open and about to send
     * it itself, this only says so (#1002).
     */
    suspend fun sendWaiting(): Boolean
}

/**
 * [AiMultiSync] with the database, AI Multi's [server] and its [messages].
 *
 * A sync is one request that says what changed on the phone and answers with
 * what changed on AI Multi, and more requests only while either side has more.
 * Each answer is saved in one transaction together with the cursor it leads
 * to, and an item stays marked as unsent until AI Multi has said that it has
 * it, so nothing is lost if the app ends at any moment: the next sync goes on
 * from there.
 *
 * @param files goes on with the files on tasks and notes (#864) after each sync, which says whether there's news about them.
 * @param bundles when what the person changes while the app is open goes to AI Multi.
 * @param outbox what sends the changes that couldn't go, once there's a connection, and those that the app didn't live to send.
 * @param lock held during each sync, so there's one at a time. [files] holds it while it changes something on AI Multi.
 * @param scope outlives the screens, so leaving the app doesn't stop a sync.
 * @param messagePause how long a message waits for the ones right behind it, so they all lead to one sync.
 */
internal class RoomAiMultiSync(
    private val database: EventDatabase,
    private val account: AiMultiAccount,
    private val server: SyncServer,
    private val messages: PushMessages,
    private val reminders: EventReminders,
    private val files: AiMultiFiles,
    private val bundles: ChangeBundles,
    private val outbox: SyncOutbox,
    private val lock: Mutex,
    private val scope: CoroutineScope,
    private val io: CoroutineDispatcher = Dispatchers.IO,
    private val now: () -> Long = System::currentTimeMillis,
    private val messagePause: Long = 2_000L,
) : AiMultiSync {

    private data class Progress(val running: Boolean = false, val problem: SyncProblem? = null)

    /**
     * A [change] on its way to AI Multi, and its row's `updatedAt` when it was
     * read, or null for an older change that went out again.
     */
    private class Outgoing(val change: Change, val rowUpdatedAt: Long?)

    private val dao = database.syncDao()
    private val attachments = database.attachmentDao()
    private val progress = MutableStateFlow(Progress())

    /** Whether the app is on screen. */
    @Volatile
    private var visiting = false

    /** Whether Firebase has answered, in this run of the app, that it brings messages to this phone. */
    @Volatile
    private var isRegistered = false

    /** Whether AI Multi sends any. */
    private val push = MutableStateFlow(false)

    /** Whether the person has just signed in, until a sync is done. */
    private val justConnected = MutableStateFlow(false)

    /** Whether the person has added something in this run of the app, until the app has told them how that went. */
    private val isAdding = MutableStateFlow(false)

    /** Up to when the phone has everything that changed on AI Multi, by AI Multi's clock. */
    @Volatile
    private var upToDateAt = 0L

    override val apart: Flow<List<ApartItem>> = dao.observeApart().distinctUntilChanged()

    private val firstUpload: Flow<FirstUpload?> = combine(dao.observeFirstUpload(), apart, isAdding) { items, apart, isAdding ->
        val (left, added, refused, waitingInTrash) = items
        // Their answer is about all of it: what they left out before goes too, or stays out.
        val mine = apart.filter { !it.isOfAnotherAccount }
        when {
            left.total + left.inTrash > 0 -> FirstUpload.Started(left, total = left.total + added)
            mine.any { it.why == ASKED } -> FirstUpload.Offered(mine.counts().copy(inTrash = waitingInTrash))
            added > 0 || (isAdding && refused > 0) -> FirstUpload.Done(added, refused)
            else -> null
        }
    }

    /** Whether the phone is signed in and AI Multi's work isn't all here yet: until the first sync is done, whenever that is. */
    private val isArriving: Flow<Boolean> = combine(account.status, justConnected, dao.observeState()) { account, justConnected, state ->
        account is AccountStatus.Connected && (justConnected || state?.syncedAt == null)
    }

    /** What AI Multi doesn't have as it is here: what goes with the next sync, and what AI Multi can't have. */
    private val onlyHere: Flow<Pair<List<WaitingItem>, List<RefusedItem>>> = combine(dao.observeWaiting(), dao.observeRefused(), ::Pair)

    override val status: Flow<SyncStatus> =
        combine(progress, dao.observeState(), onlyHere, firstUpload, push) { progress, state, (waiting, refused), firstUpload, push ->
            SyncStatus(
                running = progress.running,
                syncedAt = state?.syncedAt,
                problem = progress.problem,
                waiting = waiting,
                refused = refused,
                firstUpload = firstUpload,
                push = push,
                files = ATTACHMENTS in state?.known.orEmpty(),
            )
        }.combine(isArriving) { status, isArriving -> status.copy(isArriving = isArriving) }

    override val accountId: Flow<String?> = dao.observeState().map { it?.account }.distinctUntilChanged()

    override fun onOpen() {
        if (visiting) return
        visiting = true
        bundles.start(changesSince(now()), onChange = ::onChangeHere) { scope.launch { sendChanges() } }
        scope.launch { syncUnless { justSynced() && !hasSomethingToSend() } }
    }

    override fun onLeave() {
        visiting = false
        bundles.stop()
        scope.launch {
            // An answer can take longer than Android lets the app run from now on. Then Android does it (#998).
            if (hasSomethingToSend()) outbox.sendWhenConnected()
            sendChanges()
        }
    }

    override fun onConnect() {
        justConnected.value = true
        onTryAgain()
    }

    override fun onTryAgain() {
        // Right away, also when it has to wait for another sync or for a new access token.
        progress.value = Progress(running = true)
        scope.launch { sync() }
    }

    override fun onUpload(uuid: String?) {
        // Right away here too.
        progress.value = Progress(running = true)
        scope.launch {
            moveEvents {
                val subtasks = if (uuid == null) emptyList() else dao.getApartSubtasks(uuid)
                (listOf(uuid) + subtasks).forEach { dao.letGoUp(it) }
                if (uuid == null) dao.startFirstUpload()
                bringWhatIsNeeded()
            }
            isAdding.value = true
            sync()
        }
    }

    override fun onLeaveOut() {
        scope.launch {
            moveEvents {
                dao.leaveOut()
                dao.forgetWhatWaits()
            }
        }
    }

    override fun onAddedTold() {
        isAdding.value = false
        scope.launch { dao.forgetAdded() }
    }

    // Without a connection, all that a sync does is end the messages.
    override fun onSignOut() {
        scope.launch { sync() }
    }

    override fun onPushAddress(address: String) {
        isRegistered = true
        if (address == messages.address) return
        messages.address = address
        scope.launch { sync() }
    }

    override suspend fun onChanged(sentAt: Long) {
        if (!isNews(sentAt)) return
        scope.launch {
            delay(messagePause)
            syncUnless { !isNews(sentAt) }
            // Android lets the app run for the message until this returns, and there may be a file to get (#864).
            files.settle()
        }.join()
    }

    override suspend fun sync() {
        syncUnless { false }
    }

    override suspend fun sendChanges(): SyncProblem? = syncUnless { !hasSomethingToSend() }

    override suspend fun sendWaiting(): Boolean {
        // The app is open and sends it itself: it's at it, or will be once the person stops writing.
        if (bundles.isWaiting || visiting && progress.value.running) return false
        scope.launch {
            // Android is at work on it, and hears at the end whether to come back. The outbox would stop it here.
            lock.withLock { run(unless = { !hasSomethingToSend() }) }
            files.settle()
        }.join()
        return lock.withLock { !isStuck() } && !bundles.isWaiting
    }

    /**
     * Says so each time the person changes something from [time] on. It says
     * nothing when an item only gets read, when it stays unsent, or about what
     * a sync brings.
     */
    @OptIn(ExperimentalCoroutinesApi::class)
    private fun changesSince(time: Long): Flow<Unit> {
        val known = mutableMapOf<String, Long>()
        return account.status
            .flatMapLatest { if (canSend()) dao.observeChangesSince(time) else emptyFlow() }
            .transform { changes ->
                val news = changes.filter { known.put(it.uuid, it.updatedAt) != it.updatedAt }
                if (news.isNotEmpty()) emit(Unit)
            }
            .catch { Log.e(TAG, "Can't tell what changes: ${it.javaClass.name}") }
    }

    /** A message is about changes from before it was sent, so the phone may have synced them by now. */
    private fun isNews(sentAt: Long): Boolean = sentAt == 0L || sentAt > upToDateAt

    // Both ask the account first: without a connection, the database isn't even opened.

    /** Whether a sync has just finished, such as the one on leaving, when the person was only away for a moment. */
    private suspend fun justSynced(): Boolean {
        if (account.status.value !is AccountStatus.Connected) return false
        val syncedAt = dao.getState()?.syncedAt ?: return false
        return now() - syncedAt in 0 until A_MOMENT_MS
    }

    /** In an app that Android has just started, nobody has asked yet who is signed in. */
    private suspend fun hasSomethingToSend(): Boolean = try {
        account.currentStatus()
        canSend() && dao.getState() != null && findChanges().isNotEmpty()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        true // The phone can't tell, such as a full one. A sync says what's wrong.
    }

    private fun canSend(): Boolean = (account.status.value as? AccountStatus.Connected)?.canWrite == true

    /** Whether something here has to go and can't: the last sync didn't finish, or the phone is offline by now. */
    private suspend fun isStuck(): Boolean = (progress.value.problem != null || !server.isOnline()) && hasSomethingToSend()

    /**
     * What changes is left to Android at once: an app that is swiped away ends before [onLeave] gets anything done (#998).
     * With a connection, the app has sent it itself before Android would, unless it has ended by then (#1002).
     */
    private fun onChangeHere() {
        // Someone who writes changes a note with every letter, so this isn't for the main thread.
        scope.launch(io) { if (!outbox.isWaiting && hasSomethingToSend()) outbox.sendWhenConnected() }
    }

    /** One sync at a time, unless there's [no need][unneeded] for this one. Then Android sends what couldn't go, once it can (#998). */
    private suspend fun syncUnless(unneeded: suspend () -> Boolean): SyncProblem? = lock.withLock {
        run(unneeded).also {
            when {
                isStuck() -> outbox.sendWhenConnected()
                // What has changed meanwhile is left to Android until it has gone too (#1002).
                !bundles.isWaiting -> outbox.cancel()
            }
        }
    }

    /** A sync, with why it didn't finish, or null if it did or there was none. */
    private suspend fun run(unless: suspend () -> Boolean): SyncProblem? = withContext(io) {
        val problem = try {
            if (unless()) return@withContext null
            // Null without a connection, and then there is nothing to say about sync either.
            val token = accessToken()
            if (token == null) {
                forgetConnection()
                return@withContext null
            }
            if (!isRegistered) messages.register()
            progress.value = Progress(running = true)
            files.onSynced(exchangeEverything(token))
            justConnected.value = false
            null
        } catch (e: CancellationException) {
            progress.value = Progress()
            throw e
        } catch (e: SyncException) {
            e.problem
        } catch (e: Exception) {
            // Not its message, which could have what the person wrote in it.
            Log.e(TAG, "Sync failed: ${e.javaClass.name}")
            SyncProblem.Failed
        }
        progress.value = Progress(problem = problem)
        problem
    }

    /**
     * Each time that a phone without a connection would sync, in case it was
     * offline when it signed out. What is only on the phone is back in its
     * lists once the person signed out: no account is there to keep it apart
     * from. When AI Multi ended the sign-in, everything waits as it is.
     */
    private suspend fun forgetConnection() {
        files.onSynced(null)
        progress.value = Progress()
        justConnected.value = false
        isAdding.value = false
        isRegistered = false
        messages.address = null
        push.value = false
        messages.unregister()
        if (account.status.value == AccountStatus.SignedOut && dao.getState()?.isNew == false) moveEvents { dao.leaveAccount() }
    }

    private suspend fun accessToken(rejected: String? = null): String? = try {
        account.accessToken(rejected)
    } catch (e: AuthServerException) {
        throw SyncException(e.problem.toSyncProblem(), "No access token", e)
    }

    /** Sends and reads until neither side has more, and returns the version of AI Multi's files, if it has files for the app. */
    private suspend fun exchangeEverything(firstToken: String): String? {
        var token = firstToken
        var filesVersion: String? = null
        var renewed = false
        var startedOver = false
        var more = true
        val timesSent = mutableMapOf<String, Int>()
        val startedAt = now()
        for (request in 1..MAX_REQUESTS) {
            val state = dao.getState()
            // Someone who writes on would lead to one request after another: what they change from here on goes with their next bundle.
            val leaveOut = if (visiting && request > 1) startedAt + 1..now() else LongRange.EMPTY
            // Nothing goes out before AI Multi has said which account this is.
            val outgoing = if (state != null && canSend()) takeChanges(timesSent, leaveOut) else emptyList()
            if (!more && outgoing.isEmpty()) break
            val askedAt = now()
            val answer = try {
                server.sync(token, state?.account, state?.cursor, outgoing.map { it.change }, messages.address)
            } catch (e: SyncException) {
                when {
                    e.problem == SyncProblem.Unauthorized && !renewed -> {
                        renewed = true
                        token = accessToken(rejected = token) ?: return null
                    }
                    e.problem in setOf(SyncProblem.OtherAccount, SyncProblem.Expired) && state != null && !startedOver -> {
                        startedOver = true
                        startOver(state, e.problem)
                    }
                    else -> throw e
                }
                continue
            }
            val answeredAt = now()
            // The phone's clock may be wrong, and the later of two changes has to be found.
            val clockBehind = answer.time?.let { it - (askedAt + answeredAt) / 2 } ?: 0L
            val learns = learnsFrom(answer, state)
            save(answer, outgoing, clockBehind)
            push.value = answer.push
            if (learns && state != null && !startedOver) {
                startedOver = true
                learn(answer)
                more = true
                continue
            }
            more = answer.more
            filesVersion = answer.files.takeIf { ATTACHMENTS in answer.knows }
            // What changed while AI Multi was answering may not be in the answer.
            if (!more) upToDateAt = answer.time?.let { it - (answeredAt - askedAt).coerceAtLeast(0) } ?: 0L
            if (more && answer.cursor == state?.cursor) throw SyncException(SyncProblem.Failed, "The cursor doesn't move")
        }
        finish()
        return filesVersion
    }

    /** The phone has all that AI Multi has. What was here before the person signed in is now apart from it, until they say what happens to it. */
    private suspend fun finish() = database.withTransaction {
        if (canSend()) {
            stopWaitingForWhatIsNeeded(dao.getState()?.known.orEmpty())
            dao.askAboutWhatWaits()
            dao.stopWaitingForAnAnswer()
        }
        dao.finish(now())
    }

    /**
     * Whether AI Multi knows something now that it didn't know when the phone
     * read up to its cursor, such as subtasks (#855): the ones that haven't
     * changed since aren't in this [answer], nor in any later one.
     */
    private fun learnsFrom(answer: SyncAnswer, state: SyncStateEntity?): Boolean =
        state?.cursor != null && (answer.knows - state.known).isNotEmpty()

    /** Reads everything again, now with all that AI Multi knows. */
    private suspend fun learn(answer: SyncAnswer) = database.withTransaction {
        val state = checkNotNull(dao.getState())
        saveState(state, state.copy(cursor = null, full = true, knows = answer.knows.joinToString(" ")))
        dao.forgetWhatWasSeen()
    }

    /** Saves the [new] state after the [old] one. Once AI Multi takes start times (#769), the ones that were set here before go out. */
    private suspend fun saveState(old: SyncStateEntity?, new: SyncStateEntity) {
        if (old != null && START_TIMES in new.known - old.known) dao.lookAgainAtEvents()
        dao.saveState(new)
    }

    /**
     * Another account has nothing to do with what the phone synced before, so
     * nothing of that goes to it: it stays on the phone, apart from the new
     * account's work, for when its own account is back (#908). What was only on
     * the phone waits again, as the yes or the no was for the other account
     * too. An expired cursor only means reading everything again.
     */
    private suspend fun startOver(state: SyncStateEntity, reason: SyncProblem) = moveEvents {
        if (reason == SyncProblem.OtherAccount) {
            dao.bringBack(null)
            dao.keepApartFromOtherAccount()
            dao.clearItems()
            dao.clearState()
            // Each file goes with its task or note, as a new one.
            attachments.attachAllAgain()
            attachments.clearState()
        } else {
            dao.saveState(state.copy(cursor = null, full = true))
            dao.forgetWhatWasSeen()
        }
    }

    /** The changes for the next request, kept as sent until AI Multi answers. */
    private suspend fun takeChanges(timesSent: MutableMap<String, Int>, leaveOut: LongRange): List<Outgoing> = database.withTransaction {
        findChanges(timesSent, leaveOut).onEach { outgoing ->
            val change = outgoing.change
            timesSent.merge(change.kind.key + change.uuid, 1, Int::plus)
            val known = dao.getItem(change.kind.key, change.uuid) ?: SyncItemEntity(change.kind.key, change.uuid)
            dao.saveItem(known.copy(sent = ItemCopy(change.fields, deleted = change.deletedAt != null).toJson()))
        }
    }

    /**
     * What the phone has that AI Multi doesn't, as much as fits in one request.
     * A change that was sent and never answered goes out again just as it was,
     * before anything the person did since: if AI Multi has it already, it says
     * so, and doesn't take the phone's own change for someone else's.
     *
     * On the way this removes the tombstones that AI Multi doesn't need, and
     * notes which rows have nothing to send after all, such as a title that
     * was changed and changed back.
     *
     * @param timesSent how often this sync has sent each item already.
     * @param leaveOut when the changes were made that wait for a later sync.
     */
    private suspend fun findChanges(
        timesSent: Map<String, Int> = emptyMap(),
        leaveOut: LongRange = LongRange.EMPTY,
    ): List<Outgoing> = database.withTransaction {
        val state = dao.getState()
        val knows = state?.known.orEmpty()
        val items = PhoneItems(database, knows)
        // The person is asked first about what they made while nobody was signed in.
        if (state?.isNew == true) dao.makeEverythingWait()
        stopWaitingForWhatIsNeeded(knows)
        bringWhatIsNeeded()
        val found = mutableListOf<Outgoing>()
        var size = 0
        for (kind in SyncKind.entries) {
            // One at a time: the first upload can have more text than fits in memory.
            for (uuid in items.unsent(kind)) {
                val item = items.get(kind, uuid) ?: continue
                val known = dao.getItem(kind.key, uuid)
                val copy = known?.copy?.let(ItemCopy::of)
                val unanswered = known?.sent?.let(ItemCopy::of)
                if (item.purged && unanswered == null && (copy == null || copy.deleted)) {
                    remove(items, kind, uuid)
                    continue
                }
                if (unanswered == null && item.updatedAt in leaveOut) continue
                var fields = unanswered?.fields ?: kind.changes(copy, items.taken(item.fields))
                val deleted = unanswered?.deleted ?: item.deleted
                if (unanswered == null) {
                    val isInFirstUpload = known?.waiting == GOING_UP
                    val canGo = when {
                        !item.deleted -> item.canBeSent(isNew = copy == null)
                        // What was deleted before AI Multi had it only goes there if it comes back, or with the first upload.
                        copy == null -> isInFirstUpload && item.canBeSent(isNew = true)
                        else -> true
                    }
                    if (!canGo) {
                        // It goes once it can, like anything that is made now.
                        if (isInFirstUpload) dao.saveItem(known.copy(waiting = 0))
                        continue
                    }
                    val parent = fields.textOrNull(PARENT_ID)
                    if (parent != null && !isOnAiMulti(parent) && found.none { it.change.kind == kind && it.change.uuid == parent }) {
                        // It goes with its parent or after it. Without one that will ever be there, it goes by itself.
                        if (items.get(kind, parent)?.deleted == false) continue
                        fields = fields + (PARENT_ID to null) + (PROJECT_ID to dao.getTask(uuid)?.projectUuid)
                    }
                    if (copy != null && fields.isEmpty() && item.deleted == copy.deleted) {
                        dao.saveItem(known.copy(rowUpdatedAt = item.updatedAt, problem = null))
                        continue
                    }
                }
                if ((timesSent[kind.key + uuid] ?: 0) >= MAX_TIMES_SENT) continue
                val deletedAt = if (deleted) item.deletedAt ?: item.updatedAt else null
                val change = Change(kind, uuid, known?.version, deletedAt, fields)
                val changeSize = change.toJson().size()
                if (changeSize > MAX_SIZE) {
                    val unsent = known ?: SyncItemEntity(kind.key, uuid)
                    dao.saveItem(unsent.copy(rowUpdatedAt = item.updatedAt, waiting = 0, problem = TOO_LONG))
                    continue
                }
                size += changeSize
                if (found.size == MAX_CHANGES || size > MAX_SIZE) return@withTransaction found
                found += Outgoing(change, item.updatedAt.takeIf { unanswered == null })
            }
        }
        found
    }

    /** What a task or a label that syncs is in or has, such as a project, goes with it, without asking. */
    private suspend fun stopWaitingForWhatIsNeeded(knows: Set<String>) {
        if (SUBTASKS in knows) dao.stopWaitingForParentsInUse()
        dao.stopWaitingForLabelsInUse()
        dao.stopWaitingForProjectsInUse()
    }

    /** The same for what was apart. A project comes after the label that is in it. */
    private suspend fun bringWhatIsNeeded() {
        while (true) dao.getApartButNeeded().ifEmpty { return }.forEach { dao.letGoUp(it) }
    }

    /**
     * Runs [move], which sets items apart or brings them back, all or nothing.
     * The events that the person left out don't ring, nor do another
     * account's, and those that are back do again.
     */
    private suspend fun moveEvents(move: suspend () -> Unit) {
        val (silent, back) = database.withTransaction {
            val before = dao.getSilentEvents()
            move()
            val after = dao.getSilentEvents()
            val back = before.filter { event -> after.none { it.uuid == event.uuid } }
            after.filter { event -> before.none { it.uuid == event.uuid } } to back.mapNotNull { dao.getEvent(it.uuid) }.filter { it.deletedAt == null }
        }
        silent.forEach { moveReminder(it.toModel(), null) }
        back.forEach { moveReminder(null, it.toModel()) }
    }

    /** Whether AI Multi has the task [uuid], in use or in its trash. */
    private suspend fun isOnAiMulti(uuid: String): Boolean = dao.getItem(SyncKind.TASK.key, uuid)?.version != null

    private suspend fun save(answer: SyncAnswer, outgoing: List<Outgoing>, clockBehind: Long) {
        val items = PhoneItems(database, answer.knows)
        moveEvents {
            val state = dao.getState()
            if (state == null || state.isNew) {
                dao.makeEverythingWait()
                // A new account has nothing yet, so the phone's work goes there without asking, as a guest's does on the web (#908).
                if (canSend() && outgoing.isEmpty() && answer.items.isEmpty() && !answer.more) dao.startFirstUpload()
            }
            val sent = outgoing.associateBy { it.change.kind to it.change.uuid }
            for (result in answer.results) {
                sent[result.kind to result.uuid]?.let { saveResult(items, it, result, clockBehind) }
            }
            for (item in answer.items) take(items, item, clockBehind)
            val full = state?.full == true
            if (full && !answer.more) {
                dao.getUnseen().forEach { gone(items, checkNotNull(SyncKind.of(it.kind)), it.uuid, deletedAt = null, isDeleted = false) }
            }
            gatherSubtasks(items)
            // What AI Multi knows since the phone last read everything counts once the phone has read it all again.
            val knows = if (state?.cursor == null) answer.knows else answer.knows intersect state.known
            saveState(
                old = state,
                new = SyncStateEntity(
                    account = answer.account,
                    cursor = answer.cursor,
                    syncedAt = state?.syncedAt,
                    full = full && answer.more,
                    knows = knows.joinToString(" "),
                    added = (state?.added ?: 0) + items.added,
                ),
            )
        }
        items.changedEvents.forEach { (old, new) -> moveReminder(old, new) }
    }

    private suspend fun saveResult(items: PhoneItems, outgoing: Outgoing, result: ChangeResult, clockBehind: Long) {
        val change = outgoing.change
        val kind = change.kind
        // Null when a label of AI Multi's took its place.
        val known = dao.getItem(kind.key, change.uuid) ?: return
        val copy = known.copy?.let(ItemCopy::of)
        // The same as it was when it was sent, unless it changed since.
        val answered = known.copy(sent = null, rowUpdatedAt = outgoing.rowUpdatedAt, waiting = 0, seen = true, problem = null)
        when (result.outcome) {
            Outcome.Saved -> {
                val phone = items.get(kind, change.uuid)
                if (change.deletedAt != null && phone?.purged != false) {
                    remove(items, kind, change.uuid)
                } else {
                    val fields = copy?.fields.orEmpty() + items.taken(change.fields) + result.fields
                    val saved = ItemCopy(fields, deleted = change.deletedAt != null)
                    dao.saveItem(answered.copy(version = result.version, copy = saved.toJson()))
                    if (known.waiting == GOING_UP && !saved.deleted) items.added++
                    if (phone != null && PARENT_ID in phone.fields && phone.fields[PARENT_ID] != fields[PARENT_ID]) {
                        // It went without its parent, or its parent was deleted for good here while it went.
                        val place = mapOf(PARENT_ID to fields[PARENT_ID], PROJECT_ID to fields[PROJECT_ID])
                        items.save(kind, change.uuid, phone.fields + place, phone.deletedAt, phone.updatedAt)
                    }
                }
            }
            Outcome.Conflict -> result.item?.let { item ->
                if (item.isTooLong()) dao.saveItem(answered.copy(problem = TOO_LONG))
                take(items, item, clockBehind)
            }
            Outcome.Gone -> gone(items, kind, change.uuid, deletedAt = null)
            Outcome.Refused -> {
                val takenBy = result.item
                if (takenBy == null) {
                    dao.saveItem(answered.copy(problem = result.reason ?: "AI Multi didn't say why."))
                } else {
                    take(items, takenBy, clockBehind)
                    // The phone may know that label already, such as when the person adds what they had left out (#908).
                    if (copy == null) takenBy.fields?.let { replaceLabelsNamedLike(items, takenBy.uuid, it) }
                    if (copy != null) {
                        // A label that AI Multi has keeps the name it has there.
                        val time = now()
                        items.save(kind, change.uuid, copy.fields, deletedAt = null, updatedAt = time)
                        dao.saveItem(answered.copy(rowUpdatedAt = time))
                    } else if (items.get(kind, change.uuid) != null) {
                        // It isn't called that any more, so it goes out again as it is now.
                        dao.saveItem(known.copy(sent = null))
                    }
                }
            }
        }
        // AI Multi refused its subtasks for as long as it didn't have it.
        if (kind == SyncKind.TASK && copy == null && isOnAiMulti(change.uuid)) dao.lookAgainAtSubtasks(change.uuid)
    }

    /** Saves what AI Multi says about an item, and which files are on it. */
    private suspend fun take(items: PhoneItems, item: ServerItem, clockBehind: Long) {
        merge(items, item, clockBehind)
        // Also on an item that is too long to sync itself.
        item.attachments?.let { items.saveAttachments(item.kind, item.uuid, it) }
    }

    /** Merges an item of AI Multi's with what the phone did to it since the last sync. */
    private suspend fun merge(items: PhoneItems, item: ServerItem, clockBehind: Long) {
        val kind = item.kind
        val fields = item.fields ?: return gone(items, kind, item.uuid, item.deletedAt)
        val known = dao.getItem(kind.key, item.uuid)
        if (known?.version == item.version) {
            if (!known.seen) dao.saveItem(known.copy(seen = true))
            return
        }
        if (item.isTooLong()) {
            if (known != null) dao.saveItem(known.copy(seen = true, problem = TOO_LONG))
            return
        }
        item.members?.let { items.saveMembers(item.uuid, it) }
        val before = known?.copy?.let(ItemCopy::of)
        // A field that AI Multi doesn't know any more stays as it last had it.
        val copy = ItemCopy(before?.fields.orEmpty() + fields, deleted = item.deletedAt != null)
        if (kind == SyncKind.LABEL && !copy.deleted) replaceLabelsNamedLike(items, item.uuid, fields)
        val entity = SyncItemEntity(kind.key, item.uuid, version = item.version, copy = copy.toJson(), seen = true)
        val phone = items.get(kind, item.uuid)
        if (phone == null) {
            if (copy.deleted || !items.canShow(kind, fields)) return
            items.save(kind, item.uuid, fields, deletedAt = null, updatedAt = item.updatedAt)
            dao.saveItem(entity.copy(rowUpdatedAt = item.updatedAt))
            return
        }
        // It's in the account after all, such as when an account is back that the phone synced with before another one (#908).
        dao.forgetApart(item.uuid)

        val merged = kind.merge(
            copy = before,
            sent = known?.sent?.let(ItemCopy::of),
            // AI Multi says whose subtask it is, and with that which project it's in.
            phone = Side(
                fields = if (fields.textOrNull(PARENT_ID) == null) phone.fields else phone.fields - PROJECT_ID,
                deleted = phone.deleted,
                changedAt = phone.updatedAt + clockBehind,
                notTaken = phone.fields.keys - items.taken(phone.fields).keys,
            ),
            server = Side(fields, copy.deleted, changedAt = item.updatedAt),
        )
        if (merged.deleted && !merged.unsent && (phone.purged || !kind.hasTrash)) return remove(items, kind, item.uuid)
        val changed = merged.deleted != phone.deleted ||
            (kind.groups.flatten() + PARENT_ID).any { it in phone.fields && merged.fields[it] != phone.fields[it] }
        val updatedAt = if (merged.unsent || !changed) phone.updatedAt else item.updatedAt
        if (changed) {
            val deletedAt = if (merged.deleted) phone.deletedAt ?: item.deletedAt else null
            items.save(kind, item.uuid, merged.fields, deletedAt, updatedAt)
        }
        dao.saveItem(entity.copy(rowUpdatedAt = updatedAt.takeUnless { merged.unsent }))
        if (known?.waiting == GOING_UP && !merged.deleted) items.added++
        merged.lostText?.let { items.keepLostText(item.uuid, it, now()) }
    }

    /**
     * AI Multi doesn't have the item any more. It goes to the phone's trash,
     * or away if it has none. If it changed on the phone since AI Multi last
     * had it, it goes back to AI Multi as a new one, or waits with the first
     * upload if it was doing that. Its files (#864) go with it, also from the
     * phone's trash if it comes back from there.
     *
     * @param isDeleted whether AI Multi deleted it for good. Otherwise it may also be that the person can't see it any more,
     *   such as after they left its project, and then its files aren't theirs to keep.
     */
    private suspend fun gone(items: PhoneItems, kind: SyncKind, uuid: String, deletedAt: Long?, isDeleted: Boolean = true) {
        val phone = items.get(kind, uuid)
        // A subtask made here meanwhile can't go to AI Multi with this parent, so it goes by itself.
        if (kind == SyncKind.TASK) dao.lookAgainAtSubtasks(uuid)
        if (phone == null || phone.purged || !kind.hasTrash) return remove(items, kind, uuid)
        val apart = dao.getApart(uuid)
        if (apart != null && !phone.deleted) {
            // Its account is back, without it. Nobody knows what the person did with it here meanwhile, so they are asked.
            if (apart.why == OF_ANOTHER_ACCOUNT) {
                attachments.attachAgain(kind.key, uuid)
                dao.askAbout(uuid)
            }
            return
        }
        val known = dao.getItem(kind.key, uuid)
        val copy = known?.copy?.let(ItemCopy::of)
        val unchanged = copy != null && !copy.deleted && kind.changes(copy, items.taken(phone.fields)).isEmpty()
        val goesBack = !phone.deleted && !unchanged
        if (goesBack || isDeleted) attachments.attachAgain(kind.key, uuid) else attachments.forgetAttachedTo(kind.key, uuid)
        if (goesBack) {
            dao.saveItem(SyncItemEntity(kind.key, uuid, waiting = known?.waiting ?: 0, seen = true))
        } else {
            if (!phone.deleted) items.save(kind, uuid, phone.fields, deletedAt ?: now(), phone.updatedAt)
            dao.forgetItem(kind.key, uuid)
            dao.forgetApart(uuid)
        }
        if (kind == SyncKind.TASK) database.taskDao().freeSubtasksOfDeletedTasks()
    }

    /**
     * Puts each subtask that isn't in its task's project there, such as one that arrives while the person moves the task:
     * AI Multi does the same once it hears of the move. A subtask that AI Multi has somewhere else than the task is only
     * ahead of it, and stays: what happened to the task there is still to come.
     */
    private suspend fun gatherSubtasks(items: PhoneItems) {
        for (subtask in dao.getSubtasksElsewhere()) {
            val parent = dao.getTask(checkNotNull(subtask.parentUuid)) ?: continue
            if (projectOnAiMulti(subtask.uuid) != projectOnAiMulti(parent.uuid)) continue
            val fields = checkNotNull(items.get(SyncKind.TASK, subtask.uuid)).fields
            items.save(SyncKind.TASK, subtask.uuid, fields + (PROJECT_ID to parent.projectUuid), subtask.deletedAt, subtask.updatedAt)
        }
    }

    private suspend fun projectOnAiMulti(taskUuid: String): String? =
        dao.getItem(SyncKind.TASK.key, taskUuid)?.copy?.let { ItemCopy.of(it).fields.textOrNull(PROJECT_ID) }

    /** Removes an item that neither side has any more, and a project's labels with it, as AI Multi does. */
    private suspend fun remove(items: PhoneItems, kind: SyncKind, uuid: String) {
        when (kind) {
            SyncKind.PROJECT -> {
                database.labelDao().getLabelsInScope(uuid).forEach { remove(items, SyncKind.LABEL, it.uuid) }
                // The person may have just moved a task here from a project that AI Multi still has it in: it goes out of that one too.
                dao.getTasksInProject(uuid).forEach {
                    editCopy(it) { fields ->
                        if (fields.textOrNull(PROJECT_ID) == uuid) fields + (PROJECT_ID to null) + (ASSIGNEE_ID to null) else fields
                    }
                    dao.lookAgainAtTask(it)
                }
            }
            SyncKind.LABEL ->
                dao.getTasksWithLabel(uuid).forEach { editCopy(it) { fields -> fields + (LABEL_IDS to fields.ids(LABEL_IDS) - uuid) } }
            else -> Unit
        }
        items.remove(kind, uuid)
        dao.forgetItem(kind.key, uuid)
    }

    /** A task that loses its project, with its assignee, or a label on both sides didn't change. */
    private suspend fun editCopy(taskUuid: String, edit: (Fields) -> Fields) {
        val known = dao.getItem(SyncKind.TASK.key, taskUuid) ?: return
        val copy = known.copy?.let(ItemCopy::of) ?: return
        dao.saveItem(known.copy(copy = copy.copy(fields = edit(copy.fields)).toJson()))
    }

    /** A label's name is unique in its scope, so AI Multi's label takes the place of one that was made on the phone. */
    private suspend fun replaceLabelsNamedLike(items: PhoneItems, uuid: String, label: Fields) {
        for (twin in items.labelsNamedLike(uuid, label)) {
            val known = dao.getItem(SyncKind.LABEL.key, twin)
            if (known?.version != null) continue
            if (known?.waiting == GOING_UP) items.added++
            items.replaceLabel(from = twin, to = uuid, time = now())
            dao.forgetItem(SyncKind.LABEL.key, twin)
        }
    }

    /** Sets the reminder of an event that changed again, which stays on the phone, unless its time has passed. */
    private fun moveReminder(old: Event?, new: Event?) {
        if (old != null && old.hasValidNotificationTime()) reminders.cancel(old)
        if (new != null && new.hasValidNotificationTime() && !new.isReminderPast(now())) reminders.schedule(new)
    }

    private fun ServerItem.isTooLong(): Boolean = fields != null && fields.toJson().size() > MAX_SIZE

    /** In bytes, as it is sent and kept. */
    private fun JSONObject.size(): Int = toString().toByteArray().size

    private companion object {
        const val TAG = "AiMultiSync"

        /** Coming back this soon after a sync goes on with the same visit. */
        const val A_MOMENT_MS = 15_000L

        /**
         * One request's worth, well under the 4.5 MB that Vercel takes. An item with more bytes than that doesn't
         * sync: Android reads at most 2 MB of a row, and `sync_items` can have the item twice.
         */
        const val MAX_CHANGES = 100
        const val MAX_SIZE = 1_000_000
        const val TOO_LONG = "It's too long to sync."

        /** How often one sync sends an item that keeps changing on either side. The next sync goes on. */
        const val MAX_TIMES_SENT = 3

        /** Far more than any account needs: a sync ends, whatever AI Multi answers. */
        const val MAX_REQUESTS = 1_000
    }
}
