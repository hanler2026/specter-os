package com.spectreos.social.data

import android.content.Context
import com.spectreos.social.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.time.Instant

data class UserProfile(
    val id: String,
    val username: String,
    val displayName: String,
    val about: String = "",
    val avatarUrl: String = ""
)

data class ConversationItem(
    val id: String,
    val title: String,
    val isGroup: Boolean,
    val isPrivateMode: Boolean,
    val defaultExpirySeconds: Int?
)

data class ChatMessage(
    val id: String,
    val conversationId: String,
    val senderId: String,
    val body: String,
    val viewOnce: Boolean = false,
    val expiresAt: String? = null,
    val createdAt: String = ""
)

data class MomentItem(
    val id: String,
    val userId: String,
    val authorUsername: String,
    val contentText: String,
    val visibility: String,
    val expiresAt: String
)

class SpectreCloudRepository(context: Context) {
    private val prefs = context.getSharedPreferences("spectre_social_session", Context.MODE_PRIVATE)
    private val baseUrl = BuildConfig.SPECTRE_CLOUD_URL.trimEnd('/')
    private val anonKey = BuildConfig.SPECTRE_CLOUD_KEY

    var accessToken: String?
        get() = prefs.getString("access_token", null)
        set(value) = prefs.edit().putString("access_token", value).apply()

    var currentUserId: String?
        get() = prefs.getString("user_id", null)
        set(value) = prefs.edit().putString("user_id", value).apply()

    fun isSignedIn(): Boolean = !accessToken.isNullOrBlank() && !currentUserId.isNullOrBlank()

    fun signOut() {
        prefs.edit().clear().apply()
    }

    private fun request(
        path: String,
        method: String = "GET",
        body: JSONObject? = null,
        extraHeaders: Map<String, String> = emptyMap(),
        useUserToken: Boolean = true
    ): Pair<Int, String> {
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
        if (body != null) {
            conn.doOutput = true
            OutputStreamWriter(conn.outputStream).use { it.write(body.toString()) }
        }
        val code = conn.responseCode
        val stream = if (code in 200..299) conn.inputStream else conn.errorStream
        val text = stream?.bufferedReader()?.use { it.readText() } ?: ""
        conn.disconnect()
        return code to text
    }

    suspend fun signUp(email: String, password: String, usernameRaw: String, displayName: String): Result<UserProfile> =
        withContext(Dispatchers.IO) {
            val cleanUser = usernameRaw.trim().removePrefix("@").lowercase()
            if (!Regex("^[a-z0-9_]{3,24}$").matches(cleanUser)) {
                return@withContext Result.failure(IllegalArgumentException("Username must be 3-24 letters, numbers, or underscores."))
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
                return@withContext Result.failure(Exception("Account created. Confirm your email if required, then sign in."))
            }
            accessToken = token
            currentUserId = uid

            val profBody = JSONObject()
                .put("id", uid)
                .put("username", cleanUser)
                .put("display_name", displayName.trim().ifBlank { cleanUser })
            val (pCode, pText) = request(
                "/rest/v1/profiles",
                "POST",
                profBody,
                extraHeaders = mapOf("Prefer" to "return=representation")
            )
            if (pCode !in 200..299) {
                if (pText.contains("23505") || pText.contains("unique", ignoreCase = true)) {
                    return@withContext Result.failure(Exception("Username @$cleanUser is already claimed. Choose another."))
                }
                return@withContext Result.failure(Exception(parseError(pText, "Could not claim profile")))
            }
            Result.success(UserProfile(uid, cleanUser, displayName.trim().ifBlank { cleanUser }))
        }

