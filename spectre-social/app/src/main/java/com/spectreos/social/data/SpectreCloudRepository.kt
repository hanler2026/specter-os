package com.spectreos.social.data

import android.content.Context
import com.spectreos.social.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.time.Instant
import java.util.Locale
import java.util.UUID
import okhttp3.OkHttpClient

private fun JSONObject.optCleanString(key: String): String? {
    if (isNull(key)) return null
    val v = optString(key)
    return v.takeIf { it.isNotBlank() && !it.equals("null", ignoreCase = true) }
}

data class NotificationItem(
    val id: String,
    val kind: String,
    val title: String,
    val body: String,
    val actorUsername: String,
    val actorAvatarUrl: String,
    val createdAt: String,
    val targetId: String = ""
)

data class SupportMessageItem(
    val id: String,
    val fromAdmin: Boolean,
    val senderLabel: String,
    val body: String,
    val createdAt: String
)

data class LocalMediaEntry(
    val path: String,
    val name: String,
    val sizeBytes: Long
)

data class AppPrefs(
    val isLightMode: Boolean = false,
    val globalChatTheme: String = "obsidian",
    val globalChatWallpaper: String = "",
    val notifMessages: Boolean = true,
    val notifSounds: Boolean = true,
    val notifVibrate: Boolean = true,
    val notifTone: String = "Chime",
    val notifMoments: Boolean = true,
    val notifRequests: Boolean = true,
    val mobileImages: Boolean = true,
    val mobileAudio: Boolean = true,
    val mobileDocs: Boolean = false,
    val wifiImages: Boolean = true,
    val wifiAudio: Boolean = true,
    val wifiDocs: Boolean = true,
    val hdMediaQuality: Boolean = false
)

data class UserProfile(
    val id: String,
    val username: String,
    val displayName: String,
    val about: String = "",
    val avatarUrl: String = "",
    val showActivity: Boolean = true,
    val lastSeenAt: String? = null,
    val connectionState: String = "none",
    val showReadReceipts: Boolean = true,
    val accountStatus: String = "active",
    val dormantAt: String? = null,
    val reactivateAt: String? = null,
    val deletionRequestedAt: String? = null,
    val phoneNumber: String = "",
    val showOnlineStatus: Boolean = true,
    val showLastSeen: Boolean = true,
    val showChatReadReceipts: Boolean = true,
    val showMomentViews: Boolean = true,
    val usernameChangedAt: String? = null
)

data class ConversationItem(
    val id: String,
    val title: String,
    val isGroup: Boolean,
    val isPrivateMode: Boolean,
    val defaultExpirySeconds: Int?,
    val peerId: String? = null,
    val peerAvatarUrl: String = "",
    val peerShowActivity: Boolean = false,
    val peerLastSeenAt: String? = null,
    val lastMessage: String = "",
    val isPinned: Boolean = false,
    val markedUnread: Boolean = false,
    val peerUnavailable: Boolean = false,
    val isArchived: Boolean = false,
    val isRestricted: Boolean = false
)

data class ChatMessage(
    val id: String,
    val conversationId: String,
    val senderId: String,
    val body: String,
    val viewOnce: Boolean = false,
    val expiresAt: String? = null,
    val createdAt: String = "",
    val replyToId: String? = null,
    val editedAt: String? = null,
    val attachment: MessageAttachment? = null,
    val deletedForEveryone: Boolean = false,
    val scheduledFor: String? = null,
    val ghostConsumedBy: List<String> = emptyList(),
    val localFilePath: String? = null
)

data class MessageAttachment(
    val id: String,
    val storagePath: String,
    val mimeType: String,
    val sizeBytes: Long,
    val remoteAvailable: Boolean,
    val downloadedBy: List<String> = emptyList(),
    val signedUrl: String = "",
    val fileName: String = storagePath.substringAfterLast('/')
)

data class PresenceInfo(val isOnline: Boolean, val lastSeenAt: String?, val isHidden: Boolean)

data class DownloadedAttachment(val bytes: ByteArray, val mimeType: String, val fileName: String)

data class MomentItem(
    val id: String,
    val userId: String,
    val authorUsername: String,
    val contentText: String,
    val visibility: String,
    val expiresAt: String,
    val mediaType: String = "text",
    val mediaUrl: String = "",
    val authorDisplayName: String = "",
    val authorAvatarUrl: String = "",
    val likeCount: Int = 0,
    val viewCount: Int = 0,
    val likedByMe: Boolean = false,
    val viewedByMe: Boolean = false,
    val allowDownload: Boolean = false,
    val allowReshare: Boolean = false,
    val allowReplies: Boolean = true,
    val allowComments: Boolean = true,
    val commentsVisibility: String = "public",
    val scheduledFor: String? = null,
    val commentCount: Int = 0,
    val createdAt: String = "",
    val isMutedByMe: Boolean = false,
    val localCachePath: String? = null
)

data class MomentCommentItem(
    val id: String,
    val statusId: String,
    val authorId: String,
    val authorUsername: String,
    val authorDisplayName: String,
    val authorAvatarUrl: String,
    val body: String,
    val isHiddenFromPublic: Boolean,
    val likeCount: Int,
    val likedByMe: Boolean,
    val createdAt: String
)

data class MomentEngagementItem(
    val userId: String,
    val username: String,
    val displayName: String,
    val avatarUrl: String,
    val viewed: Boolean,
    val liked: Boolean
)

class SpectreCloudRepository(private val appContext: Context) {
    private val prefs = appContext.getSharedPreferences("spectre_social_session", Context.MODE_PRIVATE)
    private val baseUrl = BuildConfig.SPECTRE_CLOUD_URL.trimEnd('/')
    private val anonKey = BuildConfig.SPECTRE_CLOUD_KEY
    private val realtimeClient = OkHttpClient.Builder().pingInterval(25, java.util.concurrent.TimeUnit.SECONDS).build()

    var accessToken: String?
        get() = prefs.getString("access_token", null)
        set(value) = prefs.edit().putString("access_token", value).apply()

    var currentUserId: String?
        get() = prefs.getString("user_id", null)
        set(value) = prefs.edit().putString("user_id", value).apply()

    private var refreshToken: String?
        get() = prefs.getString("refresh_token", null)
        set(value) = prefs.edit().putString("refresh_token", value).apply()

    private var tokenExpiresAt: Long
        get() = prefs.getLong("token_expires_at", 0L)
        set(value) = prefs.edit().putLong("token_expires_at", value).apply()

    fun isSignedIn(): Boolean = !accessToken.isNullOrBlank() && !currentUserId.isNullOrBlank()

    fun hasSeenWelcome(): Boolean = prefs.getBoolean("has_seen_welcome_v1", false) || isSignedIn()
    fun markWelcomeSeen() { prefs.edit().putBoolean("has_seen_welcome_v1", true).apply() }

    suspend fun sendPasswordReset(identifier: String): Result<Unit> = withContext(Dispatchers.IO) {
        val raw = identifier.trim()
        if (raw.isBlank()) return@withContext Result.failure(IllegalArgumentException("Enter your username or email."))
        val emailToUse = if (android.util.Patterns.EMAIL_ADDRESS.matcher(raw).matches()) {
            raw.lowercase(Locale.ROOT)
        } else {
            val (resCode, resText) = request(
                "/rest/v1/rpc/spectre_resolve_login_email", "POST",
                JSONObject().put("identifier", raw), useUserToken = false
            )
            val resolved = if (resCode in 200..299) resText.trim().trim('"') else ""
            if (resolved.isBlank() || resolved == "null") {
                return@withContext Result.failure(Exception("We could not find an account matching that username."))
            }
            resolved
        }
        val (code, text) = request("/auth/v1/recover", "POST", JSONObject().put("email", emailToUse), useUserToken = false)
        if (code in 200..299) Result.success(Unit)
        else Result.failure(Exception(parseError(text, "Could not send password reset email. Please try again.")))
    }

    fun signOut() {
        prefs.edit().clear().apply()
    }

    @Synchronized
    private fun request(
        path: String,
        method: String = "GET",
        body: JSONObject? = null,
        extraHeaders: Map<String, String> = emptyMap(),
        useUserToken: Boolean = true
    ): Pair<Int, String> {
        if (useUserToken) refreshSessionIfNeeded()
        val response = performRequest(path, method, body, extraHeaders, useUserToken)
        if (useUserToken && response.first == 401 && refreshSessionIfNeeded(force = true)) {
            return performRequest(path, method, body, extraHeaders, useUserToken)
        }
        return response
    }

    private fun performRequest(
        path: String,
        method: String,
        body: JSONObject?,
        extraHeaders: Map<String, String>,
        useUserToken: Boolean
    ): Pair<Int, String> {
        return try {
            val conn = (URL("$baseUrl$path").openConnection() as HttpURLConnection).apply {
                requestMethod = method
                connectTimeout = 12000
                readTimeout = 15000
                setRequestProperty("apikey", anonKey)
                setRequestProperty("Content-Type", "application/json")
                val token = if (useUserToken && !accessToken.isNullOrBlank()) accessToken else anonKey
                setRequestProperty("Authorization", "Bearer $token")
                extraHeaders.forEach { (k, v) -> setRequestProperty(k, v) }
            }
            try {
                if (body != null) {
                    conn.doOutput = true
                    OutputStreamWriter(conn.outputStream).use { it.write(body.toString()) }
                }
                val code = conn.responseCode
                val stream = if (code in 200..299) conn.inputStream else conn.errorStream
                code to (stream?.bufferedReader()?.use { it.readText() } ?: "")
            } finally {
                conn.disconnect()
            }
        } catch (error: Exception) {
            -1 to (error.message ?: "Network request failed")
        }
    }

    @Synchronized
    private fun refreshSessionIfNeeded(force: Boolean = false): Boolean {
        val refresh = refreshToken ?: return false
        if (!force && tokenExpiresAt != 0L && tokenExpiresAt > System.currentTimeMillis() + 90_000L) return true
        val (code, text) = performRequest(
            "/auth/v1/token?grant_type=refresh_token", "POST",
            JSONObject().put("refresh_token", refresh), emptyMap(), useUserToken = false
        )
        if (code !in 200..299) return false
        return runCatching {
            val json = JSONObject(text)
            val token = json.optString("access_token")
            if (token.isBlank()) return@runCatching false
            accessToken = token
            refreshToken = json.optString("refresh_token").takeIf { it.isNotBlank() } ?: refreshToken
            tokenExpiresAt = System.currentTimeMillis() + json.optLong("expires_in", 3600L) * 1000L
            true
        }.getOrDefault(false)
    }

