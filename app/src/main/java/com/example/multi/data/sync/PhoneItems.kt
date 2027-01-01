package com.example.multi.data.sync

import com.example.multi.Event
import com.example.multi.ProjectMember
import com.example.multi.ProjectStatus
import com.example.multi.TaskPriority
import com.example.multi.TaskStatus
import com.example.multi.data.EventDatabase
import com.example.multi.data.EventEntity
import com.example.multi.data.LabelEntity
import com.example.multi.data.NoteEntity
import com.example.multi.data.ProjectEntity
import com.example.multi.data.ProjectMemberEntity
import com.example.multi.data.TaskEntity
import com.example.multi.data.TaskLabelEntity
import com.example.multi.data.attachments.AttachmentEntity
import com.example.multi.data.attachments.RecordingWords
import com.example.multi.data.conflictCopy
import com.example.multi.data.newUuid
import com.example.multi.data.toEntity
import com.example.multi.data.toModel
import com.example.multi.labelNameKey
import com.example.multi.util.toTimeOrNull
import java.time.DateTimeException
import java.time.Instant
import java.time.LocalDate

/**
 * An item as the phone has it.
 *
 * @property fields none for a tombstone: its text is gone, which isn't a change to it.
 * @property deletedAt when it went to the trash, or null while it is in use.
 * @property purged whether it is a tombstone, deleted for good.
 * @property known whether AI Multi knows this sort of item. One from before subtasks (#855) doesn't know those.
 */
internal class PhoneItem(
    val kind: SyncKind,
    val uuid: String,
    val fields: Fields,
    val deletedAt: Long?,
    val purged: Boolean,
    val updatedAt: Long,
    private val known: Boolean = true,
) {
    val deleted: Boolean get() = deletedAt != null

    /**
     * Whether AI Multi can have the item like this. Its notes need a title or
     * a text, and a voice note may have neither. Its events are all on a day,
     * so the phone's events without one stay on the phone, as the ones that
     * repeat do: the phone repeats them in its own way.
     */
    fun canBeSent(isNew: Boolean): Boolean = known &&
        listOf(NAME, TITLE, CONTENT).any { fields.text(it).isNotBlank() } && (!isNew || kind != SyncKind.EVENT || DATE in fields)
}

/**
 * The phone's projects, labels, tasks, notes and events the way sync sees
 * them: by kind and uuid, with AI Multi's names for their fields. This is the
 * mapping between the two (see ARCHITECTURE.md). Every function runs inside a
 * transaction of the caller's.
 *
 * @param knows which of [SUBTASKS], [ASSIGNEES], [START_TIMES] and
 *   [RECORDINGS] AI Multi knows, among others. The fields of what it doesn't
 *   are missing here or aren't [taken], so they stay on the phone.
 */
internal class PhoneItems(private val database: EventDatabase, private val knows: Set<String>) {

    private val dao = database.syncDao()

    /** The events that [save] changed, as they were and as they are now, or null where there is none in use. */
    val changedEvents = mutableListOf<Pair<Event?, Event?>>()

    /** How many items AI Multi has got that the person let go up from the phone (#743). Sync counts them. */
    var added = 0

    /** The items of one [kind] that may have something to send, the oldest change first, and tombstones AI Multi may not need. */
    suspend fun unsent(kind: SyncKind): List<String> = when (kind) {
        SyncKind.PROJECT -> dao.getUnsentProjects()
        SyncKind.LABEL -> dao.getUnsentLabels()
        SyncKind.TASK -> dao.getUnsentTasks()
        SyncKind.NOTE -> dao.getUnsentNotes()
        SyncKind.EVENT -> dao.getUnsentEvents()
    }

    suspend fun get(kind: SyncKind, uuid: String): PhoneItem? = when (kind) {
        SyncKind.PROJECT -> dao.getProject(uuid)?.toItem()
        SyncKind.LABEL -> dao.getLabel(uuid)?.toItem()
        SyncKind.TASK -> dao.getTask(uuid)?.toItem()
        SyncKind.NOTE -> dao.getNote(uuid)?.toItem()
        SyncKind.EVENT -> dao.getEvent(uuid)?.toItem()
    }

