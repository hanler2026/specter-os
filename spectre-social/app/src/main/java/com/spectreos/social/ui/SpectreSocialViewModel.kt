package com.spectreos.social.ui

import android.app.Application
import android.content.ContentValues
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.spectreos.social.data.AppPrefs
import com.spectreos.social.data.AppUpdateInfo
import com.spectreos.social.data.ChatMessage
import com.spectreos.social.data.ConversationItem
import com.spectreos.social.data.LocalMediaEntry
import com.spectreos.social.data.MomentCommentItem
import com.spectreos.social.data.MomentItem
import com.spectreos.social.data.MomentEngagementItem
import com.spectreos.social.data.MessageAttachment
import com.spectreos.social.data.NotificationItem
import com.spectreos.social.data.PresenceInfo
import com.spectreos.social.data.SpectreCloudRepository
import com.spectreos.social.data.SpectreNotifier
import com.spectreos.social.data.SpectreRealtimeChat
import com.spectreos.social.data.SpectreUpdater
import com.spectreos.social.data.SupportMessageItem
import com.spectreos.social.data.UserProfile
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.File
import java.time.Instant

data class ActiveGhostMedia(
    val message: ChatMessage,
    val tempFile: File,
    val mimeType: String
)

data class SocialUiState(
    val signedIn: Boolean = false,
    val loading: Boolean = false,
    val drafts: Map<String, ChatDraft> = emptyMap(),
    val supportDraft: String = "",
    val supportSending: Boolean = false,
    val supportLoading: Boolean = false,
    val supportError: String? = null,
    val sendingMessage: Boolean = false,
    val statusMessage: String = "",
    val profile: UserProfile? = null,
    val conversations: List<ConversationItem> = emptyList(),
    val activeConversation: ConversationItem? = null,
    val messages: List<ChatMessage> = emptyList(),
    val moments: List<MomentItem> = emptyList(),
    val searchResults: List<UserProfile> = emptyList(),
    val connections: List<UserProfile> = emptyList(),
    val connectionRequests: List<UserProfile> = emptyList(),
    val blockedUsers: List<UserProfile> = emptyList(),
    val disappearingSeconds: Int? = null,
    val presenceVisible: Boolean = true,
    val readReceiptsVisible: Boolean = true,
    val momentEngagementId: String? = null,
    val momentEngagement: List<MomentEngagementItem> = emptyList(),
    val loadingMomentEngagement: Boolean = false,
    val momentCommentsTarget: MomentItem? = null,
    val momentComments: List<MomentCommentItem> = emptyList(),
    val loadingMomentComments: Boolean = false,
    val peerPresence: PresenceInfo? = null,
    val peerTyping: Boolean = false,
    val peerLastReadAt: String? = null,
    val downloadingMessageId: String? = null,
    val activeGhostMedia: ActiveGhostMedia? = null,
    val updateInfo: AppUpdateInfo? = null,
    val checkingUpdate: Boolean = false,
    val updateDownloadProgress: Int? = null,
    val usernameAvailability: Boolean? = null,
    val checkingUsername: Boolean = false,
    val notifications: List<NotificationItem> = emptyList(),
    val uploadingMoment: Boolean = false,
    val lockedConversationIds: Set<String> = emptySet(),
    val hasChatLockPin: Boolean = false,
    val activeChatTheme: String = "obsidian",
    val hasSeenWelcome: Boolean = true,
    val supportMessages: List<SupportMessageItem> = emptyList(),
    val availableUpdateVersion: String? = null,
    val appPrefs: AppPrefs = AppPrefs(),
    val localMediaFiles: List<LocalMediaEntry> = emptyList()
)

class SpectreSocialViewModel(app: Application) : AndroidViewModel(app) {
    private val repo = SpectreCloudRepository(app.applicationContext)
    private val updater = SpectreUpdater(app.applicationContext)
    private val notifier = SpectreNotifier(app.applicationContext)
    private val _state = MutableStateFlow(
        SocialUiState(
            signedIn = repo.isSignedIn(),
            profile = repo.cachedProfile(),
            conversations = repo.cachedConversations(),
            moments = repo.cachedMoments(),
            connections = repo.cachedConnections(),
            connectionRequests = repo.cachedConnectionRequests(),
            presenceVisible = repo.cachedProfile()?.showActivity ?: true,
            readReceiptsVisible = repo.cachedProfile()?.showReadReceipts ?: true,
            lockedConversationIds = repo.lockedConversationIds(),
            hasChatLockPin = repo.hasChatLockPin(),
            hasSeenWelcome = repo.hasSeenWelcome(),
            appPrefs = repo.loadAppPrefs()
        )
    )
    val state: StateFlow<SocialUiState> = _state.asStateFlow()
    private var supportJob: Job? = null
    private var refreshJob: Job? = null
    private var searchJob: Job? = null
    private var usernameCheckJob: Job? = null
    private var peerTypingJob: Job? = null
    private var realtimeSubscription: SpectreRealtimeChat? = null
    private var presenceJob: Job? = null
    private var peerPresenceJob: Job? = null
    private var chatAutoSyncJob: Job? = null

    init {
        updater.cleanupInstalledUpdates()
        viewModelScope.launch {
            updater.checkForUpdates().onSuccess { info ->
                if (info.hasUpdate) _state.value = _state.value.copy(availableUpdateVersion = info.latestVersion)
            }
        }
        if (repo.isSignedIn()) {
            refreshAll()
            startPresenceHeartbeat()
        }
    }

    fun markWelcomeSeen() {
        repo.markWelcomeSeen()
        _state.value = _state.value.copy(hasSeenWelcome = true)
    }

    fun sendPasswordReset(identifier: String, onDone: (Boolean, String) -> Unit) {
        viewModelScope.launch {
            val res = repo.sendPasswordReset(identifier)
            res.onSuccess {
                onDone(true, "Password reset link sent. Check your email inbox.")
            }.onFailure { err ->
                onDone(false, err.message ?: "Could not send password reset email.")
            }
        }
    }

    fun signIn(email: String, password: String) {
        viewModelScope.launch {
            _state.value = _state.value.copy(loading = true, statusMessage = "")
            val res = repo.signIn(email, password)
            res.onSuccess { prof ->
                _state.value = _state.value.copy(
                    signedIn = true, loading = false, profile = prof, statusMessage = "",
                    lockedConversationIds = repo.lockedConversationIds(), hasChatLockPin = repo.hasChatLockPin(),
                    appPrefs = repo.loadAppPrefs()
                )
                refreshAll()
                startPresenceHeartbeat()
            }.onFailure { err ->
                _state.value = _state.value.copy(loading = false, statusMessage = err.message ?: "Sign-in failed")
            }
        }
    }