    private fun persistSession(json: JSONObject, uid: String, token: String) {
        accessToken = token
        currentUserId = uid
        refreshToken = json.optString("refresh_token").takeIf { it.isNotBlank() } ?: refreshToken
        tokenExpiresAt = System.currentTimeMillis() + json.optLong("expires_in", 3600L) * 1000L
    }

    private fun cacheKey(name: String) = "${currentUserId ?: "anonymous"}_$name"

    fun cachedProfile(): UserProfile? = runCatching {
        prefs.getString(cacheKey("profile"), null)?.let { profileFromJson(JSONObject(it)) }
    }.getOrNull()

    fun cachedConversations(): List<ConversationItem> = cachedList("conversations", ::conversationFromJson)
    fun cachedMoments(): List<MomentItem> = cachedList("moments", ::momentFromJson)
    fun cachedConnections(): List<UserProfile> = cachedList("connections", ::profileFromJson)
    fun cachedConnectionRequests(): List<UserProfile> = cachedList("connection_requests", ::profileFromJson)
    fun cachedMessages(conversationId: String): List<ChatMessage> = cachedList("messages_$conversationId", ::messageFromJson)

    private fun <T> cachedList(key: String, decode: (JSONObject) -> T): List<T> = runCatching {
        val arr = JSONArray(prefs.getString(cacheKey(key), "[]"))
        (0 until arr.length()).map { decode(arr.getJSONObject(it)) }
    }.getOrDefault(emptyList())

    private fun saveList(key: String, values: List<JSONObject>) {
        prefs.edit().putString(cacheKey(key), JSONArray(values).toString()).apply()
    }

    private fun cacheProfile(profile: UserProfile) {
        val json = userProfileJson(profile)
            .put("show_activity", profile.showActivity).put("last_seen_at", profile.lastSeenAt ?: JSONObject.NULL)
            .put("show_read_receipts", profile.showReadReceipts)
            .put("account_status", profile.accountStatus)
            .put("dormant_at", profile.dormantAt ?: JSONObject.NULL)
            .put("reactivate_at", profile.reactivateAt ?: JSONObject.NULL)
            .put("deletion_requested_at", profile.deletionRequestedAt ?: JSONObject.NULL)
            .put("phone_number", profile.phoneNumber)
        prefs.edit().putString(cacheKey("profile"), json.toString()).apply()
    }

    private fun userProfileJson(profile: UserProfile) = JSONObject()
        .put("id", profile.id).put("username", profile.username).put("display_name", profile.displayName)
        .put("about", profile.about).put("avatar_url", profile.avatarUrl).put("connection_state", profile.connectionState)

    private fun conversationJson(c: ConversationItem) = JSONObject()
        .put("id", c.id).put("title", c.title).put("is_group", c.isGroup).put("is_private_mode", c.isPrivateMode)
        .put("default_expiry_seconds", c.defaultExpirySeconds ?: JSONObject.NULL).put("peer_id", c.peerId ?: JSONObject.NULL)
        .put("peer_avatar_url", c.peerAvatarUrl).put("peer_show_activity", c.peerShowActivity)
        .put("peer_last_seen_at", c.peerLastSeenAt ?: JSONObject.NULL).put("last_message", c.lastMessage)
        .put("is_pinned", c.isPinned).put("marked_unread", c.markedUnread).put("peer_unavailable", c.peerUnavailable)
        .put("is_archived", c.isArchived).put("is_restricted", c.isRestricted)

    private fun messageJson(m: ChatMessage) = JSONObject()
        .put("id", m.id).put("conversation_id", m.conversationId).put("sender_id", m.senderId)
        .put("body", m.body).put("view_once", m.viewOnce).put("expires_at", m.expiresAt ?: JSONObject.NULL)
        .put("created_at", m.createdAt).put("reply_to_id", m.replyToId ?: JSONObject.NULL)
        .put("edited_at", m.editedAt ?: JSONObject.NULL)
        .put("deleted_for_everyone", m.deletedForEveryone)
        .put("scheduled_for", m.scheduledFor ?: JSONObject.NULL)
        .put("ghost_consumed_by", JSONArray(m.ghostConsumedBy))
        .put("local_file_path", m.localFilePath ?: JSONObject.NULL)
        .put("attachment", m.attachment?.let(::attachmentJson) ?: JSONObject.NULL)

    private fun attachmentJson(a: MessageAttachment) = JSONObject()
        .put("id", a.id).put("storage_path", a.storagePath).put("mime_type", a.mimeType)
        .put("size_bytes", a.sizeBytes).put("remote_available", a.remoteAvailable)
        .put("downloaded_by", JSONArray(a.downloadedBy)).put("signed_url", a.signedUrl).put("file_name", a.fileName)

    private fun profileFromJson(o: JSONObject) = UserProfile(
        o.optString("id"), o.optString("username"), o.optString("display_name"),
        o.optString("about"), o.optString("avatar_url"), o.optBoolean("show_activity", true),
        o.optCleanString("last_seen_at"), o.optString("connection_state", "none"),
        o.optBoolean("show_read_receipts", true),
        o.optString("account_status", "active"),
        o.optCleanString("dormant_at"),
        o.optCleanString("reactivate_at"),
        o.optCleanString("deletion_requested_at"),
        o.optString("phone_number")
    )

    private fun conversationFromJson(o: JSONObject) = ConversationItem(
        o.optString("id"), o.optString("title"), o.optBoolean("is_group"),
        o.optBoolean("is_private_mode"), if (o.isNull("default_expiry_seconds")) null else o.optInt("default_expiry_seconds"),
        o.optCleanString("peer_id"), o.optString("peer_avatar_url"),
        o.optBoolean("peer_show_activity"), o.optCleanString("peer_last_seen_at"),
        o.optString("last_message"), o.optBoolean("is_pinned"), o.optBoolean("marked_unread"), o.optBoolean("peer_unavailable"),
        o.optBoolean("is_archived"), o.optBoolean("is_restricted")
    )

    private fun messageFromJson(o: JSONObject) = ChatMessage(
        o.optString("id"), o.optString("conversation_id"), o.optString("sender_id"),
        o.optString("body"), o.optBoolean("view_once"), o.optCleanString("expires_at"),
        o.optString("created_at"), o.optCleanString("reply_to_id"),
        o.optCleanString("edited_at"), o.optJSONObject("attachment")?.let(::attachmentFromJson),
        o.optBoolean("deleted_for_everyone"),
        o.optCleanString("scheduled_for"),
        buildList {
            val arr = o.optJSONArray("ghost_consumed_by") ?: JSONArray()
            for (i in 0 until arr.length()) add(arr.optString(i))
        },
        o.optCleanString("local_file_path")
    )

    private fun attachmentFromJson(o: JSONObject) = MessageAttachment(
        o.optString("id"), o.optString("storage_path"), o.optString("mime_type"), o.optLong("size_bytes"),
        o.optBoolean("remote_available", true), buildList {
            val ids = o.optJSONArray("downloaded_by") ?: JSONArray()
            for (i in 0 until ids.length()) add(ids.optString(i))
        }, o.optString("signed_url"), o.optString("file_name", o.optString("storage_path").substringAfterLast('/'))
    )

    private fun momentFromJson(o: JSONObject) = MomentItem(
        o.optString("id"), o.optString("user_id"), o.optString("author_username"),
        o.optString("content_text"), o.optString("visibility"), o.optString("expires_at"),
        o.optString("media_type", "text"), o.optString("media_url"),
        o.optString("author_display_name"), o.optString("author_avatar_url"),
        o.optInt("like_count"), o.optInt("view_count"), o.optBoolean("liked_by_me"), o.optBoolean("viewed_by_me"),
        o.optBoolean("allow_download"), o.optBoolean("allow_reshare"),
        o.optBoolean("allow_replies", true), o.optBoolean("allow_comments", true),
        o.optString("comments_visibility", "public"),
        o.optCleanString("scheduled_for"),
        o.optInt("comment_count"),
        o.optString("created_at"),
        o.optBoolean("is_muted_by_me"),
        o.optCleanString("local_cache_path")
    )

    suspend fun checkUsernameAvailable(usernameRaw: String): Result<Boolean> = withContext(Dispatchers.IO) {
        val cleanUser = usernameRaw.trim().removePrefix("@").lowercase(Locale.ROOT)
        if (!Regex("^[a-z0-9][a-z0-9._]{1,22}[a-z0-9]$").matches(cleanUser) ||
            listOf("..", "._", "_.").any(cleanUser::contains)) {
            return@withContext Result.success(false)
        }
        val (code, text) = request(
            "/rest/v1/rpc/spectre_username_available", "POST",
            JSONObject().put("candidate", cleanUser), useUserToken = false
        )
        if (code !in 200..299) {
            return@withContext Result.failure(Exception("Could not verify username availability. Check your connection."))
        }
        Result.success(text.trim().equals("true", ignoreCase = true))
    }

    suspend fun signUp(email: String, password: String, usernameRaw: String, displayName: String): Result<UserProfile> =
        withContext(Dispatchers.IO) {
            val cleanUser = usernameRaw.trim().removePrefix("@").lowercase(Locale.ROOT)
            if (!Regex("^[a-z0-9][a-z0-9._]{1,22}[a-z0-9]$").matches(cleanUser) ||
                listOf("..", "._", "_.").any(cleanUser::contains)) {
                return@withContext Result.failure(IllegalArgumentException("Use 3-24 lowercase letters or numbers, with single dots or underscores between them."))
            }
            if (!android.util.Patterns.EMAIL_ADDRESS.matcher(email.trim()).matches()) {
                return@withContext Result.failure(IllegalArgumentException("Enter a valid email address."))
            }
            if (password.length < 8) {
                return@withContext Result.failure(IllegalArgumentException("Use a password with at least 8 characters."))
            }
            if (displayName.trim().isBlank()) {
                return@withContext Result.failure(IllegalArgumentException("Enter the name you want people to see."))
            }
            val (availabilityCode, availabilityText) = request(
                "/rest/v1/rpc/spectre_username_available", "POST",
                JSONObject().put("candidate", cleanUser), useUserToken = false
            )
            if (availabilityCode !in 200..299) {
                return@withContext Result.failure(Exception("Could not verify username availability. Please try again."))
            }
            if (!availabilityText.trim().equals("true", ignoreCase = true)) {
                return@withContext Result.failure(Exception("Username @$cleanUser is already taken. Account was not created."))
            }
            val payload = JSONObject()
                .put("email", email.trim())
                .put("password", password)
                .put("data", JSONObject().put("username", cleanUser).put("display_name", displayName.trim()))

            val (code, text) = request("/auth/v1/signup", "POST", payload, useUserToken = false)
            if (code !in 200..299) {
                return@withContext Result.failure(Exception(parseError(text, "Sign-up failed ($code)")))
            }
            val json = JSONObject(text)
            val uid = json.optJSONObject("user")?.optString("id") ?: json.optString("id")
            val token = json.optString("access_token")
            if (uid.isBlank() || token.isBlank()) {
                return@withContext Result.failure(Exception("Your Spectre ID is saved. Check your email to confirm it, then sign in."))
            }
            persistSession(json, uid, token)
            val profileBody = JSONObject()
                .put("id", uid)
                .put("username", cleanUser)
                .put("display_name", displayName.trim())
            val (profileCode, profileText) = request(
                "/rest/v1/profiles?on_conflict=id", "POST", profileBody,
                extraHeaders = mapOf("Prefer" to "resolution=merge-duplicates,return=representation")
            )
            if (profileCode !in 200..299) {
                val duplicate = profileText.contains("23505") || profileText.contains("unique", ignoreCase = true)
                return@withContext Result.failure(Exception(if (duplicate) "Username @$cleanUser is already taken. Try another." else parseError(profileText, "Your account was created, but its profile could not be saved.")))
            }
            fetchMyProfile()
        }

