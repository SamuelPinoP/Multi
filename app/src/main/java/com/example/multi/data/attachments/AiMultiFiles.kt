package com.example.multi.data.attachments

import android.util.Log
import com.example.multi.data.EventDatabase
import com.example.multi.data.account.AccountStatus
import com.example.multi.data.account.AiMultiAccount
import com.example.multi.data.account.AuthServerException
import com.example.multi.data.sync.ATTACHMENTS
import com.example.multi.data.sync.RECORDINGS
import com.example.multi.data.sync.SyncProblem
import com.example.multi.data.sync.toSyncProblem
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.plus
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.io.IOException

/**
 * What is happening to files, by their uuids, as far as this run of the app knows.
 *
 * @property coming the files on their way here, each with how much of it has come, from 0 to 1, or null while nothing has.
 * @property going the files on their way to other devices, each with how much of it has gone, from 0 to 1.
 * @property missing why files aren't here that aren't coming either.
 * @property noRoom the files here that other devices need, and that AI Multi's cloud has no room for yet.
 */
data class FilesStatus(
    val coming: Map<String, Float?> = emptyMap(),
    val going: Map<String, Float> = emptyMap(),
    val missing: Map<String, MissingReason> = emptyMap(),
    val noRoom: Set<String> = emptySet(),
) {
    internal fun coming(uuid: String, progress: Float?) = copy(coming = coming + (uuid to progress), missing = missing - uuid)

    internal fun missing(uuid: String, reason: MissingReason) = copy(coming = coming - uuid, missing = missing + (uuid to reason))

    internal fun going(uuid: String, progress: Float) = copy(going = going + (uuid to progress))

    /** Nothing is happening to the file [uuid] any more. */
    internal fun without(uuid: String) = copy(coming = coming - uuid, going = going - uuid)
}

enum class MissingReason {
    /** AI Multi has asked a device that has it. */
    Waiting,

    /** No device has it any more. */
    Gone,

    /** It's a video, which comes on Wi-Fi, or when the person asks for it. */
    OnWifi,

    /** The phone is almost full. */
    PhoneFull,

    /** It didn't come, or AI Multi couldn't be reached. */
    Failed,

    /** The phone isn't connected to AI Multi. */
    NotConnected,
}

/**
 * Keeps the files attached to tasks and notes the same as on the person's
 * other devices (#864), while the phone is connected to AI Multi.
 *
 * AI Multi's cloud only passes files on. They stay on every device of everyone
 * who can see their task or note, and this phone is one of those devices: it
 * checks in with AI Multi, in one request that says which files it has, and
 * does what it's told, which is to download files, to send the ones that
 * another device needs, and to delete the ones that are gone.
 *
 * It never runs on a timer. It checks in when a sync says that something about
 * the files changed, when it has done what it was told, and when the person
 * asks for something. What didn't work, or has to wait, goes on when Android
 * starts the app for it ([FileJobs]).
 */
interface AiMultiFiles {

    val status: StateFlow<FilesStatus>

    /** Whether there are files that don't come because the phone is almost full. */
    val isPhoneFull: Flow<Boolean>

    /**
     * A sync has finished, and AI Multi's files have this [version], or null when AI Multi has no files for the app or the
     * phone isn't connected.
     */
    fun onSynced(version: String?)

    /** The person added or deleted a file, which is in the database already. */
    fun onChanged()

    /** Android says that it's time to go on. Returns once there's nothing left to do now. */
    suspend fun goOn()

    /** Returns once there's nothing left to do now. */
    suspend fun settle()

    /** Gets the file [uuid], also on a connection with a data limit. [status] says how it goes. */
    fun get(uuid: String)

    /**
     * Removes the file [uuid] from this phone only.
     *
     * @return false if it's still here, because no other device has it.
     * @throws FilesException when AI Multi can't say whether another device has it.
     */
    suspend fun removeFromPhone(uuid: String): Boolean

    /**
     * The names of the files that are attached on AI Multi and that no other device has, or null when AI Multi can't say.
     * It isn't asked when none is here.
     */
    suspend fun attachedOnlyHere(): List<String>?
}

