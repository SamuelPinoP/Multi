package com.example.multi.data.chats

import com.example.multi.data.attachments.Attachment
import com.example.multi.data.attachments.FileState
import com.example.multi.data.attachments.MissingReason
import java.io.File

/**
 * What the phone has of the chats' files (#859), each by its ID.
 *
 * @property here the files on this phone, or null before the app has looked.
 * @property going how much of the ones that the person is sending has gone, from 0 to 1.
 * @property coming how much of the ones that are on their way here has come, or null before the first byte.
 * @property missing why others didn't come.
 */
data class ChatFileStates(
    val here: Map<String, File>? = null,
    val going: Map<String, Float> = emptyMap(),
    val coming: Map<String, Float?> = emptyMap(),
    val missing: Map<String, MissingReason> = emptyMap(),
) {
    /** A message's [file] as its page shows it, like the ones on tasks and notes. */
    fun of(file: ChatFile): Attachment {
        val stored = here?.get(file.id)
        return when {
            here == null -> file.toAttachment(FileState.Unknown)
            stored != null -> file.toAttachment(FileState.Here(sending = going[file.id]), stored)
            file.id in coming -> file.toAttachment(FileState.Coming(coming[file.id]))
            missing[file.id] == MissingReason.Gone ->
                file.toAttachment(FileState.Missing(MissingReason.Gone)).copy(problem = "AI Multi doesn’t have this file any more")
            else -> file.toAttachment(FileState.Missing(missing[file.id]))
        }
    }
}

internal fun ChatFile.toAttachment(state: FileState, file: File? = null) = Attachment(id, name, type, size, state, file)
