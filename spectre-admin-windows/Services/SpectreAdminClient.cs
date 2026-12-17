using System.Diagnostics;
using System.IO;
using System.Net.Http;
using System.Net.Http.Headers;
using System.Text;
using System.Text.Json;
using SpectreAdmin.Models;

namespace SpectreAdmin.Services;

public sealed class SpectreAdminClient
{
    public const string CurrentVersion = "1.4.0";
    public const int CurrentVersionCode = 5;
    private const string BaseUrl = "https://lvfgxjgzcrezybzsdnen.supabase.co";
    private const string AnonKey = "eyJhbGciOiJIUzI1NiIsInR5cCI6IkpXVCJ9.eyJpc3MiOiJzdXBhYmFzZSIsInJlZiI6Imx2Zmd4amd6Y3JlenlienNkbmVuIiwicm9sZSI6ImFub24iLCJpYXQiOjE3NzU5ODAyMjksImV4cCI6MjA5MTU1NjIyOX0.t8b3G7u1W42eM1W0s0eP_4Y6c9M482G1M9k9d6zQ8rM";

    private readonly HttpClient _http = new() { Timeout = TimeSpan.FromSeconds(30) };
    private readonly string _sessionPath;
    private readonly string _updateDir;

    public string? AccessToken { get; private set; }
    public string? RefreshToken { get; private set; }
    public long ExpiresAtEpoch { get; private set; }
    public AdminIdentity? Identity { get; private set; }
    public bool IsSignedIn => !string.IsNullOrWhiteSpace(AccessToken) && Identity != null;

