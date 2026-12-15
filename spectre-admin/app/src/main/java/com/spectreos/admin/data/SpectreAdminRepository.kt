package com.spectreos.admin.data

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.StatFs
import android.provider.Settings
import androidx.core.content.FileProvider
import com.spectreos.admin.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

data class AdminIdentity(val email: String, val role: String)

data class SupportThreadItem(
    val userId: String,
    val username: String,
    val displayName: String,
    val lastMessage: String,
    val lastFromAdmin: Boolean,
    val lastAt: String,
    val messageCount: Int
)

data class SupportMsg(
    val id: String,
    val fromAdmin: Boolean,
    val senderLabel: String,
    val body: String,
    val createdAt: String
)

data class EmailChangeReqItem(
    val id: String,
    val userId: String,
    val username: String,
    val currentEmail: String,
    val requestedEmail: String,
    val createdAt: String
)

data class PrivateAdminUpdate(
    val versionName: String,
    val versionCode: Int,
    val storagePath: String,
    val releaseNotes: String,
    val hasUpdate: Boolean
)

data class DashboardStats(
    val totalUsers: Int = 0,
    val activeUsers: Int = 0,
    val dormantUsers: Int = 0,
    val pendingDeletions: Int = 0,
    val openReports: Int = 0,
    val errorLogs24h: Int = 0,
    val totalConversations: Int = 0,
    val totalMessages: Int = 0,
    val activeMoments: Int = 0
)

data class AdminUserItem(
    val id: String,
    val username: String,
    val displayName: String,
    val email: String,
    val phoneNumber: String,
    val accountStatus: String,
    val lastSeenAt: String,
    val createdAt: String,
    val deletionReason: String
)

data class UserReportItem(
    val id: String,
    val reporterUsername: String,
    val reportedId: String,
    val reportedUsername: String,
    val reason: String,
    val createdAt: String
)

data class ErrorLogItem(
    val id: String,
    val username: String,
    val appVersion: String,
    val screen: String,
    val errorCode: String,
    val errorDetail: String,
    val createdAt: String
)

data class AdminMomentItem(
    val id: String,
    val authorUsername: String,
    val contentText: String,
    val mediaType: String,
    val visibility: String,
    val createdAt: String
)

data class AdminMember(val id: String, val email: String, val role: String)

class SpectreAdminRepository(private val appContext: Context) {
    private val prefs = appContext.getSharedPreferences("spectre_admin_session", Context.MODE_PRIVATE)
    private val baseUrl = BuildConfig.SPECTRE_CLOUD_URL.trimEnd('/')
    private val anonKey = BuildConfig.SPECTRE_CLOUD_KEY

    var accessToken: String?
        get() = prefs.getString("access_token", null)
        set(v) = prefs.edit().putString("access_token", v).apply()

    private var refreshToken: String?
        get() = prefs.getString("refresh_token", null)
        set(v) = prefs.edit().putString("refresh_token", v).apply()

    var adminEmail: String?
        get() = prefs.getString("admin_email", null)
        set(v) = prefs.edit().putString("admin_email", v).apply()

    var adminRole: String?
        get() = prefs.getString("admin_role", null)
        set(v) = prefs.edit().putString("admin_role", v).apply()

    var aiApiKey: String
        get() = prefs.getString("ai_api_key", "") ?: ""
        set(v) = prefs.edit().putString("ai_api_key", v.trim()).apply()

    fun isSignedIn(): Boolean = !accessToken.isNullOrBlank() && !adminEmail.isNullOrBlank()

    fun signOut() {
        val savedAi = aiApiKey
        prefs.edit().clear().putString("ai_api_key", savedAi).apply()
    }

    private fun perform(path: String, method: String = "POST", body: JSONObject? = null, useUserToken: Boolean = true): Pair<Int, String> {
        return try {
            val conn = (URL("$baseUrl$path").openConnection() as HttpURLConnection).apply {
                requestMethod = method
                connectTimeout = 12000
                readTimeout = 20000
                setRequestProperty("apikey", anonKey)
                setRequestProperty("Content-Type", "application/json")
                val token = if (useUserToken && !accessToken.isNullOrBlank()) accessToken else anonKey
                setRequestProperty("Authorization", "Bearer $token")
            }
            try {
                if (body != null) {
                    conn.doOutput = true
                    OutputStreamWriter(conn.outputStream).use { it.write(body.toString()) }
                }
                val code = conn.responseCode
                val stream = if (code in 200..299) conn.inputStream else conn.errorStream
                code to (stream?.bufferedReader()?.use { it.readText() } ?: "")
            } finally { conn.disconnect() }
        } catch (e: Exception) {
            -1 to (e.message ?: "Network error")
        }
    }

