package com.spectreos.social.ui

import android.app.Application
import android.content.ContentValues
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.spectreos.social.data.ChatMessage
import com.spectreos.social.data.ConversationItem
import com.spectreos.social.data.MomentItem
import com.spectreos.social.data.MomentEngagementItem
import com.spectreos.social.data.MessageAttachment
import com.spectreos.social.data.PresenceInfo
import com.spectreos.social.data.SpectreCloudRepository
import com.spectreos.social.data.SpectreRealtimeChat
import com.spectreos.social.data.UserProfile
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.File
import java.time.Instant

data class SocialUiState(
    val signedIn: Boolean = false,
    val loading: Boolean = false,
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
    val disappearingSeconds: Int? = null,
    val presenceVisible: Boolean = true,
    val readReceiptsVisible: Boolean = true,
    val momentEngagementId: String? = null,
    val momentEngagement: List<MomentEngagementItem> = emptyList(),
    val loadingMomentEngagement: Boolean = false,
    val peerPresence: PresenceInfo? = null,
    val peerTyping: Boolean = false,
    val peerLastReadAt: String? = null,
    val downloadingMessageId: String? = null
)

class SpectreSocialViewModel(app: Application) : AndroidViewModel(app) {
    private val repo = SpectreCloudRepository(app.applicationContext)
    private val _state = MutableStateFlow(
        SocialUiState(
            signedIn = repo.isSignedIn(),
            profile = repo.cachedProfile(),
            conversations = repo.cachedConversations(),
            moments = repo.cachedMoments(),
            connections = repo.cachedConnections(),
            connectionRequests = repo.cachedConnectionRequests(),
            presenceVisible = repo.cachedProfile()?.showActivity ?: true,
            readReceiptsVisible = repo.cachedProfile()?.showReadReceipts ?: true
        )
    )
    val state: StateFlow<SocialUiState> = _state.asStateFlow()
    private var searchJob: Job? = null
    private var peerTypingJob: Job? = null
    private var realtimeSubscription: SpectreRealtimeChat? = null
    private var presenceJob: Job? = null
    private var peerPresenceJob: Job? = null

    init {
        if (repo.isSignedIn()) {
            refreshAll()
            startPresenceHeartbeat()
        }
    }

    fun signIn(email: String, password: String) {
        viewModelScope.launch {
            _state.value = _state.value.copy(loading = true, statusMessage = "")
            val res = repo.signIn(email, password)
            res.onSuccess { prof ->
                _state.value = _state.value.copy(signedIn = true, loading = false, profile = prof, statusMessage = "")
                refreshAll()
                startPresenceHeartbeat()
            }.onFailure { err ->
                _state.value = _state.value.copy(loading = false, statusMessage = err.message ?: "Sign-in failed")
            }
        }
    }

    fun signUp(email: String, password: String, username: String, displayName: String) {
        viewModelScope.launch {
            _state.value = _state.value.copy(loading = true, statusMessage = "")
            val res = repo.signUp(email, password, username, displayName)
            res.onSuccess { prof ->
                _state.value = _state.value.copy(signedIn = true, loading = false, profile = prof, statusMessage = "")
                refreshAll()
                startPresenceHeartbeat()
            }.onFailure { err ->
                _state.value = _state.value.copy(loading = false, statusMessage = err.message ?: "Sign-up failed")
            }
        }
    }

