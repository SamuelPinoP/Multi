package com.example.multi.ui.attachments

import com.example.multi.data.attachments.Attachment
import com.example.multi.data.attachments.FileState
import com.example.multi.data.attachments.MissingReason
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** What the app says about attached files (#865). */
class AttachmentWordsTest {

    private fun file(state: FileState = FileState.Here(), name: String = "roses.jpg", type: String = "image/jpeg", problem: String? = null) =
        Attachment("1", name, type, size = 512, state, problem = problem)

    @Test
    fun aFileThatIsHere_saysWhatItIs() {
        assertEquals("JPG image · 512 B", file().about())
        assertNull(file().news())
        assertEquals("roses.jpg, JPG image · 512 B", file().spoken())
    }

    @Test
    fun aFileThatIsnt_saysWhy_andWhatATapDoes() {
        val words = mapOf(
            FileState.Adding(0.5f) to "Adding…",
            FileState.Coming(null) to "Getting it…",
            FileState.Removed to "Removed from this phone. Tap to get it again",
            FileState.Missing(null) to "Not on this phone yet. Tap to get it",
            FileState.Missing(MissingReason.Waiting) to "Waiting for a device that has this file",
            FileState.Missing(MissingReason.Gone) to "This file is gone: no device has it any more",
            FileState.Missing(MissingReason.OnWifi) to "Downloads on Wi-Fi. Tap to get it now",
            FileState.Missing(MissingReason.PhoneFull) to "This phone is almost full. Tap to try again",
            FileState.Missing(MissingReason.Failed) to "Couldn't get it. Tap to try again",
            FileState.Missing(MissingReason.NotConnected) to "Not on this phone. Connect to AI Multi to get it",
        )
        for ((state, said) in words) assertEquals(said, file(state).news())
        assertNull("Nobody knows for a moment", file(FileState.Unknown).news())
        assertEquals("roses.jpg, JPG image · 512 B, Getting it…", file(FileState.Coming(0.5f)).spoken())
    }

    @Test
    fun aFileThatOtherDevicesNeed_saysHowThatGoes() {
        assertEquals("Sending…", file(FileState.Here(sending = 0.2f)).news())
        assertEquals("Stays on this phone until there's room in the cloud for it", file(FileState.Here(waitsForRoom = true)).news())
        assertEquals("Its folder is full.", file(FileState.Here(sending = 0.2f), problem = "Its folder is full.").news())
    }

    @Test
    fun theRefusals_areOneMessage() {
        assertNull(refusalMessage(emptyList()))
        assertEquals("“a.exe” can't be attached.", refusalMessage(listOf("“a.exe” can't be attached.")))
        assertEquals("No a. 2 more couldn't be attached either.", refusalMessage(listOf("No a.", "No b.", "No c.")))
    }

    @Test
    fun aNoteWithOnlyFiles_isCalledAfterTheFirst() {
        val photo = file(name = "1000001.jpg")
        val video = file(name = "1000002.mp4", type = "video/mp4")
        val contract = file(name = "Rent contract.pdf", type = "application/pdf")
        assertEquals("Photo", titleOf(listOf(photo, contract)))
        assertEquals("Video", titleOf(listOf(video, photo)))
        // Without the end of its name: a note's title gets a capital after every period, so ".pdf" would be ".Pdf".
        assertEquals("Rent contract", titleOf(listOf(contract, photo)))
        assertEquals("Minutes 3.5", titleOf(listOf(contract.copy(name = "Minutes 3.5.docx"))))
        assertEquals("README", titleOf(listOf(contract.copy(name = "README"))))
        assertEquals(".pdf", titleOf(listOf(contract.copy(name = ".pdf"))))
        assertNull(titleOf(emptyList()))
        assertEquals(listOf("1 file", "20 files"), listOf(filesCount(1), filesCount(20)))
    }
}
