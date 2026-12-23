package com.example.multi.testutil

import com.example.multi.data.attachments.FileJobs
import com.example.multi.data.attachments.FilesWait

/** What the app asked Android to wait for before it goes on with the files, in order. Null is for nothing any more. */
class FakeFileJobs : FileJobs {

    val asked = mutableListOf<FilesWait?>()

    /** What Android waits for now. */
    val waitsFor: FilesWait? get() = asked.lastOrNull()

    override fun set(wait: FilesWait?) {
        asked += wait
    }
}