    private fun item(kind: SyncKind, uuid: String, deletedAt: Long?, purged: Boolean, updatedAt: Long, fields: Fields) =
        PhoneItem(kind, uuid, if (purged) emptyMap() else fields, deletedAt, purged, updatedAt)

    private fun ProjectEntity.toItem() = item(
        SyncKind.PROJECT, uuid, deletedAt, purged, updatedAt,
        mapOf(
            NAME to name, DESCRIPTION to description, COLOR to color, STATUS to status.name, PRIORITY to priority.name,
            CREATED_AT to createdAt.toIso(),
        ),
    )

    private fun LabelEntity.toItem() = item(
        SyncKind.LABEL, uuid, deletedAt, purged, updatedAt,
        mapOf(NAME to name, COLOR to color, PROJECT_ID to projectUuid, CREATED_AT to createdAt.toIso()),
    )

    private suspend fun TaskEntity.toItem(): PhoneItem {
        val fields = buildMap {
            put(TITLE, title)
            put(DESCRIPTION, description)
            put(STATUS, status.name)
            put(COMPLETED_AT, completedAt?.toIso())
            put(PRIORITY, priority.name)
            put(DUE_DATE, dueDate)
            // A subtask goes where its parent goes, on both sides, so its project is nothing to send or to merge.
            if (parentUuid == null) put(PROJECT_ID, projectUuid)
            put(LABEL_IDS, database.taskDao().getLabelUuids(uuid).toSet())
            if (SUBTASKS in knows) put(PARENT_ID, parentUuid)
            if (ASSIGNEES in knows) put(ASSIGNEE_ID, assigneeId)
            put(CREATED_AT, createdAt.toIso())
        }
        return PhoneItem(
            SyncKind.TASK, uuid, if (purged) emptyMap() else fields, deletedAt, purged, updatedAt,
            known = parentUuid == null || SUBTASKS in knows,
        )
    }

    /** What AI Multi takes of these [fields] of the phone's: it passes over what it doesn't know. */
    fun taken(fields: Fields): Fields = fields.filterKeys {
        when (it) {
            PARENT_ID -> SUBTASKS in knows
            ASSIGNEE_ID -> ASSIGNEES in knows
            START_TIME -> START_TIMES in knows
            else -> true
        }
    }

    private fun NoteEntity.toItem() = item(
        SyncKind.NOTE, uuid, deletedAt, purged, updatedAt,
        mapOf(TITLE to header, CONTENT to content, CREATED_AT to created.toIso()),
    )

    private fun EventEntity.toItem() = item(
        SyncKind.EVENT, uuid, deletedAt, purged, updatedAt,
        mapOf(TITLE to title, DESCRIPTION to description, LOCATION to address, START_TIME to startTime) +
            (if (date.isDay()) mapOf(DATE to date) else emptyMap()),
    )

    /**
     * Whether the phone can show an item of AI Multi's that it doesn't have
     * yet. An event that lasts for days or repeats can't: the phone would show
     * its first day only.
     */
    fun canShow(kind: SyncKind, fields: Fields): Boolean = kind != SyncKind.EVENT ||
        (fields.text(DATE).isDay() && fields.text(END_DATE) in setOf("", fields.text(DATE)) && fields.text(REPEATS) in setOf("", "NONE"))

    /**
     * Saves an item with these [fields], in place of the one the phone has, if
     * any. What AI Multi doesn't know stays as it was: reminders, links to
     * files, recordings and where a note was read to.
     */
    suspend fun save(kind: SyncKind, uuid: String, fields: Fields, deletedAt: Long?, updatedAt: Long) = when (kind) {
        SyncKind.PROJECT -> saveProject(uuid, fields, updatedAt)
        SyncKind.LABEL -> saveLabel(uuid, fields, updatedAt)
        SyncKind.TASK -> saveTask(uuid, fields, deletedAt, updatedAt)
        SyncKind.NOTE -> saveNote(uuid, fields, deletedAt, updatedAt)
        SyncKind.EVENT -> saveEvent(uuid, fields, deletedAt, updatedAt)
    }

    // Each starts from the row the phone has, so a column that AI Multi doesn't know keeps its value.