    suspend fun signIn(identifier: String, password: String): Result<UserProfile> = withContext(Dispatchers.IO) {
        val raw = identifier.trim()
        val emailToUse = if (android.util.Patterns.EMAIL_ADDRESS.matcher(raw).matches()) {
            raw.lowercase(Locale.ROOT)
        } else {
            val (resCode, resText) = request(
                "/rest/v1/rpc/spectre_resolve_login_email", "POST",
                JSONObject().put("identifier", raw), useUserToken = false
            )
            if (resCode !in 200..299) {
                return@withContext Result.failure(Exception("Could not look up that Spectre username. Try again."))
            }
            val resolved = resText.trim().trim('"')
            if (resolved.isBlank() || resolved == "null") {
                return@withContext Result.failure(Exception("Invalid username or password."))
            }
            resolved
        }
        val payload = JSONObject().put("email", emailToUse).put("password", password)
        val (code, text) = request("/auth/v1/token?grant_type=password", "POST", payload, useUserToken = false)
        if (code !in 200..299) {
            return@withContext Result.failure(Exception(parseError(text, "Invalid username, email, or password.")))
        }
        val json = JSONObject(text)
        val uid = json.optJSONObject("user")?.optString("id") ?: ""
        val token = json.optString("access_token")
        if (uid.isBlank() || token.isBlank()) {
            return@withContext Result.failure(Exception("Authentication response missing session token"))
        }
        persistSession(json, uid, token)
        fetchMyProfile()
    }

    suspend fun fetchMyProfile(): Result<UserProfile> = withContext(Dispatchers.IO) {
        val uid = currentUserId ?: return@withContext Result.failure(Exception("Not signed in"))
        request("/rest/v1/rpc/spectre_check_account_status", "POST", JSONObject())
        val (code, text) = request("/rest/v1/profiles?id=eq.$uid&select=id,username,display_name,about,avatar_url,show_activity,last_seen_at,show_read_receipts,account_status,dormant_at,reactivate_at,deletion_requested_at,phone_number,show_online_status,show_last_seen,show_chat_read_receipts,show_moment_views,username_changed_at")
        if (code !in 200..299) return@withContext Result.failure(Exception("Failed to load profile"))
        val arr = JSONArray(text)
        if (arr.length() == 0) return@withContext Result.failure(Exception("Your Spectre ID profile is not ready yet."))
        val o = arr.getJSONObject(0)
        val profile = UserProfile(
                id = o.optString("id"),
                username = o.optString("username"),
                displayName = o.optString("display_name"),
                about = o.optString("about"),
                avatarUrl = o.optString("avatar_url"),
                showActivity = o.optBoolean("show_activity", true),
                lastSeenAt = o.optCleanString("last_seen_at"),
                showReadReceipts = o.optBoolean("show_read_receipts", true),
                accountStatus = o.optString("account_status", "active"),
                dormantAt = o.optCleanString("dormant_at"),
                reactivateAt = o.optCleanString("reactivate_at"),
                deletionRequestedAt = o.optCleanString("deletion_requested_at"),
                phoneNumber = o.optString("phone_number"),
                showOnlineStatus = o.optBoolean("show_online_status", true),
                showLastSeen = o.optBoolean("show_last_seen", true),
                showChatReadReceipts = o.optBoolean("show_chat_read_receipts", true),
                showMomentViews = o.optBoolean("show_moment_views", true),
                usernameChangedAt = o.optCleanString("username_changed_at")
            )
        cacheProfile(profile)
        Result.success(profile)
    }

    suspend fun updateAbout(displayName: String, about: String, phoneNumber: String = ""): Result<Unit> = withContext(Dispatchers.IO) {
        val uid = currentUserId ?: return@withContext Result.failure(Exception("Not signed in"))
        val body = JSONObject()
            .put("display_name", displayName.trim())
            .put("about", about.trim())
            .put("phone_number", phoneNumber.trim())
        val (code, text) = request("/rest/v1/profiles?id=eq.$uid", "PATCH", body)
        if (code in 200..299) {
            cachedProfile()?.let { cacheProfile(it.copy(displayName = displayName.trim(), about = about.trim(), phoneNumber = phoneNumber.trim())) }
            Result.success(Unit)
        } else Result.failure(Exception(parseError(text, "Update failed")))
    }

    suspend fun changeUsername(newUsername: String): Result<String> = withContext(Dispatchers.IO) {
        val (code, text) = request("/rest/v1/rpc/spectre_change_username", "POST", JSONObject().put("new_username", newUsername))
        if (code in 200..299) {
            val clean = text.trim().trim('"')
            cachedProfile()?.let { cacheProfile(it.copy(username = clean)) }
            Result.success(clean)
        } else Result.failure(Exception(parseError(text, "Could not change username")))
    }

    suspend fun requestEmailChangeVerified(currentPassword: String, newEmail: String): Result<Unit> = withContext(Dispatchers.IO) {
        val verified = verifyAccountPassword(currentPassword).getOrDefault(false)
        if (!verified) return@withContext Result.failure(Exception("Current password is incorrect."))
        val (code, text) = request("/rest/v1/rpc/spectre_request_email_change", "POST", JSONObject().put("new_email", newEmail.trim()))
        if (code in 200..299) Result.success(Unit)
        else Result.failure(Exception(parseError(text, "Could not submit email change request.")))
    }

    suspend fun updateAuthPasswordVerified(oldPassword: String, newPassword: String): Result<Unit> = withContext(Dispatchers.IO) {
        if (oldPassword.isBlank()) return@withContext Result.failure(IllegalArgumentException("Enter your current password."))
        if (newPassword.length < 8) return@withContext Result.failure(IllegalArgumentException("Use a new password with at least 8 characters."))
        val verified = verifyAccountPassword(oldPassword).getOrDefault(false)
        if (!verified) return@withContext Result.failure(Exception("Current password is incorrect. Password was not changed."))
        val (code, text) = request("/auth/v1/user", "PUT", JSONObject().put("password", newPassword))
        if (code in 200..299) Result.success(Unit) else Result.failure(Exception(parseError(text, "Could not update password")))
    }

    suspend fun updateGranularPrivacy(
        onlineStatus: Boolean? = null,
        lastSeen: Boolean? = null,
        chatReceipts: Boolean? = null,
        momentViews: Boolean? = null
    ): Result<Unit> = withContext(Dispatchers.IO) {
        val body = JSONObject()
            .put("p_online", onlineStatus ?: JSONObject.NULL)
            .put("p_last_seen", lastSeen ?: JSONObject.NULL)
            .put("p_chat_receipts", chatReceipts ?: JSONObject.NULL)
            .put("p_moment_views", momentViews ?: JSONObject.NULL)
        val (code, text) = request("/rest/v1/rpc/spectre_update_privacy", "POST", body)
        if (code in 200..299) Result.success(Unit) else Result.failure(Exception(parseError(text, "Could not update privacy setting")))
    }

    fun loadAppPrefs(): AppPrefs = AppPrefs(
        isLightMode = prefs.getBoolean("pref_light_mode", false),
        globalChatTheme = prefs.getString("pref_global_chat_theme", "obsidian") ?: "obsidian",
        globalChatWallpaper = prefs.getString("pref_global_chat_wallpaper", "") ?: "",
        notifMessages = prefs.getBoolean("pref_notif_messages", true),
        notifSounds = prefs.getBoolean("pref_notif_sounds", true),
        notifVibrate = prefs.getBoolean("pref_notif_vibrate", true),
        notifTone = prefs.getString("pref_notif_tone", "Chime") ?: "Chime",
        notifMoments = prefs.getBoolean("pref_notif_moments", true),
        notifRequests = prefs.getBoolean("pref_notif_requests", true),
        mobileImages = prefs.getBoolean("pref_mob_img", true),
        mobileAudio = prefs.getBoolean("pref_mob_aud", true),
        mobileDocs = prefs.getBoolean("pref_mob_doc", false),
        wifiImages = prefs.getBoolean("pref_wifi_img", true),
        wifiAudio = prefs.getBoolean("pref_wifi_aud", true),
        wifiDocs = prefs.getBoolean("pref_wifi_doc", true),
        hdMediaQuality = prefs.getBoolean("pref_hd_media", false)
    )

    fun saveAppPrefs(p: AppPrefs) {
        prefs.edit()
            .putBoolean("pref_light_mode", p.isLightMode)
            .putString("pref_global_chat_theme", p.globalChatTheme)
            .putString("pref_global_chat_wallpaper", p.globalChatWallpaper)
            .putBoolean("pref_notif_messages", p.notifMessages)
            .putBoolean("pref_notif_sounds", p.notifSounds)
            .putBoolean("pref_notif_vibrate", p.notifVibrate)
            .putString("pref_notif_tone", p.notifTone)
            .putBoolean("pref_notif_moments", p.notifMoments)
            .putBoolean("pref_notif_requests", p.notifRequests)
            .putBoolean("pref_mob_img", p.mobileImages)
            .putBoolean("pref_mob_aud", p.mobileAudio)
            .putBoolean("pref_mob_doc", p.mobileDocs)
            .putBoolean("pref_wifi_img", p.wifiImages)
            .putBoolean("pref_wifi_aud", p.wifiAudio)
            .putBoolean("pref_wifi_doc", p.wifiDocs)
            .putBoolean("pref_hd_media", p.hdMediaQuality)
            .apply()
    }

    fun listLocalMediaFiles(): List<LocalMediaEntry> {
        val out = mutableListOf<LocalMediaEntry>()
        listOf(File(appContext.filesDir, "media"), File(appContext.filesDir, "moments_cache")).forEach { root ->
            if (root.exists()) {
                root.walkTopDown().filter { it.isFile }.forEach { f ->
                    out.add(LocalMediaEntry(f.absolutePath, f.name, f.length()))
                }
            }
        }
        return out.sortedByDescending { it.sizeBytes }
    }

