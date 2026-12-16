package com.spectreos.social.ui

import com.spectreos.social.data.ConversationItem
import org.junit.Assert.assertEquals
import org.junit.Test

class InboxTest {
    private val direct = ConversationItem("a", "Ava", false, false, null, lastMessage = "Coffee later?")
    private val group = ConversationItem("b", "Book club", true, false, null, isPinned = true, markedUnread = true)
    private val archive = direct.copy(id = "c", isArchived = true, markedUnread = true)
    private val chats = listOf(direct, group, archive)
    private val drafts = mapOf("a" to ChatDraft("Meet tomorrow", "msg"), "b" to ChatDraft("Hi"))

    private fun ids(folder: InboxFolder, query: String = "", locks: Set<String> = emptySet()) =
        inboxRows(chats, folder, query, locks, drafts).map { it.id }

    @Test fun foldersKeepArchivesSeparateAndPinnedFirst() {
        assertEquals(listOf("b", "a"), ids(InboxFolder.All))
        for (folder in listOf(InboxFolder.Unread, InboxFolder.Pinned, InboxFolder.Groups)) {
            assertEquals(listOf("b"), ids(folder))
        }
        assertEquals(listOf("c"), ids(InboxFolder.Archive))
    }

    @Test fun searchUsesCurrentFolderAndTrimsInput() {
        assertEquals(listOf("a"), ids(InboxFolder.All, " COFFEE "))
        assertEquals(listOf("a"), ids(InboxFolder.Drafts, "tomorrow"))
        assertEquals(emptyList<String>(), ids(InboxFolder.Groups, "ava"))
    }

    @Test fun lockedPreviewsAndDraftsStayOutOfSearch() {
        val locks = setOf("a")
        assertEquals(emptyList<String>(), ids(InboxFolder.All, "coffee", locks))
        assertEquals(emptyList<String>(), ids(InboxFolder.All, "tomorrow", locks))
        assertEquals(listOf("b"), ids(InboxFolder.Drafts, "", locks))
        assertEquals(listOf("a"), ids(InboxFolder.All, "Ava", locks))
    }

    @Test fun clearingOneDraftPreservesOthersAndReplyMetadata() {
        val remaining = drafts.withDraft("b", ChatDraft())
        assertEquals(mapOf("a" to ChatDraft("Meet tomorrow", "msg")), remaining)
        assertEquals(2, drafts.size)
    }
}
