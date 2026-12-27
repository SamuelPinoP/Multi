package com.example.multi

import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isHeading
import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.compose.ui.test.performScrollTo

/**
 * One of the pages in the menu (#901), by the name it has there, which a tab can have too: "Tasks", with "Tasks, 16 open"
 * for TalkBack. Projects is the title of a group there, and opens its page as well.
 */
internal fun menuRow(name: String): SemanticsMatcher {
    val isNamed = hasText(name) or hasContentDescription(name) or hasContentDescription("$name, ", substring = true)
    val isRow = SemanticsMatcher.keyIsDefined(SemanticsProperties.Selected) or (isHeading() and hasClickAction())
    return isNamed and isRow and !SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Tab)
}

/** The menu's last row, which opens the account sheet, whoever is signed in. */
internal val menuAccount = (hasText("Only on this phone") or hasText("Settings and theme")) and hasClickAction()

/** What only the page Settings has. The account sheet has the theme too. */
internal val settingsPage = hasText("Show tasks on the calendar")

/** Opens Settings from the page in front, which has ☰: the menu, then who is signed in, then Settings in their sheet. */
internal fun ComposeTestRule.openSettings() {
    fun waitFor(node: SemanticsMatcher) {
        waitUntil(TIMEOUT_MS) { onAllNodes(node).fetchSemanticsNodes().isNotEmpty() }
        waitForIdle()
    }
    listOf(hasContentDescription("Open the menu"), menuAccount).forEach {
        waitFor(it)
        onNode(it).tap()
    }
    val settings = hasText("Settings") and hasClickAction()
    waitFor(settings)
    onNode(settings).performScrollTo()
    onNode(settings).tap()
    waitFor(settingsPage)
}