    private fun request(path: String, method: String = "POST", body: JSONObject? = null, useUserToken: Boolean = true): Pair<Int, String> {
        val res = perform(path, method, body, useUserToken)
        if (useUserToken && res.first == 401 && !refreshToken.isNullOrBlank()) {
            val (rc, rt) = perform("/auth/v1/token?grant_type=refresh_token", "POST", JSONObject().put("refresh_token", refreshToken), false)
            if (rc in 200..299) {
                runCatching {
                    val j = JSONObject(rt)
                    accessToken = j.optString("access_token")
                    refreshToken = j.optString("refresh_token").ifBlank { refreshToken }
                }
                return perform(path, method, body, useUserToken)
            }
        }
        return res
    }

    suspend fun signInAdmin(email: String, password: String): Result<AdminIdentity> = withContext(Dispatchers.IO) {
        val (code, text) = request(
            "/auth/v1/token?grant_type=password", "POST",
            JSONObject().put("email", email.trim().lowercase()).put("password", password),
            useUserToken = false
        )
        if (code !in 200..299) return@withContext Result.failure(Exception("Invalid credentials."))
        val json = JSONObject(text)
        accessToken = json.optString("access_token")
        refreshToken = json.optString("refresh_token")

        val (chkCode, chkText) = request("/rest/v1/rpc/spectre_admin_check", "POST", JSONObject())
        if (chkCode !in 200..299) {
            signOut()
            return@withContext Result.failure(Exception("Could not verify admin privileges."))
        }
        val row = JSONArray(chkText).optJSONObject(0)
        val isAdmin = row?.optBoolean("is_admin", false) ?: false
        if (!isAdmin) {
            signOut()
            return@withContext Result.failure(Exception("Access Denied. This email does not have Spectre Admin privileges."))
        }
        val role = row?.optString("role", "moderator") ?: "moderator"
        val resolvedEmail = row?.optString("email", email.trim().lowercase()) ?: email.trim().lowercase()
        adminEmail = resolvedEmail
        adminRole = role
        Result.success(AdminIdentity(resolvedEmail, role))
    }

    suspend fun fetchDashboardStats(): Result<DashboardStats> = withContext(Dispatchers.IO) {
        val (code, text) = request("/rest/v1/rpc/spectre_admin_dashboard_stats", "POST", JSONObject())
        if (code !in 200..299) return@withContext Result.failure(Exception("Could not load dashboard stats."))
        val o = JSONArray(text).optJSONObject(0) ?: return@withContext Result.success(DashboardStats())
        Result.success(
            DashboardStats(
                totalUsers = o.optInt("total_users"),
                activeUsers = o.optInt("active_users"),
                dormantUsers = o.optInt("dormant_users"),
                pendingDeletions = o.optInt("pending_deletions"),
                openReports = o.optInt("open_reports"),
                errorLogs24h = o.optInt("error_logs_24h"),
                totalConversations = o.optInt("total_conversations"),
                totalMessages = o.optInt("total_messages"),
                activeMoments = o.optInt("active_moments")
            )
        )
    }

    suspend fun fetchUsers(search: String, filter: String): Result<List<AdminUserItem>> = withContext(Dispatchers.IO) {
        val (code, text) = request(
            "/rest/v1/rpc/spectre_admin_list_users", "POST",
            JSONObject().put("search_term", search).put("status_filter", filter)
        )
        if (code !in 200..299) return@withContext Result.failure(Exception("Could not load users."))
        val arr = JSONArray(text)
        Result.success((0 until arr.length()).map { i ->
            val o = arr.getJSONObject(i)
            AdminUserItem(
                o.optString("id"), o.optString("username"), o.optString("display_name"),
                o.optString("email"), o.optString("phone_number"), o.optString("account_status", "active"),
                o.optString("last_seen_at"), o.optString("created_at"), o.optString("deletion_reason")
            )
        })
    }

    suspend fun setUserStatus(userId: String, status: String): Result<Unit> = withContext(Dispatchers.IO) {
        val (code, _) = request(
            "/rest/v1/rpc/spectre_admin_set_user_status", "POST",
            JSONObject().put("target_user_id", userId).put("new_status", status)
        )
        if (code in 200..299) Result.success(Unit) else Result.failure(Exception("Could not update user status."))
    }