/**
 * [AiMultiFiles] with the database, the [files] on this phone and AI Multi's
 * [server].
 *
 * Every step can be repeated: AI Multi goes by which files the phone says it
 * has, and a file only counts as being here once all of it is. So the app can
 * end at any moment, and the next check-in goes on from there.
 *
 * @param changes held while something changes on AI Multi that a sync would bring too, by the sync itself as well. An answer
 *   from before the change would undo it here.
 * @param isUnmetered whether the phone is on a connection without a data limit.
 * @param scope outlives the screens, so leaving the app doesn't stop a file.
 */
@OptIn(ExperimentalCoroutinesApi::class)
internal class RoomAiMultiFiles(
    private val database: EventDatabase,
    private val files: AttachedFiles,
    private val account: AiMultiAccount,
    private val server: AttachmentServer,
    private val jobs: FileJobs,
    private val changes: Mutex,
    private val isUnmetered: () -> Boolean,
    scope: CoroutineScope,
    private val io: CoroutineDispatcher = Dispatchers.IO,
    private val now: () -> Long = System::currentTimeMillis,
) : AiMultiFiles {

    private val dao = database.attachmentDao()

    /** Everything here takes turns on this one, so none of what follows needs a lock. Requests and the storage are on [io]. */
    private val turns = Dispatchers.Default.limitedParallelism(1)
    private val scope = scope + turns

    private val _status = MutableStateFlow(FilesStatus())
    override val status: StateFlow<FilesStatus> = _status
    override val isPhoneFull: Flow<Boolean> = dao.observeState().map { it?.noRoomFor != null }.distinctUntilChanged()

    /** The work under way or the last one, which goes on until there's nothing left to do. There's one at a time. */
    private var work: Job? = null
    private var isWorking = false

    /** Something happened that the work under way has to look at. */
    private val news = Channel<Unit>(Channel.CONFLATED)

    /** Whether to ask AI Multi anything. After it couldn't be reached, only something new is a reason to. */
    private var mayAsk = false

    // What this work did. It's forgotten at the end.

    private var hasAsked = false
    private var hasFailed = false

    /** Whether Android started this work, and whether it starts the app again if it ends meanwhile. */
    private var isByJob = false
    private var isBackedByJob = false

    /** The files that were on their way. Each gets one try, and the next one later. */
    private val tried = HashSet<String>()

    /** The files on their way, both here and to other devices, and those of them that come here. */
    private val transfers = HashMap<String, Job>()
    private val downloads = HashSet<String>()

    // What the next check-in is about, besides what's in the database.

    /** What the database says, while there's work under way. */
    private var state = AttachmentStateEntity()

    /** The version of the last sync, until a check-in has answered a later one. */
    private var syncedVersion: String? = null

    /** Whether to check in whatever the version is. */
    private var isDueAnyway = false

    /** Whether other files are here than the last check-in said. */
    private var hasMoved = false
    private val sent = LinkedHashSet<String>()
    private val damaged = LinkedHashSet<String>()
    private val removals = LinkedHashMap<String, CompletableDeferred<Boolean>>()

    /** How often a file wasn't the one that was attached. */
    private val timesDamaged = HashMap<String, Int>()

    /** The files that AI Multi has no task or note for. The next sync says why. */
    private val withoutItem = HashSet<String>()

    private val downloadsAtOnce = Semaphore(3)
    private val uploadsAtOnce = Semaphore(2)

    override fun onSynced(version: String?) {
        scope.launch {
            syncedVersion = version
            withoutItem.clear()
            start()
        }
    }

    override fun onChanged() {
        scope.launch { start() }
    }

    override suspend fun goOn() {
        withContext(turns) {
            // Work under way asked for this itself, in case the app ends.
            if (!isWorking) {
                isByJob = true
                isBackedByJob = true
                isDueAnyway = true
                start()
            }
        }
        settle()
    }

    override suspend fun settle() {
        withContext(turns) { work }?.join()
    }

    override fun get(uuid: String) {
        // At once, also when it has to wait for something else first.
        _status.update { it.coming(uuid, it.coming[uuid]) }
        scope.launch {
            // It has just come, as the person tapped it.
            if (uuid !in transfers && uuid in files.here.value.orEmpty()) {
                _status.update { it.without(uuid) }
                return@launch
            }
            dao.setWanted(uuid)
            tried -= uuid
            timesDamaged -= uuid
            isDueAnyway = true
            start()
        }
    }

    override suspend fun removeFromPhone(uuid: String): Boolean {
        // AI Multi can't know that this is the last one.
        if (dao.getFile(uuid)?.attached != true) return false
        return withContext(turns) {
            removals.getOrPut(uuid) { CompletableDeferred() }.also { start() }
        }.await()
    }

    override suspend fun attachedOnlyHere(): List<String>? {
        val here = withContext(io) { files.list() }
        if (!hasFiles() || dao.getAttachedInAccount().none { it.storedAs(here) != null }) return emptyList()
        return try {
            ask { server.namesOnlyHere(it) }
        } catch (e: FilesException) {
            null
        }
    }

    /** Does what there is to do, or has the work under way look at it. */
    private fun start() {
        mayAsk = true
        news.trySend(Unit)
        if (isWorking) return
        isWorking = true
        work = scope.launch {
            do {
                // The first look sees everything that has happened so far.
                news.tryReceive()
                workUntilDone()
            } while (news.tryReceive().isSuccess)
            isWorking = false
        }
    }

    private suspend fun workUntilDone() {
        try {
            state = dao.getState() ?: AttachmentStateEntity()
            if (canGoOn()) isDueAnyway = true
            look()
            while (transfers.isNotEmpty()) {
                news.receive()
                look()
            }
            finish()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // Not its message, which could have the name of a file in it.
            Log.e(TAG, "Going on with files failed: ${e.javaClass.name}")
            giveUp(FilesException(SyncProblem.Failed, "Going on with files failed"))
        } finally {
            hasAsked = false
            hasFailed = false
            isByJob = false
            isBackedByJob = false
            tried.clear()
        }
    }

    /** Whether there's something that only had to wait for a moment like this one. */
    private suspend fun canGoOn(): Boolean {
        val againAt = state.againAt
        val noRoomFor = state.noRoomFor
        return (againAt != null && againAt <= now()) || (state.forWifi && isUnmetered()) ||
            (noRoomFor != null && withContext(io) { files.hasRoomFor(noRoomFor) })
    }

    /** Does everything there is to do now. Files then go on by themselves, and are news once they are done. */
    private suspend fun look() {
        try {
            tidy()
            if (!mayAsk) return
            if (accessToken() == null) return forgetConnection()
            if (!hasFiles()) throw FilesException(SyncProblem.Unavailable, "AI Multi has no files for the app")
            if ((account.status.value as? AccountStatus.Connected)?.canWrite == true) {
                delete()
                attach()
                sayWords()
            }
            while (isDue()) checkIn()
        } catch (e: FilesException) {
            // Without a connection, or files on AI Multi, there's nothing to try again.
            if (e.problem != SyncProblem.Unavailable) hasFailed = true
            giveUp(e)
        } catch (e: IOException) {
            hasFailed = true
            giveUp(FilesException(SyncProblem.Failed, "The storage doesn't work", cause = e))
        }
    }

    /** Whether AI Multi has files for the app, and the phone has read which ones. */
    private suspend fun hasFiles(): Boolean = ATTACHMENTS in known()

    /** What AI Multi knows and the phone has read, by the names in `SyncKind.kt`. */
    private suspend fun known(): Set<String> = database.syncDao().getState()?.known.orEmpty()

    /** Remembers what's left for later, and has Android start the app for it. */
    private suspend fun finish() {
        if (!hasAsked && !hasFailed) return
        val failures = if (hasFailed) state.failures + 1 else 0
        val againAt = if (hasFailed) now() + RETRY_DELAYS_MS[minOf(failures, RETRY_DELAYS_MS.size) - 1] else state.againAt
        state = state.copy(againAt = againAt, failures = failures)
        dao.saveState(state)
        jobs.set(
            when {
                againAt != null -> FilesWait(againAt - now())
                // Should Android start the app for Wi-Fi that has a limit after all, it waits before it asks again.
                state.forWifi -> FilesWait(if (isByJob) RETRY_DELAYS_MS.last() else 0, onWifi = true)
                else -> null
            }
        )
    }

    /** Doesn't ask AI Multi anything more until something new happens. */
    private fun giveUp(why: FilesException) {
        mayAsk = false
        removals.values.forEach { it.completeExceptionally(why) }
        removals.clear()
        val reason = if (why.problem == SyncProblem.Unavailable) MissingReason.NotConnected else MissingReason.Failed
        // The files that the person asked for. The next check-in asks for them again.
        _status.update { status -> (status.coming.keys - downloads).fold(status) { result, uuid -> result.missing(uuid, reason) } }
    }

    /** The phone isn't one of AI Multi's devices any more. Its files stay, as the tasks and notes they are on do. */
    private suspend fun forgetConnection() {
        transfers.values.forEach { it.cancel() }
        syncedVersion = null
        isDueAnyway = false
        hasMoved = false
        hasAsked = false
        hasFailed = false
        sent.clear()
        damaged.clear()
        giveUp(FilesException(SyncProblem.Unavailable, "The phone isn't connected"))
        _status.update { it.copy(noRoom = emptySet()) }
        // If it's connected again, AI Multi knows it as another device: it checks in, whatever the version is.
        dao.clearState()
        state = AttachmentStateEntity()
        jobs.set(null)
        withContext(io) {
            // AI Multi doesn't say any more when a file can go whose task or note is gone.
            val here = files.list()
            if (here.isNotEmpty()) (here - dao.getKnown().toSet()).forEach(files::delete)
        }
    }

    /** Asks AI Multi something, once more with a new access token if it doesn't take the first. */
    private suspend fun <T> ask(request: (accessToken: String) -> T): T = withContext(io) {
        val token = accessToken() ?: throw FilesException(SyncProblem.Unavailable, "The phone isn't connected")
        try {
            request(token)
        } catch (e: FilesException) {
            if (e.problem != SyncProblem.Unauthorized) throw e
            request(accessToken(rejected = token) ?: throw FilesException(SyncProblem.Unavailable, "AI Multi ended the connection"))
        }
    }

    private suspend fun accessToken(rejected: String? = null): String? = try {
        account.accessToken(rejected)
    } catch (e: AuthServerException) {
        throw FilesException(e.problem.toSyncProblem(), "No access token", cause = e)
    }

    // What changed here.

    /** Deletes the files that the person deleted before AI Multi had them, and gives the ones to attach again their new names. */
    private suspend fun tidy() {
        val onTheirWay = transfers.keys.toSet()
        withContext(io) {
            for (file in dao.getUnattached()) {
                if (file.formerUuid in onTheirWay) continue
                file.formerUuid?.let { files.rename(from = it, to = file.uuid) }
                // It's in the database from the moment it's on its way, so if it's neither, the app ended before it was here.
                val isHere = files.isStarted(file.uuid) || file.uuid in files.list()
                if (file.deleted || !isHere) {
                    files.delete(file.uuid)
                    dao.forget(file.uuid)
                } else if (file.formerUuid != null) {
                    dao.finishRename(file.uuid)
                }
            }
        }
    }

    /** Deletes for everyone what the person deleted here. */
    private suspend fun delete() {
        for (uuid in dao.getToDelete()) {
            transfers[uuid]?.cancel()
            hasAsked = true
            try {
                changes.withLock {
                    ask { server.delete(it, uuid) }
                    dao.forget(uuid)
                }
                withContext(io) { files.delete(uuid) }
            } catch (e: FilesException) {
                when {
                    e.words == null -> throw e
                    // It's gone already, or its item is in AI Multi's trash with it. A check-in says when it can go here.
                    e.status == 404 -> dao.forget(uuid)
                    else -> dao.setProblem(uuid, e.words)
                }
            }
        }
    }

    /** Attaches the files that AI Multi doesn't have yet to their tasks and notes, and sends them where it says. */
    private suspend fun attach() {
        val takesRecordings = RECORDINGS in known()
        for (file in dao.getToAttach()) {
            if (file.recordingSeconds != null && !takesRecordings) continue
            // One that was just added is in the database before it's here.
            if (file.uuid in withoutItem || withContext(io) { files.isStarted(file.uuid) }) continue
            hasAsked = true
            val answer = try {
                changes.withLock {
                    ask { server.attach(it, file) }.also { dao.setAttached(file.uuid, it.name, it.type, file.recordingWords) }
                }
            } catch (e: FilesException) {
                when {
                    e.words == null -> throw e
                    e.status == 404 -> withoutItem += file.uuid
                    else -> dao.setProblem(file.uuid, e.words)
                }
                continue
            }
            answer.send?.let(::upload)
            // A check-in says when there may be room.
            if (answer.noRoom) isDueAnyway = true
        }
    }

    /** Says what became of the words of the recordings that this phone wrote them of (#907), so that no other device does it too. */
    private suspend fun sayWords() {
        for (file in dao.getWordsToSay()) {
            val words = file.recordingWords ?: continue
            hasAsked = true
            try {
                changes.withLock {
                    ask { server.sayWords(it, file.uuid, words) }
                    dao.setWordsSaid(file.uuid, words)
                }
            } catch (e: FilesException) {
                if (e.words == null) throw e
                // It's gone there, and the next sync says so.
                dao.setWordsSaid(file.uuid, words)
            }
        }
    }

    // Checking in.

    private fun isDue(): Boolean = isDueAnyway || sent.isNotEmpty() || removals.isNotEmpty() ||
        (syncedVersion != null && syncedVersion != state.version) ||
        // Files that come together share a check-in.
        (downloads.isEmpty() && (hasMoved || damaged.isNotEmpty()))

    /** Tells AI Multi which files are here and what became of the others, and does what it answers. */
    private suspend fun checkIn() {
        val answered = syncedVersion
        isDueAnyway = false
        hasMoved = false
        // In this order: a file that was just added is in the database before it's here.
        val here = withContext(io) { files.list() }
        val unattached = dao.getUnattached().flatMapTo(HashSet()) { listOfNotNull(it.uuid, it.formerUuid) }
        val said = CheckIn(
            held = (here - unattached - dao.getOfAnotherAccount().toSet()).take(CheckIn.MAX_HELD),
            sent = sent.take(CheckIn.MAX_NEWS),
            wanted = (dao.getWanted() - here).take(CheckIn.MAX_NEWS),
            removed = removals.keys.take(CheckIn.MAX_NEWS),
            damaged = damaged.take(CheckIn.MAX_NEWS),
        )
        hasAsked = true
        val answer = try {
            ask { server.checkIn(it, said) }
        } catch (e: FilesException) {
            isDueAnyway = true
            throw e
        }
        if (syncedVersion == answered) syncedVersion = null
        sent -= said.sent.toSet()
        damaged -= said.damaged.toSet()

        val isDone = drop(answer.drop)
        remove(said.removed, last = answer.last.toSet())
        state = AttachmentStateEntity(
            version = answer.version.takeIf { isDone },
            againAt = answer.againSeconds?.let { now() + maxOf(it, MIN_WAIT_SECONDS) * 1_000 },
            failures = state.failures,
        )
        val comes = answer.get.mapTo(HashSet()) { it.uuid }
        for (uuid in said.wanted) {
            if (uuid in comes) continue
            val isGone = uuid in answer.gone
            if (isGone) dao.stopWanting(uuid)
            _status.update { it.missing(uuid, if (isGone) MissingReason.Gone else MissingReason.Waiting) }
        }
        answer.get.forEach { download(it, isWanted = it.uuid in said.wanted) }
        answer.send.forEach(::upload)
        _status.update { it.copy(noRoom = answer.noRoom.toSet()) }
        // Until they are over, the end of the app leaves something to go on with.
        dao.saveState(if (transfers.isEmpty()) state else state.copy(againAt = now()))
    }

    /**
     * Deletes the files that AI Multi says can go.
     *
     * @return false if there are any that a task or a note here still has. They stay until a sync has said why: it can also
     *   be that AI Multi deleted the item for good and that it goes back there as a new one, with its files.
     */
    private suspend fun drop(uuids: List<String>): Boolean {
        if (uuids.isEmpty()) return true
        val gone = uuids - dao.getKnown().toSet()
        gone.forEach { transfers[it]?.cancel() }
        withContext(io) { gone.forEach(files::delete) }
        return gone.size == uuids.size
    }

    /** Deletes the files that the person removes from this phone, but for the [last] ones there are. */
    private suspend fun remove(uuids: Collection<String>, last: Set<String>) {
        for (uuid in uuids) {
            val isLast = uuid in last
            if (!isLast) {
                dao.setRemoved(uuid)
                withContext(io) { files.delete(uuid) }
            }
            removals.remove(uuid)?.complete(!isLast)
        }
    }

    // The files on their way.

    private suspend fun download(file: FileToGet, isWanted: Boolean) {
        val uuid = file.uuid
        // One that has come, or came damaged, while AI Multi answered: the next check-in says so.
        if (uuid in transfers || uuid in damaged || uuid in files.here.value.orEmpty()) return
        when {
            file.type.startsWith("video/") && !isWanted && !isUnmetered() -> {
                state = state.copy(forWifi = true)
                _status.update { it.missing(uuid, MissingReason.OnWifi) }
            }
            // It would only cost data to get it once more, unless the person thinks it's worth it.
            (timesDamaged[uuid] ?: 0) >= MAX_TIMES_DAMAGED -> _status.update { it.missing(uuid, MissingReason.Failed) }
            !hasRoomFor(file) -> return
            uuid in tried -> hasFailed = true
            else -> {
                downloads += uuid
                _status.update { it.coming(uuid, null) }
                transfer(uuid) {
                    // The ones before it may have taken the room.
                    downloadsAtOnce.withPermit { if (hasRoomFor(file)) receive(file) }
                }
            }
        }
    }

    /** Whether the phone has room for [file], which otherwise waits until it has. */
    private suspend fun hasRoomFor(file: FileToGet): Boolean {
        val hasRoom = withContext(io) { files.hasRoomFor(file.size) }
        if (!hasRoom) {
            state = state.copy(noRoomFor = minOf(file.size, state.noRoomFor ?: file.size))
            _status.update { it.missing(file.uuid, MissingReason.PhoneFull) }
        }
        return hasRoom
    }

    private suspend fun receive(file: FileToGet) {
        val uuid = file.uuid
        try {
            withContext(io) {
                val context = currentCoroutineContext()
                try {
                    server.download(file, to = files.start(uuid)) { bytes ->
                        context.ensureActive()
                        _status.update { it.coming(uuid, bytes.toFloat() / file.size) }
                    }
                    files.finish(uuid)
                } finally {
                    files.cancel(uuid)
                }
            }
            hasMoved = true
            dao.stopWanting(uuid)
        } catch (e: DamagedFileException) {
            damaged += uuid
            timesDamaged.merge(uuid, 1, Int::plus)
            // AI Multi asks another device for it.
            _status.update { it.missing(uuid, MissingReason.Waiting) }
        } catch (e: IOException) {
            _status.update { it.missing(uuid, MissingReason.Failed) }
            throw e
        }
    }

    private fun upload(file: FileToSend) {
        val uuid = file.uuid
        // One that has gone while AI Multi answered: the next check-in says so.
        if (uuid in transfers || uuid in sent) return
        if (uuid in tried) {
            hasFailed = true
            return
        }
        _status.update { it.going(uuid, 0f) }
        transfer(uuid) {
            uploadsAtOnce.withPermit { deliver(file) }
        }
    }

    private suspend fun deliver(file: FileToSend) {
        val uuid = file.uuid
        val isSent = withContext(io) {
            val context = currentCoroutineContext()
            val from = files.file(uuid)
            if (uuid in files.list() && from.checksum() == file.checksum) {
                val size = from.length()
                server.upload(file, from) { bytes ->
                    context.ensureActive()
                    _status.update { it.going(uuid, bytes.toFloat() / size) }
                }
                true
            } else {
                // Something is wrong with this one. Another device that has it sends it, to this phone too.
                files.delete(uuid)
                false
            }
        }
        if (isSent) sent += uuid else hasMoved = true
    }

    /** Has the file [uuid] on its way while everything else goes on. If the app ends meanwhile, Android starts it again. */
    private fun transfer(uuid: String, block: suspend () -> Unit) {
        tried += uuid
        if (!isBackedByJob) {
            isBackedByJob = true
            jobs.set(FilesWait(0))
        }
        transfers[uuid] = scope.launch {
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                hasFailed = true
                Log.w(TAG, "A file didn't get through: ${e.javaClass.name}")
            } finally {
                transfers -= uuid
                downloads -= uuid
                _status.update { it.without(uuid) }
                news.trySend(Unit)
            }
        }
    }

    private companion object {
        const val TAG = "AiMultiFiles"

        /** How long the phone waits after something didn't work, longer each time. */
        val RETRY_DELAYS_MS = longArrayOf(30_000, 2 * 60_000, 10 * 60_000, 60 * 60_000)

        /** The app asks AI Multi for nothing more often than this by itself. */
        const val MIN_WAIT_SECONDS = 10L

        const val MAX_TIMES_DAMAGED = 2
    }
}