    fun checkUsernameAvailability(username: String) {
        usernameCheckJob?.cancel()
        val clean = username.trim().removePrefix("@").lowercase()
        val valid = Regex("^[a-z0-9][a-z0-9._]{1,22}[a-z0-9]$").matches(clean) && listOf("..", "._", "_.").none(clean::contains)
        if (!valid) {
            _state.value = _state.value.copy(usernameAvailability = null, checkingUsername = false)
            return
        }
        _state.value = _state.value.copy(checkingUsername = true, usernameAvailability = null)
        usernameCheckJob = viewModelScope.launch {
            delay(300)
            val res = repo.checkUsernameAvailable(clean)
            _state.value = _state.value.copy(
                checkingUsername = false,
                usernameAvailability = res.getOrNull()
            )
        }
    }

    fun signUp(email: String, password: String, username: String, displayName: String) {
        viewModelScope.launch {
            _state.value = _state.value.copy(loading = true, statusMessage = "")
            val res = repo.signUp(email, password, username, displayName)
            res.onSuccess { prof ->
                _state.value = _state.value.copy(
                    signedIn = true, loading = false, profile = prof, statusMessage = "",
                    lockedConversationIds = repo.lockedConversationIds(), hasChatLockPin = repo.hasChatLockPin(),
                    appPrefs = repo.loadAppPrefs()
                )
                refreshAll()
                startPresenceHeartbeat()
            }.onFailure { err ->
                _state.value = _state.value.copy(loading = false, statusMessage = err.message ?: "Sign-up failed")
            }
        }
    }

    fun signOut() {
        viewModelScope.coroutineContext.cancelChildren()
        presenceJob?.cancel()
        peerPresenceJob?.cancel()
        peerTypingJob?.cancel()
        realtimeSubscription?.close()
        realtimeSubscription = null
        repo.signOut()
        _state.value = SocialUiState(signedIn = false)
    }

    private fun startPresenceHeartbeat() {
        presenceJob?.cancel()
        presenceJob = viewModelScope.launch {
            while (_state.value.signedIn) {
                val result = repo.updatePresence(null)
                result.onSuccess { visible -> _state.value = _state.value.copy(presenceVisible = visible) }
                delay(45_000)
            }
        }
    }

    fun setPresenceVisible(visible: Boolean) {
        _state.value = _state.value.copy(loading = true, statusMessage = "")
        viewModelScope.launch {
            val result = repo.updatePresence(visible)
            _state.value = _state.value.copy(
                loading = false,
                presenceVisible = result.getOrDefault(_state.value.presenceVisible),
                statusMessage = result.exceptionOrNull()?.message ?: "Activity visibility updated."
            )
        }
    }

    fun refreshAll() {
        refreshJob?.cancel()
        refreshJob = viewModelScope.launch {
            val prof = repo.fetchMyProfile()
            val convs = repo.fetchConversations()
            val moments = repo.fetchMoments()
            val connections = repo.fetchConnections()
            val requests = repo.fetchConnectionRequests()
            val failure = prof.exceptionOrNull() ?: convs.exceptionOrNull() ?: moments.exceptionOrNull()
                ?: connections.exceptionOrNull() ?: requests.exceptionOrNull()
            val haveSavedData = _state.value.profile != null || _state.value.conversations.isNotEmpty() || _state.value.moments.isNotEmpty() || _state.value.connections.isNotEmpty()
            val oldMessage = _state.value.statusMessage
            _state.value = _state.value.copy(
                profile = prof.getOrNull() ?: _state.value.profile,
                conversations = convs.getOrNull() ?: _state.value.conversations,
                moments = moments.getOrNull() ?: _state.value.moments,
                connections = connections.getOrNull() ?: _state.value.connections,
                connectionRequests = requests.getOrNull() ?: _state.value.connectionRequests,
                presenceVisible = prof.getOrNull()?.showActivity ?: _state.value.presenceVisible,
                readReceiptsVisible = prof.getOrNull()?.showReadReceipts ?: _state.value.readReceiptsVisible,
                statusMessage = when {
                    failure == null -> if (oldMessage.startsWith("Offline") || oldMessage.startsWith("Could not load")) "" else oldMessage
                    haveSavedData -> "Offline — showing saved Spectre Social data."
                    else -> failure.message ?: "Could not load your Spectre Social data."
                }
            )
        }
    }

    fun searchUsers(query: String) {
        searchJob?.cancel()
        if (query.trim().removePrefix("@").isBlank()) {
            _state.value = _state.value.copy(searchResults = emptyList(), loading = false, statusMessage = "")
            return
        }
        _state.value = _state.value.copy(searchResults = emptyList(), loading = true, statusMessage = "")
        searchJob = viewModelScope.launch {
            delay(280)
            val res = repo.searchByUsername(query)
            _state.value = _state.value.copy(
                loading = false,
                searchResults = res.getOrDefault(emptyList()),
                statusMessage = res.exceptionOrNull()?.message ?: _state.value.statusMessage
            )
        }
    }

    fun startChatWith(peer: UserProfile, privateMode: Boolean, onOpen: (ConversationItem) -> Unit) {
        viewModelScope.launch {
            val res = repo.startDirectChat(peer, privateMode)
            res.onSuccess { conv ->
                onOpen(conv)
                refreshAll()
            }.onFailure { err ->
                _state.value = _state.value.copy(statusMessage = err.message ?: "Could not open chat")
            }
        }
    }

    fun requestConnection(peer: UserProfile) {
        viewModelScope.launch {
            val result = repo.requestConnection(peer)
            if (result.isSuccess) {
                val connectionState = result.getOrDefault("outgoing")
                _state.value = _state.value.copy(
                    searchResults = _state.value.searchResults.map { if (it.id == peer.id) it.copy(connectionState = connectionState) else it },
                    statusMessage = if (connectionState == "connected") "You are connected with @${peer.username}." else "Connection request sent to @${peer.username}."
                )
                refreshAll()
            } else _state.value = _state.value.copy(statusMessage = result.exceptionOrNull()?.message ?: "Could not connect")
        }
    }