    fun deleteLocalMediaFile(path: String): Boolean = runCatching { File(path).delete() }.getOrDefault(false)

    suspend fun updateAuthEmail(newEmail: String): Result<Unit> = withContext(Dispatchers.IO) {
        val (code, text) = request("/auth/v1/user", "PUT", JSONObject().put("email", newEmail.trim()))
        if (code in 200..299) Result.success(Unit) else Result.failure(Exception(parseError(text, "Could not update email")))
    }

    suspend fun updateAuthPassword(newPassword: String): Result<Unit> = withContext(Dispatchers.IO) {
        if (newPassword.length < 8) return@withContext Result.failure(IllegalArgumentException("Use a password with at least 8 characters."))
        val (code, text) = request("/auth/v1/user", "PUT", JSONObject().put("password", newPassword))
        if (code in 200..299) Result.success(Unit) else Result.failure(Exception(parseError(text, "Could not update password")))
    }

    suspend fun setAccountDormant(): Result<Unit> = withContext(Dispatchers.IO) {
        val (code, text) = request("/rest/v1/rpc/spectre_set_account_dormant", "POST", JSONObject())
        if (code in 200..299) Result.success(Unit) else Result.failure(Exception(parseError(text, "Could not set account dormant")))
    }

    suspend fun requestAccountReactivation(): Result<String> = withContext(Dispatchers.IO) {
        val (code, text) = request("/rest/v1/rpc/spectre_request_account_reactivation", "POST", JSONObject())
        if (code in 200..299) Result.success(text.trim().trim('"'))
        else Result.failure(Exception(parseError(text, "Could not schedule reactivation")))
    }

    suspend fun requestAccountDeletion(reason: String): Result<Unit> = withContext(Dispatchers.IO) {
        val (code, text) = request("/rest/v1/rpc/spectre_request_account_deletion", "POST", JSONObject().put("reason_text", reason.trim()))
        if (code in 200..299) Result.success(Unit) else Result.failure(Exception(parseError(text, "Could not submit deletion request")))
    }

    suspend fun updatePresence(showActivity: Boolean? = null): Result<Boolean> = withContext(Dispatchers.IO) {
        val body = JSONObject().put("show_activity", showActivity ?: JSONObject.NULL)
        val (code, text) = request("/rest/v1/rpc/spectre_update_presence", "POST", body)
        if (code in 200..299) {
            val visible = text.trim().equals("true", ignoreCase = true)
            cachedProfile()?.let { cacheProfile(it.copy(showActivity = visible, lastSeenAt = Instant.now().toString())) }
            Result.success(visible)
        } else Result.failure(Exception(parseError(text, "Could not update activity visibility")))
    }

    suspend fun fetchPresence(peerId: String): Result<PresenceInfo> = withContext(Dispatchers.IO) {
        val (code, text) = request("/rest/v1/rpc/spectre_get_presence", "POST", JSONObject().put("peer_id", peerId))
        if (code !in 200..299) return@withContext Result.failure(Exception(parseError(text, "Could not load activity status")))
        val arr = JSONArray(text)
        if (arr.length() == 0) return@withContext Result.failure(Exception("Activity status is unavailable"))
        val row = arr.getJSONObject(0)
        Result.success(PresenceInfo(
            row.optBoolean("is_online"), row.optString("last_seen_at").takeIf { it.isNotBlank() }, row.optBoolean("is_hidden")
        ))
    }

    fun subscribeToConversation(
        conversationId: String,
        onSubscribed: () -> Unit,
        onMessageChange: () -> Unit,
        onReadStateChange: () -> Unit,
        onTyping: (String, Boolean) -> Unit,
        onError: (String) -> Unit
    ): SpectreRealtimeChat {
        val realtimeUrl = baseUrl.replaceFirst("https://", "wss://").replaceFirst("http://", "ws://")
        return SpectreRealtimeChat(
            client = realtimeClient,
            realtimeUrl = realtimeUrl,
            anonKey = anonKey,
            conversationId = conversationId,
            userId = currentUserId.orEmpty(),
            accessToken = { accessToken },
            refreshAccessToken = {
                refreshSessionIfNeeded(force = true)
                accessToken
            },
            onSubscribed = onSubscribed,
            onMessageChange = onMessageChange,
            onReadStateChange = onReadStateChange,
            onTyping = onTyping,
            onError = onError
        )
    }

    suspend fun markConversationReadAndGetPeerCursor(conversationId: String): Result<String?> = withContext(Dispatchers.IO) {
        val (markCode, markText) = request(
            "/rest/v1/rpc/spectre_mark_conversation_read", "POST", JSONObject().put("conversation_id", conversationId)
        )
        if (markCode !in 200..299) return@withContext Result.failure(Exception(parseError(markText, "Could not mark conversation as read")))
        fetchPeerReadCursor(conversationId)
    }

    suspend fun fetchPeerReadCursor(conversationId: String): Result<String?> = withContext(Dispatchers.IO) {
        val (code, text) = request(
            "/rest/v1/rpc/spectre_get_conversation_read_state", "POST", JSONObject().put("conversation_id", conversationId)
        )
        if (code !in 200..299) return@withContext Result.failure(Exception(parseError(text, "Could not load read state")))
        val rows = JSONArray(text)
        Result.success(rows.optJSONObject(0)?.optString("peer_last_read_at")?.takeIf { it.isNotBlank() })
    }

    suspend fun uploadProfilePhoto(bytes: ByteArray, mimeType: String): Result<String> = withContext(Dispatchers.IO) {
        val uid = currentUserId ?: return@withContext Result.failure(Exception("Sign in to add a profile photo."))
        if (bytes.isEmpty() || bytes.size > 5 * 1024 * 1024) {
            return@withContext Result.failure(Exception("Choose an image smaller than 5 MB."))
        }
        val ext = when (mimeType.lowercase(Locale.ROOT)) {
            "image/jpeg", "image/jpg" -> "jpg"
            "image/png" -> "png"
            "image/webp" -> "webp"
            else -> return@withContext Result.failure(Exception("Choose a JPEG, PNG, or WebP image."))
        }
        val objectPath = "$uid/avatar.$ext"
        val upload = runCatching {
            refreshSessionIfNeeded()
            val conn = (URL("$baseUrl/storage/v1/object/spectre-avatars/$objectPath").openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                doOutput = true
                connectTimeout = 20000
                readTimeout = 20000
                setRequestProperty("apikey", anonKey)
                setRequestProperty("Authorization", "Bearer ${accessToken ?: anonKey}")
                setRequestProperty("Content-Type", mimeType)
                setRequestProperty("x-upsert", "true")
            }
            try {
                conn.outputStream.use { it.write(bytes) }
                val code = conn.responseCode
                val stream = if (code in 200..299) conn.inputStream else conn.errorStream
                code to (stream?.bufferedReader()?.use { it.readText() } ?: "")
            } finally { conn.disconnect() }
        }.getOrElse { -1 to (it.message ?: "Image upload failed") }
        if (upload.first !in 200..299) {
            return@withContext Result.failure(Exception(parseError(upload.second, "Profile photo upload failed")))
        }
        val publicUrl = "$baseUrl/storage/v1/object/public/spectre-avatars/$objectPath?v=${System.currentTimeMillis()}"
        val (profileCode, profileText) = request(
            "/rest/v1/profiles?id=eq.$uid", "PATCH", JSONObject().put("avatar_url", publicUrl)
        )
        if (profileCode !in 200..299) {
            return@withContext Result.failure(Exception(parseError(profileText, "Photo uploaded, but your profile could not be updated.")))
        }
        cachedProfile()?.let { cacheProfile(it.copy(avatarUrl = publicUrl)) }
        Result.success(publicUrl)
    }

    suspend fun searchByUsername(query: String): Result<List<UserProfile>> = withContext(Dispatchers.IO) {
        val q = query.trim().removePrefix("@").lowercase(Locale.ROOT)
        if (q.isBlank()) return@withContext Result.success(emptyList())
        val (code, text) = request("/rest/v1/rpc/spectre_search_profiles", "POST", JSONObject().put("search_term", q))
        if (code !in 200..299) return@withContext Result.failure(Exception(parseError(text, "People search is currently unavailable.")))
        val arr = JSONArray(text)
        val out = (0 until arr.length()).map { i ->
            val o = arr.getJSONObject(i)
            UserProfile(
                o.optString("id"), o.optString("username"), o.optString("display_name"),
                o.optString("about"), o.optString("avatar_url"), connectionState = o.optString("connection_state", "none")
            )
        }
        Result.success(out)
    }

    suspend fun fetchConnections(): Result<List<UserProfile>> = withContext(Dispatchers.IO) {
        val (code, text) = request("/rest/v1/rpc/spectre_list_connections", "POST", JSONObject())
        if (code !in 200..299) {
            val cached = cachedConnections()
            return@withContext if (cached.isNotEmpty()) Result.success(cached)
            else Result.failure(Exception(parseError(text, "Could not load connections. Apply migration 006.")))
        }
        val arr = JSONArray(text)
        val users = (0 until arr.length()).map { i ->
            val o = arr.getJSONObject(i)
            UserProfile(o.optString("id"), o.optString("username"), o.optString("display_name"), o.optString("about"), o.optString("avatar_url"), connectionState = "connected")
        }
        saveList("connections", users.map(::userProfileJson))
        Result.success(users)
    }

    suspend fun fetchConnectionRequests(): Result<List<UserProfile>> = withContext(Dispatchers.IO) {
        val (code, text) = request("/rest/v1/rpc/spectre_list_connection_requests", "POST", JSONObject())
        if (code !in 200..299) {
            val cached = cachedConnectionRequests()
            return@withContext if (cached.isNotEmpty()) Result.success(cached)
            else Result.failure(Exception(parseError(text, "Could not load connection requests. Apply migration 006.")))
        }
        val arr = JSONArray(text)
        val users = (0 until arr.length()).map { i ->
            val o = arr.getJSONObject(i)
            UserProfile(o.optString("id"), o.optString("username"), o.optString("display_name"), o.optString("about"), o.optString("avatar_url"), connectionState = "incoming")
        }
        saveList("connection_requests", users.map(::userProfileJson))
        Result.success(users)
    }

    suspend fun requestConnection(peer: UserProfile): Result<String> = withContext(Dispatchers.IO) {
        val (code, text) = request("/rest/v1/rpc/spectre_request_connection", "POST", JSONObject().put("peer_id", peer.id))
        if (code in 200..299) Result.success(text.trim().trim('"'))
        else Result.failure(Exception(parseError(text, "Could not send the connection request")))
    }

