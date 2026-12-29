package com.example.multi.data

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import org.json.JSONException
import org.json.JSONObject

/**
 * What is typed in a box that doesn't save as you type, kept on the phone
 * until the box is saved, cancelled or discarded (#757), so turning the phone,
 * switching apps, closing Multi or restarting the phone loses nothing.
 *
 * A box is named after what it edits, such as `event:new` or `event:7`, and its
 * draft is its fields by name. The store also keeps which box is open on each
 * screen, so that the screen opens it again. What is left for over 7 days
 * without a change is dropped, as AI Multi does on the web.
 */
interface DraftStore {

    /** What was typed in [box], field by field, or null if nothing was, or nothing in the last 7 days. */
    fun draft(box: String): Map<String, String>?

    /** Keeps [fields] as what was typed in [box], in place of what was kept before. No fields drop its draft. */
    fun keep(box: String, fields: Map<String, String>)

    /** Drops what was typed in [box]. */
    fun drop(box: String)

    /** The box that was open on [screen] when the person last left it, or null. */
    fun openBox(screen: String): String?

    /** Keeps [box] as the one open on [screen], or that none is when it's null. */
    fun setOpenBox(screen: String, box: String?)

    /** Drops every draft and open box but the ones that [stays] says yes to. */
    fun dropAllBut(stays: (box: String) -> Boolean)

    companion object {
        /** What is left this long without a change is dropped, as AI Multi drops kept text. */
        const val MAX_AGE_MS = 7 * 24 * 60 * 60 * 1000L
    }
}

/**
 * [DraftStore] in a private SharedPreferences file, which Android writes to the
 * phone's storage in the background, and before the app stops. Each entry
 * keeps when it last changed. Its first use drops the entries that are too old
 * or can't be read, and those found later are dropped when they're read.
 *
 * @param name the file's name: tests use their own.
 * @param now the time in epoch milliseconds, a fixed clock in tests.
 */
class SharedDraftStore(
    context: Context,
    name: String = FILE,
    private val now: () -> Long = System::currentTimeMillis,
) : DraftStore {

    private val file: SharedPreferences = context.getSharedPreferences(name, Context.MODE_PRIVATE)

    @Volatile
    private var oldDropped = false

    override fun draft(box: String): Map<String, String>? = read(DRAFT + box)?.optJSONObject(FIELDS)?.let { fields ->
        fields.keys().asSequence().associateWith { fields.optString(it) }
    }

    override fun keep(box: String, fields: Map<String, String>) {
        if (fields.isEmpty()) return drop(box)
        if (draft(box) == fields) return // Nothing changed, so it isn't touched.
        write(DRAFT + box, JSONObject().put(FIELDS, JSONObject(fields)))
    }

    override fun drop(box: String) {
        if (file.contains(DRAFT + box)) file.edit { remove(DRAFT + box) }
    }

    override fun openBox(screen: String): String? = read(OPEN + screen)?.optString(BOX)?.takeIf { it.isNotEmpty() }

    override fun setOpenBox(screen: String, box: String?) {
        when {
            box == null -> file.edit { remove(OPEN + screen) }
            openBox(screen) != box -> write(OPEN + screen, JSONObject().put(BOX, box))
        }
    }

    override fun dropAllBut(stays: (box: String) -> Boolean) {
        val leaving = file.all.filter { (key, value) ->
            when {
                key.startsWith(DRAFT) -> !stays(key.removePrefix(DRAFT))
                key.startsWith(OPEN) -> decode(value as? String)?.optString(BOX)?.let(stays) != true
                else -> false
            }
        }
        if (leaving.isNotEmpty()) file.edit { leaving.keys.forEach(::remove) }
    }

    private fun write(key: String, value: JSONObject) {
        file.edit { putString(key, value.put(CHANGED, now()).toString()) }
    }

    /** The entry at [key], or null if there is none. One that is too old or can't be read is dropped. */
    private fun read(key: String): JSONObject? {
        dropOldOnce()
        val value = file.getString(key, null) ?: return null
        return decode(value) ?: null.also { file.edit { remove(key) } }
    }

    private fun dropOldOnce() {
        if (oldDropped) return
        oldDropped = true
        val old = file.all.filter { (key, value) -> (key.startsWith(DRAFT) || key.startsWith(OPEN)) && decode(value as? String) == null }
        if (old.isNotEmpty()) file.edit { old.keys.forEach(::remove) }
    }

    /** What [value] keeps, or null if it can't be read or is too old. */
    private fun decode(value: String?): JSONObject? {
        val entry = try {
            JSONObject(value ?: return null)
        } catch (e: JSONException) {
            return null
        }
        val changed = entry.optLong(CHANGED, -1)
        return entry.takeIf { changed >= 0 && now() - changed <= DraftStore.MAX_AGE_MS }
    }

    private companion object {
        const val FILE = "drafts"
        const val DRAFT = "draft:"
        const val OPEN = "open:"
        const val FIELDS = "fields"
        const val BOX = "box"
        const val CHANGED = "changed"
    }
}
