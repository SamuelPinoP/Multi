package com.example.multi.testutil

import com.example.multi.data.sync.ApartDetails
import com.example.multi.data.sync.ApartWork

/** An [ApartWork] with what the test puts in [details], by item. */
class FakeApartWork : ApartWork {

    val details = mutableMapOf<String, ApartDetails>()

    /** What was deleted, in order. */
    val deleted = mutableListOf<List<String>>()

    /** Runs before anything is read or deleted. */
    var before: () -> Unit = {}

    override suspend fun read(uuid: String): ApartDetails? {
        before()
        return details[uuid]
    }

    override suspend fun delete(uuids: List<String>) {
        before()
        deleted += uuids
    }
}