    fun respondConnection(peer: UserProfile, accept: Boolean) {
        viewModelScope.launch {
            val result = repo.respondConnection(peer, accept)
            _state.value = _state.value.copy(
                searchResults = _state.value.searchResults.map {
                    if (it.id == peer.id) it.copy(connectionState = if (accept) "connected" else "none") else it
                },
                statusMessage = result.exceptionOrNull()?.message ?: if (accept) "Connected with @${peer.username}." else "Request declined."
            )
            if (result.isSuccess) refreshAll()
        }
    }

    fun openConversation(conv: ConversationItem) {
        if (conv.markedUnread) {
            viewModelScope.launch { repo.setConversationUnread(conv.id, false) }
        }
        _state.value = _state.value.copy(
            activeConversation = conv,
            conversations = _state.value.conversations.map { if (it.id == conv.id) it.copy(markedUnread = false) else it },
            disappearingSeconds = conv.defaultExpirySeconds,
            messages = repo.cachedMessages(conv.id),
            statusMessage = "",
            peerPresence = null,
            peerTyping = false,
            peerLastReadAt = null,
            activeChatTheme = repo.chatThemeFor(conv.id)
        )
        conv.peerId?.let(::observePeerPresence)
        realtimeSubscription?.close()
        realtimeSubscription = repo.subscribeToConversation(
            conversationId = conv.id,
            onSubscribed = { refreshMessages(conv.id) },
            onMessageChange = { refreshMessages(conv.id) },
            onReadStateChange = { refreshPeerReadCursor(conv.id) },
            onTyping = { senderId, typing ->
                if (senderId != _state.value.profile?.id && _state.value.activeConversation?.id == conv.id) {
                    peerTypingJob?.cancel()
                    _state.value = _state.value.copy(peerTyping = typing)
                    if (typing) peerTypingJob = viewModelScope.launch {
                        delay(4500)
                        if (_state.value.activeConversation?.id == conv.id) _state.value = _state.value.copy(peerTyping = false)
                    }
                }
            },
            onError = { reason ->
                repo.logClientErrorAsync("chat_realtime", "channel_reconnect", reason)
            }
        )
        chatAutoSyncJob?.cancel()
        chatAutoSyncJob = viewModelScope.launch {
            while (_state.value.activeConversation?.id == conv.id) {
                delay(6000)
                refreshMessagesSilent(conv.id)
            }
        }
        refreshMessages(conv.id)
    }

    fun closeConversation() {
        realtimeSubscription?.close()
        realtimeSubscription = null
        chatAutoSyncJob?.cancel()
        peerPresenceJob?.cancel()
        peerTypingJob?.cancel()
        _state.value = _state.value.copy(activeConversation = null, messages = emptyList(), peerPresence = null, peerTyping = false, peerLastReadAt = null)
    }

    private fun refreshMessagesSilent(convId: String) {
        viewModelScope.launch {
            val prevLastId = _state.value.messages.lastOrNull()?.id
            val result = repo.fetchMessages(convId)
            val readCursor = repo.markConversationReadAndGetPeerCursor(convId).getOrNull()
            if (_state.value.activeConversation?.id == convId && result.isSuccess) {
                val updated = result.getOrNull() ?: _state.value.messages
                val latest = updated.lastOrNull()
                if (latest != null && latest.id != prevLastId && latest.senderId != _state.value.profile?.id && !repo.isChatMuted(convId)) {
                    notifier.playReceiveSound()
                    val title = _state.value.activeConversation?.title ?: "Spectre Social"
                    val preview = when {
                        convId in _state.value.lockedConversationIds -> "New message"
                        latest.viewOnce -> "Ghost Mode media"
                        else -> latest.body
                    }
                    notifier.showSystemNotification(title, preview)
                }
                _state.value = _state.value.copy(
                    messages = updated,
                    peerLastReadAt = readCursor ?: _state.value.peerLastReadAt
                )
            }
        }
    }

    private fun observePeerPresence(peerId: String) {
        peerPresenceJob?.cancel()
        peerPresenceJob = viewModelScope.launch {
            while (_state.value.activeConversation?.peerId == peerId) {
                val presence = repo.fetchPresence(peerId)
                _state.value = _state.value.copy(peerPresence = presence.getOrNull())
                delay(30_000)
            }
        }
    }

    fun refreshMessages(convId: String) {
        viewModelScope.launch {
            val result = repo.fetchMessages(convId)
            val readCursor = repo.markConversationReadAndGetPeerCursor(convId).getOrNull()
            if (_state.value.activeConversation?.id == convId) {
                _state.value = _state.value.copy(
                    messages = result.getOrNull() ?: _state.value.messages,
                    peerLastReadAt = readCursor,
                    statusMessage = result.exceptionOrNull()?.message ?: ""
                )
            }
        }
    }

    private fun refreshPeerReadCursor(convId: String) {
        viewModelScope.launch {
            val cursor = repo.fetchPeerReadCursor(convId).getOrNull()
            if (_state.value.activeConversation?.id == convId) _state.value = _state.value.copy(peerLastReadAt = cursor)
        }
    }

    fun setDisappearing(seconds: Int?) {
        _state.value = _state.value.copy(disappearingSeconds = seconds)
    }

    fun setTyping(isTyping: Boolean) { realtimeSubscription?.sendTyping(isTyping) }

    fun updateDraft(id: String, draft: ChatDraft) {
        _state.value = _state.value.copy(drafts = _state.value.drafts.withDraft(id, draft))
    }

    fun sendMessage() {
        val state = _state.value
        val conv = state.activeConversation ?: return
        val draft = state.drafts[conv.id] ?: return
        if (draft.text.isBlank() || state.sendingMessage) return
        if (draft.scheduledAt != null && !Instant.parse(draft.scheduledAt).isAfter(Instant.now())) {
            _state.value = state.copy(statusMessage = "Choose a future time or clear the schedule.")
            return
        }
        realtimeSubscription?.sendTyping(false)
        _state.value = state.copy(sendingMessage = true, statusMessage = "")
        viewModelScope.launch {
            val result = repo.sendMessage(conv.id, draft.text, state.disappearingSeconds, draft.replyId, draft.scheduledAt)
            val here = _state.value.activeConversation?.id == conv.id
            _state.value = _state.value.copy(
                sendingMessage = false,
                statusMessage = when {
                    !here -> _state.value.statusMessage
                    result.isFailure -> "Could not confirm delivery. Check the chat before retrying."
                    draft.scheduledAt != null -> "Message scheduled."
                    else -> ""
                }
            )
            if (result.isSuccess) {
                if (_state.value.drafts[conv.id] == draft) updateDraft(conv.id, ChatDraft())
                notifier.playSendSound()
                if (here) refreshMessages(conv.id)
                if (draft.scheduledAt == null) {
                    val chats = _state.value.conversations
                    val updated = chats.firstOrNull { it.id == conv.id }?.copy(lastMessage = draft.text.trim())
                    if (updated != null) {
                        _state.value = _state.value.copy(conversations = listOf(updated) + chats.filterNot { it.id == conv.id })
                    }
                }
            }
        }
    }

