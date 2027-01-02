package com.example.multi.ui.projects

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.multi.LabelColor
import com.example.multi.Project
import com.example.multi.ProjectStatus
import com.example.multi.Task
import com.example.multi.cleanProjectName
import com.example.multi.data.DraftStore
import com.example.multi.data.NameRejectedException
import com.example.multi.data.TasksRepository
import com.example.multi.data.chats.ProjectChats
import com.example.multi.di.ServiceLocator
import com.example.multi.ui.Reading
import com.example.multi.ui.orElse
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** A project as its sheet holds it while it's written, before it's saved. */
data class ProjectDraft(
    /** The project being edited, or null for a new one. */
    val uuid: String? = null,
    val name: String = "",
    /** One of [LabelColor]'s values. */
    val color: String? = null,
    val status: ProjectStatus = ProjectStatus.ACTIVE,
) {
    val isNew: Boolean get() = uuid == null

    /** A project needs a name. */
    val canSave: Boolean get() = cleanProjectName(name) != null

    fun toProject() = Project(uuid = uuid.orEmpty(), name = name.trim(), color = color, status = status)

    /** Every field, by name, as the sheet's box keeps them. */
    fun fields(): Map<String, String> = mapOf(NAME to name, COLOR to color.orEmpty(), STATUS to status.name)

    /** This draft with [changes] on top, as its box kept them. What can't be read stays as it is. */
    fun with(changes: Map<String, String>) = copy(
        name = changes[NAME] ?: name,
        color = LabelColor.of(changes[COLOR])?.value ?: color,
        status = ProjectStatus.entries.find { it.name == changes[STATUS] } ?: status,
    )

    companion object {
        private const val NAME = "name"
        private const val COLOR = "color"
        private const val STATUS = "status"

        fun of(project: Project) = ProjectDraft(project.uuid, project.name, project.color, project.status)
    }
}

/** The box of the sheet for a new project. */
const val NEW_PROJECT_BOX = "project:new"

/** The box of the sheet of the project [uuid]. */
fun projectBox(uuid: String) = "project:$uuid"

/** The field of [NEW_PROJECT_BOX] that keeps the color the sheet started with. */
private const val START_COLOR = "start.color"

/**
 * The project sheet, open.
 *
 * @property start what it shows before the person changes anything.
 * @property draft what it shows now.
 * @property opening goes up each time a sheet opens, so one that comes back is drawn anew.
 */
data class OpenProject(val start: ProjectDraft, val draft: ProjectDraft = start, val opening: Int = 0) {
    /** The sheet's name among the boxes that keep what was typed in them. */
    val box: String get() = start.uuid?.let(::projectBox) ?: NEW_PROJECT_BOX

    /** What the person changed, field by field. */
    val changes: Map<String, String>
        get() {
            val before = start.fields()
            return draft.fields().filter { (name, value) -> before[name] != value }
        }

    /** What its box keeps: the changes and, for a new project, the color it started with, since other projects may have it by then. */
    val kept: Map<String, String> get() = if (start.isNew) changes + (START_COLOR to start.color.orEmpty()) else changes
}

/** A project in the list, with how many of its tasks are still open. */
data class ProjectSummary(val project: Project, val openTasks: Int)

/** The projects of one status, as the list groups them. */
data class ProjectSection(val status: ProjectStatus, val projects: List<ProjectSummary>)

/**
 * [projects] grouped by status: Active, Completed, then Archived, leaving out
 * a status no project has, each project with its open tasks among [tasks].
 */
fun projectSections(projects: List<Project>, tasks: List<Task>): List<ProjectSection> {
    val open = tasks.filter { !it.isDone }.groupingBy { it.projectUuid }.eachCount()
    return ProjectStatus.entries.mapNotNull { status ->
        projects.filter { it.status == status }
            .takeIf { it.isNotEmpty() }
            ?.let { inStatus -> ProjectSection(status, inStatus.map { ProjectSummary(it, open[it.uuid] ?: 0) }) }
    }
}

/** What the projects page tells the person after an action. */
sealed interface ProjectsMessage {
    /** Discard threw away what was typed in [sheet]; Undo opens it again. */
    data class DraftDiscarded(val sheet: OpenProject) : ProjectsMessage

    data class Error(val text: String) : ProjectsMessage
}

