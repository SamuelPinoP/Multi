package com.example.multi.testutil

import com.example.multi.data.EventDatabase

fun EventDatabase.count(table: String): Int = query("SELECT COUNT(*) FROM $table", null).use {
    it.moveToFirst()
    it.getInt(0)
}

/** How many rows each table has that isn't empty, whatever they are about: all that the phone knows. */
fun EventDatabase.rows(): Map<String, Int> {
    val tables = query("SELECT name FROM sqlite_master WHERE type = 'table' AND name NOT LIKE 'sqlite_%'", null).use {
        generateSequence { if (it.moveToNext()) it.getString(0) else null }.toList()
    }
    return (tables - setOf("android_metadata", "room_master_table")).associateWith(::count).filterValues { it > 0 }
}
