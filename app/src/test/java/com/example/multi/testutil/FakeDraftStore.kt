package com.example.multi.testutil

import com.example.multi.data.DraftStore

/** In-memory [DraftStore] for unit tests. Its maps are what is kept: drafts by box, and open boxes by screen. */
class FakeDraftStore : DraftStore {

    val drafts = mutableMapOf<String, Map<String, String>>()
    val openBoxes = mutableMapOf<String, String>()

    override fun draft(box: String): Map<String, String>? = drafts[box]

    override fun keep(box: String, fields: Map<String, String>) {
        if (fields.isEmpty()) drafts.remove(box) else drafts[box] = fields
    }

    override fun drop(box: String) {
        drafts.remove(box)
    }

    override fun openBox(screen: String): String? = openBoxes[screen]

    override fun setOpenBox(screen: String, box: String?) {
        if (box == null) openBoxes.remove(screen) else openBoxes[screen] = box
    }

    override fun dropAllBut(stays: (box: String) -> Boolean) {
        drafts.keys.retainAll(stays)
        openBoxes.values.retainAll(stays)
    }
}
