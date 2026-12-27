package com.example.multi.ui.navigation

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotDisplayed
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.example.multi.LabelColor
import com.example.multi.menuRow
import com.example.multi.ui.theme.MultiTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The menu next to the web's (#901). The places and sizes are those of `Sidebar` in AI Multi's app-shell.tsx, in a
 * browser 412 px wide. The side-by-side check (#896) compares the pictures, and `MenuTest` has what the rows open.
 */
@RunWith(AndroidJUnit4::class)
class AppMenuTest {

    @get:Rule
    val composeRule = createComposeRule()

    /** What the menu shows, and on how much room. */
    private data class Case(
        val signedIn: WhoIsSignedIn?,
        val state: MenuState = MenuState(),
        val openProjects: Set<String> = emptySet(),
        val width: Int = 288,
        val height: Int = 800,
        val fontScale: Float = 1f,
    )

    private val ana = WhoIsSignedIn.Person("Ana Ruiz", "ana-1")
    private val website = MenuProject("site", "Website relaunch", LabelColor.TEAL.value, openTasks = 7, unreadChat = 1)
    private val trip = MenuProject("trip", "Trip to Lisbon", LabelColor.AMBER.value, openTasks = 4, unreadChat = 0)
    private val full = MenuState(openTasks = 16, unreadChats = 1, trash = 3, projects = listOf(website, trip), activeProjects = 2)

    /** As many projects as the menu lists, of twenty. */
    private val many = full.copy(projects = List(MENU_PROJECTS) { MenuProject("p$it", "Project ${it + 1}", null, openTasks = it) }, activeProjects = 20)

    private var case by mutableStateOf(Case(ana))
    private val pressed = mutableListOf<String>()

    private val newTask = hasText("New task") and hasClickAction()
    private val account = SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button) and hasText("Settings and theme")
    private val nobody = SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button) and hasText("Not signed in")

    private fun show(first: Case) {
        case = first
        composeRule.setContent {
            CompositionLocalProvider(LocalDensity provides Density(DENSITY, case.fontScale)) {
                MultiTheme {
                    Box(Modifier.wrapContentSize(Alignment.TopStart, unbounded = true).width(case.width.dp).height(case.height.dp)) {
                        AppMenu(
                            state = case.state,
                            current = Section.TASKS,
                            openProjects = case.openProjects,
                            offersAi = true,
                            signedIn = case.signedIn,
                            actions = AppMenuActions(
                                onOpen = { pressed += it.label },
                                onNewTask = { pressed += "New task" },
                                onNewProject = { pressed += "New project" },
                                onOpenProject = { pressed += "Project $it" },
                                onOpenChat = { pressed += "Chat $it" },
                                onShowPages = { _, _ -> },
                                onOpenAccount = { pressed += "Account" },
                                onClose = { pressed += "Close" },
                            ),
                        )
                    }
                }
            }
        }
    }

    private fun showNext(next: Case) = composeRule.runOnIdle { case = next }

    /** Where [node] is, in dp, also outside the room that the menu has. */
    private fun placeOf(node: SemanticsMatcher): Rect = composeRule.onNode(node).fetchSemanticsNode().run {
        Rect(positionInRoot / DENSITY, androidx.compose.ui.geometry.Size(size.width / DENSITY, size.height / DENSITY))
    }

    private fun assertAt(what: String, left: Int, top: Int, right: Int, bottom: Int, node: SemanticsMatcher) {
        val place = placeOf(node)
        listOf(left to place.left, top to place.top, right to place.right, bottom to place.bottom).forEach { (web, app) ->
            assertEquals("$what is at $place", web.toFloat(), app, 0.5f)
        }
    }

    @Test
    fun itsParts_haveTheWebsPlacesAndSizes() {
        show(Case(ana, full))
        assertAt("×", 243, 12, 275, 44, hasContentDescription("Close the menu"))
        assertAt("New task", 10, 58, 221, 94, newTask)
        assertAt("The AI's tile", 227, 58, 277, 94, menuRow("AI"))
        assertAt("Home", 10, 102, 277, 134, menuRow("Home"))
        assertAt("Chats", 10, 136, 277, 168, menuRow("Chats"))
        assertAt("Tasks", 10, 170, 277, 202, menuRow("Tasks"))
        // Work: a label takes 36.
        assertAt("Calendar", 10, 242, 277, 274, menuRow("Calendar"))
        assertAt("Notes", 10, 276, 277, 308, menuRow("Notes"))
        // Projects, whose label takes 38. Its + is drawn in the middle of 258.
        assertAt("The first project", 10, 350, 245, 382, hasContentDescription("Website relaunch, 7 open tasks, 1 unread chat message"))
        assertAt("Its arrow", 245, 350, 277, 382, hasContentDescription("Website relaunch pages"))
        assertAt("The second one", 10, 384, 245, 416, hasContentDescription("Trip to Lisbon, 4 open tasks"))
        assertEquals("The middle of +", 258f, placeOf(hasContentDescription("Create a project")).center.x, 0.5f)
        // Tools.
        assertAt("Goals", 10, 456, 277, 488, menuRow("Goals"))
        // The last row takes 61, with its line.
        assertAt("Trash", 247, 754, 279, 786, menuRow("Trash"))
        assertAt("The account", 8, 746, 247, 794, account)

        showNext(Case(ana, full, openProjects = setOf("site")))
        // On the web, its first page is there.
        assertAt("The chat of the first project", 37, 386, 277, 413, hasContentDescription("Chat, 1 unread"))
        assertAt("The second project", 10, 419, 245, 451, hasContentDescription("Trip to Lisbon, 4 open tasks"))
    }

    @Test
    fun aLongListOfProjects_scrolls_whileTheTopAndTheAccountStayInPlace() {
        show(Case(ana, many, height = 520))
        val inPlace = listOf(newTask, menuRow("AI"), account, menuRow("Trash"))
        val before = inPlace.map(::placeOf)
        composeRule.onNode(menuRow("Goals")).assertIsNotDisplayed()

        composeRule.onNode(hasScrollAction()).performTouchInput { swipeUp() }

        composeRule.onNode(menuRow("Goals")).assertIsDisplayed()
        composeRule.onNode(hasText("All 20 projects")).assertIsDisplayed().performClick()
        composeRule.onNode(menuRow("Home")).assertIsNotDisplayed()
        inPlace.forEach { composeRule.onNode(it).assertIsDisplayed() }
        assertEquals(before, inPlace.map(::placeOf))
        composeRule.runOnIdle { assertEquals(listOf("Projects"), pressed) }
    }

    @Test
    fun theLastRow_saysWhoIsSignedIn_orThatNobodyIs_andOpensTheirSheet() {
        show(Case(ana))
        composeRule.onNode(account and hasText("Ana Ruiz")).assertIsDisplayed().performClick()
        val place = placeOf(account)

        showNext(Case(WhoIsSignedIn.Person(null, null)))
        composeRule.onNode(account and hasText("Your account")).assertIsDisplayed()

        showNext(Case(WhoIsSignedIn.Nobody))
        composeRule.onNode(nobody and hasText("Only on this phone") and hasText("Sign in")).assertIsDisplayed().performClick()
        assertEquals(place, placeOf(nobody))

        showNext(Case(WhoIsSignedIn.Unknown)) // While the phone looks who it is, nothing else moves.
        composeRule.onNode(account).assertDoesNotExist()
        composeRule.onNode(nobody).assertDoesNotExist()
        composeRule.runOnIdle { assertEquals(listOf("Account", "Account"), pressed) }

        showNext(Case(signedIn = null)) // A build without AI Multi's address.
        composeRule.onNode(menuRow("Settings")).assertIsDisplayed().performClick()
        composeRule.runOnIdle { assertEquals("Settings", pressed.last()) }
    }

    /** What the app doesn't have isn't listed, and neither is an empty trash. */
    @Test
    fun withNothingYet_itOffersAFirstProject_andHasNoTrash() {
        show(Case(ana, MenuState(projects = emptyList())))
        composeRule.onNode(hasText("No projects yet. Create one")).assertIsDisplayed().performClick()
        composeRule.runOnIdle { assertEquals(listOf("New project"), pressed) }
        listOf("Trash", "Chats", "My day", "Boards", "Planner", "Roadmap", "Integrations").forEach {
            composeRule.onNode(menuRow(it)).assertDoesNotExist()
        }
        showNext(Case(ana)) // Not read yet: nothing flashes.
        composeRule.onNode(hasText("No projects yet. Create one")).assertDoesNotExist()
    }

    /** The narrowest phone has 320 dp, of which the menu takes 85 %, and Android's largest text is twice as large. */
    @Test
    fun onAnyPhone_itsWordsAreWhole() {
        show(Case(ana, full))
        for (width in listOf(272, 288)) for (fontScale in listOf(1f, 1.3f, 2f)) for (who in listOf(ana, WhoIsSignedIn.Nobody)) {
            showNext(Case(who, full.copy(projects = listOf(trip.copy(name = "Trip"))), width = width, fontScale = fontScale))
            composeRule.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsActions.GetTextLayoutResult), useUnmergedTree = true)
                .fetchSemanticsNodes()
                .forEach { node ->
                    val layouts = mutableListOf<TextLayoutResult>()
                    node.config[SemanticsActions.GetTextLayoutResult].action?.invoke(layouts)
                    val text = node.config.getOrNull(SemanticsProperties.Text)?.joinToString { it.text }
                    if (text == "AI Multi") return@forEach // Drawn smaller instead, when it has less room than it needs.
                    val layout = layouts.single()
                    // Not hasVisualOverflow: it says so of any words narrower than the room they have.
                    val isCut = layout.didOverflowHeight || layout.isLineEllipsized(layout.lineCount - 1)
                    assertFalse("\"$text\" is cut off on $width dp, at $fontScale, for $who", isCut)
                }
        }
    }

    private companion object {
        const val DENSITY = 2f
    }
}