    fun signOut() {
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
        viewModelScope.launch {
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

    fun startChatWith(peer: UserProfile, privateMode: Boolean) {
        viewModelScope.launch {
            val res = repo.startDirectChat(peer, privateMode)
            res.onSuccess { conv ->
                openConversation(conv)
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
        _state.value = _state.value.copy(
            activeConversation = conv,
            disappearingSeconds = conv.defaultExpirySeconds,
            messages = repo.cachedMessages(conv.id),
            statusMessage = "",
            peerPresence = null,
            peerTyping = false,
            peerLastReadAt = null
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
            onError = { message ->
                if (_state.value.activeConversation?.id == conv.id) _state.value = _state.value.copy(statusMessage = message)
            }
        )
        refreshMessages(conv.id)
    }

    fun closeConversation() {
        realtimeSubscription?.close()
        realtimeSubscription = null
        peerPresenceJob?.cancel()
        peerTypingJob?.cancel()
        _state.value = _state.value.copy(activeConversation = null, messages = emptyList(), peerPresence = null, peerTyping = false, peerLastReadAt = null)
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

    fun sendMessage(text: String, replyToId: String? = null) {
        val conv = _state.value.activeConversation ?: return
        if (text.isBlank()) return
        realtimeSubscription?.sendTyping(false)
        viewModelScope.launch {
            _state.value = _state.value.copy(sendingMessage = true, statusMessage = "")
            val result = repo.sendMessage(conv.id, text, _state.value.disappearingSeconds, replyToId)
            _state.value = _state.value.copy(
                sendingMessage = false,
                statusMessage = result.exceptionOrNull()?.message ?: ""
            )
            if (result.isSuccess) refreshMessages(conv.id)
        }
    }

    fun sendAttachment(fileName: String, mimeType: String, bytes: ByteArray, replyToId: String? = null) {
        val conv = _state.value.activeConversation ?: return
        realtimeSubscription?.sendTyping(false)
        viewModelScope.launch {
            _state.value = _state.value.copy(sendingMessage = true, statusMessage = "")
            val result = repo.sendAttachment(conv.id, fileName, mimeType, bytes, _state.value.disappearingSeconds, replyToId)
            _state.value = _state.value.copy(sendingMessage = false, statusMessage = result.exceptionOrNull()?.message ?: "")
            if (result.isSuccess) refreshMessages(conv.id)
        }
    }

    fun editMessage(messageId: String, newText: String) {
        if (newText.isBlank()) return
        val convId = _state.value.activeConversation?.id ?: return
        viewModelScope.launch {
            val result = repo.editMessage(messageId, newText)
            _state.value = _state.value.copy(statusMessage = result.exceptionOrNull()?.message ?: "Message updated.")
            if (result.isSuccess) refreshMessages(convId)
        }
    }

    fun downloadAttachment(message: ChatMessage) {
        if (message.attachment == null || _state.value.downloadingMessageId != null) return
        viewModelScope.launch {
            _state.value = _state.value.copy(downloadingMessageId = message.id, statusMessage = "Downloading to this phone…")
            val downloaded = repo.downloadAttachment(message)
            if (downloaded.isFailure) {
                _state.value = _state.value.copy(downloadingMessageId = null, statusMessage = downloaded.exceptionOrNull()?.message ?: "Download failed")
                return@launch
            }
            val savedPath = runCatching { saveDownload(downloaded.getOrThrow()) }.getOrElse {
                _state.value = _state.value.copy(downloadingMessageId = null, statusMessage = it.message ?: "Could not save file to this phone")
                return@launch
            }
            val acknowledged = repo.acknowledgeDownloaded(message)
            val refreshed = repo.fetchMessages(message.conversationId).getOrNull()
            _state.value = _state.value.copy(
                downloadingMessageId = null,
                messages = refreshed ?: _state.value.messages,
                statusMessage = if (acknowledged.isSuccess) "Saved to Downloads: $savedPath. Temporary cloud copy removed." else "Saved to this phone. Temporary cloud cleanup will retry."
            )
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

    fun postMoment(text: String, visibility: String, imageBytes: ByteArray?, mimeType: String?, allowDownload: Boolean, allowReshare: Boolean) {
        if (text.isBlank() && (imageBytes == null || imageBytes.isEmpty())) return
        viewModelScope.launch {
            _state.value = _state.value.copy(loading = true, statusMessage = "")
            val res = repo.postMoment(text, visibility, imageBytes, mimeType, allowDownload, allowReshare)
            res.onSuccess {
                _state.value = _state.value.copy(loading = false, statusMessage = "Moment published. It expires after 24 hours.")
                refreshAll()
            }.onFailure { err ->
                _state.value = _state.value.copy(loading = false, statusMessage = err.message ?: "Failed to publish Moment")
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
            val result = repo.recordMomentView(moment.id)
            if (result.isSuccess && result.getOrDefault(false)) refreshMoments()
        }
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

    fun updateProfile(displayName: String, about: String) {
        viewModelScope.launch {
            val res = repo.updateAbout(displayName, about)
            res.onSuccess {
                _state.value = _state.value.copy(statusMessage = "Profile updated.")
                refreshAll()
            }.onFailure { err ->
                _state.value = _state.value.copy(statusMessage = err.message ?: "Update failed")
            }
        }
    }
}