/** Immutable snapshot the projects page and its sheet render from. */
data class ProjectsUiState(
    val sections: List<ProjectSection> = emptyList(),
    val isLoading: Boolean = true,
    /** The projects couldn't be read. */
    val loadFailed: Boolean = false,
    /** The sheet, or null while it's closed. */
    val sheet: OpenProject? = null,
    val message: ProjectsMessage? = null,
    /** The projects that have a chat on AI Multi (#858), by uuid. */
    val withChat: Set<String> = emptySet(),
) {
    /** The project open in the sheet, as it's written there, or null when the sheet is closed. */
    val editor: ProjectDraft? get() = sheet?.draft

    /** Every project in use, in its section's order. */
    val projects: List<Project> get() = sections.flatMap { section -> section.projects.map { it.project } }

    /** No project at all yet. */
    val isEmpty: Boolean get() = !isLoading && !loadFailed && sections.isEmpty()
}

/**
 * Owns the projects page and its sheet: the projects by status with their
 * open tasks, and creating a project or renaming, recoloring, completing or
 * archiving one. Projects have no trash, as on AI Multi, where archiving is
 * how a project is put away.
 *
 * What is typed in the sheet is kept in [drafts] at every change, and which
 * sheet is open too, so it comes back after the app closes or the phone
 * restarts (#816). Closing the sheet keeps it for the next time that sheet
 * opens. Saving and Discard drop it, and Discard's Undo brings it back.
 *
 * @param chats null in a build without AI Multi's address, where projects have no chat.
 */
