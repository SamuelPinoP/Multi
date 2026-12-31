package com.example.multi.data.sync

import com.example.multi.data.lostText

/*
 * How an item that changed on both sides comes together (#741). Both sides are
 * compared with the copy they last had in common, field by field:
 *
 * - A field that changed on one side only keeps that change, so a new title
 *   from the phone and a new due date from AI Multi are both kept.
 * - A field that changed on both sides keeps the later change. When that field
 *   is a note's text, the other text becomes a note of its own.
 * - A task's labels keep what each side added and took away.
 * - An item that was deleted on one side and changed on the other comes back.
 *   Labels and projects have no trash to come back from, so they stay deleted.
 */

/**
 * An item as one side has it now, and when that side last changed it.
 *
 * @property notTaken the fields that the other side doesn't take from this one, though it says its own.
 */
internal class Side(val fields: Fields, val deleted: Boolean, val changedAt: Long, val notTaken: Set<String> = emptySet())

/**
 * What a merge came to.
 *
 * @property fields the item's fields for the phone, with the ones only AI Multi has.
 * @property unsent whether AI Multi doesn't have all of it yet.
 * @property lostText the text of a note that lost to the other side's, or null when none was lost.
 */
internal class Merged(val fields: Fields, val deleted: Boolean, val unsent: Boolean, val lostText: String?)

/**
 * The fields of [phone] that AI Multi doesn't have, given its [copy] of the
 * item: every field when it has none.
 */
internal fun SyncKind.changes(copy: ItemCopy?, phone: Fields): Fields {
    if (copy == null) return phone
    return groups.filter { it.first() in phone && !isUnchanged(it, copy.fields, phone) }.flatten().associateWith { phone[it] }
}

/**
 * Merges what the phone and AI Multi each made of an item since [copy], the
 * item as AI Multi last had it. [sent] is what the phone sent and never heard
 * back about: where AI Multi has exactly that, it is the phone's own change
 * that arrived, and not someone else's.
 */
internal fun SyncKind.merge(copy: ItemCopy?, sent: ItemCopy?, phone: Side, server: Side): Merged {
    val base = base(copy, sent, server)
    val fields = server.fields.toMutableMap()
    var changedByPhone = false
    var changedByServer = false
    var unsent = false
    var lostText: String? = null

    for (group in groups) {
        val field = group.first()
        val serverChanged = base == null || !same(group, base.fields, server.fields)
        if (field !in phone.fields) {
            changedByServer = changedByServer || serverChanged
            continue
        }
        val fromPhone = group.associateWith { phone.fields[it] }
        // What is the same to a person stays on the phone as it is.
        if (field !in server.fields || same(group, phone.fields, server.fields)) {
            fields += fromPhone
            continue
        }
        // Without a copy, what differs is the phone's change, unless it's only the capitals that opening a note once added.
        val phoneChanged = !isUnchanged(group, base?.fields ?: server.fields, phone.fields)
        // What AI Multi doesn't take stays on the phone, and is no change to the item.
        val isTaken = field !in phone.notTaken
        changedByPhone = changedByPhone || (phoneChanged && isTaken)
        changedByServer = changedByServer || serverChanged
        when {
            !phoneChanged -> Unit
            !serverChanged -> fields += fromPhone
            field == LABEL_IDS -> {
                val before = base?.fields?.ids(LABEL_IDS).orEmpty()
                val onPhone = phone.fields.ids(LABEL_IDS)
                fields[LABEL_IDS] = server.fields.ids(LABEL_IDS) + (onPhone - before) - (before - onPhone)
            }
            else -> {
                val phoneWins = phone.changedAt > server.changedAt
                if (phoneWins) fields += fromPhone
                if (field == CONTENT) {
                    lostText = lostText((if (phoneWins) server else phone).fields.text(CONTENT), winner = fields.text(CONTENT))
                }
            }
        }
        if (isTaken && !same(group, fields, server.fields)) unsent = true
    }

    val deleted = when {
        phone.deleted == server.deleted -> phone.deleted
        !hasTrash -> true
        base == null -> false
        // The phone deleted it, or took it out of the trash.
        phone.deleted != base.deleted -> phone.deleted && !changedByServer
        else -> server.deleted && !changedByPhone
    }
    return Merged(fields, deleted, unsent = unsent || deleted != server.deleted, lostText)
}

/** What both sides last had in common, or null when nobody knows. */
private fun SyncKind.base(copy: ItemCopy?, sent: ItemCopy?, server: Side): ItemCopy? = when {
    sent == null -> copy
    // AI Multi can only have a new item from what the phone sent.
    copy == null -> sent
    else -> ItemCopy(
        fields = copy.fields + groups.filter { it.first() in sent.fields && same(it, sent.fields, server.fields) }
            .flatten().associateWith { sent.fields[it] },
        deleted = if (sent.deleted == server.deleted) sent.deleted else copy.deleted,
    )
}
