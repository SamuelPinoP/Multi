package com.example.multi.ui.navigation

import android.view.View
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.width
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertHeightIsEqualTo
import androidx.compose.ui.test.assertPositionInRootIsEqualTo
import androidx.compose.ui.test.assertWidthIsEqualTo
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.core.view.drawToBitmap
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.example.multi.ui.theme.MultiTheme
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.math.roundToInt

/**
 * The top bar next to the web's (#895). The places and sizes are those of `TopBar` in AI Multi's top-bar.tsx, in a
 * browser 412 px wide. The side-by-side check (#896) compares the pictures, icons included.
 */
@RunWith(AndroidJUnit4::class)
class TopBarTest {

    @get:Rule
    val composeRule = createComposeRule()

    /** What the bar shows, and where. [ownButtons] is how many the page adds. */
    private data class Case(val who: WhoIsSignedIn, val width: Int = 412, val fontScale: Float = 1f, val ownButtons: Int = 0)

    private val ana = WhoIsSignedIn.Person("Ana Ruiz", "ana-1")
    private var case by mutableStateOf(Case(WhoIsSignedIn.Unknown))
    private val signedIn = MutableStateFlow<WhoIsSignedIn>(WhoIsSignedIn.Unknown)
    private val pressed = mutableListOf<String>()
    private lateinit var screen: View

    private val isButton = SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button) and hasClickAction()

    /** Shows the bar without the space it leaves for Android's own bar. */
    @OptIn(ExperimentalLayoutApi::class)
    private fun show(first: Case) {
        val chrome = PageChrome(
            isTopLevel = true,
            openMenu = { pressed += "menu" },
            openHome = { pressed += "Home" },
            openSearch = { pressed += "Search" },
            signedIn = signedIn,
            openAccount = { pressed += "account" },
        )
        showNext(first)
        composeRule.setContent {
            screen = LocalView.current
            CompositionLocalProvider(LocalDensity provides Density(DENSITY, case.fontScale)) {
                MultiTheme {
                    Box(Modifier.consumeWindowInsets(WindowInsets.systemBars)) {
                        TopBar(chrome, Modifier.width(case.width.dp).testTag(BAR)) {
                            repeat(case.ownButtons) { IconButton(onClick = {}) { Text("?") } }
                        }
                    }
                }
            }
        }
    }

    private fun showNext(next: Case) = composeRule.runOnIdle {
        case = next
        signedIn.value = next.who
    }

    /** Presses the button that TalkBack calls [name], as TalkBack does: by its click, not by its place on the screen. */
    private fun press(name: String) {
        composeRule.onNode((hasContentDescription(name) or hasText(name)) and isButton).performSemanticsAction(SemanticsActions.OnClick)
    }

    /** How many times as wide as tall "AI Multi" is on the screen: a word that is cut off, or goes on below, has another shape. */
    private fun shapeOfTheName(): Float {
        val mark = composeRule.onNodeWithContentDescription("AI Multi").fetchSemanticsNode().boundsInRoot
        val picture = composeRule.runOnIdle { screen.drawToBitmap() }
        val ground = picture.getPixel(mark.left.toInt(), mark.top.toInt())
        val columns = (mark.left + 37 * DENSITY).roundToInt() until mark.right.roundToInt() // After the logo and its gap.
        val rows = mark.top.roundToInt() until mark.bottom.roundToInt()
        val wide = columns.filter { x -> rows.any { picture.getPixel(x, it) != ground } }
        val tall = rows.filter { y -> columns.any { picture.getPixel(it, y) != ground } }
        return (wide.last() - wide.first() + 1f) / (tall.last() - tall.first() + 1)
    }

    @Test
    fun itsParts_haveTheWebsPlacesAndSizes() {
        show(Case(ana))
        composeRule.onNodeWithTag(BAR).assertWidthIsEqualTo(412.dp).assertHeightIsEqualTo(56.dp)
        composeRule.onNodeWithContentDescription("AI Multi").assertPositionInRootIsEqualTo(56.dp, 4.dp).assertHeightIsEqualTo(48.dp)
        mapOf("Open the menu" to 4, "Search" to 310, "Account, Ana Ruiz" to 360).forEach { (name, left) ->
            composeRule.onNodeWithContentDescription(name)
                .assertPositionInRootIsEqualTo(left.dp, 4.dp).assertWidthIsEqualTo(48.dp).assertHeightIsEqualTo(48.dp)
        }

        showNext(Case(WhoIsSignedIn.Unknown)) // While the phone looks who it is, nothing moves.
        composeRule.onNodeWithContentDescription("Search").assertPositionInRootIsEqualTo(310.dp, 4.dp)

        showNext(Case(WhoIsSignedIn.Nobody))
        val button = composeRule.onNode(hasText("Sign in") and isButton).fetchSemanticsNode().boundsInRoot
        val search = composeRule.onNodeWithContentDescription("Search").fetchSemanticsNode().boundsInRoot
        assertEquals("Where Sign in ends", 400f, button.right / DENSITY, 0.5f)
        assertEquals("The gap before it", 2f, (button.left - search.right) / DENSITY, 0.5f)
    }

    @Test
    fun eachPart_isAButtonWithItsNameForTalkBack() {
        show(Case(ana))
        listOf("Open the menu", "AI Multi", "Search", "Account, Ana Ruiz").forEach(::press)
        composeRule.onNodeWithText("A").assertDoesNotExist()

        showNext(Case(WhoIsSignedIn.Person(null, null)))
        press("Account")
        showNext(Case(WhoIsSignedIn.Nobody))
        press("Sign in")

        composeRule.runOnIdle { assertEquals(listOf("menu", "Home", "Search", "account", "account", "account"), pressed) }
        val home = composeRule.onNodeWithContentDescription("AI Multi").fetchSemanticsNode().config[SemanticsActions.OnClick]
        assertEquals("Open Home", home.label)
    }

    /** The narrowest phone has 320 dp, and Android's largest text is twice as large. Home adds its microphone until #899. */
    @Test
    fun onAnyPhone_nothingOverlaps_everyTargetIs48dp_andTheWordsAreWhole() {
        show(Case(ana))
        val shape = shapeOfTheName()
        for (width in listOf(320, 412)) for (fontScale in listOf(1f, 1.3f, 2f)) for (ownButtons in 0..1) {
            for (who in listOf(ana, WhoIsSignedIn.Nobody)) {
                val next = Case(who, width, fontScale, ownButtons).also(::showNext)
                val targets = composeRule.onAllNodes(hasClickAction()).fetchSemanticsNodes()
                assertEquals("$next", 4 + ownButtons, targets.size)
                targets.forEach {
                    val touch = it.touchBoundsInRoot
                    assertTrue("$next: a target of $touch", minOf(touch.width, touch.height) >= 48 * DENSITY)
                }
                val places = targets.map { it.boundsInRoot }.sortedBy { it.left }
                places.zipWithNext { one, other -> assertTrue("$next: $one is over $other", one.right <= other.left) }
                assertTrue("$next: $places", places.first().left >= 0 && places.last().right <= width * DENSITY)

                assertEquals("$next: the shape of \"AI Multi\"", shape, shapeOfTheName(), 0.1f * shape)
                if (who == WhoIsSignedIn.Nobody) {
                    val button = places.last()
                    val word = composeRule.onNode(hasText("Sign in") and !hasClickAction(), useUnmergedTree = true)
                        .fetchSemanticsNode().boundsInRoot
                    assertTrue("$next: $word in $button", button.left < word.left && word.right < button.right)
                }
            }
        }
    }

    private companion object {
        const val BAR = "bar"
        const val DENSITY = 2f
    }
}
