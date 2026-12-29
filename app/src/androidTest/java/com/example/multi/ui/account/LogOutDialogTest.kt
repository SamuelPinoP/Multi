package com.example.multi.ui.account

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.example.multi.data.sync.LostWork
import com.example.multi.pressBackIn
import com.example.multi.ui.theme.MultiTheme
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** The question before logging out loses something (#909). What it says in each case is in the unit tests, in LogOutWordsTest. */
@RunWith(AndroidJUnit4::class)
class LogOutDialogTest {

    @get:Rule
    val composeRule = createComposeRule()

    private var lost by mutableStateOf(LostWork(changes = 3, recordings = 2, files = listOf("plan.pdf")))
    private val pressed = mutableListOf<String>()

    @Before
    fun setUp() = composeRule.setContent {
        MultiTheme { LogOutDialog(lost, onStay = { pressed += "stay" }, onLogOut = { pressed += "log out" }) }
    }

    private fun shown(text: String) = composeRule.onNodeWithText(text, substring = true).assertIsDisplayed()

    @Test
    fun itSaysWhatWouldBeLost_andLogsOutOnlyWhenThePersonSaysSo() {
        shown("3 changes aren't on AI Multi yet")
        shown("Only this phone has 2 recordings and “plan.pdf”.")
        shown("Stay logged in").performClick()
        shown("Log out and lose them").performClick()
        composeRule.runOnIdle { assertEquals(listOf("stay", "log out"), pressed) }

        composeRule.runOnUiThread { lost = LostWork(changes = 1) }
        shown("1 change isn't on AI Multi yet")
        shown("Log out and lose it")
    }

    @Test
    fun back_changesNothing() {
        composeRule.pressBackIn(hasText("Stay logged in"))
        composeRule.runOnIdle { assertEquals(listOf("stay"), pressed) }
    }
}
