package com.example.multi.ui.account

import com.example.multi.data.account.AccountStatus
import com.example.multi.data.sync.ApartItem
import com.example.multi.data.sync.FirstUpload
import com.example.multi.data.sync.ItemCounts
import com.example.multi.data.sync.SyncProblem
import com.example.multi.data.sync.SyncStatus

/**
 * What signing in to AI Multi leads to, on whatever page the person is on (#908).
 *
 * @property work how their account's work comes, or null once it's all here.
 * @property question what to ask them then, if the phone has work that isn't in their account.
 * @property news what to tell them about what they add to it.
 */
data class Arrival(val work: ComingWork? = null, val question: WorkQuestion? = null, val news: AddNews? = null)

/** How the account's work comes after signing in. */
enum class ComingWork { COMING, FAILED }

/** Whether the [items] that are only on this phone go to the account of the person with this [name] and [email]. */
data class WorkQuestion(val name: String?, val email: String?, val accountId: String?, val items: ItemCounts)

/** What the person hears once about what they add to their account, as the snackbar has it. */
sealed interface AddNews {
    val text: String

    /** Whether the AI Multi page has more to say about it. */
    val hasMore: Boolean

    /**
     * [count] items are in the account now.
     *
     * @property refused how many AI Multi couldn't take.
     * @property isAll whether the person has nothing else that is only on this phone.
     */
    data class Added(val count: Int, val refused: Int = 0, val isAll: Boolean = true) : AddNews {
        override val text: String
            get() {
                val added = "Added $count ${if (count == 1) "item" else "items"}."
                return when {
                    count == 0 -> "AI Multi couldn’t take ${if (refused == 1) "1 item" else "$refused items"}."
                    refused > 0 -> "$added AI Multi couldn’t take ${if (refused == 1) "1 other" else "$refused others"}."
                    isAll -> "$added This phone and the web now match."
                    else -> added
                }
            }
        override val hasMore: Boolean get() = refused > 0
    }

    /** It couldn't go up. Every later sync goes on with it. */
    data object Unfinished : AddNews {
        override val text = "Not everything is in your account yet. It’s safe on this phone, and goes there once it can."
        override val hasMore = true
    }
}

/** @param isAdding whether the person has added something to their account, and hasn't been told yet how that went. */
internal fun arrivalOf(account: AccountStatus?, sync: SyncStatus, accountId: String?, apart: List<ApartItem>, isAdding: Boolean): Arrival {
    if (account !is AccountStatus.Connected) return Arrival()
    val upload = sync.firstUpload
    return Arrival(
        work = when {
            // This AI Multi has nothing for the app, which the AI Multi page says.
            !sync.isArriving || sync.problem == SyncProblem.Unavailable -> null
            sync.problem != null -> ComingWork.FAILED
            else -> ComingWork.COMING
        },
        // Until the account's work is here, some of it may turn out to be there already.
        question = (upload as? FirstUpload.Offered)?.takeIf { account.canWrite && !sync.isArriving }
            ?.let { WorkQuestion(account.name, account.email, accountId, it.items) },
        news = when {
            sync.running -> null
            upload is FirstUpload.Done && sync.problem == null ->
                AddNews.Added(upload.added, upload.refused, isAll = apart.all { it.isOfAnotherAccount })
            upload is FirstUpload.Started && sync.problem != null && isAdding -> AddNews.Unfinished
            else -> null
        },
    )
}
