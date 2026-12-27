package com.example.multi.ui.navigation

import com.example.multi.LabelColor
import com.example.multi.Project
import com.example.multi.ProjectStatus
import com.example.multi.Task
import com.example.multi.TaskStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** What the menu lists and counts (#901): the same as AI Multi's menu does with the same account. */
class MenuStateTest {

    private val trip = Project("trip", "Trip", LabelColor.AMBER.value, updatedAt = 1)
    private val site = Project("site", "Website", color = null, updatedAt = 2)

    private fun menu(
        tasks: List<Task> = emptyList(),
        projects: List<Project> = listOf(trip, site),
        chats: MenuChats = MenuChats(),
        trash: Int = 0,
    ) = menuState(tasks, projects, chats, trash)

    @Test
    fun openTasks_areAllThoseNotDone_andEachProjectHasItsOwn() {
        val menu = menu(
            listOf(
                Task(1, "Call the bank"),
                Task(2, "Pay the rent", status = TaskStatus.DONE),
                Task(3, "Book the flights", projectUuid = "trip", uuid = "flights", status = TaskStatus.IN_PROGRESS),
                Task(4, "Compare the prices", projectUuid = "trip", parentUuid = "flights"),
                Task(5, "Get a passport", projectUuid = "trip", status = TaskStatus.DONE),
            ),
        )

        assertEquals("Subtasks count too, as on the web", 3, menu.openTasks)
        assertEquals(
            listOf(MenuProject("site", "Website", null, openTasks = 0), MenuProject("trip", "Trip", LabelColor.AMBER.value, openTasks = 2)),
            menu.projects,
        )
    }

    @Test
    fun projects_areTheActiveOnes_theLastChangedFirst_andTheMenuHasEightOfThem() {
        val active = (1..10L).map { Project("p$it", "Project $it", null, updatedAt = it) }
        val away = listOf(
            Project("done", "Done", null, ProjectStatus.COMPLETED, updatedAt = 98),
            Project("old", "Old", null, ProjectStatus.ARCHIVED, updatedAt = 99),
        )

        val menu = menu(projects = active.shuffled() + away)

        assertEquals((10 downTo 3).map { "Project $it" }, menu.projects?.map { it.name })
        assertEquals(10, menu.activeProjects)
        assertEquals("None", emptyList<MenuProject>(), menu(projects = away).projects)
    }

    @Test
    fun chats_countThoseWithNews_andOnlyAProjectWithAChatHasItsNumber() {
        val menu = menu(chats = MenuChats(isOffered = true, unread = mapOf("site" to 3, "trip" to 0, "someone's" to 1), projects = setOf("site", "trip")))
        assertEquals(2, menu.unreadChats)
        assertEquals(mapOf("site" to 3, "trip" to 0), menu.projects?.associate { it.uuid to it.unreadChat })

        val onlyHere = menu(chats = MenuChats(isOffered = true, projects = setOf("site")))
        assertEquals(0, onlyHere.unreadChats)
        assertEquals("Made on the phone and not on AI Multi yet", mapOf("site" to 0, "trip" to null), onlyHere.projects?.associate { it.uuid to it.unreadChat })
        assertNull("An app without chats", menu().unreadChats)
    }

    @Test
    fun beforeThePhoneHasReadThem_thereAreNoProjects_insteadOfNone() {
        assertNull(MenuState().projects)
        assertEquals(4, menu(trash = 4).trash)
    }
}