    suspend fun respondConnection(peer: UserProfile, accept: Boolean): Result<Unit> = withContext(Dispatchers.IO) {
        val (code, text) = request(
            "/rest/v1/rpc/spectre_respond_connection", "POST",
            JSONObject().put("requester_id", peer.id).put("accept_request", accept)
        )
        if (code !in 200..299) Result.failure(Exception(parseError(text, "Could not update this connection request")))
        else if (!text.trim().equals("true", true)) Result.failure(Exception("This connection request is no longer pending."))
        else Result.success(Unit)
    }

    suspend fun startDirectChat(peer: UserProfile, privateMode: Boolean = false): Result<ConversationItem> =
        withContext(Dispatchers.IO) {
            val (code, text) = request(
                "/rest/v1/rpc/spectre_create_direct_conversation", "POST",
                JSONObject().put("peer_id", peer.id).put("private_mode", privateMode)
            )
            if (code !in 200..299) return@withContext Result.failure(Exception(parseError(text, "Could not start chat")))
            val created = JSONArray(text).getJSONObject(0)
            Result.success(ConversationItem(
                created.getString("id"), "@${peer.username}", false, privateMode,
                if (privateMode) 3600 else null, peer.id, peer.avatarUrl
            ))
        }

    suspend fun fetchConversations(): Result<List<ConversationItem>> = withContext(Dispatchers.IO) {
        val (code, text) = request("/rest/v1/rpc/spectre_list_conversations", "POST", JSONObject())
        if (code !in 200..299) {
            val cached = cachedConversations()
            return@withContext if (cached.isNotEmpty()) Result.success(cached)
            else Result.failure(Exception(parseError(text, "Could not load conversations.")))
        }
        val arr = JSONArray(text)
        val list = (0 until arr.length()).map { i ->
            val o = arr.getJSONObject(i)
            ConversationItem(
                id = o.optString("id"),
                title = o.optString("title").ifBlank { "Conversation" },
                isGroup = o.optBoolean("is_group", false),
                isPrivateMode = o.optBoolean("is_private_mode", false),
                defaultExpirySeconds = if (o.isNull("default_expiry_seconds")) null else o.optInt("default_expiry_seconds"),
                peerId = o.optCleanString("peer_id"),
                peerAvatarUrl = o.optString("peer_avatar_url"),
                peerShowActivity = o.optBoolean("peer_show_activity"),
                peerLastSeenAt = o.optCleanString("peer_last_seen_at"),
                lastMessage = o.optString("last_message"),
                isPinned = o.optBoolean("is_pinned"),
                markedUnread = o.optBoolean("marked_unread"),
                peerUnavailable = o.optBoolean("peer_unavailable"),
                isArchived = o.optBoolean("is_archived"),
                isRestricted = o.optBoolean("is_restricted")
            )
        }
        saveList("conversations", list.map(::conversationJson))
        Result.success(list)
    }

    suspend fun setConversationArchived(convId: String, archived: Boolean): Result<Boolean> = withContext(Dispatchers.IO) {
        val (code, text) = request("/rest/v1/rpc/spectre_set_conversation_archived", "POST", JSONObject().put("conv_id", convId).put("archived", archived))
        if (code in 200..299) Result.success(archived) else Result.failure(Exception(parseError(text, "Could not update archive status")))
    }

    suspend fun setConversationRestricted(convId: String, restricted: Boolean): Result<Boolean> = withContext(Dispatchers.IO) {
        val (code, text) = request("/rest/v1/rpc/spectre_set_conversation_restricted", "POST", JSONObject().put("conv_id", convId).put("restricted", restricted))
        if (code in 200..299) Result.success(restricted) else Result.failure(Exception(parseError(text, "Could not update restricted mode")))
    }

    suspend fun setConversationExpiry(convId: String, expirySeconds: Int?): Result<Int?> = withContext(Dispatchers.IO) {
        val (code, text) = request(
            "/rest/v1/rpc/spectre_set_conversation_expiry", "POST",
            JSONObject().put("conv_id", convId).put("expiry_secs", expirySeconds ?: JSONObject.NULL)
        )
        if (code in 200..299) Result.success(expirySeconds) else Result.failure(Exception(parseError(text, "Could not update timer")))
    }

    suspend fun createGroupConversation(title: String, memberIds: List<String>): Result<ConversationItem> = withContext(Dispatchers.IO) {
        val (code, text) = request(
            "/rest/v1/rpc/spectre_create_group_conversation", "POST",
            JSONObject().put("group_title", title.trim()).put("member_ids", JSONArray(memberIds))
        )
        if (code !in 200..299) return@withContext Result.failure(Exception(parseError(text, "Could not create group")))
        val created = JSONArray(text).getJSONObject(0)
        Result.success(ConversationItem(created.getString("id"), created.optString("title", title.trim()), true, false, null))
    }

    suspend fun reportUser(targetUserId: String, reason: String): Result<Unit> = withContext(Dispatchers.IO) {
        val (code, text) = request(
            "/rest/v1/rpc/spectre_report_user", "POST",
            JSONObject().put("target_user_id", targetUserId).put("report_reason", reason.trim())
        )
        if (code in 200..299) Result.success(Unit) else Result.failure(Exception(parseError(text, "Could not submit report")))
    }

    suspend fun toggleMuteMoments(targetUserId: String): Result<Boolean> = withContext(Dispatchers.IO) {
        val (code, text) = request("/rest/v1/rpc/spectre_toggle_mute_moments", "POST", JSONObject().put("target_user_id", targetUserId))
        if (code in 200..299) Result.success(text.trim().equals("true", true))
        else Result.failure(Exception(parseError(text, "Could not update Moment mute")))
    }

    suspend fun fetchNotifications(): Result<List<NotificationItem>> = withContext(Dispatchers.IO) {
        val (code, text) = request("/rest/v1/rpc/spectre_list_notifications", "POST", JSONObject())
        if (code !in 200..299) return@withContext Result.failure(Exception(parseError(text, "Could not load notifications")))
        val arr = JSONArray(text)
        Result.success((0 until arr.length()).map { i ->
            val o = arr.getJSONObject(i)
            NotificationItem(
                o.optString("id"), o.optString("kind"), o.optString("title"),
                o.optString("body"), o.optString("actor_username"), o.optString("actor_avatar_url"),
                o.optString("created_at"), o.optString("target_id")
            )
        })
    }

    suspend fun fetchMySupportMessages(): Result<List<SupportMessageItem>> = withContext(Dispatchers.IO) {
        val (code, text) = request("/rest/v1/rpc/spectre_list_my_support_messages", "POST", JSONObject())
        if (code !in 200..299) return@withContext Result.failure(Exception(parseError(text, "Could not load support chat")))
        val arr = JSONArray(text)
        Result.success((0 until arr.length()).map { i ->
            val o = arr.getJSONObject(i)
            SupportMessageItem(o.optString("id"), o.optBoolean("from_admin"), o.optString("sender_label"), o.optString("body"), o.optString("created_at"))
        })
    }

    suspend fun sendSupportMessage(body: String): Result<Unit> = withContext(Dispatchers.IO) {
        val (code, text) = request("/rest/v1/rpc/spectre_send_support_message", "POST", JSONObject().put("msg_body", body.trim()))
        if (code in 200..299) Result.success(Unit) else Result.failure(Exception(parseError(text, "Could not send support message")))
    }

    suspend fun verifyAccountPassword(password: String): Result<Boolean> = withContext(Dispatchers.IO) {
        val username = cachedProfile()?.username ?: return@withContext Result.failure(Exception("Not signed in"))
        val (resCode, resText) = request(
            "/rest/v1/rpc/spectre_resolve_login_email", "POST",
            JSONObject().put("identifier", username), useUserToken = false
        )
        if (resCode !in 200..299) return@withContext Result.failure(Exception("Could not verify account"))
        val email = resText.trim().trim('"')
        val (code, _) = request(
            "/auth/v1/token?grant_type=password", "POST",
            JSONObject().put("email", email).put("password", password), useUserToken = false
        )
        Result.success(code in 200..299)
    }

    fun logClientErrorAsync(screen: String, code: String, detail: String) {
        Thread {
            runCatching {
                request(
                    "/rest/v1/rpc/spectre_log_client_error", "POST",
                    JSONObject()
                        .put("app_ver", BuildConfig.VERSION_NAME)
                        .put("screen_name", screen)
                        .put("err_code", code)
                        .put("err_detail", detail.take(900))
                )
            }
        }.start()
    }

    // --- Local device preferences: Chat Lock PIN, Chat Themes, Peer Notifications, Offline Moments ---
    fun hasChatLockPin(): Boolean = !prefs.getString(cacheKey("chat_lock_pin"), null).isNullOrBlank()
    fun setChatLockPin(pin: String) { prefs.edit().putString(cacheKey("chat_lock_pin"), pin).apply() }
    fun verifyChatLockPin(pin: String): Boolean = prefs.getString(cacheKey("chat_lock_pin"), null) == pin
    fun lockedConversationIds(): Set<String> = prefs.getStringSet(cacheKey("locked_convs"), emptySet()) ?: emptySet()
    fun setConversationLocked(convId: String, locked: Boolean) {
        val cur = lockedConversationIds().toMutableSet()
        if (locked) cur.add(convId) else cur.remove(convId)
        prefs.edit().putStringSet(cacheKey("locked_convs"), cur).apply()
    }
    fun chatThemeFor(convId: String): String = prefs.getString(cacheKey("theme_$convId"), "obsidian") ?: "obsidian"
    fun setChatTheme(convId: String, theme: String) { prefs.edit().putString(cacheKey("theme_$convId"), theme).apply() }
    fun isChatMuted(convId: String): Boolean = prefs.getBoolean(cacheKey("mute_$convId"), false)
    fun setChatMuted(convId: String, muted: Boolean) { prefs.edit().putBoolean(cacheKey("mute_$convId"), muted).apply() }
    fun isChatVibrate(convId: String): Boolean = prefs.getBoolean(cacheKey("vibrate_$convId"), true)
    fun setChatVibrate(convId: String, vibrate: Boolean) { prefs.edit().putBoolean(cacheKey("vibrate_$convId"), vibrate).apply() }

    fun cachedMomentFile(momentId: String): File = File(File(appContext.filesDir, "moments_cache"), "$momentId.img")
    suspend fun cacheMomentPhotoLocally(moment: MomentItem): String? = withContext(Dispatchers.IO) {
        if (moment.mediaType != "image" || moment.mediaUrl.isBlank()) return@withContext null
        val target = cachedMomentFile(moment.id)
        if (target.exists() && target.length() > 0) return@withContext target.absolutePath
        runCatching {
            target.parentFile?.mkdirs()
            val bytes = URL(moment.mediaUrl).openStream().use { it.readBytes() }
            if (bytes.isNotEmpty() && bytes.size <= 10 * 1024 * 1024) {
                target.writeBytes(bytes)
                target.absolutePath
            } else null
        }.getOrNull()
    }

