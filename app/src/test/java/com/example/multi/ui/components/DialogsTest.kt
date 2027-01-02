package com.example.multi.ui.components

import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.File

/**
 * Everything that opens over a page is one of Multi's own sheets, dialogs, menus and messages: they look like AI Multi's (#915),
 * and the sheets and dialogs blur and shade the page as the web does (#972).
 */
class DialogsTest {

    @Test
    fun onlyMultisOwnSheetDialogsAndMenus_useMaterialsAndComposes() = assertOnlyIn(
        files = listOf("MultiDialogs.kt", "MultiMenu.kt", "MultiSheet.kt"),
        parts = "AlertDialog|BasicAlertDialog|DatePickerDialog|Dialog|ModalBottomSheet|Popup|DropdownMenu|DropdownMenuItem",
        insteadUse = "MultiDialog, TitledDialog, QuestionDialog, CalendarDialog, MultiMenu or MultiSheet",
    )

    /** Android's own message goes only over a page of Android's settings, where the app can't show one. */
    @Test
    fun onlyTheMessageOverAndroidsSettings_isntMultisOwn() = assertOnlyIn(
        files = listOf("AlarmPermission.kt"),
        parts = "Snackbar|SnackbarHost|SnackbarHostState|showSnackbar|Toast|makeText",
        insteadUse = "Messages and a MessageHost",
    )

    @Test
    fun nothingUsesMaterialsSwitch() = assertOnlyIn(files = emptyList(), parts = "Switch", insteadUse = "SwitchRow or SwitchTrack")

    private fun assertOnlyIn(files: List<String>, parts: String, insteadUse: String) {
        val theirs = Regex("""\b($parts)\(""")
        val users = File("src/main/java").walk().filter { it.extension == "kt" && theirs.containsMatchIn(it.readText()) }
        assertEquals("Use $insteadUse", files, users.map { it.name }.sorted().toList())
    }
}