    private suspend fun saveProject(uuid: String, fields: Fields, updatedAt: Long) {
        val old = dao.getProject(uuid)
        val row = old ?: ProjectEntity(
            name = "", description = "", color = null, status = ProjectStatus.ACTIVE, priority = TaskPriority.NONE,
            createdAt = updatedAt, uuid = uuid, updatedAt = updatedAt,
        )
        val project = row.copy(
            name = fields.text(NAME),
            description = fields.text(DESCRIPTION),
            color = fields.textOrNull(COLOR),
            status = enumOf<ProjectStatus>(fields.text(STATUS)) ?: row.status,
            priority = enumOf<TaskPriority>(fields.text(PRIORITY)) ?: row.priority,
            createdAt = fields.time(CREATED_AT) ?: row.createdAt,
            updatedAt = updatedAt,
            deletedAt = null,
            purged = false,
        )
        if (old == null) database.projectDao().insert(project) else dao.updateProject(project)
    }

    private suspend fun saveLabel(uuid: String, fields: Fields, updatedAt: Long) {
        val old = dao.getLabel(uuid)
        val row = old ?: LabelEntity(name = "", color = "", projectUuid = null, createdAt = updatedAt, uuid = uuid, updatedAt = updatedAt)
        val label = row.copy(
            name = fields.text(NAME),
            color = fields.text(COLOR),
            projectUuid = fields.textOrNull(PROJECT_ID),
            createdAt = fields.time(CREATED_AT) ?: row.createdAt,
            updatedAt = updatedAt,
            deletedAt = null,
            purged = false,
        )
        if (old == null) database.labelDao().insert(label) else dao.updateLabel(label)
    }

    private suspend fun saveTask(uuid: String, fields: Fields, deletedAt: Long?, updatedAt: Long) {
        val old = dao.getTask(uuid)
        val row = old ?: TaskEntity(
            title = "", description = "", status = TaskStatus.TODO, priority = TaskPriority.NONE, dueDate = null, completedAt = null,
            createdAt = updatedAt, uuid = uuid, updatedAt = updatedAt,
        )
        val task = row.copy(
            title = fields.text(TITLE),
            description = fields.text(DESCRIPTION),
            status = enumOf<TaskStatus>(fields.text(STATUS)) ?: row.status,
            priority = enumOf<TaskPriority>(fields.text(PRIORITY)) ?: row.priority,
            dueDate = fields.text(DUE_DATE).takeIf { it.isDay() },
            completedAt = fields.time(COMPLETED_AT),
            createdAt = fields.time(CREATED_AT) ?: row.createdAt,
            updatedAt = updatedAt,
            deletedAt = deletedAt,
            purged = false,
            // An AI Multi that doesn't know subtasks doesn't know that this one stays with its parent.
            projectUuid = if (PROJECT_ID in fields && (PARENT_ID in fields || row.parentUuid == null)) {
                fields.textOrNull(PROJECT_ID)
            } else {
                row.projectUuid
            },
            parentUuid = if (PARENT_ID in fields) fields.textOrNull(PARENT_ID) else row.parentUuid,
            assigneeId = if (ASSIGNEE_ID in fields) fields.textOrNull(ASSIGNEE_ID) else row.assigneeId,
        ).let { if (isElsewhere(it)) it.copy(assigneeId = null) else it }
        val taskDao = database.taskDao()
        if (old == null) taskDao.insert(task) else taskDao.update(task)
        // Labels from both sides can be from two projects, and a task only has the ones of its own.
        val labels = fields.ids(LABEL_IDS).filter { label -> dao.getLabel(label).let { it == null || it.projectUuid == task.projectUuid } }
        taskDao.clearLabels(uuid)
        taskDao.insertLabels(labels.map { TaskLabelEntity(uuid, it) })
        if (old != null && old.projectUuid != task.projectUuid) {
            // AI Multi moved its subtasks too, but one that was just made here isn't there yet.
            taskDao.clearLabelsOfSubtasks(uuid, task.projectUuid)
            taskDao.moveSubtasks(uuid, task.projectUuid, time = null)
            dao.lookAgainAtSubtasks(uuid)
        }
    }