    fun sendAttachment(
        fileName: String,
        mimeType: String,
        bytes: ByteArray,
        replyToId: String? = null,
        ghostMode: Boolean = false,
        scheduledForIso: String? = null
    ) {
        val conv = _state.value.activeConversation ?: return
        realtimeSubscription?.sendTyping(false)
        viewModelScope.launch {
            _state.value = _state.value.copy(sendingMessage = true, statusMessage = "")
            val result = repo.sendAttachment(conv.id, fileName, mimeType, bytes, _state.value.disappearingSeconds, replyToId, ghostMode, scheduledForIso)
            _state.value = _state.value.copy(
                sendingMessage = false,
                statusMessage = result.exceptionOrNull()?.message ?: if (ghostMode) "Ghost Mode media sent." else ""
            )
            if (result.isSuccess) {
                notifier.playSendSound()
                refreshMessages(conv.id)
            }
        }
    }

    fun deleteMessagesForMe(messageIds: List<String>) {
        val convId = _state.value.activeConversation?.id ?: return
        if (messageIds.isEmpty()) return
        viewModelScope.launch {
            val result = repo.deleteMessagesForMe(messageIds)
            _state.value = _state.value.copy(statusMessage = result.exceptionOrNull()?.message ?: "Deleted for you.")
            if (result.isSuccess) refreshMessages(convId)
        }
    }

    fun deleteMessageForEveryone(message: ChatMessage) {
        val convId = _state.value.activeConversation?.id ?: return
        viewModelScope.launch {
            val result = repo.deleteMessageForEveryone(message)
            _state.value = _state.value.copy(statusMessage = result.exceptionOrNull()?.message ?: "Deleted for everyone.")
            if (result.isSuccess) refreshMessages(convId)
        }
    }

    fun openGhostMedia(message: ChatMessage) {
        if (message.attachment == null || _state.value.downloadingMessageId != null) return
        viewModelScope.launch {
            _state.value = _state.value.copy(downloadingMessageId = message.id, statusMessage = "Opening Ghost Mode media...")
            val downloaded = repo.downloadAttachment(message)
            if (downloaded.isFailure) {
                _state.value = _state.value.copy(
                    downloadingMessageId = null,
                    statusMessage = downloaded.exceptionOrNull()?.message ?: "Ghost Mode media is no longer available."
                )
                return@launch
            }
            val file = downloaded.getOrThrow()
            val tempDir = File(getApplication<Application>().cacheDir, "ghost").apply { mkdirs() }
            val tempFile = File(tempDir, "ghost_${message.id}_${System.currentTimeMillis()}.${file.fileName.substringAfterLast('.', "bin")}")
            tempFile.writeBytes(file.bytes)
            _state.value = _state.value.copy(
                downloadingMessageId = null,
                statusMessage = "",
                activeGhostMedia = ActiveGhostMedia(message, tempFile, file.mimeType)
            )
        }
    }

    fun closeGhostMedia() {
        val active = _state.value.activeGhostMedia ?: return
        _state.value = _state.value.copy(activeGhostMedia = null)
        runCatching { active.tempFile.delete() }
        viewModelScope.launch {
            repo.finalizeGhostConsumption(active.message)
            refreshMessages(active.message.conversationId)
            _state.value = _state.value.copy(statusMessage = "Ghost Mode media expired and removed from cloud.")
        }
    }

    fun editMessage(messageId: String, newText: String, onSaved: () -> Unit) {
        if (newText.isBlank() || _state.value.sendingMessage) return
        val convId = _state.value.activeConversation?.id ?: return
        viewModelScope.launch {
            _state.value = _state.value.copy(sendingMessage = true)
            val result = repo.editMessage(messageId, newText)
            _state.value = _state.value.copy(sendingMessage = false)
            if (_state.value.activeConversation?.id != convId) return@launch
            _state.value = _state.value.copy(statusMessage = result.exceptionOrNull()?.message ?: "Message updated.")
            if (result.isSuccess) {
                onSaved()
                refreshMessages(convId)
            }
        }
    }

    fun downloadAttachment(message: ChatMessage, exportToDownloads: Boolean = false) {
        if (message.attachment == null || _state.value.downloadingMessageId != null) return
        viewModelScope.launch {
            if (exportToDownloads && !message.localFilePath.isNullOrBlank()) {
                val existing = File(message.localFilePath)
                if (existing.exists()) {
                    val saved = runCatching {
                        saveDownload(com.spectreos.social.data.DownloadedAttachment(existing.readBytes(), message.attachment.mimeType, message.attachment.fileName))
                    }
                    _state.value = _state.value.copy(
                        statusMessage = saved.fold({ "Saved to Downloads." }, { it.message ?: "Could not save to Downloads." })
                    )
                    return@launch
                }
            }
            _state.value = _state.value.copy(downloadingMessageId = message.id, statusMessage = "Downloading to this phone...")
            val downloaded = repo.downloadAttachment(message)
            if (downloaded.isFailure) {
                _state.value = _state.value.copy(downloadingMessageId = null, statusMessage = downloaded.exceptionOrNull()?.message ?: "Download failed")
                return@launch
            }
            val fileData = downloaded.getOrThrow()
            runCatching { repo.saveLocalMedia(message.id, fileData.fileName, fileData.bytes) }.onFailure {
                _state.value = _state.value.copy(downloadingMessageId = null, statusMessage = it.message ?: "Could not save file locally")
                return@launch
            }
            if (exportToDownloads) {
                runCatching { saveDownload(fileData) }
            }
            val acknowledged = repo.acknowledgeDownloaded(message)
            val refreshed = repo.fetchMessages(message.conversationId).getOrNull()
            _state.value = _state.value.copy(
                downloadingMessageId = null,
                messages = refreshed ?: _state.value.messages,
                statusMessage = if (acknowledged.isSuccess) {
                    if (exportToDownloads) "Saved to Downloads and phone storage. Cloud copy deleted."
                    else "Downloaded to phone. Cloud copy deleted."
                } else "Downloaded to phone. Cloud cleanup will retry."
            )
        }
    }