    suspend fun togglePinConversation(convId: String): Result<Boolean> = withContext(Dispatchers.IO) {
        val (code, text) = request("/rest/v1/rpc/spectre_toggle_pin_conversation", "POST", JSONObject().put("conv_id", convId))
        if (code in 200..299) Result.success(text.trim().equals("true", true))
        else Result.failure(Exception(parseError(text, "Could not update pin")))
    }

    suspend fun setConversationUnread(convId: String, unread: Boolean): Result<Boolean> = withContext(Dispatchers.IO) {
        val (code, text) = request("/rest/v1/rpc/spectre_set_conversation_unread", "POST", JSONObject().put("conv_id", convId).put("is_unread", unread))
        if (code in 200..299) Result.success(unread) else Result.failure(Exception(parseError(text, "Could not update unread state")))
    }

    suspend fun clearConversation(convId: String): Result<Unit> = withContext(Dispatchers.IO) {
        val (code, text) = request("/rest/v1/rpc/spectre_clear_conversation", "POST", JSONObject().put("conv_id", convId))
        if (code in 200..299) {
            saveList("messages_$convId", emptyList())
            Result.success(Unit)
        } else Result.failure(Exception(parseError(text, "Could not clear chat")))
    }

    suspend fun deleteConversationForMe(convId: String): Result<Unit> = withContext(Dispatchers.IO) {
        val (code, text) = request("/rest/v1/rpc/spectre_delete_conversation_for_me", "POST", JSONObject().put("conv_id", convId))
        if (code in 200..299) {
            saveList("messages_$convId", emptyList())
            Result.success(Unit)
        } else Result.failure(Exception(parseError(text, "Could not delete chat")))
    }

    suspend fun blockUser(targetUserId: String): Result<Unit> = withContext(Dispatchers.IO) {
        val (code, text) = request("/rest/v1/rpc/spectre_block_user", "POST", JSONObject().put("target_user_id", targetUserId))
        if (code in 200..299) Result.success(Unit) else Result.failure(Exception(parseError(text, "Could not block user")))
    }

    suspend fun unblockUser(targetUserId: String): Result<Unit> = withContext(Dispatchers.IO) {
        val (code, text) = request("/rest/v1/rpc/spectre_unblock_user", "POST", JSONObject().put("target_user_id", targetUserId))
        if (code in 200..299) Result.success(Unit) else Result.failure(Exception(parseError(text, "Could not unblock user")))
    }

    suspend fun fetchBlockedUsers(): Result<List<UserProfile>> = withContext(Dispatchers.IO) {
        val (code, text) = request("/rest/v1/rpc/spectre_list_blocked_users", "POST", JSONObject())
        if (code !in 200..299) return@withContext Result.failure(Exception(parseError(text, "Could not load blocked users")))
        val arr = JSONArray(text)
        Result.success((0 until arr.length()).map { i ->
            val o = arr.getJSONObject(i)
            UserProfile(o.optString("id"), o.optString("username"), o.optString("display_name"), avatarUrl = o.optString("avatar_url"))
        })
    }

    fun localMediaFile(messageId: String, fileName: String): File {
        val safe = fileName.replace(Regex("[^A-Za-z0-9._ -]"), "_").ifBlank { "media" }
        return File(File(appContext.filesDir, "media/$messageId"), safe)
    }

    fun saveLocalMedia(messageId: String, fileName: String, bytes: ByteArray): File {
        val file = localMediaFile(messageId, fileName)
        file.parentFile?.mkdirs()
        file.writeBytes(bytes)
        return file
    }

    fun clearLocalMediaCache(): Long {
        val dir = File(appContext.filesDir, "media")
        if (!dir.exists()) return 0L
        var bytes = 0L
        dir.walkBottomUp().forEach { f ->
            if (f.isFile) bytes += f.length()
            f.delete()
        }
        return bytes
    }

    suspend fun fetchMessages(conversationId: String): Result<List<ChatMessage>> = withContext(Dispatchers.IO) {
        val (code, text) = request("/rest/v1/messages?conversation_id=eq.$conversationId&select=*,message_media(id,storage_path,mime_type,size_bytes,remote_available,downloaded_by)&order=created_at.asc&limit=200")
        if (code !in 200..299) {
            val cached = cachedMessages(conversationId)
            return@withContext if (cached.isNotEmpty()) Result.success(cached)
            else Result.failure(Exception(parseError(text, "Could not load messages")))
        }
        val arr = JSONArray(text)
        val list = (0 until arr.length()).map { i ->
            val o = arr.getJSONObject(i)
            val media = o.optJSONArray("message_media")?.optJSONObject(0)
            val attachment = media?.let { item ->
                val path = item.optString("storage_path")
                val available = item.optBoolean("remote_available", true)
                val downloaded = item.optJSONArray("downloaded_by") ?: JSONArray()
                MessageAttachment(
                    id = item.optString("id"), storagePath = path, mimeType = item.optString("mime_type"),
                    sizeBytes = item.optLong("size_bytes"), remoteAvailable = available,
                    downloadedBy = (0 until downloaded.length()).map { downloaded.optString(it) },
                    signedUrl = if (available) createSignedUrl("spectre-chat", path).getOrDefault("") else ""
                )
            }
            val localFile = attachment?.let {
                val f = localMediaFile(o.optString("id"), it.fileName)
                if (f.exists() && f.length() > 0) f.absolutePath else null
            }
            val consumedArr = o.optJSONArray("ghost_consumed_by") ?: JSONArray()
            ChatMessage(
                id = o.optString("id"),
                conversationId = o.optString("conversation_id"),
                senderId = o.optString("sender_id"),
                body = o.optString("body"),
                viewOnce = o.optBoolean("view_once", false),
                expiresAt = o.optCleanString("expires_at"),
                createdAt = o.optString("created_at"),
                replyToId = o.optCleanString("reply_to_id"),
                editedAt = o.optCleanString("edited_at"),
                attachment = attachment,
                deletedForEveryone = o.optBoolean("deleted_for_everyone", false),
                scheduledFor = o.optCleanString("scheduled_for"),
                ghostConsumedBy = (0 until consumedArr.length()).map { consumedArr.optString(it) },
                localFilePath = localFile
            )
        }
        saveList("messages_$conversationId", list.map(::messageJson))
        Result.success(list)
    }

    suspend fun sendMessage(
        conversationId: String,
        textBody: String,
        expirySeconds: Int? = null,
        replyToId: String? = null,
        scheduledForIso: String? = null
    ): Result<Unit> =
        withContext(Dispatchers.IO) {
            val uid = currentUserId ?: return@withContext Result.failure(Exception("Not signed in"))
            val body = JSONObject()
                .put("conversation_id", conversationId)
                .put("sender_id", uid)
                .put("body", textBody.trim())
                .put("message_type", "text")
                .put("reply_to_id", replyToId ?: JSONObject.NULL)
            if (expirySeconds != null && expirySeconds > 0) {
                body.put("expires_at", Instant.now().plusSeconds(expirySeconds.toLong()).toString())
            }
            if (!scheduledForIso.isNullOrBlank()) {
                body.put("scheduled_for", scheduledForIso)
            }
            val (code, text) = request("/rest/v1/messages", "POST", body)
            if (code in 200..299) Result.success(Unit) else Result.failure(Exception(parseError(text, "Send failed")))
        }

    suspend fun sendAttachment(
        conversationId: String,
        fileName: String,
        mimeType: String,
        bytes: ByteArray,
        expirySeconds: Int? = null,
        replyToId: String? = null,
        ghostMode: Boolean = false,
        scheduledForIso: String? = null
    ): Result<Unit> = withContext(Dispatchers.IO) {
        val uid = currentUserId ?: return@withContext Result.failure(Exception("Sign in to send a file."))
        if (bytes.isEmpty() || bytes.size > 25 * 1024 * 1024) {
            return@withContext Result.failure(Exception("Choose a file smaller than 25 MB."))
        }
        val mime = mimeType.substringBefore(';').trim().ifBlank { "application/octet-stream" }
        val safeName = fileName.substringAfterLast('/').substringAfterLast('\\')
            .replace(Regex("[^A-Za-z0-9._ -]"), "_").take(120).ifBlank { "attachment" }
        val messageId = UUID.randomUUID().toString()
        val objectPath = "$conversationId/$messageId/$safeName"
        val upload = uploadObject("spectre-chat", objectPath, bytes, mime)
        if (upload.first !in 200..299) {
            return@withContext Result.failure(Exception(parseError(upload.second, "Could not upload attachment")))
        }
        val type = when {
            mime.startsWith("image/") -> "image"
            mime.startsWith("video/") -> "video"
            mime.startsWith("audio/") -> "voice"
            else -> "file"
        }
        val message = JSONObject()
            .put("id", messageId).put("conversation_id", conversationId).put("sender_id", uid)
            .put("body", if (ghostMode) "Ghost Mode ${if (type == "voice") "voice note" else "photo"}" else safeName)
            .put("message_type", type)
            .put("view_once", ghostMode)
            .put("reply_to_id", replyToId ?: JSONObject.NULL)
        if (expirySeconds != null && expirySeconds > 0) {
            message.put("expires_at", Instant.now().plusSeconds(expirySeconds.toLong()).toString())
        }
        if (!scheduledForIso.isNullOrBlank()) {
            message.put("scheduled_for", scheduledForIso)
        }
        val (messageCode, messageText) = request("/rest/v1/messages", "POST", message)
        if (messageCode !in 200..299) {
            deleteStorageObject("spectre-chat", objectPath)
            return@withContext Result.failure(Exception(parseError(messageText, "Could not send attachment")))
        }
        val media = JSONObject().put("message_id", messageId).put("storage_path", objectPath)
            .put("mime_type", mime).put("size_bytes", bytes.size)
        val (mediaCode, mediaText) = request("/rest/v1/message_media", "POST", media)
        if (mediaCode !in 200..299) {
            request("/rest/v1/messages?id=eq.$messageId", "DELETE")
            deleteStorageObject("spectre-chat", objectPath)
            return@withContext Result.failure(Exception(parseError(mediaText, "Attachment could not be added to the message")))
        }
        if (!ghostMode) {
            runCatching { saveLocalMedia(messageId, safeName, bytes) }
        }
        Result.success(Unit)
    }