    suspend fun executePermanentDeletion(userId: String): Result<Unit> = withContext(Dispatchers.IO) {
        val (code, text) = request(
            "/rest/v1/rpc/spectre_admin_execute_deletion", "POST",
            JSONObject().put("target_user_id", userId)
        )
        if (code in 200..299) Result.success(Unit) else Result.failure(Exception(text.ifBlank { "Could not permanently delete account." }))
    }

    suspend fun fetchReports(): Result<List<UserReportItem>> = withContext(Dispatchers.IO) {
        val (code, text) = request("/rest/v1/rpc/spectre_admin_list_reports", "POST", JSONObject())
        if (code !in 200..299) return@withContext Result.failure(Exception("Could not load reports."))
        val arr = JSONArray(text)
        Result.success((0 until arr.length()).map { i ->
            val o = arr.getJSONObject(i)
            UserReportItem(o.optString("id"), o.optString("reporter_username"), o.optString("reported_id"), o.optString("reported_username"), o.optString("reason"), o.optString("created_at"))
        })
    }

    suspend fun resolveReport(reportId: String): Result<Unit> = withContext(Dispatchers.IO) {
        val (code, _) = request("/rest/v1/rpc/spectre_admin_resolve_report", "POST", JSONObject().put("report_id", reportId))
        if (code in 200..299) Result.success(Unit) else Result.failure(Exception("Could not dismiss report."))
    }

    suspend fun fetchErrorLogs(): Result<List<ErrorLogItem>> = withContext(Dispatchers.IO) {
        val (code, text) = request("/rest/v1/rpc/spectre_admin_list_error_logs", "POST", JSONObject().put("limit_count", 80))
        if (code !in 200..299) return@withContext Result.failure(Exception("Could not load telemetry logs."))
        val arr = JSONArray(text)
        Result.success((0 until arr.length()).map { i ->
            val o = arr.getJSONObject(i)
            ErrorLogItem(o.optString("id"), o.optString("username"), o.optString("app_version"), o.optString("screen"), o.optString("error_code"), o.optString("error_detail"), o.optString("created_at"))
        })
    }

    suspend fun clearErrorLogs(): Result<Unit> = withContext(Dispatchers.IO) {
        val (code, _) = request("/rest/v1/rpc/spectre_admin_clear_error_logs", "POST", JSONObject())
        if (code in 200..299) Result.success(Unit) else Result.failure(Exception("Could not clear logs."))
    }

    suspend fun fetchActiveMoments(): Result<List<AdminMomentItem>> = withContext(Dispatchers.IO) {
        val (code, text) = request("/rest/v1/rpc/spectre_admin_list_moments", "POST", JSONObject())
        if (code !in 200..299) return@withContext Result.failure(Exception("Could not load Moments."))
        val arr = JSONArray(text)
        Result.success((0 until arr.length()).map { i ->
            val o = arr.getJSONObject(i)
            AdminMomentItem(o.optString("id"), o.optString("author_username"), o.optString("content_text"), o.optString("media_type"), o.optString("visibility"), o.optString("created_at"))
        })
    }

    suspend fun deleteMoment(momentId: String): Result<Unit> = withContext(Dispatchers.IO) {
        val (code, _) = request("/rest/v1/rpc/spectre_admin_delete_moment", "POST", JSONObject().put("moment_id", momentId))
        if (code in 200..299) Result.success(Unit) else Result.failure(Exception("Could not remove Moment."))
    }

    suspend fun sendBroadcast(title: String, body: String): Result<Unit> = withContext(Dispatchers.IO) {
        val (code, _) = request("/rest/v1/rpc/spectre_admin_send_broadcast", "POST", JSONObject().put("msg_title", title).put("msg_body", body))
        if (code in 200..299) Result.success(Unit) else Result.failure(Exception("Could not publish broadcast."))
    }

    suspend fun fetchAdmins(): Result<List<AdminMember>> = withContext(Dispatchers.IO) {
        val (code, text) = request("/rest/v1/rpc/spectre_admin_list_admins", "POST", JSONObject())
        if (code !in 200..299) return@withContext Result.failure(Exception("Could not load admins."))
        val arr = JSONArray(text)
        Result.success((0 until arr.length()).map { i ->
            val o = arr.getJSONObject(i)
            AdminMember(o.optString("id"), o.optString("email"), o.optString("role"))
        })
    }