    suspend fun signIn(email: String, password: String): Result<UserProfile> = withContext(Dispatchers.IO) {
        val payload = JSONObject().put("email", email.trim()).put("password", password)
        val (code, text) = request("/auth/v1/token?grant_type=password", "POST", payload, useUserToken = false)
        if (code !in 200..299) {
            return@withContext Result.failure(Exception(parseError(text, "Invalid email or password")))
        }
        val json = JSONObject(text)
        val uid = json.optJSONObject("user")?.optString("id") ?: ""
        val token = json.optString("access_token")
        if (uid.isBlank() || token.isBlank()) {
            return@withContext Result.failure(Exception("Authentication response missing session token"))
        }
        accessToken = token
        currentUserId = uid
        fetchMyProfile()
    }

    suspend fun fetchMyProfile(): Result<UserProfile> = withContext(Dispatchers.IO) {
        val uid = currentUserId ?: return@withContext Result.failure(Exception("Not signed in"))
        val (code, text) = request("/rest/v1/profiles?id=eq.$uid&select=*")
        if (code !in 200..299) return@withContext Result.failure(Exception("Failed to load profile"))
        val arr = JSONArray(text)
        if (arr.length() == 0) return@withContext Result.success(UserProfile(uid, "spectre_user", "Spectre User"))
        val o = arr.getJSONObject(0)
        Result.success(
            UserProfile(
                id = o.optString("id"),
                username = o.optString("username"),
                displayName = o.optString("display_name"),
                about = o.optString("about"),
                avatarUrl = o.optString("avatar_url")
            )
        )
    }

    suspend fun updateAbout(displayName: String, about: String): Result<Unit> = withContext(Dispatchers.IO) {
        val uid = currentUserId ?: return@withContext Result.failure(Exception("Not signed in"))
        val body = JSONObject().put("display_name", displayName.trim()).put("about", about.trim())
        val (code, text) = request("/rest/v1/profiles?id=eq.$uid", "PATCH", body)
        if (code in 200..299) Result.success(Unit) else Result.failure(Exception(parseError(text, "Update failed")))
    }

    suspend fun searchByUsername(query: String): Result<List<UserProfile>> = withContext(Dispatchers.IO) {
        val q = URLEncoder.encode(query.trim().removePrefix("@"), "UTF-8")
        if (q.isBlank()) return@withContext Result.success(emptyList())
        val (code, text) = request("/rest/v1/profiles?username=ilike.*$q*&select=id,username,display_name,about&limit=20")
        if (code !in 200..299) return@withContext Result.failure(Exception("Search failed"))
        val arr = JSONArray(text)
        val out = (0 until arr.length()).map { i ->
            val o = arr.getJSONObject(i)
            UserProfile(o.optString("id"), o.optString("username"), o.optString("display_name"), o.optString("about"))
        }
        Result.success(out)
    }

    suspend fun startDirectChat(peer: UserProfile, privateMode: Boolean = false): Result<ConversationItem> =
        withContext(Dispatchers.IO) {
            val uid = currentUserId ?: return@withContext Result.failure(Exception("Not signed in"))
            val convBody = JSONObject()
                .put("is_group", false)
                .put("title", "@${peer.username}")
                .put("is_private_mode", privateMode)
                .put("default_expiry_seconds", if (privateMode) 3600 else JSONObject.NULL)
                .put("created_by", uid)
            val (cCode, cText) = request(
                "/rest/v1/conversations",
                "POST",
                convBody,
                extraHeaders = mapOf("Prefer" to "return=representation")
            )
            if (cCode !in 200..299) return@withContext Result.failure(Exception(parseError(cText, "Could not start chat")))
            val conv = JSONArray(cText).getJSONObject(0)
            val convId = conv.getString("id")

            // Add both members
            request("/rest/v1/conversation_members", "POST", JSONObject().put("conversation_id", convId).put("user_id", uid).put("role", "owner"))
            request("/rest/v1/conversation_members", "POST", JSONObject().put("conversation_id", convId).put("user_id", peer.id).put("role", "member"))

            Result.success(ConversationItem(convId, "@${peer.username}", false, privateMode, if (privateMode) 3600 else null))
        }