    suspend fun deleteMessagesForMe(messageIds: List<String>): Result<Unit> = withContext(Dispatchers.IO) {
        if (messageIds.isEmpty()) return@withContext Result.success(Unit)
        val arr = JSONArray(messageIds)
        val (code, text) = request("/rest/v1/rpc/spectre_delete_messages_for_me", "POST", JSONObject().put("message_ids", arr))
        if (code in 200..299) Result.success(Unit) else Result.failure(Exception(parseError(text, "Could not delete messages")))
    }

    suspend fun deleteMessageForEveryone(message: ChatMessage): Result<Unit> = withContext(Dispatchers.IO) {
        val (code, text) = request(
            "/rest/v1/rpc/spectre_delete_message_for_everyone", "POST",
            JSONObject().put("target_message_id", message.id)
        )
        if (code !in 200..299) return@withContext Result.failure(Exception(parseError(text, "Could not delete for everyone")))
        val mediaPath = text.trim().trim('"')
        if (mediaPath.isNotBlank()) deleteStorageObject("spectre-chat", mediaPath)
        message.localFilePath?.let { runCatching { File(it).delete() } }
        Result.success(Unit)
    }

    suspend fun finalizeGhostConsumption(message: ChatMessage): Result<Unit> = withContext(Dispatchers.IO) {
        val (code, text) = request(
            "/rest/v1/rpc/spectre_consume_ghost_message", "POST",
            JSONObject().put("target_message_id", message.id)
        )
        if (code !in 200..299) return@withContext Result.failure(Exception(parseError(text, "Could not close Ghost Mode media")))
        val mediaPath = text.trim().trim('"').ifBlank { message.attachment?.storagePath.orEmpty() }
        if (mediaPath.isNotBlank()) deleteStorageObject("spectre-chat", mediaPath)
        Result.success(Unit)
    }

    suspend fun editMessage(messageId: String, newText: String): Result<Unit> = withContext(Dispatchers.IO) {
        val uid = currentUserId ?: return@withContext Result.failure(Exception("Sign in is required."))
        val payload = JSONObject().put("body", newText.trim()).put("edited_at", Instant.now().toString())
        val (code, text) = request("/rest/v1/messages?id=eq.$messageId&sender_id=eq.$uid", "PATCH", payload)
        if (code in 200..299) Result.success(Unit)
        else Result.failure(Exception(parseError(text, "Messages can only be edited by their sender during the first 30 minutes.")))
    }

    suspend fun downloadAttachment(message: ChatMessage): Result<DownloadedAttachment> = withContext(Dispatchers.IO) {
        val attachment = message.attachment ?: return@withContext Result.failure(Exception("This message has no file."))
        if (!attachment.remoteAvailable) return@withContext Result.failure(Exception("The cloud copy was removed after it was saved on a device."))
        val path = attachment.storagePath.split('/').joinToString("/") { URLEncoder.encode(it, "UTF-8") }
        runCatching {
            refreshSessionIfNeeded()
            val conn = (URL("$baseUrl/storage/v1/object/authenticated/spectre-chat/$path").openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 20000
                readTimeout = 30000
                setRequestProperty("apikey", anonKey)
                setRequestProperty("Authorization", "Bearer ${accessToken ?: anonKey}")
            }
            try {
                val code = conn.responseCode
                if (code !in 200..299) {
                    val err = conn.errorStream?.bufferedReader()?.use { it.readText() }.orEmpty()
                    throw IllegalStateException(parseError(err, "Could not download attachment"))
                }
                if (conn.contentLengthLong > 25L * 1024 * 1024) throw IllegalStateException("This attachment is larger than 25 MB.")
                val downloaded = conn.inputStream.use { it.readBytes() }
                if (downloaded.size > 25 * 1024 * 1024) throw IllegalStateException("This attachment is larger than 25 MB.")
                DownloadedAttachment(downloaded, attachment.mimeType, attachment.fileName)
            } finally { conn.disconnect() }
        }.fold({ Result.success(it) }, { Result.failure(it) })
    }

    suspend fun acknowledgeDownloaded(message: ChatMessage): Result<Unit> = withContext(Dispatchers.IO) {
        val media = message.attachment ?: return@withContext Result.failure(Exception("Attachment details are missing."))
        val (ackCode, ackText) = request(
            "/rest/v1/rpc/spectre_ack_attachment_download", "POST", JSONObject().put("message_id", message.id)
        )
        if (ackCode !in 200..299) return@withContext Result.failure(Exception(parseError(ackText, "Could not mark the file as saved")))
        val removed = deleteStorageObject("spectre-chat", media.storagePath)
        if (removed.first !in 200..299 && removed.first != 404) {
            return@withContext Result.failure(Exception(parseError(removed.second, "File saved to this phone; cloud cleanup will retry later.")))
        }
        Result.success(Unit)
    }

    suspend fun fetchMoments(): Result<List<MomentItem>> = withContext(Dispatchers.IO) {
        request("/rest/v1/rpc/spectre_cleanup_expired", "POST", JSONObject())
        val (code, text) = request("/rest/v1/rpc/spectre_list_moments", "POST", JSONObject())
        if (code !in 200..299) {
            val cached = cachedMoments()
            return@withContext if (cached.isNotEmpty()) Result.success(cached)
            else Result.failure(Exception(parseError(text, "Could not load Moments.")))
        }
        val arr = JSONArray(text)
        val list = (0 until arr.length()).map { i ->
            val o = arr.getJSONObject(i)
            val mediaPath = o.optString("media_url")
            MomentItem(
                id = o.optString("id"),
                userId = o.optString("user_id"),
                authorUsername = o.optString("author_username", "spectre"),
                contentText = o.optString("content_text"),
                visibility = o.optString("visibility", "friends"),
                expiresAt = o.optString("expires_at"),
                mediaType = o.optString("media_type", "text"),
                mediaUrl = if (mediaPath.isBlank()) "" else createSignedUrl("spectre-moments", mediaPath).getOrDefault(""),
                authorDisplayName = o.optString("author_display_name"),
                authorAvatarUrl = o.optString("author_avatar_url"),
                likeCount = o.optInt("like_count"), viewCount = o.optInt("view_count"),
                likedByMe = o.optBoolean("liked_by_me"), viewedByMe = o.optBoolean("viewed_by_me"),
                allowDownload = o.optBoolean("allow_download"), allowReshare = o.optBoolean("allow_reshare"),
                allowReplies = o.optBoolean("allow_replies", true),
                allowComments = o.optBoolean("allow_comments", true),
                commentsVisibility = o.optString("comments_visibility", "public"),
                scheduledFor = o.optCleanString("scheduled_for"),
                commentCount = o.optInt("comment_count"),
                createdAt = o.optString("created_at"),
                isMutedByMe = o.optBoolean("is_muted_by_me"),
                localCachePath = cachedMomentFile(o.optString("id")).takeIf { it.exists() && it.length() > 0 }?.absolutePath
            )
        }
        saveList("moments", list.map {
            JSONObject().put("id", it.id).put("user_id", it.userId).put("author_username", it.authorUsername)
                .put("content_text", it.contentText).put("visibility", it.visibility).put("expires_at", it.expiresAt)
                .put("media_type", it.mediaType).put("media_url", it.mediaUrl)
                .put("author_display_name", it.authorDisplayName).put("author_avatar_url", it.authorAvatarUrl)
                .put("like_count", it.likeCount).put("view_count", it.viewCount).put("liked_by_me", it.likedByMe)
                .put("viewed_by_me", it.viewedByMe).put("allow_download", it.allowDownload).put("allow_reshare", it.allowReshare)
                .put("allow_replies", it.allowReplies).put("allow_comments", it.allowComments)
                .put("comments_visibility", it.commentsVisibility).put("scheduled_for", it.scheduledFor ?: JSONObject.NULL)
                .put("comment_count", it.commentCount).put("created_at", it.createdAt)
                .put("is_muted_by_me", it.isMutedByMe).put("local_cache_path", it.localCachePath ?: JSONObject.NULL)
        })
        Result.success(list)
    }

    private fun createSignedUrl(bucket: String, objectPath: String): Result<String> {
        val encodedPath = objectPath.split('/').joinToString("/") { URLEncoder.encode(it, "UTF-8") }
        val (code, text) = request(
            "/storage/v1/object/sign/$bucket/$encodedPath", "POST",
            JSONObject().put("expiresIn", 3600)
        )
        if (code !in 200..299) return Result.failure(Exception(parseError(text, "Could not open shared file")))
        val rawUrl = JSONObject(text).optString("signedURL")
        if (rawUrl.isBlank()) return Result.failure(Exception("Cloud returned an empty Moment image link"))
        return Result.success(if (rawUrl.startsWith("http")) rawUrl else "$baseUrl/storage/v1/${rawUrl.trimStart('/')}")
    }

    suspend fun postMoment(
        contentText: String,
        visibility: String = "friends",
        imageBytes: ByteArray? = null,
        imageMimeType: String? = null,
        allowDownload: Boolean = false,
        allowReshare: Boolean = false,
        allowReplies: Boolean = true,
        allowComments: Boolean = true,
        commentsVisibility: String = "public",
        scheduledForIso: String? = null
    ): Result<Unit> = withContext(Dispatchers.IO) {
        val uid = currentUserId ?: return@withContext Result.failure(Exception("Not signed in"))
        if (contentText.isBlank() && (imageBytes == null || imageBytes.isEmpty())) {
            return@withContext Result.failure(Exception("Write a caption or attach a photo."))
        }
        var mediaPath = ""
        var mediaType = "text"
        val photoBytes = imageBytes
        if (photoBytes != null && photoBytes.isNotEmpty()) {
            if (photoBytes.size > 10 * 1024 * 1024) return@withContext Result.failure(Exception("Choose an image smaller than 10 MB."))
            val mime = imageMimeType.orEmpty().lowercase(Locale.ROOT)
            val ext = when (mime) {
                "image/jpeg", "image/jpg" -> "jpg"
                "image/png" -> "png"
                "image/webp" -> "webp"
                else -> return@withContext Result.failure(Exception("Choose a JPEG, PNG, or WebP image."))
            }
            mediaPath = "$uid/${UUID.randomUUID()}.$ext"
            val uploaded = uploadObject("spectre-moments", mediaPath, photoBytes, mime)
            if (uploaded.first !in 200..299) {
                return@withContext Result.failure(Exception(parseError(uploaded.second, "Could not upload Moment photo")))
            }
            mediaType = "image"
        }
        val startInstant = scheduledForIso?.let { runCatching { Instant.parse(it) }.getOrNull() } ?: Instant.now()
        val expiresAt = startInstant.plusSeconds(24 * 3600).toString()
        val body = JSONObject()
            .put("user_id", uid)
            .put("media_type", mediaType)
            .put("content_text", contentText.trim())
            .put("media_url", mediaPath)
            .put("visibility", visibility)
            .put("allow_download", allowDownload)
            .put("allow_reshare", allowReshare)
            .put("allow_replies", allowReplies)
            .put("allow_comments", allowComments)
            .put("comments_visibility", commentsVisibility)
            .put("expires_at", expiresAt)
        if (!scheduledForIso.isNullOrBlank()) {
            body.put("scheduled_for", scheduledForIso)
        }
        val (code, text) = request("/rest/v1/statuses", "POST", body)
        if (code in 200..299) Result.success(Unit) else Result.failure(Exception(parseError(text, "Could not post Moment")))
    }

