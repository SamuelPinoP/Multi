package com.example.multi.testutil

import android.database.Cursor
import com.example.multi.data.EventDatabase

/**
 * The [columns] of row [id] in [table], as SQLite has them, whether the row is
 * in use, in the trash or a tombstone: the DAOs read only the first two.
 * Integers come back as Long, so booleans as 0L or 1L.
 */
fun EventDatabase.row(table: String, id: Long, vararg columns: String): Map<String, Any?> =
    query("SELECT ${columns.joinToString { "`$it`" }} FROM `$table` WHERE id = ?", arrayOf(id)).use { cursor ->
        check(cursor.moveToFirst()) { "No row $id in $table" }
        columns.indices.associate { i ->
            columns[i] to when (cursor.getType(i)) {
                Cursor.FIELD_TYPE_NULL -> null
                Cursor.FIELD_TYPE_INTEGER -> cursor.getLong(i)
                else -> cursor.getString(i)
            }
        }
    }