    fun togglePinConversation(conv: ConversationItem) {
        viewModelScope.launch {
            val res = repo.togglePinConversation(conv.id)
            _state.value = _state.value.copy(
                statusMessage = res.exceptionOrNull()?.message ?: if (res.getOrDefault(false)) "Conversation pinned." else "Conversation unpinned."
            )
            if (res.isSuccess) refreshAll()
        }
    }

    fun setConversationUnread(conv: ConversationItem, unread: Boolean) {
        viewModelScope.launch {
            val res = repo.setConversationUnread(conv.id, unread)
            if (res.isSuccess) refreshAll()
            else _state.value = _state.value.copy(statusMessage = res.exceptionOrNull()?.message ?: "Could not update chat")
        }
    }

    fun clearConversation(conv: ConversationItem) {
        viewModelScope.launch {
            val res = repo.clearConversation(conv.id)
            _state.value = _state.value.copy(statusMessage = res.exceptionOrNull()?.message ?: "Chat cleared.")
            if (res.isSuccess) {
                if (_state.value.activeConversation?.id == conv.id) refreshMessages(conv.id)
                refreshAll()
            }
        }
    }

    fun deleteConversation(conv: ConversationItem) {
        viewModelScope.launch {
            val res = repo.deleteConversationForMe(conv.id)
            _state.value = _state.value.copy(statusMessage = res.exceptionOrNull()?.message ?: "Chat deleted.")
            if (res.isSuccess) {
                updateDraft(conv.id, ChatDraft())
                if (_state.value.activeConversation?.id == conv.id) closeConversation()
                refreshAll()
            }
        }
    }

    fun blockUser(userId: String) {
        viewModelScope.launch {
            val res = repo.blockUser(userId)
            _state.value = _state.value.copy(statusMessage = res.exceptionOrNull()?.message ?: "User blocked.")
            if (res.isSuccess) {
                if (_state.value.activeConversation?.peerId == userId) closeConversation()
                refreshAll()
                loadBlockedUsers()
            }
        }
    }

    fun unblockUser(userId: String) {
        viewModelScope.launch {
            val res = repo.unblockUser(userId)
            _state.value = _state.value.copy(statusMessage = res.exceptionOrNull()?.message ?: "User unblocked.")
            if (res.isSuccess) loadBlockedUsers()
        }
    }

    fun loadBlockedUsers() {
        viewModelScope.launch {
            repo.fetchBlockedUsers().onSuccess { _state.value = _state.value.copy(blockedUsers = it) }
        }
    }