class ProjectsViewModel(
    private val repository: TasksRepository,
    private val drafts: DraftStore,
    chats: ProjectChats? = null,
    private val reading: Reading = Reading(),
) : ViewModel() {

    private val sheet = MutableStateFlow<OpenProject?>(null)
    private val message = MutableStateFlow<ProjectsMessage?>(null)

    private var openings = 0

    /** The boxes whose sheet is being saved: what they still keep is for that one only. */
    private val saving = mutableSetOf<String>()

    private fun <T> Flow<List<T>>.orNone(error: String) = catch {
        message.value = ProjectsMessage.Error(error)
        emit(emptyList())
    }

    private val sections = reading.of {
        combine(repository.observeProjects(), repository.observeTasks().orNone("Couldn't count the tasks"), ::projectSections)
    }

    val uiState: StateFlow<ProjectsUiState> =
        combine(
            sections,
            sheet,
            message,
            reading.of { chats?.observeProjectsWithChat() ?: flowOf(emptySet()) }.orElse(emptySet()),
        ) { sections, sheet, message, withChat ->
            ProjectsUiState(
                sections = sections.getOrDefault(emptyList()),
                isLoading = false,
                loadFailed = sections.isFailure,
                sheet = sheet,
                message = message,
                withChat = withChat,
            )
        }.stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS),
            initialValue = ProjectsUiState(),
        )

    /** Reads the projects again, after they couldn't be. */
    fun retry() = reading.again()

    /** Opens the sheet for a new project, with what was typed in it before, or else the next palette color. */
    fun newProject() = newProject(uiState.value.projects)

    /** Opens it from the menu (#901), once the phone knows the colors of the others, which only the Projects page has at hand. */
    fun startNewProject() {
        viewModelScope.launch { newProject(repository.observeProjects().orNone("Couldn't load the projects").first()) }
    }

    private fun newProject(others: List<Project>) {
        val kept = kept(NEW_PROJECT_BOX)
        val color = LabelColor.of(kept[START_COLOR]) ?: LabelColor.next(others.map { it.color })
        val start = ProjectDraft(color = color.value)
        open(OpenProject(start, draft = start.with(kept)))
    }

    /** Opens the sheet for [project], with the edits typed before if it was closed without saving. */
    fun openProject(project: Project) {
        val start = ProjectDraft.of(project)
        open(OpenProject(start, draft = start.with(kept(projectBox(project.uuid)))))
    }

    private fun kept(box: String): Map<String, String> = if (box in saving) emptyMap() else drafts.draft(box).orEmpty()

    private fun open(sheet: OpenProject) {
        drafts.setOpenBox(SCREEN, sheet.box)
        show(sheet.copy(opening = ++openings))
    }

    /** Shows the open sheet as [changed], and keeps what is in it on the phone. */
    private fun show(changed: OpenProject) {
        sheet.value = changed
        drafts.keep(changed.box, changed.kept)
    }

    /** Opens the sheet that was open when the app closed, as it was, unless its project is gone. */
    fun reopen() {
        if (sheet.value != null) return
        val box = drafts.openBox(SCREEN) ?: return
        viewModelScope.launch {
            val projects = repository.observeProjects().orNone("Couldn't load the projects").first()
            if (drafts.openBox(SCREEN) != box || sheet.value != null) return@launch // The person opened another one meanwhile.
            val project = projects.find { projectBox(it.uuid) == box }
            when {
                project != null -> openProject(project)
                box == NEW_PROJECT_BOX -> newProject(projects)
                else -> drafts.setOpenBox(SCREEN, null)
            }
        }
    }

    /** Something was typed or picked in the open sheet. */
    fun updateDraft(draft: ProjectDraft) {
        val open = sheet.value ?: return
        if (open.draft.uuid == draft.uuid) show(open.copy(draft = draft))
    }

    /** Takes the open sheet off the screen. */
    private fun takeSheet(): OpenProject? {
        val closed = sheet.value ?: return null
        sheet.value = null
        drafts.setOpenBox(SCREEN, null)
        return closed
    }

    /** Closes the sheet with ×, Back or a swipe, keeping what was typed for when it opens again. */
    fun closeEditor() {
        val closed = takeSheet() ?: return
        // With nothing typed in it, a new project's sheet starts with the next color then.
        if (closed.changes.isEmpty()) drafts.drop(closed.box)
    }

    /** Closes the sheet and throws away what was typed in it, with Undo when that was anything. */
    fun discardEditor() {
        val closed = takeSheet() ?: return
        drafts.drop(closed.box)
        if (closed.changes.isNotEmpty()) message.value = ProjectsMessage.DraftDiscarded(closed)
    }

    /**
     * Saves the open sheet, as a new project or as the project's edits, and closes it. What was typed stays on the phone
     * until it's saved: if it can't be, the sheet opens again with it, and says why.
     */
    fun saveEditor() {
        if (sheet.value?.draft?.canSave != true) return
        val closed = takeSheet() ?: return
        saving += closed.box
        viewModelScope.launch {
            val error = try {
                save(closed)
                null
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                (e as? NameRejectedException)?.message ?: "Couldn't save the project"
            } finally {
                saving -= closed.box
            }
            if (error != null) {
                bringBack(closed)
                message.value = ProjectsMessage.Error(error)
            } else if (sheet.value?.box != closed.box) {
                // Unless that sheet is open again already, and keeps its own text there.
                drafts.drop(closed.box)
            }
        }
    }

    private suspend fun save(sheet: OpenProject) {
        if (sheet.start.isNew) {
            repository.insertProject(sheet.draft.toProject())
        } else if (sheet.changes.isNotEmpty()) {
            // On top of the project as it's saved now, which sync can have changed while the sheet was open.
            val saved = repository.observeProjects().first().find { it.uuid == sheet.start.uuid } ?: return
            repository.updateProject(ProjectDraft.of(saved).with(sheet.changes).toProject())
        }
    }

    /**
     * Shows [closed] again with everything in it. Another sheet that was opened meanwhile stays, and what was typed waits
     * in its box.
     */
    private fun bringBack(closed: OpenProject) {
        val open = sheet.value
        when {
            open == null -> open(closed)
            open.box != closed.box -> drafts.keep(closed.box, closed.kept)
            // Its own sheet, open again. What the person has typed there since stays.
            open.changes.isEmpty() -> open(closed)
        }
    }

    /** Undoes what [message] said was done. */
    fun undo(message: ProjectsMessage) {
        when (message) {
            is ProjectsMessage.DraftDiscarded -> bringBack(message.sheet)
            is ProjectsMessage.Error -> Unit
        }
    }

    fun consumeMessage() {
        message.value = null
    }

    companion object {
        private const val STOP_TIMEOUT_MS = 5_000L

        /** The page's name in the drafts, which keep the box that was open on each. */
        private const val SCREEN = "projects"

        /** Factory so the screen can hand in what the [com.example.multi.di.ServiceLocator] provides. */
        fun factory(repository: TasksRepository, drafts: DraftStore, chats: ProjectChats?): ViewModelProvider.Factory =
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T {
                    require(modelClass.isAssignableFrom(ProjectsViewModel::class.java)) {
                        "Unknown ViewModel class: ${modelClass.name}"
                    }
                    return ProjectsViewModel(repository, drafts, chats, ServiceLocator.reading) as T
                }
            }
    }
}
