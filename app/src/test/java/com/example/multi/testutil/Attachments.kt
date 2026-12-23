package com.example.multi.testutil

import com.example.multi.data.EventDatabase
import com.example.multi.data.attachments.AttachedFiles
import com.example.multi.data.attachments.AttachmentEntity
import com.example.multi.data.newUuid

/** Puts a file of these [bytes] on the task or note [itemUuid], in the storage and the database, and returns its uuid. */
suspend fun EventDatabase.attach(
    files: AttachedFiles,
    kind: String,
    itemUuid: String,
    name: String = "roses.jpg",
    bytes: ByteArray = name.toByteArray(),
    attached: Boolean = false,
): String {
    val uuid = newUuid()
    files.start(uuid).writeBytes(bytes)
    val file = AttachmentEntity(
        uuid = uuid, kind = kind, itemUuid = itemUuid, position = attachmentDao().getFilesOf(kind, itemUuid).size, name = name,
        type = "image/jpeg", size = bytes.size.toLong(), checksum = FakeMailbox.checksum(bytes), attached = attached,
    )
    attachmentDao().save(listOf(file))
    files.finish(uuid)
    return uuid
}
