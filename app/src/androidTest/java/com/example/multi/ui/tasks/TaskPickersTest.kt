package com.example.multi.ui.tasks

import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performTextInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.example.multi.Label
import com.example.multi.LabelColor
import com.example.multi.Project
import com.example.multi.ui.theme.MultiTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The pickers create what was typed in full, however it was typed: the
 * create row and the keyboard's Done both use the whole name, not the
 * first letters the row appeared with.
 */
@RunWith(AndroidJUnit4::class)
class TaskPickersTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val created = mutableListOf<String>()

    private fun showLabelPicker() = composeRule.setContent {
        MultiTheme {
            LabelPickerDialog(
                scopeProject = null,
                labels = emptyList(),
                selected = emptySet(),
                onChange = {},
                onCreate = { name ->
                    created += name
                    Result.success(Label("new", name, LabelColor.TEAL.value))
                },
                onEditLabels = {},
                onDismiss = {},
            )
        }
    }

    private fun typeInPieces(field: String, vararg pieces: String) {
        pieces.forEach { composeRule.onNodeWithContentDescription(field).performTextInput(it) }
    }

    @Test
    fun labelPicker_createsTheWholeNameTyped_fromTheCreateRow() {
        showLabelPicker()

        typeInPieces("Find or create a label", "P", "lumbing")
        composeRule.onNodeWithText("Create label “Plumbing”").performClick()

        composeRule.runOnIdle { assertEquals(listOf("Plumbing"), created) }
    }

    @Test
    fun labelPicker_createsTheWholeNameTyped_fromTheKeyboardsDone() {
        showLabelPicker()

        typeInPieces("Find or create a label", "P", "lumbing")
        composeRule.onNodeWithContentDescription("Find or create a label").performImeAction()

        composeRule.runOnIdle { assertEquals(listOf("Plumbing"), created) }
    }

    @Test
    fun projectPicker_createsTheWholeNameTyped() {
        composeRule.setContent {
            MultiTheme {
                ProjectPickerDialog(
                    projects = emptyList(),
                    selected = null,
                    onPick = {},
                    onCreate = { name ->
                        created += name
                        Result.success(Project("new", name, LabelColor.TEAL.value))
                    },
                    onDismiss = {},
                )
            }
        }

        typeInPieces("Find or create a project", "G", "arden")
        composeRule.onNodeWithText("Create project “Garden”").performClick()

        composeRule.runOnIdle { assertEquals(listOf("Garden"), created) }
    }
}
