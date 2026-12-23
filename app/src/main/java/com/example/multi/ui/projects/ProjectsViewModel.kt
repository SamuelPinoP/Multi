package com.example.multi.ui.projects

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.multi.LabelColor
import com.example.multi.Project
import com.example.multi.ProjectStatus
import com.example.multi.Task
import com.example.multi.cleanProjectName
import com.example.multi.data.NameRejectedException
import com.example.multi.data.TasksRepository
import com.example.multi.data.chats.ProjectChats
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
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

    companion object {
        fun of(project: Project) = ProjectDraft(project.uuid, project.name, project.color, project.status)
    }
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

/** What the projects page tells the person after an action, in a snackbar. */
sealed interface ProjectsMessage {
    /** Discard threw away [draft]; Undo opens its sheet again with it. */
    data class DraftDiscarded(val draft: ProjectDraft) : ProjectsMessage

    data class Error(val text: String) : ProjectsMessage
}

/** Immutable snapshot the projects page and its sheet render from. */
data class ProjectsUiState(
    val sections: List<ProjectSection> = emptyList(),
    val isLoading: Boolean = true,
    /** The project open in the sheet, or null when the sheet is closed. */
    val editor: ProjectDraft? = null,
    val message: ProjectsMessage? = null,
    /** The projects that have a chat on AI Multi (#858), by uuid. */
    val withChat: Set<String> = emptySet(),
) {
    /** Every project in use, in its section's order. */
    val projects: List<Project> get() = sections.flatMap { section -> section.projects.map { it.project } }

    /** No project at all yet. */
    val isEmpty: Boolean get() = !isLoading && sections.isEmpty()
}

/**
 * Owns the projects page and its sheet: the projects by status with their
 * open tasks, and creating a project or renaming, recoloring, completing or
 * archiving one. Projects have no trash, as on AI Multi, where archiving is
 * how a project is put away.
 *
 * A sheet closed without saving keeps what was typed in it, as the task
 * sheet does, until Discard throws it away, with Undo.
 *
 * @param chats null in a build without AI Multi's address, where projects have no chat.
 */
class ProjectsViewModel(private val repository: TasksRepository, chats: ProjectChats? = null) : ViewModel() {

    private val editor = MutableStateFlow<ProjectDraft?>(null)
    private val message = MutableStateFlow<ProjectsMessage?>(null)

    /** What was typed in sheets closed without saving: the new project's under null, each project's under its uuid. */
    private val keptDrafts = mutableMapOf<String?, ProjectDraft>()

    private fun <T> Flow<List<T>>.orNone(error: String) = catch {
        message.value = ProjectsMessage.Error(error)
        emit(emptyList())
    }

    val uiState: StateFlow<ProjectsUiState> =
        combine(
            repository.observeProjects().orNone("Couldn't load the projects"),
            repository.observeTasks().orNone("Couldn't count the tasks"),
            editor,
            message,
            chats?.observeProjectsWithChat()?.catch { emit(emptySet()) } ?: flowOf(emptySet()),
        ) { projects, tasks, editor, message, withChat ->
            ProjectsUiState(
                sections = projectSections(projects, tasks),
                isLoading = false,
                editor = editor,
                message = message,
                withChat = withChat,
            )
        }.stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS),
            initialValue = ProjectsUiState(),
        )

    /** Opens the sheet for a new project, with what was typed in it before, or else the next palette color. */
    fun newProject() {
        editor.value = keptDrafts[null] ?: emptyNewProject()
    }

    private fun emptyNewProject() = ProjectDraft(color = LabelColor.next(uiState.value.projects.map { it.color }).value)

    /** Opens the sheet for [project], with the edits typed before if it was closed without saving. */
    fun openProject(project: Project) {
        editor.value = keptDrafts[project.uuid] ?: ProjectDraft.of(project)
    }

    /** Something was typed or picked in the open sheet. */
    fun updateDraft(draft: ProjectDraft) {
        if (editor.value?.uuid == draft.uuid) editor.value = draft
    }

    /** Closes the sheet with ×, Back or a swipe, keeping what was typed for when it opens again. */
    fun closeEditor() {
        val draft = editor.value ?: return
        keptDrafts[draft.uuid] = draft
        editor.value = null
    }

    /** Closes the sheet and throws away what was typed in it, with Undo when that was anything. */
    fun discardEditor() {
        val draft = editor.value ?: return
        keptDrafts.remove(draft.uuid)
        editor.value = null
        if (draft != savedDraft(draft.uuid)) message.value = ProjectsMessage.DraftDiscarded(draft)
    }

    /** How [uuid]'s sheet opens with nothing typed in it: a new project's, or the project as saved. */
    private fun savedDraft(uuid: String?): ProjectDraft? =
        if (uuid == null) emptyNewProject() else uiState.value.projects.find { it.uuid == uuid }?.let(ProjectDraft::of)

    /** Saves the open sheet, as a new project or as the project's edits, and closes it. */
    fun saveEditor() {
        val draft = editor.value?.takeIf { it.canSave } ?: return
        keptDrafts.remove(draft.uuid)
        editor.value = null
        viewModelScope.launch {
            runCatching {
                if (draft.isNew) repository.insertProject(draft.toProject()) else repository.updateProject(draft.toProject())
            }.onFailure { cause ->
                // Nothing typed is lost: the sheet opens again with it.
                keptDrafts[draft.uuid] = draft
                if (editor.value == null) editor.value = draft
                val text = (cause as? NameRejectedException)?.message ?: "Couldn't save the project"
                message.value = ProjectsMessage.Error(text)
            }
        }
    }

    /** Undoes what [message] said was done. */
    fun undo(message: ProjectsMessage) {
        when (message) {
            is ProjectsMessage.DraftDiscarded -> {
                // Kept for its sheet, and shown at once unless another sheet is open.
                keptDrafts[message.draft.uuid] = message.draft
                if (editor.value == null) editor.value = message.draft
            }
            is ProjectsMessage.Error -> Unit
        }
    }

    fun consumeMessage() {
        message.value = null
    }

    companion object {
        private const val STOP_TIMEOUT_MS = 5_000L

        /** Factory so the screen can hand in what the [com.example.multi.di.ServiceLocator] provides. */
        fun factory(repository: TasksRepository, chats: ProjectChats?): ViewModelProvider.Factory =
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T {
                    require(modelClass.isAssignableFrom(ProjectsViewModel::class.java)) {
                        "Unknown ViewModel class: ${modelClass.name}"
                    }
                    return ProjectsViewModel(repository, chats) as T
                }
            }
    }
}
