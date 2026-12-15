package com.spectreos.social.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.spectreos.social.data.ChatMessage
import com.spectreos.social.data.ConversationItem
import com.spectreos.social.data.MomentItem
import com.spectreos.social.data.SpectreCloudRepository
import com.spectreos.social.data.UserProfile
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

data class SocialUiState(
    val signedIn: Boolean = false,
    val loading: Boolean = false,
    val statusMessage: String = "",
    val profile: UserProfile? = null,
    val conversations: List<ConversationItem> = emptyList(),
    val activeConversation: ConversationItem? = null,
    val messages: List<ChatMessage> = emptyList(),
    val moments: List<MomentItem> = emptyList(),
    val searchResults: List<UserProfile> = emptyList(),
    val disappearingSeconds: Int? = null
)

class SpectreSocialViewModel(app: Application) : AndroidViewModel(app) {
    private val repo = SpectreCloudRepository(app.applicationContext)
    private val _state = MutableStateFlow(SocialUiState(signedIn = repo.isSignedIn()))
    val state: StateFlow<SocialUiState> = _state.asStateFlow()

    init {
        if (repo.isSignedIn()) {
            refreshAll()
        }
    }

    fun signIn(email: String, password: String) {
        viewModelScope.launch {
            _state.value = _state.value.copy(loading = true, statusMessage = "")
            val res = repo.signIn(email, password)
            res.onSuccess { prof ->
                _state.value = _state.value.copy(signedIn = true, loading = false, profile = prof, statusMessage = "")
                refreshAll()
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
            }.onFailure { err ->
                _state.value = _state.value.copy(loading = false, statusMessage = err.message ?: "Sign-up failed")
            }
        }
    }

    fun signOut() {
        repo.signOut()
        _state.value = SocialUiState(signedIn = false)
    }

    fun refreshAll() {
        viewModelScope.launch {
            val prof = repo.fetchMyProfile().getOrNull()
            val convs = repo.fetchConversations().getOrDefault(emptyList())
            val moments = repo.fetchMoments().getOrDefault(emptyList())
            _state.value = _state.value.copy(
                profile = prof ?: _state.value.profile,
                conversations = convs,
                moments = moments
            )
        }
    }

    fun searchUsers(query: String) {
        viewModelScope.launch {
            val res = repo.searchByUsername(query).getOrDefault(emptyList())
            _state.value = _state.value.copy(searchResults = res)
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

    fun openConversation(conv: ConversationItem) {
        _state.value = _state.value.copy(activeConversation = conv, disappearingSeconds = conv.defaultExpirySeconds)
        refreshMessages(conv.id)
    }

    fun closeConversation() {
        _state.value = _state.value.copy(activeConversation = null, messages = emptyList())
    }

    fun refreshMessages(convId: String) {
        viewModelScope.launch {
            val msgs = repo.fetchMessages(convId).getOrDefault(emptyList())
            _state.value = _state.value.copy(messages = msgs)
        }
    }

    fun setDisappearing(seconds: Int?) {
        _state.value = _state.value.copy(disappearingSeconds = seconds)
    }

    fun sendMessage(text: String) {
        val conv = _state.value.activeConversation ?: return
        if (text.isBlank()) return
        viewModelScope.launch {
            repo.sendMessage(conv.id, text, _state.value.disappearingSeconds)
            refreshMessages(conv.id)
        }
    }

    fun postMoment(text: String, visibility: String) {
        if (text.isBlank()) return
        viewModelScope.launch {
            val res = repo.postMoment(text, visibility)
            res.onSuccess {
                _state.value = _state.value.copy(statusMessage = "Moment published (expires in 24h).")
                refreshAll()
            }.onFailure { err ->
                _state.value = _state.value.copy(statusMessage = err.message ?: "Failed to publish Moment")
            }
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