    /**
     * Whether [task] is assigned to someone in another project, as when it
     * moved on one side and was assigned on the other. Someone the phone
     * hasn't heard of yet can be in its project.
     */
    private suspend fun isElsewhere(task: TaskEntity): Boolean {
        val projects = dao.getProjectsOfMember(task.assigneeId ?: return false)
        return task.projectUuid == null || (projects.isNotEmpty() && task.projectUuid !in projects)
    }

    /**
     * Saves who is in the project [uuid]. A task that was assigned here to
     * someone who has left meanwhile is assigned to nobody, as AI Multi can't
     * have it like that.
     */
    suspend fun saveMembers(uuid: String, members: List<ProjectMember>) {
        dao.clearMembers(uuid)
        dao.saveMembers(members.map { ProjectMemberEntity(uuid, it.id, it.name) })
        for (task in dao.getTasksOfWhoLeft(uuid)) {
            dao.clearAssignee(task)
            dao.lookAgainAtTask(task)
        }
    }

    /**
     * Saves which [files] are on the task or note [uuid] (#864), just as AI Multi says. The ones that it doesn't have yet
     * stay, and so does what the person did with a file here.
     */
    suspend fun saveAttachments(kind: SyncKind, uuid: String, files: List<ServerAttachment>) {
        if (get(kind, uuid)?.purged != false) return
        val attachments = database.attachmentDao()
        val known = attachments.getFilesOf(kind.key, uuid).associateBy { it.uuid }
        val rows = files.mapIndexed { position, file ->
            val old = known[file.uuid]
            AttachmentEntity(
                uuid = file.uuid, kind = kind.key, itemUuid = uuid, position = position, name = file.name, type = file.type, size = file.size,
                checksum = file.checksum, previewType = file.previewType,
                // AI Multi can leave out a picture that the phone has already.
                preview = if (file.previewType == null) null else file.preview ?: old?.preview,
                attached = true, wanted = old?.wanted == true, removed = old?.removed == true, deleted = old?.deleted == true,
                problem = old?.problem?.takeIf { old.attached },
            ).withRecording(file.recording, old)
        }
        val isListed = rows.mapTo(HashSet()) { it.uuid }
        known.values.filter { it.attached && it.uuid !in isListed }.forEach { attachments.forget(it.uuid) }
        attachments.save(rows.filter { it != known[it.uuid] })
    }

    /**
     * This file with what AI Multi says of the [recording] that it is (#907), and with what [old], the same file as it was
     * here, says of its words, if AI Multi hasn't heard that yet.
     */
    private fun AttachmentEntity.withRecording(recording: ServerRecording?, old: AttachmentEntity?): AttachmentEntity {
        if (recording == null) {
            // Unless AI Multi doesn't say of any file whether it's one.
            return if (RECORDINGS in knows || old == null) this else copy(
                recordedAt = old.recordedAt, recordingSeconds = old.recordingSeconds, recordingWords = old.recordingWords, wordsHere = old.wordsHere,
            )
        }
        val here = old?.recordingWords
        val isAhead = here != null && recording.words != null && here > recording.words
        return copy(
            recordedAt = recording.madeAt,
            recordingSeconds = recording.seconds,
            recordingWords = if (isAhead) here else recording.words,
            wordsHere = old?.wordsHere.takeIf { isAhead || (recording.words == RecordingWords.PENDING && here == RecordingWords.PENDING) },
        )
    }

    private suspend fun saveNote(uuid: String, fields: Fields, deletedAt: Long?, updatedAt: Long) {
        val old = dao.getNote(uuid)
        val row = old ?: NoteEntity(header = "", content = "", created = updatedAt, lastOpened = updatedAt, uuid = uuid, updatedAt = updatedAt)
        val note = row.copy(
            header = fields.text(TITLE),
            content = fields.text(CONTENT),
            created = fields.time(CREATED_AT) ?: row.created,
            // A note that was just written on AI Multi is among the last ones the person had open.
            lastOpened = maxOf(row.lastOpened, updatedAt),
            updatedAt = updatedAt,
            deletedAt = deletedAt,
            purged = false,
        )
        if (old == null) database.noteDao().insert(note) else database.noteDao().update(note)
    }

