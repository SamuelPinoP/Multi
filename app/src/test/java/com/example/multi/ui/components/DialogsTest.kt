package com.example.multi.ui.components

import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.File

/** Everything that opens over a page is one of Multi's own sheets and dialogs, which blur and shade it as the web does (#972). */
class DialogsTest {

    @Test
    fun onlyMultisOwnSheetAndDialogs_useMaterialsAndComposes() {
        val theirs = Regex("""\b(AlertDialog|BasicAlertDialog|DatePickerDialog|Dialog|ModalBottomSheet)\(""")
        val users = File("src/main/java").walk().filter { it.extension == "kt" && theirs.containsMatchIn(it.readText()) }
        assertEquals(
            "Use MultiAlertDialog, MultiDatePickerDialog, MultiDialog or MultiSheet: the page looks different behind the others",
            listOf("MultiDialogs.kt", "MultiSheet.kt"),
            users.map { it.name }.sorted().toList(),
        )
    }
}