    suspend fun fetchConversations(): Result<List<ConversationItem>> = withContext(Dispatchers.IO) {
        val (code, text) = request("/rest/v1/conversations?select=*&order=updated_at.desc")
        if (code !in 200..299) return@withContext Result.success(emptyList())
        val arr = JSONArray(text)
        val list = (0 until arr.length()).map { i ->
            val o = arr.getJSONObject(i)
            ConversationItem(
                id = o.optString("id"),
                title = o.optString("title").ifBlank { "Private Conversation" },
                isGroup = o.optBoolean("is_group", false),
                isPrivateMode = o.optBoolean("is_private_mode", false),
                defaultExpirySeconds = if (o.isNull("default_expiry_seconds")) null else o.optInt("default_expiry_seconds")
            )
        }
        Result.success(list)
    }

    suspend fun fetchMessages(conversationId: String): Result<List<ChatMessage>> = withContext(Dispatchers.IO) {
        val (code, text) = request("/rest/v1/messages?conversation_id=eq.$conversationId&select=*&order=created_at.asc")
        if (code !in 200..299) return@withContext Result.success(emptyList())
        val arr = JSONArray(text)
        val list = (0 until arr.length()).map { i ->
            val o = arr.getJSONObject(i)
            ChatMessage(
                id = o.optString("id"),
                conversationId = o.optString("conversation_id"),
                senderId = o.optString("sender_id"),
                body = o.optString("body"),
                viewOnce = o.optBoolean("view_once", false),
                expiresAt = if (o.isNull("expires_at")) null else o.optString("expires_at"),
                createdAt = o.optString("created_at")
            )
        }
        Result.success(list)
    }

    suspend fun sendMessage(conversationId: String, textBody: String, expirySeconds: Int? = null): Result<Unit> =
        withContext(Dispatchers.IO) {
            val uid = currentUserId ?: return@withContext Result.failure(Exception("Not signed in"))
            val body = JSONObject()
                .put("conversation_id", conversationId)
                .put("sender_id", uid)
                .put("body", textBody.trim())
                .put("message_type", "text")
            if (expirySeconds != null && expirySeconds > 0) {
                body.put("expires_at", Instant.now().plusSeconds(expirySeconds.toLong()).toString())
            }
            val (code, text) = request("/rest/v1/messages", "POST", body)
            if (code in 200..299) Result.success(Unit) else Result.failure(Exception(parseError(text, "Send failed")))
        }

    suspend fun fetchMoments(): Result<List<MomentItem>> = withContext(Dispatchers.IO) {
        val (code, text) = request("/rest/v1/statuses?select=id,user_id,content_text,visibility,expires_at,profiles(username)&order=created_at.desc")
        if (code !in 200..299) return@withContext Result.success(emptyList())
        val arr = JSONArray(text)
        val list = (0 until arr.length()).map { i ->
            val o = arr.getJSONObject(i)
            val author = o.optJSONObject("profiles")?.optString("username") ?: "spectre"
            MomentItem(
                id = o.optString("id"),
                userId = o.optString("user_id"),
                authorUsername = author,
                contentText = o.optString("content_text"),
                visibility = o.optString("visibility", "friends"),
                expiresAt = o.optString("expires_at")
            )
        }
        Result.success(list)
    }

    suspend fun postMoment(contentText: String, visibility: String = "everyone"): Result<Unit> = withContext(Dispatchers.IO) {
        val uid = currentUserId ?: return@withContext Result.failure(Exception("Not signed in"))
        val body = JSONObject()
            .put("user_id", uid)
            .put("media_type", "text")
            .put("content_text", contentText.trim())
            .put("visibility", visibility)
        val (code, text) = request("/rest/v1/statuses", "POST", body)
        if (code in 200..299) Result.success(Unit) else Result.failure(Exception(parseError(text, "Could not post Moment")))
    }

    private fun parseError(raw: String, fallback: String): String {
        return try {
            val j = JSONObject(raw)
            j.optString("error_description")
                .ifBlank { j.optString("msg") }
                .ifBlank { j.optString("message") }
                .ifBlank { fallback }
        } catch (_: Exception) {
            fallback
        }
    }
}