    suspend fun grantAdmin(email: String, role: String): Result<Unit> = withContext(Dispatchers.IO) {
        val (code, text) = request("/rest/v1/rpc/spectre_admin_grant_admin", "POST", JSONObject().put("target_email", email).put("target_role", role))
        if (code in 200..299) Result.success(Unit) else Result.failure(Exception(text.ifBlank { "Could not grant admin access." }))
    }

    suspend fun revokeAdmin(email: String): Result<Unit> = withContext(Dispatchers.IO) {
        val (code, text) = request("/rest/v1/rpc/spectre_admin_revoke_admin", "POST", JSONObject().put("target_email", email))
        if (code in 200..299) Result.success(Unit) else Result.failure(Exception(text.ifBlank { "Could not revoke admin access." }))
    }

    suspend fun fetchEmailChangeRequests(): Result<List<EmailChangeReqItem>> = withContext(Dispatchers.IO) {
        val (code, text) = request("/rest/v1/rpc/spectre_admin_list_email_requests", "POST", JSONObject())
        if (code !in 200..299) return@withContext Result.failure(Exception("Could not load email requests."))
        val arr = JSONArray(text)
        Result.success((0 until arr.length()).map { i ->
            val o = arr.getJSONObject(i)
            EmailChangeReqItem(o.optString("id"), o.optString("user_id"), o.optString("username"), o.optString("current_email"), o.optString("requested_email"), o.optString("created_at"))
        })
    }

    suspend fun reviewEmailChangeRequest(requestId: String, approve: Boolean): Result<Unit> = withContext(Dispatchers.IO) {
        val (code, text) = request("/rest/v1/rpc/spectre_admin_review_email_request", "POST", JSONObject().put("request_id", requestId).put("approve", approve))
        if (code in 200..299) Result.success(Unit) else Result.failure(Exception(text.ifBlank { "Could not review request." }))
    }

    suspend fun recoverAccount(userId: String, newEmail: String, tempPassword: String): Result<Unit> = withContext(Dispatchers.IO) {
        val (code, text) = request(
            "/rest/v1/rpc/spectre_admin_recover_account", "POST",
            JSONObject().put("target_user_id", userId).put("new_email", newEmail.trim()).put("temp_password", tempPassword.trim())
        )
        if (code in 200..299) Result.success(Unit) else Result.failure(Exception(text.ifBlank { "Recovery failed." }))
    }

    suspend fun fetchSupportThreads(): Result<List<SupportThreadItem>> = withContext(Dispatchers.IO) {
        val (code, text) = request("/rest/v1/rpc/spectre_admin_list_support_threads", "POST", JSONObject())
        if (code !in 200..299) return@withContext Result.failure(Exception("Could not load support inbox."))
        val arr = JSONArray(text)
        Result.success((0 until arr.length()).map { i ->
            val o = arr.getJSONObject(i)
            SupportThreadItem(
                o.optString("user_id"), o.optString("username"), o.optString("display_name"),
                o.optString("last_message"), o.optBoolean("last_from_admin"), o.optString("last_at"), o.optInt("message_count")
            )
        })
    }

    suspend fun fetchSupportMessages(userId: String): Result<List<SupportMsg>> = withContext(Dispatchers.IO) {
        val (code, text) = request("/rest/v1/rpc/spectre_admin_get_support_messages", "POST", JSONObject().put("target_user_id", userId))
        if (code !in 200..299) return@withContext Result.failure(Exception("Could not load messages."))
        val arr = JSONArray(text)
        Result.success((0 until arr.length()).map { i ->
            val o = arr.getJSONObject(i)
            SupportMsg(o.optString("id"), o.optBoolean("from_admin"), o.optString("sender_label"), o.optString("body"), o.optString("created_at"))
        })
    }

    suspend fun replySupport(userId: String, body: String): Result<Unit> = withContext(Dispatchers.IO) {
        val (code, _) = request("/rest/v1/rpc/spectre_admin_reply_support", "POST", JSONObject().put("target_user_id", userId).put("msg_body", body.trim()))
        if (code in 200..299) Result.success(Unit) else Result.failure(Exception("Could not send reply."))
    }

    fun cleanupOldAdminUpdates() {
        runCatching { File(appContext.cacheDir, "admin_updates").listFiles()?.forEach { it.delete() } }
    }