    suspend fun fetchMomentComments(momentId: String): Result<List<MomentCommentItem>> = withContext(Dispatchers.IO) {
        val (code, text) = request("/rest/v1/rpc/spectre_list_moment_comments", "POST", JSONObject().put("moment_id", momentId))
        if (code !in 200..299) return@withContext Result.failure(Exception(parseError(text, "Could not load comments")))
        val arr = JSONArray(text)
        Result.success((0 until arr.length()).map { i ->
            val o = arr.getJSONObject(i)
            MomentCommentItem(
                id = o.optString("id"),
                statusId = o.optString("status_id"),
                authorId = o.optString("author_id"),
                authorUsername = o.optString("author_username"),
                authorDisplayName = o.optString("author_display_name"),
                authorAvatarUrl = o.optString("author_avatar_url"),
                body = o.optString("body"),
                isHiddenFromPublic = o.optBoolean("is_hidden_from_public"),
                likeCount = o.optInt("like_count"),
                likedByMe = o.optBoolean("liked_by_me"),
                createdAt = o.optString("created_at")
            )
        })
    }

    suspend fun addMomentComment(momentId: String, body: String): Result<Unit> = withContext(Dispatchers.IO) {
        val (code, text) = request(
            "/rest/v1/rpc/spectre_add_moment_comment", "POST",
            JSONObject().put("moment_id", momentId).put("comment_body", body.trim())
        )
        if (code in 200..299) Result.success(Unit) else Result.failure(Exception(parseError(text, "Could not post comment")))
    }

    suspend fun toggleCommentHidden(commentId: String): Result<Boolean> = withContext(Dispatchers.IO) {
        val (code, text) = request("/rest/v1/rpc/spectre_toggle_comment_hidden", "POST", JSONObject().put("target_comment_id", commentId))
        if (code in 200..299) Result.success(text.trim().equals("true", true))
        else Result.failure(Exception(parseError(text, "Could not update comment visibility")))
    }

    suspend fun toggleCommentLike(commentId: String): Result<Boolean> = withContext(Dispatchers.IO) {
        val (code, text) = request("/rest/v1/rpc/spectre_toggle_comment_like", "POST", JSONObject().put("target_comment_id", commentId))
        if (code in 200..299) Result.success(text.trim().equals("true", true))
        else Result.failure(Exception(parseError(text, "Could not update comment like")))
    }

    suspend fun deleteMomentComment(commentId: String): Result<Unit> = withContext(Dispatchers.IO) {
        val (code, text) = request("/rest/v1/rpc/spectre_delete_moment_comment", "POST", JSONObject().put("target_comment_id", commentId))
        if (code in 200..299) Result.success(Unit) else Result.failure(Exception(parseError(text, "Could not delete comment")))
    }

    suspend fun toggleMomentLike(momentId: String): Result<Boolean> = withContext(Dispatchers.IO) {
        val (code, text) = request("/rest/v1/rpc/spectre_toggle_moment_like", "POST", JSONObject().put("moment_id", momentId))
        if (code in 200..299) Result.success(text.trim().equals("true", ignoreCase = true))
        else Result.failure(Exception(parseError(text, "Could not update this Moment reaction")))
    }

    suspend fun recordMomentView(momentId: String): Result<Boolean> = withContext(Dispatchers.IO) {
        val (code, text) = request("/rest/v1/rpc/spectre_record_moment_view", "POST", JSONObject().put("moment_id", momentId))
        if (code in 200..299) Result.success(text.trim().equals("true", ignoreCase = true)) else Result.failure(Exception(parseError(text, "Could not record this Moment view")))
    }

    suspend fun fetchMomentEngagement(momentId: String): Result<List<MomentEngagementItem>> = withContext(Dispatchers.IO) {
        val (code, text) = request("/rest/v1/rpc/spectre_moment_engagement", "POST", JSONObject().put("moment_id", momentId))
        if (code !in 200..299) return@withContext Result.failure(Exception(parseError(text, "Could not load Moment viewers")))
        val arr = JSONArray(text)
        Result.success((0 until arr.length()).map { i ->
            val row = arr.getJSONObject(i)
            MomentEngagementItem(
                row.optString("user_id"), row.optString("username"), row.optString("display_name"),
                row.optString("avatar_url"), row.optBoolean("viewed"), row.optBoolean("liked")
            )
        })
    }

    suspend fun updateReadReceipts(enabled: Boolean): Result<Boolean> = withContext(Dispatchers.IO) {
        val (code, text) = request("/rest/v1/rpc/spectre_update_read_receipts", "POST", JSONObject().put("enabled", enabled))
        if (code !in 200..299) return@withContext Result.failure(Exception(parseError(text, "Could not update read-receipt preference")))
        cachedProfile()?.let { cacheProfile(it.copy(showReadReceipts = enabled)) }
        Result.success(text.trim().equals("true", ignoreCase = true))
    }

    suspend fun downloadMoment(moment: MomentItem): Result<DownloadedAttachment> = withContext(Dispatchers.IO) {
        if (!moment.allowDownload || moment.mediaUrl.isBlank()) return@withContext Result.failure(Exception("This Moment is not available for download."))
        runCatching {
            val conn = URL(moment.mediaUrl).openConnection().apply { connectTimeout = 15000; readTimeout = 20000 }
            val length = conn.contentLengthLong
            if (length > 10L * 1024 * 1024) throw IllegalStateException("This Moment photo is larger than 10 MB.")
            val bytes = conn.getInputStream().use { it.readBytes() }
            if (bytes.size > 10 * 1024 * 1024) throw IllegalStateException("This Moment photo is larger than 10 MB.")
            val ext = runCatching { URL(moment.mediaUrl).path.substringAfterLast('.', "jpg").lowercase(Locale.ROOT) }.getOrDefault("jpg")
            val safeExt = ext.takeIf { it in setOf("jpg", "jpeg", "png", "webp") } ?: "jpg"
            val mime = when (safeExt) { "png" -> "image/png"; "webp" -> "image/webp"; else -> "image/jpeg" }
            DownloadedAttachment(bytes, mime, "spectre-moment-${moment.id.take(8)}.$safeExt")
        }.fold({ Result.success(it) }, { Result.failure(it) })
    }

    suspend fun deleteMoment(momentId: String): Result<Boolean> = withContext(Dispatchers.IO) {
        val (code, text) = request(
            "/rest/v1/statuses?id=eq.$momentId&select=media_url", "DELETE",
            extraHeaders = mapOf("Prefer" to "return=representation")
        )
        if (code !in 200..299) return@withContext Result.failure(Exception(parseError(text, "Could not delete this Moment")))
        val mediaPath = runCatching { JSONArray(text).optJSONObject(0)?.optString("media_url").orEmpty() }.getOrDefault("")
        val cleaned = if (mediaPath.isBlank()) true else {
            val (deleteCode, _) = deleteStorageObject("spectre-moments", mediaPath)
            deleteCode in 200..299 || deleteCode == 404
        }
        saveList("moments", cachedMoments().filterNot { it.id == momentId }.map {
            JSONObject().put("id", it.id).put("user_id", it.userId).put("author_username", it.authorUsername)
                .put("content_text", it.contentText).put("visibility", it.visibility).put("expires_at", it.expiresAt)
                .put("media_type", it.mediaType).put("media_url", it.mediaUrl)
                .put("author_display_name", it.authorDisplayName).put("author_avatar_url", it.authorAvatarUrl)
                .put("like_count", it.likeCount).put("view_count", it.viewCount).put("liked_by_me", it.likedByMe)
                .put("viewed_by_me", it.viewedByMe).put("allow_download", it.allowDownload).put("allow_reshare", it.allowReshare)
        })
        Result.success(cleaned)
    }

    private fun deleteStorageObject(bucket: String, path: String): Pair<Int, String> = try {
        refreshSessionIfNeeded()
        val conn = (URL("$baseUrl/storage/v1/object/$bucket").openConnection() as HttpURLConnection).apply {
            requestMethod = "DELETE"
            doOutput = true
            connectTimeout = 20000
            readTimeout = 20000
            setRequestProperty("apikey", anonKey)
            setRequestProperty("Authorization", "Bearer ${accessToken ?: anonKey}")
            setRequestProperty("Content-Type", "application/json")
        }
        try {
            OutputStreamWriter(conn.outputStream).use { it.write(JSONObject().put("prefixes", JSONArray().put(path)).toString()) }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            code to (stream?.bufferedReader()?.use { it.readText() } ?: "")
        } finally { conn.disconnect() }
    } catch (error: Exception) { -1 to (error.message ?: "Storage cleanup failed") }

    private fun uploadObject(bucket: String, path: String, bytes: ByteArray, mimeType: String): Pair<Int, String> = try {
        refreshSessionIfNeeded()
        val encodedPath = path.split('/').joinToString("/") { URLEncoder.encode(it, "UTF-8") }
        val conn = (URL("$baseUrl/storage/v1/object/$bucket/$encodedPath").openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            doOutput = true
            connectTimeout = 20000
            readTimeout = 20000
            setRequestProperty("apikey", anonKey)
            setRequestProperty("Authorization", "Bearer ${accessToken ?: anonKey}")
            setRequestProperty("Content-Type", mimeType)
            setRequestProperty("x-upsert", "true")
        }
        try {
            conn.outputStream.use { it.write(bytes) }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            code to (stream?.bufferedReader()?.use { it.readText() } ?: "")
        } finally { conn.disconnect() }
    } catch (error: Exception) { -1 to (error.message ?: "Image upload failed") }

    private fun parseError(raw: String, fallback: String): String {
        val extracted = try {
            val j = JSONObject(raw)
            j.optString("error_description")
                .ifBlank { j.optString("msg") }
                .ifBlank { j.optString("message") }
                .ifBlank { fallback }
        } catch (_: Exception) {
            fallback
        }
        val technical = listOf("row-level security", "violates", "postgres", "supabase", "relation ", "sqlstate", "pgrst", "jwt", "unauthorized")
        if (technical.any { extracted.contains(it, ignoreCase = true) }) {
            logClientErrorAsync("api", "sanitized_error", extracted)
            return fallback
        }
        return extracted
    }
}