    private fun saveDownload(file: com.spectreos.social.data.DownloadedAttachment): String {
        val app = getApplication<Application>()
        val safeName = file.fileName.replace(Regex("[^A-Za-z0-9._ -]"), "_").ifBlank { "attachment" }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, safeName)
                put(MediaStore.Downloads.MIME_TYPE, file.mimeType)
                put(MediaStore.Downloads.RELATIVE_PATH, "${Environment.DIRECTORY_DOWNLOADS}/Spectre Social")
                put(MediaStore.Downloads.IS_PENDING, 1)
            }
            val uri = app.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                ?: error("Phone could not create a Downloads file")
            app.contentResolver.openOutputStream(uri)?.use { it.write(file.bytes) } ?: error("Phone could not write the download")
            ContentValues().apply { put(MediaStore.Downloads.IS_PENDING, 0) }.also { app.contentResolver.update(uri, it, null, null) }
            return uri.toString()
        }
        val dir = File(app.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS), "Spectre Social")
        if (!dir.exists() && !dir.mkdirs()) error("Could not create the Downloads folder")
        val output = File(dir, safeName)
        output.writeBytes(file.bytes)
        return output.absolutePath
    }

    fun postMoment(
        text: String,
        visibility: String,
        imageBytes: ByteArray?,
        mimeType: String?,
        allowDownload: Boolean,
        allowReshare: Boolean,
        allowReplies: Boolean = true,
        allowComments: Boolean = true,
        commentsVisibility: String = "public",
        scheduledForIso: String? = null
    ) {
        if (text.isBlank() && (imageBytes == null || imageBytes.isEmpty())) return
        viewModelScope.launch {
            _state.value = _state.value.copy(uploadingMoment = true, statusMessage = "")
            val res = repo.postMoment(text, visibility, imageBytes, mimeType, allowDownload, allowReshare, allowReplies, allowComments, commentsVisibility, scheduledForIso)
            res.onSuccess {
                _state.value = _state.value.copy(
                    uploadingMoment = false,
                    statusMessage = if (scheduledForIso != null) "Moment scheduled." else "Moment published."
                )
                refreshAll()
            }.onFailure { err ->
                _state.value = _state.value.copy(uploadingMoment = false, statusMessage = err.message ?: "Could not publish Moment. Please try again.")
            }
        }
    }

    fun replyToMoment(moment: MomentItem, replyText: String) {
        if (replyText.isBlank()) return
        viewModelScope.launch {
            val author = UserProfile(moment.userId, moment.authorUsername, moment.authorDisplayName, avatarUrl = moment.authorAvatarUrl)
            val chatRes = repo.startDirectChat(author, false)
            chatRes.onSuccess { conv ->
                val snippet = moment.contentText.take(60).ifBlank { "Photo Moment" }
                val sendRes = repo.sendMessage(conv.id, "Reply to Moment (\"$snippet\"): ${replyText.trim()}")
                _state.value = _state.value.copy(
                    statusMessage = sendRes.exceptionOrNull()?.message ?: "Reply sent to @${moment.authorUsername}'s inbox."
                )
                refreshAll()
            }.onFailure {
                _state.value = _state.value.copy(statusMessage = it.message ?: "Could not send Moment reply.")
            }
        }
    }

    fun openMomentComments(moment: MomentItem) {
        viewModelScope.launch {
            _state.value = _state.value.copy(momentCommentsTarget = moment, momentComments = emptyList(), loadingMomentComments = true)
            val res = repo.fetchMomentComments(moment.id)
            _state.value = _state.value.copy(
                loadingMomentComments = false,
                momentComments = res.getOrDefault(emptyList()),
                statusMessage = res.exceptionOrNull()?.message ?: _state.value.statusMessage
            )
        }
    }

    fun closeMomentComments() {
        _state.value = _state.value.copy(momentCommentsTarget = null, momentComments = emptyList(), loadingMomentComments = false)
    }

    fun addMomentComment(momentId: String, body: String) {
        if (body.isBlank()) return
        viewModelScope.launch {
            val res = repo.addMomentComment(momentId, body)
            if (res.isSuccess) {
                repo.fetchMomentComments(momentId).onSuccess { _state.value = _state.value.copy(momentComments = it) }
                refreshMoments()
            } else {
                _state.value = _state.value.copy(statusMessage = res.exceptionOrNull()?.message ?: "Could not post comment")
            }
        }
    }

    fun toggleCommentHidden(comment: MomentCommentItem) {
        viewModelScope.launch {
            val res = repo.toggleCommentHidden(comment.id)
            if (res.isSuccess) {
                repo.fetchMomentComments(comment.statusId).onSuccess { _state.value = _state.value.copy(momentComments = it) }
            } else {
                _state.value = _state.value.copy(statusMessage = res.exceptionOrNull()?.message ?: "Could not update comment")
            }
        }
    }

    fun toggleCommentLike(comment: MomentCommentItem) {
        viewModelScope.launch {
            val res = repo.toggleCommentLike(comment.id)
            if (res.isSuccess) {
                repo.fetchMomentComments(comment.statusId).onSuccess { _state.value = _state.value.copy(momentComments = it) }
            }
        }
    }

    fun deleteMomentComment(comment: MomentCommentItem) {
        viewModelScope.launch {
            val res = repo.deleteMomentComment(comment.id)
            if (res.isSuccess) {
                repo.fetchMomentComments(comment.statusId).onSuccess { _state.value = _state.value.copy(momentComments = it) }
                refreshMoments()
            } else {
                _state.value = _state.value.copy(statusMessage = res.exceptionOrNull()?.message ?: "Could not delete comment")
            }
        }
    }

    fun toggleMomentLike(moment: MomentItem) {
        viewModelScope.launch {
            val result = repo.toggleMomentLike(moment.id)
            if (result.isSuccess) refreshMoments()
            else _state.value = _state.value.copy(statusMessage = result.exceptionOrNull()?.message ?: "Could not update reaction")
        }
    }

    fun recordMomentView(moment: MomentItem) {
        viewModelScope.launch {
            if (moment.mediaType == "image" && moment.mediaUrl.isNotBlank()) {
                repo.cacheMomentPhotoLocally(moment)
            }
            val result = repo.recordMomentView(moment.id)
            if (result.isSuccess && result.getOrDefault(false)) refreshMoments()
        }
    }

    fun loadNotifications() {
        viewModelScope.launch {
            repo.fetchNotifications().onSuccess { _state.value = _state.value.copy(notifications = it) }
        }
    }

    fun setConversationArchived(conv: ConversationItem, archived: Boolean) {
        viewModelScope.launch {
            val res = repo.setConversationArchived(conv.id, archived)
            _state.value = _state.value.copy(
                statusMessage = res.exceptionOrNull()?.message ?: if (archived) "Chat archived." else "Chat unarchived."
            )
            if (res.isSuccess) refreshAll()
        }
    }

    fun setConversationRestricted(conv: ConversationItem, restricted: Boolean) {
        viewModelScope.launch {
            val res = repo.setConversationRestricted(conv.id, restricted)
            if (res.isSuccess) {
                if (_state.value.activeConversation?.id == conv.id) {
                    _state.value = _state.value.copy(activeConversation = conv.copy(isRestricted = restricted))
                }
                _state.value = _state.value.copy(
                    statusMessage = if (restricted) "Restricted Chat enabled." else "Restricted Chat disabled."
                )
                refreshAll()
            } else {
                _state.value = _state.value.copy(statusMessage = res.exceptionOrNull()?.message ?: "Could not update Restricted Chat.")
            }
        }
    }

    fun setChatExpiryForConversation(conv: ConversationItem, expirySeconds: Int?) {
        viewModelScope.launch {
            val res = repo.setConversationExpiry(conv.id, expirySeconds)
            if (res.isSuccess) {
                _state.value = _state.value.copy(
                    disappearingSeconds = expirySeconds,
                    activeConversation = if (_state.value.activeConversation?.id == conv.id) conv.copy(defaultExpirySeconds = expirySeconds, isPrivateMode = expirySeconds != null) else _state.value.activeConversation,
                    statusMessage = if (expirySeconds == null) "Disappearing messages turned off." else "Disappearing messages updated."
                )
                refreshAll()
            }
        }
    }

    fun createGroup(title: String, memberIds: List<String>) {
        if (title.isBlank()) return
        viewModelScope.launch {
            val res = repo.createGroupConversation(title, memberIds)
            res.onSuccess { conv ->
                openConversation(conv)
                refreshAll()
            }.onFailure { err ->
                _state.value = _state.value.copy(statusMessage = err.message ?: "Could not create group.")
            }
        }
    }

    fun toggleMuteMoments(userId: String) {
        viewModelScope.launch {
            val res = repo.toggleMuteMoments(userId)
            if (res.isSuccess) {
                _state.value = _state.value.copy(
                    statusMessage = if (res.getOrDefault(false)) "Moments muted for this user." else "Moments unmuted."
                )
                refreshMoments()
            }
        }
    }

    fun reportUser(userId: String, reason: String) {
        viewModelScope.launch {
            val res = repo.reportUser(userId, reason)
            _state.value = _state.value.copy(
                statusMessage = res.exceptionOrNull()?.message ?: "Report submitted. Thank you."
            )
        }
    }

    fun logScreenshotTaken(convId: String) {
        viewModelScope.launch {
            val me = _state.value.profile?.username ?: "A participant"
            repo.sendMessage(convId, "@$me took a screenshot in this Restricted Chat.")
            refreshMessages(convId)
        }
    }

    fun setChatLockPin(pin: String) {
        repo.setChatLockPin(pin)
        _state.value = _state.value.copy(hasChatLockPin = true, statusMessage = "Chat Lock PIN saved.")
    }

    fun verifyChatLockPin(pin: String): Boolean = repo.verifyChatLockPin(pin)

    fun resetChatLockPinWithPassword(accountPassword: String, newPin: String, onResult: (Boolean, String) -> Unit) {
        viewModelScope.launch {
            val res = repo.verifyAccountPassword(accountPassword)
            if (res.getOrDefault(false)) {
                repo.setChatLockPin(newPin)
                _state.value = _state.value.copy(hasChatLockPin = true)
                onResult(true, "Chat Lock PIN reset successfully.")
            } else {
                onResult(false, "Incorrect Spectre Social account password.")
            }
        }
    }

    fun toggleLockConversation(convId: String) {
        val currentlyLocked = convId in repo.lockedConversationIds()
        repo.setConversationLocked(convId, !currentlyLocked)
        _state.value = _state.value.copy(
            lockedConversationIds = repo.lockedConversationIds(),
            statusMessage = if (!currentlyLocked) "Chat locked with PIN." else "Chat unlocked."
        )
    }

    fun setChatTheme(convId: String, theme: String) {
        repo.setChatTheme(convId, theme)
        _state.value = _state.value.copy(activeChatTheme = theme, statusMessage = "Chat theme updated.")
    }

    fun isChatMuted(convId: String): Boolean = repo.isChatMuted(convId)
    fun setChatMuted(convId: String, muted: Boolean) { repo.setChatMuted(convId, muted) }
    fun isChatVibrate(convId: String): Boolean = repo.isChatVibrate(convId)
    fun setChatVibrate(convId: String, vibrate: Boolean) { repo.setChatVibrate(convId, vibrate) }

    fun loadSupportMessages() {
        supportJob?.cancel()
        supportJob = viewModelScope.launch {
            _state.value = _state.value.copy(supportLoading = true, supportError = null)
            val result = repo.fetchMySupportMessages()
            _state.value = _state.value.copy(
                supportLoading = false,
                supportMessages = result.getOrNull() ?: _state.value.supportMessages,
                supportError = if (result.isFailure) "Could not refresh support. Try again." else null
            )
        }
    }

    fun updateSupportDraft(value: String) {
        _state.value = _state.value.copy(supportDraft = value.take(1500))
    }

    fun sendSupportMessage() {
        val body = _state.value.supportDraft
        if (body.isBlank() || _state.value.supportSending) return
        _state.value = _state.value.copy(supportSending = true, supportError = null)
        viewModelScope.launch {
            val res = repo.sendSupportMessage(body)
            _state.value = _state.value.copy(
                supportSending = false,
                supportDraft = if (res.isSuccess) "" else body,
                supportError = if (res.isFailure) "Delivery unconfirmed. Refresh before retrying." else null
            )
            if (res.isSuccess) {
                notifier.playSendSound()
                loadSupportMessages()
            }
        }
    }

    fun submitFeedback(message: String) {
        if (message.isBlank()) return
        repo.logClientErrorAsync("user_feedback", "feedback", message.trim())
        _state.value = _state.value.copy(statusMessage = "Feedback sent to the Spectre team.")
    }

    fun loadMomentEngagement(moment: MomentItem) {
        viewModelScope.launch {
            _state.value = _state.value.copy(momentEngagementId = moment.id, momentEngagement = emptyList(), loadingMomentEngagement = true)
            val result = repo.fetchMomentEngagement(moment.id)
            _state.value = _state.value.copy(
                loadingMomentEngagement = false,
                momentEngagement = result.getOrDefault(emptyList()),
                statusMessage = result.exceptionOrNull()?.message ?: _state.value.statusMessage
            )
        }
    }

    fun closeMomentEngagement() {
        _state.value = _state.value.copy(momentEngagementId = null, momentEngagement = emptyList(), loadingMomentEngagement = false)
    }

    private fun refreshMoments() {
        viewModelScope.launch {
            repo.fetchMoments().onSuccess { _state.value = _state.value.copy(moments = it) }
        }
    }

    fun downloadMoment(moment: MomentItem) {
        viewModelScope.launch {
            _state.value = _state.value.copy(statusMessage = "Saving Moment photo…")
            val downloaded = repo.downloadMoment(moment)
            if (downloaded.isFailure) {
                _state.value = _state.value.copy(statusMessage = downloaded.exceptionOrNull()?.message ?: "Download failed")
                return@launch
            }
            runCatching { saveDownload(downloaded.getOrThrow()) }
                .onSuccess { _state.value = _state.value.copy(statusMessage = "Moment photo saved to Downloads.") }
                .onFailure { _state.value = _state.value.copy(statusMessage = it.message ?: "Could not save photo") }
        }
    }

    fun setReadReceiptsVisible(visible: Boolean) {
        viewModelScope.launch {
            val result = repo.updateReadReceipts(visible)
            _state.value = _state.value.copy(
                readReceiptsVisible = result.getOrDefault(_state.value.readReceiptsVisible),
                statusMessage = result.exceptionOrNull()?.message ?: "Read receipts updated."
            )
        }
    }

    fun deleteMoment(momentId: String) {
        viewModelScope.launch {
            val result = repo.deleteMoment(momentId)
            _state.value = _state.value.copy(
                moments = if (result.isSuccess) _state.value.moments.filterNot { it.id == momentId } else _state.value.moments,
                statusMessage = result.exceptionOrNull()?.message ?: if (result.getOrDefault(false)) "Moment deleted." else "Moment deleted. Its photo cleanup will retry later."
            )
        }
    }

    fun uploadProfilePhoto(bytes: ByteArray, mimeType: String) {
        viewModelScope.launch {
            _state.value = _state.value.copy(loading = true, statusMessage = "Uploading profile photo…")
            val result = repo.uploadProfilePhoto(bytes, mimeType)
            val refreshedProfile = if (result.isSuccess) repo.fetchMyProfile().getOrNull() else null
            _state.value = _state.value.copy(
                loading = false,
                profile = refreshedProfile ?: _state.value.profile,
                statusMessage = result.exceptionOrNull()?.message ?: "Profile photo updated."
            )
        }
    }

    fun updateProfile(displayName: String, about: String, phoneNumber: String = "") {
        viewModelScope.launch {
            val res = repo.updateAbout(displayName, about, phoneNumber)
            res.onSuccess {
                _state.value = _state.value.copy(statusMessage = "Profile updated.")
                refreshAll()
            }.onFailure { err ->
                _state.value = _state.value.copy(statusMessage = err.message ?: "Update failed")
            }
        }
    }

    fun changeUsername(newUsername: String) {
        viewModelScope.launch {
            _state.value = _state.value.copy(loading = true, statusMessage = "")
            val res = repo.changeUsername(newUsername)
            _state.value = _state.value.copy(
                loading = false,
                statusMessage = res.fold({ "Username updated to @$it." }, { it.message ?: "Could not change username." })
            )
            if (res.isSuccess) refreshAll()
        }
    }

    fun updateAppPrefs(transform: (AppPrefs) -> AppPrefs) {
        val next = transform(_state.value.appPrefs)
        repo.saveAppPrefs(next)
        _state.value = _state.value.copy(appPrefs = next)
    }

    fun refreshLocalMediaFiles() {
        _state.value = _state.value.copy(localMediaFiles = repo.listLocalMediaFiles())
    }

    fun deleteLocalMediaFile(path: String) {
        repo.deleteLocalMediaFile(path)
        refreshLocalMediaFiles()
        _state.value = _state.value.copy(statusMessage = "File removed from device storage.")
    }

    fun updateGranularPrivacy(
        onlineStatus: Boolean? = null,
        lastSeen: Boolean? = null,
        chatReceipts: Boolean? = null,
        momentViews: Boolean? = null
    ) {
        viewModelScope.launch {
            val res = repo.updateGranularPrivacy(onlineStatus, lastSeen, chatReceipts, momentViews)
            if (res.isSuccess) {
                refreshAll()
                _state.value = _state.value.copy(statusMessage = "Privacy preference saved.")
            } else {
                _state.value = _state.value.copy(statusMessage = res.exceptionOrNull()?.message ?: "Could not update privacy.")
            }
        }
    }

    fun requestEmailChangeVerified(currentPassword: String, newEmail: String, onDone: (Boolean, String) -> Unit) {
        viewModelScope.launch {
            val res = repo.requestEmailChangeVerified(currentPassword, newEmail)
            res.onSuccess { onDone(true, "Email change request submitted for Spectre Admin approval.") }
                .onFailure { onDone(false, it.message ?: "Could not submit email request.") }
        }
    }

    fun updatePasswordVerified(oldPassword: String, newPassword: String, onDone: (Boolean, String) -> Unit) {
        viewModelScope.launch {
            val res = repo.updateAuthPasswordVerified(oldPassword, newPassword)
            res.onSuccess { onDone(true, "Password updated successfully.") }
                .onFailure { onDone(false, it.message ?: "Could not update password.") }
        }
    }

    fun updateEmail(newEmail: String) {
        viewModelScope.launch {
            _state.value = _state.value.copy(loading = true, statusMessage = "")
            val res = repo.updateAuthEmail(newEmail)
            _state.value = _state.value.copy(
                loading = false,
                statusMessage = res.fold({ "Confirmation sent to update your email." }, { it.message ?: "Could not update email." })
            )
        }
    }

    fun updatePassword(newPassword: String) {
        viewModelScope.launch {
            _state.value = _state.value.copy(loading = true, statusMessage = "")
            val res = repo.updateAuthPassword(newPassword)
            _state.value = _state.value.copy(
                loading = false,
                statusMessage = res.fold({ "Password updated." }, { it.message ?: "Could not update password." })
            )
        }
    }

    fun setAccountDormant() {
        viewModelScope.launch {
            _state.value = _state.value.copy(loading = true, statusMessage = "")
            val res = repo.setAccountDormant()
            if (res.isSuccess) {
                refreshAll()
                _state.value = _state.value.copy(loading = false, statusMessage = "Your account is now dormant.")
            } else {
                _state.value = _state.value.copy(loading = false, statusMessage = res.exceptionOrNull()?.message ?: "Could not set account dormant.")
            }
        }
    }

    fun requestAccountReactivation() {
        viewModelScope.launch {
            _state.value = _state.value.copy(loading = true, statusMessage = "")
            val res = repo.requestAccountReactivation()
            if (res.isSuccess) {
                refreshAll()
                _state.value = _state.value.copy(
                    loading = false,
                    statusMessage = "Account reactivation scheduled. Your account will be active within 1 hour."
                )
            } else {
                _state.value = _state.value.copy(loading = false, statusMessage = res.exceptionOrNull()?.message ?: "Could not schedule reactivation.")
            }
        }
    }

    fun requestAccountDeletion(reason: String) {
        viewModelScope.launch {
            _state.value = _state.value.copy(loading = true, statusMessage = "")
            val res = repo.requestAccountDeletion(reason)
            if (res.isSuccess) {
                signOut()
                _state.value = _state.value.copy(statusMessage = "Account deletion requested. Your account is now hidden and queued for removal.")
            } else {
                _state.value = _state.value.copy(loading = false, statusMessage = res.exceptionOrNull()?.message ?: "Could not request deletion.")
            }
        }
    }

    fun clearLocalMediaCache() {
        val freed = repo.clearLocalMediaCache()
        val kb = (freed / 1024).coerceAtLeast(0)
        _state.value = _state.value.copy(statusMessage = "Cleared $kb KB of cached media from this device.")
    }

    fun checkForUpdates() {
        viewModelScope.launch {
            _state.value = _state.value.copy(checkingUpdate = true, statusMessage = "")
            val res = updater.checkForUpdates()
            _state.value = _state.value.copy(
                checkingUpdate = false,
                updateInfo = res.getOrNull(),
                statusMessage = res.exceptionOrNull()?.message ?: if (res.getOrNull()?.hasUpdate == false) "You are on the latest version (${res.getOrNull()?.currentVersion})." else ""
            )
        }
    }

    fun dismissUpdateDialog() {
        _state.value = _state.value.copy(updateInfo = null, updateDownloadProgress = null)
    }

    fun downloadAndInstallUpdate() {
        val url = _state.value.updateInfo?.apkDownloadUrl ?: return
        if (!updater.canInstallPackages()) {
            updater.openInstallPermissionSettings()
            _state.value = _state.value.copy(statusMessage = "Allow Spectre Social to install updates, then tap Update again.")
            return
        }
        viewModelScope.launch {
            _state.value = _state.value.copy(updateDownloadProgress = 1, statusMessage = "Downloading Spectre Social update...")
            val res = updater.downloadUpdateApk(url) { pct ->
                _state.value = _state.value.copy(updateDownloadProgress = pct)
            }
            res.onSuccess { file ->
                _state.value = _state.value.copy(updateDownloadProgress = null, statusMessage = "Update ready. Confirm installation.")
                updater.installApk(file)
            }.onFailure { err ->
                _state.value = _state.value.copy(updateDownloadProgress = null, statusMessage = err.message ?: "Update download failed.")
            }
        }
    }
}
