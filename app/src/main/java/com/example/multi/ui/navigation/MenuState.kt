package com.example.multi.ui.navigation

import com.example.multi.Project
import com.example.multi.ProjectStatus
import com.example.multi.Task

/** How many projects the menu lists, as the web's does. The others are on the Projects page. */
const val MENU_PROJECTS = 8

/**
 * A project in the menu.
 *
 * @property color its own color, or null for none.
 * @property openTasks how many of its tasks aren't done.
 * @property unreadChat how many messages in its chat the person hasn't seen, or null when it has no chat.
 */
data class MenuProject(
    val uuid: String,
    val name: String,
    val color: String?,
    val openTasks: Int = 0,
    val unreadChat: Int? = null,
)

/**
 * What the menu lists and counts (#901), as AI Multi's workspace-nav.ts does.
 *
 * @property openTasks how many tasks aren't done, in every project and in none.
 * @property unreadChats how many chats have messages that the person hasn't seen, or null in an app without Chats.
 * @property trash how many notes, events and tasks are in the trash.
 * @property projects the active projects, the last changed first, at most [MENU_PROJECTS] of them, or null until the
 *   phone has read them.
 * @property activeProjects how many there are, with those that the menu leaves out.
 */
data class MenuState(
    val openTasks: Int = 0,
    val unreadChats: Int? = null,
    val trash: Int = 0,
    val projects: List<MenuProject>? = null,
    val activeProjects: Int = 0,
)

/**
 * The chats as the menu needs them.
 *
 * @property unread how many messages the person hasn't seen in each project's chat, by the project's ID.
 * @property projects the projects that have a chat.
 */
internal data class MenuChats(val isOffered: Boolean = false, val unread: Map<String, Int> = emptyMap(), val projects: Set<String> = emptySet())

internal fun menuState(tasks: List<Task>, projects: List<Project>, chats: MenuChats, trash: Int): MenuState {
    val open = tasks.filter { !it.isDone }
    val openIn = open.groupingBy { it.projectUuid }.eachCount()
    val active = projects.filter { it.status == ProjectStatus.ACTIVE }.sortedByDescending { it.updatedAt }
    return MenuState(
        openTasks = open.size,
        unreadChats = if (chats.isOffered) chats.unread.count { it.value > 0 } else null,
        trash = trash,
        projects = active.take(MENU_PROJECTS).map { project ->
            MenuProject(
                uuid = project.uuid,
                name = project.name,
                color = project.color,
                openTasks = openIn[project.uuid] ?: 0,
                unreadChat = if (project.uuid in chats.projects) chats.unread[project.uuid] ?: 0 else null,
            )
        },
        activeProjects = active.size,
    )
}
