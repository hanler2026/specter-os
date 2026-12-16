package com.spectreos.social.ui

import com.spectreos.social.data.ConversationItem

data class ChatDraft(val text: String = "", val replyId: String? = null, val scheduledAt: String? = null)

fun Map<String, ChatDraft>.withDraft(id: String, draft: ChatDraft) =
    if (draft == ChatDraft()) this - id else this + (id to draft)

enum class InboxFolder(val label: String) {
    All("All"), Unread("Unread"), Pinned("Pinned"), Groups("Groups"), Drafts("Drafts"), Archive("Archived")
}

fun inboxRows(
    chats: List<ConversationItem>,
    folder: InboxFolder,
    query: String,
    locked: Set<String>,
    drafts: Map<String, ChatDraft>
): List<ConversationItem> {
    val term = query.trim()
    return chats.filter { chat ->
        val visible = chat.id !in locked
        val inFolder = when (folder) {
            InboxFolder.All, InboxFolder.Archive -> true
            InboxFolder.Unread -> chat.markedUnread
            InboxFolder.Pinned -> chat.isPinned
            InboxFolder.Groups -> chat.isGroup
            InboxFolder.Drafts -> visible && !drafts[chat.id]?.text.isNullOrBlank()
        }
        chat.isArchived == (folder == InboxFolder.Archive) && inFolder &&
            (term.isEmpty() || chat.title.contains(term, ignoreCase = true) ||
                (visible && (chat.lastMessage.contains(term, ignoreCase = true) ||
                    drafts[chat.id]?.text?.contains(term, ignoreCase = true) == true)))
    }.sortedByDescending { it.isPinned }
}