    public SpectreAdminClient()
    {
        var dir = Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData), "SpectreAdmin");
        _updateDir = Path.Combine(dir, "Updates");
        Directory.CreateDirectory(dir);
        Directory.CreateDirectory(_updateDir);
        _sessionPath = Path.Combine(dir, "admin_session.json");
        LoadSession();
    }

    private void LoadSession()
    {
        try
        {
            if (!File.Exists(_sessionPath)) return;
            using var doc = JsonDocument.Parse(File.ReadAllText(_sessionPath));
            var r = doc.RootElement;
            AccessToken = GetStr(r, "access_token");
            RefreshToken = GetStr(r, "refresh_token");
            ExpiresAtEpoch = r.TryGetProperty("expires_at", out var ex) && ex.ValueKind == JsonValueKind.Number ? ex.GetInt64() : 0;
            var email = GetStr(r, "email");
            var role = GetStr(r, "role");
            if (!string.IsNullOrWhiteSpace(email) && !string.IsNullOrWhiteSpace(role))
                Identity = new AdminIdentity { Email = email, Role = role };
        }
        catch { }
    }

    private void SaveSession()
    {
        try
        {
            File.WriteAllText(_sessionPath, JsonSerializer.Serialize(new
            {
                access_token = AccessToken,
                refresh_token = RefreshToken,
                expires_at = ExpiresAtEpoch,
                email = Identity?.Email,
                role = Identity?.Role
            }));
        }
        catch { }
    }

    public void SignOut()
    {
        AccessToken = null;
        RefreshToken = null;
        Identity = null;
        ExpiresAtEpoch = 0;
        try { if (File.Exists(_sessionPath)) File.Delete(_sessionPath); } catch { }
    }

    private async Task<bool> RefreshIfNeededAsync(bool force = false)
    {
        if (string.IsNullOrWhiteSpace(RefreshToken)) return false;
        var now = DateTimeOffset.UtcNow.ToUnixTimeSeconds();
        if (!force && ExpiresAtEpoch > now + 90) return true;
        var (code, text) = await SendRawAsync("/auth/v1/token?grant_type=refresh_token", HttpMethod.Post,
            JsonSerializer.Serialize(new { refresh_token = RefreshToken }), useAuth: false);
        if (code < 200 || code >= 300) return false;
        try
        {
            using var doc = JsonDocument.Parse(text);
            var r = doc.RootElement;
            var tok = GetStr(r, "access_token");
            if (string.IsNullOrWhiteSpace(tok)) return false;
            AccessToken = tok;
            RefreshToken = GetStr(r, "refresh_token") ?? RefreshToken;
            ExpiresAtEpoch = r.TryGetProperty("expires_at", out var ex) && ex.ValueKind == JsonValueKind.Number
                ? ex.GetInt64() : DateTimeOffset.UtcNow.ToUnixTimeSeconds() + 3500;
            SaveSession();
            return true;
        }
        catch { return false; }
    }

    private async Task<(int Code, string Text)> RequestAsync(string path, object? body = null, bool useAuth = true)
    {
        if (useAuth) await RefreshIfNeededAsync();
        var json = body != null ? JsonSerializer.Serialize(body) : "{}";
        var (code, text) = await SendRawAsync(path, HttpMethod.Post, json, useAuth);
        if (code == 401 && useAuth && await RefreshIfNeededAsync(true))
            (code, text) = await SendRawAsync(path, HttpMethod.Post, json, useAuth);
        return (code, text);
    }

    private async Task<(int Code, string Text)> SendRawAsync(string path, HttpMethod method, string? json, bool useAuth)
    {
        using var req = new HttpRequestMessage(method, BaseUrl + path);
        req.Headers.Add("apikey", AnonKey);
        if (useAuth && !string.IsNullOrWhiteSpace(AccessToken))
            req.Headers.Authorization = new AuthenticationHeaderValue("Bearer", AccessToken);
        if (json != null)
            req.Content = new StringContent(json, Encoding.UTF8, "application/json");
        try
        {
            using var resp = await _http.SendAsync(req);
            return ((int)resp.StatusCode, await resp.Content.ReadAsStringAsync());
        }
        catch (Exception ex) { return (0, ex.Message); }
    }

    public async Task<AdminIdentity> SignInAdminAsync(string email, string password)
    {
        var (code, text) = await SendRawAsync("/auth/v1/token?grant_type=password", HttpMethod.Post,
            JsonSerializer.Serialize(new { email = email.Trim(), password }), useAuth: false);
        if (code < 200 || code >= 300) throw new Exception(ParseError(text, "Invalid credentials."));

        using var doc = JsonDocument.Parse(text);
        var r = doc.RootElement;
        AccessToken = GetStr(r, "access_token");
        RefreshToken = GetStr(r, "refresh_token");
        ExpiresAtEpoch = r.TryGetProperty("expires_at", out var ex) && ex.ValueKind == JsonValueKind.Number
            ? ex.GetInt64() : DateTimeOffset.UtcNow.ToUnixTimeSeconds() + 3500;

        var id = await VerifyAdminAsync();
        SaveSession();
        return id;
    }

    public async Task<AdminIdentity> VerifyAdminAsync()
    {
        var (code, text) = await RequestAsync("/rest/v1/rpc/spectre_admin_check");
        if (code < 200 || code >= 300) { SignOut(); throw new Exception("Admin verification failed."); }
        using var doc = JsonDocument.Parse(text);
        if (doc.RootElement.ValueKind != JsonValueKind.Array || doc.RootElement.GetArrayLength() == 0)
        {
            SignOut();
            throw new Exception("Access denied. This account does not have Spectre Admin privileges.");
        }
        var row = doc.RootElement[0];
        if (!GetBool(row, "is_admin"))
        {
            SignOut();
            throw new Exception("Access denied. This account does not have Spectre Admin privileges.");
        }
        Identity = new AdminIdentity
        {
            Email = GetStr(row, "email") ?? "",
            Role = GetStr(row, "role") ?? "admin"
        };
        return Identity;
    }

    public async Task<DashboardStats> FetchDashboardStatsAsync()
    {
        var (code, text) = await RequestAsync("/rest/v1/rpc/spectre_admin_dashboard_stats");
        if (code < 200 || code >= 300) throw new Exception("Could not load dashboard stats.");
        using var doc = JsonDocument.Parse(text);
        if (doc.RootElement.ValueKind != JsonValueKind.Array || doc.RootElement.GetArrayLength() == 0) return new();
        var o = doc.RootElement[0];
        return new DashboardStats
        {
            TotalUsers = GetInt(o, "total_users"),
            ActiveUsers = GetInt(o, "active_users"),
            DormantUsers = GetInt(o, "dormant_users"),
            DeletionRequested = GetInt(o, "deletion_requested"),
            OpenReports = GetInt(o, "open_reports"),
            ActiveMoments = GetInt(o, "active_moments"),
            ErrorLogs = GetInt(o, "error_logs"),
            TotalMessages = GetInt(o, "total_messages")
        };
    }

    public async Task<List<ManagedUser>> FetchUsersAsync(string search = "", string filter = "all")
    {
        var (code, text) = await RequestAsync("/rest/v1/rpc/spectre_admin_list_users", new { search_term = search, status_filter = filter });
        var list = new List<ManagedUser>();
        if (code < 200 || code >= 300) return list;
        using var doc = JsonDocument.Parse(text);
        if (doc.RootElement.ValueKind != JsonValueKind.Array) return list;
        foreach (var o in doc.RootElement.EnumerateArray())
        {
            list.Add(new ManagedUser
            {
                Id = GetStr(o, "id") ?? "",
                Username = GetStr(o, "username") ?? "",
                DisplayName = GetStr(o, "display_name") ?? "",
                Email = GetStr(o, "email") ?? "",
                AccountStatus = GetStr(o, "account_status") ?? "active",
                CreatedAt = GetStr(o, "created_at") ?? ""
            });
        }
        return list;
    }

    public async Task SetUserStatusAsync(string userId, string status)
    {
        var (code, text) = await RequestAsync("/rest/v1/rpc/spectre_admin_set_user_status", new { target_user_id = userId, new_status = status });
        if (code < 200 || code >= 300) throw new Exception(ParseError(text, "Could not update user status."));
    }

    public async Task ExecuteUserDeletionAsync(string userId)
    {
        var (code, text) = await RequestAsync("/rest/v1/rpc/spectre_admin_execute_deletion", new { target_user_id = userId });
        if (code < 200 || code >= 300) throw new Exception(ParseError(text, "Could not delete account."));
    }

    public async Task RecoverUserAccountAsync(string userId, string newEmail, string tempPassword)
    {
        var (code, text) = await RequestAsync("/rest/v1/rpc/spectre_admin_recover_account", new
        {
            target_user_id = userId,
            new_email = newEmail.Trim(),
            temp_password = tempPassword.Trim()
        });
        if (code < 200 || code >= 300) throw new Exception(ParseError(text, "Account recovery failed."));
    }

    public async Task<List<UserReportItem>> FetchReportsAsync()
    {
        var (code, text) = await RequestAsync("/rest/v1/rpc/spectre_admin_list_reports");
        var list = new List<UserReportItem>();
        if (code < 200 || code >= 300) return list;
        using var doc = JsonDocument.Parse(text);
        if (doc.RootElement.ValueKind != JsonValueKind.Array) return list;
        foreach (var o in doc.RootElement.EnumerateArray())
        {
            list.Add(new UserReportItem
            {
                Id = GetStr(o, "id") ?? "",
                ReporterUsername = GetStr(o, "reporter_username") ?? "",
                ReportedId = GetStr(o, "reported_id") ?? "",
                ReportedUsername = GetStr(o, "reported_username") ?? "",
                Reason = GetStr(o, "reason") ?? "",
                CreatedAt = GetStr(o, "created_at") ?? ""
            });
        }
        return list;
    }

    public async Task ResolveReportAsync(string reportId) =>
        await RequestAsync("/rest/v1/rpc/spectre_admin_resolve_report", new { report_id = reportId });

    public async Task<List<ErrorLogItem>> FetchErrorLogsAsync()
    {
        var (code, text) = await RequestAsync("/rest/v1/rpc/spectre_admin_list_error_logs", new { limit_count = 100 });
        var list = new List<ErrorLogItem>();
        if (code < 200 || code >= 300) return list;
        using var doc = JsonDocument.Parse(text);
        if (doc.RootElement.ValueKind != JsonValueKind.Array) return list;
        foreach (var o in doc.RootElement.EnumerateArray())
        {
            list.Add(new ErrorLogItem
            {
                Id = GetStr(o, "id") ?? "",
                Username = GetStr(o, "username") ?? "",
                AppVersion = GetStr(o, "app_version") ?? "",
                Screen = GetStr(o, "screen") ?? "",
                ErrorCode = GetStr(o, "error_code") ?? "",
                ErrorDetail = GetStr(o, "error_detail") ?? "",
                CreatedAt = GetStr(o, "created_at") ?? ""
            });
        }
        return list;
    }

    public async Task ClearErrorLogsAsync() =>
        await RequestAsync("/rest/v1/rpc/spectre_admin_clear_error_logs");

    public async Task<List<AdminMomentItem>> FetchActiveMomentsAsync()
    {
        var (code, text) = await RequestAsync("/rest/v1/rpc/spectre_admin_list_moments");
        var list = new List<AdminMomentItem>();
        if (code < 200 || code >= 300) return list;
        using var doc = JsonDocument.Parse(text);
        if (doc.RootElement.ValueKind != JsonValueKind.Array) return list;
        foreach (var o in doc.RootElement.EnumerateArray())
        {
            list.Add(new AdminMomentItem
            {
                Id = GetStr(o, "id") ?? "",
                AuthorUsername = GetStr(o, "author_username") ?? "",
                ContentText = GetStr(o, "content_text") ?? "",
                MediaType = GetStr(o, "media_type") ?? "",
                Visibility = GetStr(o, "visibility") ?? "",
                CreatedAt = GetStr(o, "created_at") ?? ""
            });
        }
        return list;
    }

    public async Task DeleteMomentAsync(string momentId) =>
        await RequestAsync("/rest/v1/rpc/spectre_admin_delete_moment", new { moment_id = momentId });

    public async Task SendBroadcastAsync(string title, string body)
    {
        var (code, text) = await RequestAsync("/rest/v1/rpc/spectre_admin_send_broadcast", new { msg_title = title.Trim(), msg_body = body.Trim() });
        if (code < 200 || code >= 300) throw new Exception(ParseError(text, "Could not publish broadcast."));
    }

    public async Task<List<AdminMember>> FetchAdminsAsync()
    {
        var (code, text) = await RequestAsync("/rest/v1/rpc/spectre_admin_list_admins");
        var list = new List<AdminMember>();
        if (code < 200 || code >= 300) return list;
        using var doc = JsonDocument.Parse(text);
        if (doc.RootElement.ValueKind != JsonValueKind.Array) return list;
        foreach (var o in doc.RootElement.EnumerateArray())
        {
            list.Add(new AdminMember
            {
                Id = GetStr(o, "id") ?? "",
                Email = GetStr(o, "email") ?? "",
                Role = GetStr(o, "role") ?? "admin"
            });
        }
        return list;
    }

    public async Task GrantAdminAsync(string email, string role)
    {
        var (code, text) = await RequestAsync("/rest/v1/rpc/spectre_admin_grant_admin", new { target_email = email.Trim(), target_role = role });
        if (code < 200 || code >= 300) throw new Exception(ParseError(text, "Could not grant admin role."));
    }

    public async Task RevokeAdminAsync(string email)
    {
        var (code, text) = await RequestAsync("/rest/v1/rpc/spectre_admin_revoke_admin", new { target_email = email.Trim() });
        if (code < 200 || code >= 300) throw new Exception(ParseError(text, "Could not revoke admin role."));
    }

    public async Task<List<EmailChangeReqItem>> FetchEmailChangeRequestsAsync()
    {
        var (code, text) = await RequestAsync("/rest/v1/rpc/spectre_admin_list_email_requests");
        var list = new List<EmailChangeReqItem>();
        if (code < 200 || code >= 300) return list;
        using var doc = JsonDocument.Parse(text);
        if (doc.RootElement.ValueKind != JsonValueKind.Array) return list;
        foreach (var o in doc.RootElement.EnumerateArray())
        {
            list.Add(new EmailChangeReqItem
            {
                Id = GetStr(o, "id") ?? "",
                UserId = GetStr(o, "user_id") ?? "",
                Username = GetStr(o, "username") ?? "",
                CurrentEmail = GetStr(o, "current_email") ?? "",
                RequestedEmail = GetStr(o, "requested_email") ?? "",
                CreatedAt = GetStr(o, "created_at") ?? ""
            });
        }
        return list;
    }

    public async Task ReviewEmailChangeRequestAsync(string reqId, bool approve)
    {
        var (code, text) = await RequestAsync("/rest/v1/rpc/spectre_admin_review_email_request", new { request_id = reqId, approve });
        if (code < 200 || code >= 300) throw new Exception(ParseError(text, "Could not review request."));
    }

    public async Task<List<SupportThreadItem>> FetchSupportThreadsAsync()
    {
        var (code, text) = await RequestAsync("/rest/v1/rpc/spectre_admin_list_support_threads");
        var list = new List<SupportThreadItem>();
        if (code < 200 || code >= 300) return list;
        using var doc = JsonDocument.Parse(text);
        if (doc.RootElement.ValueKind != JsonValueKind.Array) return list;
        foreach (var o in doc.RootElement.EnumerateArray())
        {
            list.Add(new SupportThreadItem
            {
                UserId = GetStr(o, "user_id") ?? "",
                Username = GetStr(o, "username") ?? "",
                DisplayName = GetStr(o, "display_name") ?? "",
                LastMessage = GetStr(o, "last_message") ?? "",
                LastAt = GetStr(o, "last_at") ?? ""
            });
        }
        return list;
    }

    public async Task<List<SupportMsg>> FetchSupportMessagesAsync(string userId)
    {
        var (code, text) = await RequestAsync("/rest/v1/rpc/spectre_admin_get_support_messages", new { target_user_id = userId });
        var list = new List<SupportMsg>();
        if (code < 200 || code >= 300) return list;
        using var doc = JsonDocument.Parse(text);
        if (doc.RootElement.ValueKind != JsonValueKind.Array) return list;
        foreach (var o in doc.RootElement.EnumerateArray())
        {
            list.Add(new SupportMsg
            {
                Id = GetStr(o, "id") ?? "",
                FromAdmin = GetBool(o, "from_admin"),
                SenderLabel = GetStr(o, "sender_label") ?? "",
                Body = GetStr(o, "body") ?? "",
                CreatedAt = GetStr(o, "created_at") ?? ""
            });
        }
        return list;
    }

    public async Task ReplySupportAsync(string userId, string body)
    {
        var (code, text) = await RequestAsync("/rest/v1/rpc/spectre_admin_reply_support", new { target_user_id = userId, msg_body = body.Trim() });
        if (code < 200 || code >= 300) throw new Exception(ParseError(text, "Could not send reply."));
    }

    // Private Admin-Only Windows Updater (authenticated signed URL from private bucket)
    public async Task<PrivateAdminUpdate> CheckPrivateUpdateAsync()
    {
        var (code, text) = await RequestAsync("/rest/v1/rpc/spectre_admin_latest_release");
        if (code < 200 || code >= 300)
            return new PrivateAdminUpdate { ReleaseNotes = "No private Windows admin update published yet.", HasUpdate = false };
        using var doc = JsonDocument.Parse(text);
        if (doc.RootElement.ValueKind != JsonValueKind.Array || doc.RootElement.GetArrayLength() == 0)
            return new PrivateAdminUpdate { ReleaseNotes = "You are on the latest Spectre Admin Windows build.", HasUpdate = false };

        var o = doc.RootElement[0];
        var path = GetStr(o, "apk_storage_path") ?? "";
        var ver = GetStr(o, "version_name") ?? CurrentVersion;
        var vcode = GetInt(o, "version_code");
        var notes = GetStr(o, "release_notes") ?? "Private Spectre Admin build.";
        var isWinAsset = path.EndsWith(".exe", StringComparison.OrdinalIgnoreCase) || path.EndsWith(".zip", StringComparison.OrdinalIgnoreCase);
        return new PrivateAdminUpdate
        {
            CurrentVersion = CurrentVersion,
            LatestVersion = ver,
            VersionCode = vcode,
            StoragePath = path,
            ReleaseNotes = notes,
            HasUpdate = isWinAsset && vcode > CurrentVersionCode
        };
    }

    public async Task DownloadAndLaunchPrivateUpdateAsync(string storagePath)
    {
        var (code, text) = await RequestAsync($"/storage/v1/object/sign/spectre-admin-releases/{storagePath}", new { expiresIn = 300 });
        if (code < 200 || code >= 300) throw new Exception("Could not authorize private admin update download.");
        using var doc = JsonDocument.Parse(text);
        var signed = GetStr(doc.RootElement, "signedURL") ?? "";
        var url = signed.StartsWith("http") ? signed : $"{BaseUrl}/storage/v1{signed}";
        var bytes = await _http.GetByteArrayAsync(url);
        var target = Path.Combine(_updateDir, Path.GetFileName(storagePath));
        await File.WriteAllBytesAsync(target, bytes);
        Process.Start(new ProcessStartInfo(target) { UseShellExecute = true });
    }

    private static string? GetStr(JsonElement el, string prop)
    {
        if (!el.TryGetProperty(prop, out var v)) return null;
        if (v.ValueKind is JsonValueKind.Null or JsonValueKind.Undefined) return null;
        var s = v.ValueKind == JsonValueKind.String ? v.GetString() : v.ToString();
        return string.IsNullOrWhiteSpace(s) || s.Equals("null", StringComparison.OrdinalIgnoreCase) ? null : s;
    }

    private static bool GetBool(JsonElement el, string prop) =>
        el.TryGetProperty(prop, out var v) && v.ValueKind == JsonValueKind.True;

    private static int GetInt(JsonElement el, string prop) =>
        el.TryGetProperty(prop, out var v) && v.ValueKind == JsonValueKind.Number ? v.GetInt32() : 0;

    private static string ParseError(string raw, string fallback)
    {
        try
        {
            using var doc = JsonDocument.Parse(raw);
            foreach (var k in new[] { "msg", "message", "error_description", "error" })
                if (GetStr(doc.RootElement, k) is string s) return s;
        }
        catch { }
        return fallback;
    }
}
