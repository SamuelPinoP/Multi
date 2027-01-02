package com.example.multi.testutil

import com.example.multi.data.TasksRepository
import com.example.multi.data.chats.ProjectChats
import com.example.multi.data.sync.AiMultiSync
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.onStart

/** What reads the phone's database, which can't be opened while it [fails] (#1018). */
fun <T> Flow<T>.failingWhile(fails: () -> Boolean): Flow<T> =
    onStart { if (fails()) throw IllegalStateException("unable to open database file") }

/** [sync] on a phone whose database can't be opened while it [fails] (#1018). */
class UnreadableSync(sync: AiMultiSync, fails: () -> Boolean) : AiMultiSync by sync {
    override val status = sync.status.failingWhile(fails)
    override val accountId = sync.accountId.failingWhile(fails)
    override val apart = sync.apart.failingWhile(fails)
}

/** [tasks] on a phone whose database can't be opened while it [fails] (#1018). */
class UnreadableTasks(private val tasks: TasksRepository, private val fails: () -> Boolean) : TasksRepository by tasks {
    override fun observeTasks() = tasks.observeTasks().failingWhile(fails)
    override fun observeProjects() = tasks.observeProjects().failingWhile(fails)
    override fun observeLabels() = tasks.observeLabels().failingWhile(fails)
    override fun observeTrash() = tasks.observeTrash().failingWhile(fails)
}

/** [chats] on a phone whose database can't be opened while it [fails] (#1018). */
class UnreadableChats(private val chats: ProjectChats, private val fails: () -> Boolean) : ProjectChats by chats {
    override fun observeChats() = chats.observeChats().failingWhile(fails)
    override fun observeProjectsWithChat() = chats.observeProjectsWithChat().failingWhile(fails)
    override fun observeChat(projectId: String) = chats.observeChat(projectId).failingWhile(fails)
    override fun observeMessages(projectId: String) = chats.observeMessages(projectId).failingWhile(fails)
}