    private suspend fun saveEvent(uuid: String, fields: Fields, deletedAt: Long?, updatedAt: Long) {
        val old = dao.getEvent(uuid)
        val row = old ?: EventEntity(title = "", description = "", date = null, address = null, uuid = uuid, updatedAt = updatedAt)
        // An event that the phone repeats, or that has no day there, stays that way.
        val keepsItsDate = old != null && !old.purged && !old.date.isDay()
        val event = row.copy(
            title = fields.text(TITLE),
            description = fields.text(DESCRIPTION),
            address = fields.textOrNull(LOCATION),
            date = if (keepsItsDate) row.date else fields.text(DATE).takeIf { it.isDay() },
            startTime = if (START_TIME in fields) fields.text(START_TIME).toTimeOrNull()?.toString() else row.startTime,
            updatedAt = updatedAt,
            deletedAt = deletedAt,
            purged = false,
        )
        val id = if (old == null) database.eventDao().insert(event) else old.id.also { database.eventDao().update(event) }
        changedEvents += old?.takeIf { it.deletedAt == null }?.toModel() to
            event.copy(id = id).takeIf { it.deletedAt == null }?.toModel()
    }

    /** Keeps the [text] of the note [uuid] that lost to a later one as a note of its own, right under it in the list. */
    suspend fun keepLostText(uuid: String, text: String, time: Long) {
        val note = database.noteDao().getByUuid(uuid) ?: return
        database.noteDao().insert(note.toModel().conflictCopy(text, time).toEntity(uuid = newUuid(), updatedAt = time))
    }

    /** The other labels that have [label]'s name in its scope. */
    suspend fun labelsNamedLike(uuid: String, label: Fields): List<String> =
        database.labelDao().getLabelsInScope(label.textOrNull(PROJECT_ID))
            .filter { it.uuid != uuid && labelNameKey(it.name) == labelNameKey(label.text(NAME)) }
            .map { it.uuid }

    /** Gives the tasks that have the label [from] the label [to], which AI Multi then has to hear about, and removes [from]. */
    suspend fun replaceLabel(from: String, to: String, time: Long) {
        database.taskDao().touchTasksWithLabel(from, time)
        dao.replaceLabel(from, to)
        dao.removeLabel(from)
    }

    /** Removes the item's row, with nothing left of it. Tasks lose a project or a label that goes, and a project's chat goes with it. */
    suspend fun remove(kind: SyncKind, uuid: String) {
        dao.forgetApart(uuid)
        removeRow(kind, uuid)
    }

    private suspend fun removeRow(kind: SyncKind, uuid: String) = when (kind) {
        SyncKind.PROJECT -> {
            dao.emptyProject(uuid)
            dao.clearMembers(uuid)
            dao.removeProject(uuid)
            database.chatDao().remove(uuid)
        }
        SyncKind.LABEL -> {
            database.taskDao().removeLabelFromTasks(uuid)
            dao.removeLabel(uuid)
        }
        SyncKind.TASK -> {
            database.taskDao().clearLabels(uuid)
            removeAttachments(kind, uuid)
            dao.removeTask(uuid)
        }
        SyncKind.NOTE -> {
            removeAttachments(kind, uuid)
            dao.removeNote(uuid)
        }
        SyncKind.EVENT -> dao.removeEvent(uuid)
    }

    /** The files themselves go with the next check-in, or right away if AI Multi never had them. */
    private suspend fun removeAttachments(kind: SyncKind, uuid: String) {
        database.attachmentDao().forgetAttachedTo(kind.key, uuid)
        database.attachmentDao().deleteUnattachedOf(kind.key, uuid)
    }

    private companion object {
        /** An event's `date` is a day, or words such as "Every Monday", or null. */
        fun String?.isDay(): Boolean = this != null && try {
            LocalDate.parse(this)
            true
        } catch (e: DateTimeException) {
            false
        }

        inline fun <reified T : Enum<T>> enumOf(name: String): T? = enumValues<T>().find { it.name == name }
    }
}

internal fun Long.toIso(): String = Instant.ofEpochMilli(this).toString()

/** A time of AI Multi's in UTC epoch milliseconds, or null when there is none. */
internal fun Fields.time(field: String): Long? = toEpochMillis(textOrNull(field))

internal fun toEpochMillis(iso: String?): Long? = try {
    iso?.let { Instant.parse(it).toEpochMilli() }
} catch (e: DateTimeException) {
    null
}