    suspend fun checkPrivateAdminUpdate(): Result<PrivateAdminUpdate> = withContext(Dispatchers.IO) {
        val (code, text) = request("/rest/v1/rpc/spectre_admin_latest_release", "POST", JSONObject())
        if (code !in 200..299) return@withContext Result.failure(Exception("Could not check private admin updates."))
        val arr = JSONArray(text)
        if (arr.length() == 0) {
            return@withContext Result.success(PrivateAdminUpdate(BuildConfig.VERSION_NAME, BuildConfig.VERSION_CODE, "", "You are on the latest Spectre Admin build.", false))
        }
        val o = arr.getJSONObject(0)
        val vCode = o.optInt("version_code", BuildConfig.VERSION_CODE)
        Result.success(
            PrivateAdminUpdate(
                versionName = o.optString("version_name", BuildConfig.VERSION_NAME),
                versionCode = vCode,
                storagePath = o.optString("storage_path"),
                releaseNotes = o.optString("release_notes", "Private Spectre Admin update."),
                hasUpdate = vCode > BuildConfig.VERSION_CODE
            )
        )
    }

    suspend fun downloadAndInstallPrivateUpdate(update: PrivateAdminUpdate, onProgress: (Int) -> Unit): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val stat = StatFs(appContext.cacheDir.absolutePath)
            if (stat.availableBytes < 80L * 1024L * 1024L) {
                throw IllegalStateException("Phone storage is full. Free space to install the update.")
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && !appContext.packageManager.canRequestPackageInstalls()) {
                val i = Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${appContext.packageName}")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                appContext.startActivity(i)
                throw IllegalStateException("Allow Spectre Admin to install updates, then tap Download again.")
            }
            val encodedPath = update.storagePath.split('/').joinToString("/") { URLEncoder.encode(it, "UTF-8") }
            val (signCode, signText) = request("/storage/v1/object/sign/spectre-admin-releases/$encodedPath", "POST", JSONObject().put("expiresIn", 300))
            if (signCode !in 200..299) throw IllegalStateException("Could not authorize private update download.")
            val rawUrl = JSONObject(signText).optString("signedURL")
            val fullUrl = if (rawUrl.startsWith("http")) rawUrl else "$baseUrl/storage/v1/${rawUrl.trimStart('/')}"

            val dir = File(appContext.cacheDir, "admin_updates").apply { mkdirs() }
            val target = File(dir, "spectre-admin-update.apk")
            if (target.exists()) target.delete()

            val conn = (URL(fullUrl).openConnection() as HttpURLConnection).apply { connectTimeout = 15000; readTimeout = 30000 }
            val total = conn.contentLengthLong
            var done = 0L
            conn.inputStream.use { inp ->
                target.outputStream().use { out ->
                    val buf = ByteArray(16 * 1024)
                    while (true) {
                        val r = inp.read(buf)
                        if (r <= 0) break
                        out.write(buf, 0, r)
                        done += r
                        if (total > 0) onProgress(((done * 100) / total).toInt().coerceIn(0, 100))
                    }
                }
            }
            conn.disconnect()
            onProgress(100)
            val uri = FileProvider.getUriForFile(appContext, "${appContext.packageName}.fileprovider", target)
            val installIntent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            appContext.startActivity(installIntent)
        }
    }

    suspend fun askAiModerator(prompt: String): Result<String> = withContext(Dispatchers.IO) {
        val key = aiApiKey
        if (key.isBlank()) return@withContext Result.failure(Exception("Add an OpenAI API key in Ops & AI first."))
        runCatching {
            val conn = (URL("https://api.openai.com/v1/chat/completions").openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                doOutput = true
                connectTimeout = 15000
                readTimeout = 30000
                setRequestProperty("Authorization", "Bearer $key")
                setRequestProperty("Content-Type", "application/json")
            }
            val body = JSONObject()
                .put("model", "gpt-4o-mini")
                .put("messages", JSONArray()
                    .put(JSONObject().put("role", "system").put("content", "You are Spectre Admin AI, an executive moderation and engineering triage assistant for Spectre Social. Be concise and actionable."))
                    .put(JSONObject().put("role", "user").put("content", prompt))
                )
            OutputStreamWriter(conn.outputStream).use { it.write(body.toString()) }
            val code = conn.responseCode
            val text = (if (code in 200..299) conn.inputStream else conn.errorStream)?.bufferedReader()?.use { it.readText() }.orEmpty()
            conn.disconnect()
            if (code !in 200..299) throw IllegalStateException("AI request failed ($code).")
            JSONObject(text).getJSONArray("choices").getJSONObject(0).getJSONObject("message").getString("content")
        }
    }
}
