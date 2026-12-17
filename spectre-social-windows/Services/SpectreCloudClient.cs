using System.IO;
using System.Net;
using System.Net.Http;
using System.Net.Http.Headers;
using System.Text;
using System.Text.Json;
using SpectreSocial.Models;

namespace SpectreSocial.Services;

public sealed class SpectreCloudClient
{
    private const string BaseUrl = "https://lvfgxjgzcrezybzsdnen.supabase.co";
    private const string AnonKey = "eyJhbGciOiJIUzI1NiIsInR5cCI6IkpXVCJ9.eyJpc3MiOiJzdXBhYmFzZSIsInJlZiI6Imx2Zmd4amd6Y3JlenlienNkbmVuIiwicm9sZSI6ImFub24iLCJpYXQiOjE3NzU5ODAyMjksImV4cCI6MjA5MTU1NjIyOX0.t8b3G7u1W42eM1W0s0eP_4Y6c9M482G1M9k9d6zQ8rM";

    private readonly HttpClient _http;
    private readonly string _dataDir;
    private readonly string _cacheDir;
    private readonly string _sessionPath;
    private readonly string _prefsPath;
    private readonly string _mediaDir;

    public string? AccessToken { get; private set; }
    public string? RefreshToken { get; private set; }
    public long ExpiresAtEpoch { get; private set; }
    public string? CurrentUserId { get; private set; }
    public string? CurrentUserEmail { get; private set; }
    public DesktopPrefs Prefs { get; private set; } = new();

    public bool IsSignedIn => !string.IsNullOrWhiteSpace(AccessToken) && !string.IsNullOrWhiteSpace(CurrentUserId);
    public string MediaDirectory => _mediaDir;

    public SpectreCloudClient()
    {
        var handler = new SocketsHttpHandler
        {
            AutomaticDecompression = DecompressionMethods.All,
            PooledConnectionLifetime = TimeSpan.FromMinutes(10),
            EnableMultipleHttp2Connections = true
        };
        _http = new HttpClient(handler) { Timeout = TimeSpan.FromSeconds(20) };
        _dataDir = Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData), "SpectreSocial");
        _cacheDir = Path.Combine(_dataDir, "Cache");
        _mediaDir = Path.Combine(_dataDir, "Media");
        Directory.CreateDirectory(_dataDir);
        Directory.CreateDirectory(_cacheDir);
        Directory.CreateDirectory(_mediaDir);
        _sessionPath = Path.Combine(_dataDir, "session.json");
        _prefsPath = Path.Combine(_dataDir, "prefs.json");
        LoadSession();
        LoadPrefs();
    }

    public T? ReadCache<T>(string key)
    {
        try
        {
            var path = Path.Combine(_cacheDir, $"{CurrentUserId ?? "anon"}_{key}.json");
            if (!File.Exists(path)) return default;
            return JsonSerializer.Deserialize<T>(File.ReadAllText(path));
        }
        catch { return default; }
    }

    public void WriteCache<T>(string key, T value)
    {
        try
        {
            var path = Path.Combine(_cacheDir, $"{CurrentUserId ?? "anon"}_{key}.json");
            File.WriteAllText(path, JsonSerializer.Serialize(value));
        }
        catch { }
    }

    // ─────────────────────────── SESSION & PREFS ───────────────────────────

    private void LoadSession()
    {
        try
        {
            if (!File.Exists(_sessionPath)) return;
            using var doc = JsonDocument.Parse(File.ReadAllText(_sessionPath));
            var r = doc.RootElement;
            AccessToken = GetStr(r, "access_token");
            RefreshToken = GetStr(r, "refresh_token");
            CurrentUserId = GetStr(r, "user_id");
            CurrentUserEmail = GetStr(r, "email");
            ExpiresAtEpoch = r.TryGetProperty("expires_at", out var ex) && ex.ValueKind == JsonValueKind.Number ? ex.GetInt64() : 0;
        }
        catch { }
    }

    private void SaveSession()
    {
        try
        {
            var payload = JsonSerializer.Serialize(new
            {
                access_token = AccessToken,
                refresh_token = RefreshToken,
                user_id = CurrentUserId,
                email = CurrentUserEmail,
                expires_at = ExpiresAtEpoch
            });
            File.WriteAllText(_sessionPath, payload);
        }
        catch { }
    }

    public void LoadPrefs()
    {
        try
        {
            if (File.Exists(_prefsPath))
            {
                var loaded = JsonSerializer.Deserialize<DesktopPrefs>(File.ReadAllText(_prefsPath));
                if (loaded != null) Prefs = loaded;
            }
        }
        catch { Prefs = new DesktopPrefs(); }
    }

    public void SavePrefs()
    {
        try
        {
            File.WriteAllText(_prefsPath, JsonSerializer.Serialize(Prefs, new JsonSerializerOptions { WriteIndented = true }));
        }
        catch { }
    }

    public bool HasChatLockPin => !string.IsNullOrWhiteSpace(Prefs.ChatLockPin);
    public bool VerifyChatLockPin(string pin) => !string.IsNullOrWhiteSpace(pin) && Prefs.ChatLockPin == pin.Trim();
    public void SetChatLockPin(string pin) { Prefs.ChatLockPin = pin.Trim(); SavePrefs(); }
    public bool IsConversationLocked(string convId) => Prefs.LockedConversationIds.Contains(convId);
    public void SetConversationLockedLocal(string convId, bool locked)
    {
        if (locked && !Prefs.LockedConversationIds.Contains(convId)) Prefs.LockedConversationIds.Add(convId);
        else if (!locked) Prefs.LockedConversationIds.Remove(convId);
        SavePrefs();
    }
    public bool IsConversationMuted(string convId) => Prefs.MutedConversationIds.Contains(convId);
    public void SetConversationMuted(string convId, bool muted)
    {
        if (muted && !Prefs.MutedConversationIds.Contains(convId)) Prefs.MutedConversationIds.Add(convId);
        else if (!muted) Prefs.MutedConversationIds.Remove(convId);
        SavePrefs();
    }
    public string GetChatTheme(string convId) => Prefs.ChatThemes.TryGetValue(convId, out var t) ? t : Prefs.GlobalChatTheme;
    public void SetChatTheme(string convId, string theme) { Prefs.ChatThemes[convId] = theme; SavePrefs(); }

    public void SignOut()
    {
        AccessToken = null;
        RefreshToken = null;
        CurrentUserId = null;
        CurrentUserEmail = null;
        ExpiresAtEpoch = 0;
        try { if (File.Exists(_sessionPath)) File.Delete(_sessionPath); } catch { }
    }

    // ─────────────────────────── HTTP CORE ───────────────────────────

    private async Task<bool> RefreshSessionIfNeededAsync(bool force = false)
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
            var newTok = GetStr(r, "access_token");
            if (string.IsNullOrWhiteSpace(newTok)) return false;
            AccessToken = newTok;
            var newRef = GetStr(r, "refresh_token");
            if (!string.IsNullOrWhiteSpace(newRef)) RefreshToken = newRef;
            ExpiresAtEpoch = r.TryGetProperty("expires_at", out var ex) && ex.ValueKind == JsonValueKind.Number
                ? ex.GetInt64()
                : DateTimeOffset.UtcNow.ToUnixTimeSeconds() + 3500;
            if (r.TryGetProperty("user", out var u))
            {
                CurrentUserId = GetStr(u, "id") ?? CurrentUserId;
                CurrentUserEmail = GetStr(u, "email") ?? CurrentUserEmail;
            }
            SaveSession();
            return true;
        }
        catch { return false; }
    }

    private async Task<(int Code, string Text)> RequestAsync(
        string path,
        HttpMethod? method = null,
        object? body = null,
        bool useAuth = true,
        Dictionary<string, string>? extraHeaders = null)
    {
        method ??= HttpMethod.Get;
        if (useAuth) await RefreshSessionIfNeededAsync();

        var json = body is string s ? s : (body != null ? JsonSerializer.Serialize(body) : null);
        var (code, text) = await SendRawAsync(path, method, json, useAuth, extraHeaders);
        if (code == 401 && useAuth && await RefreshSessionIfNeededAsync(force: true))
        {
            (code, text) = await SendRawAsync(path, method, json, useAuth, extraHeaders);
        }
        return (code, text);
    }

    private async Task<(int Code, string Text)> SendRawAsync(
        string path,
        HttpMethod method,
        string? jsonBody,
        bool useAuth,
        Dictionary<string, string>? extraHeaders = null)
    {
        using var req = new HttpRequestMessage(method, BaseUrl + path);
        req.Headers.Add("apikey", AnonKey);
        if (useAuth && !string.IsNullOrWhiteSpace(AccessToken))
            req.Headers.Authorization = new AuthenticationHeaderValue("Bearer", AccessToken);
        if (extraHeaders != null)
            foreach (var kv in extraHeaders) req.Headers.TryAddWithoutValidation(kv.Key, kv.Value);
        if (jsonBody != null)
            req.Content = new StringContent(jsonBody, Encoding.UTF8, "application/json");

        try
        {
            using var resp = await _http.SendAsync(req);
            var text = await resp.Content.ReadAsStringAsync();
            return ((int)resp.StatusCode, text);
        }
        catch (Exception ex)
        {
            return (0, ex.Message);
        }
    }

    // ─────────────────────────── AUTH & ACCOUNTS ───────────────────────────

    public static string NormalizeUsername(string raw)
    {
        var sb = new StringBuilder();
        foreach (var ch in raw.Trim().ToLowerInvariant())
        {
            if ((ch >= 'a' && ch <= 'z') || (ch >= '0' && ch <= '9') || ch == '.' || ch == '_')
                sb.Append(ch);
        }
        return sb.ToString();
    }

    public async Task<bool> CheckUsernameAvailableAsync(string raw)
    {
        var clean = NormalizeUsername(raw);
        if (clean.Length < 3) return false;
        var (code, text) = await RequestAsync("/rest/v1/rpc/spectre_username_available", HttpMethod.Post,
            new { candidate_username = clean }, useAuth: false);
        return code is >= 200 and < 300 && text.Trim().Equals("true", StringComparison.OrdinalIgnoreCase);
    }

    public async Task<UserProfile> SignInAsync(string identifier, string password)
    {
        var login = identifier.Trim();
        if (!login.Contains('@'))
        {
            var (rc, rt) = await RequestAsync("/rest/v1/rpc/spectre_resolve_login_email", HttpMethod.Post,
                new { login_input = login }, useAuth: false);
            if (rc is >= 200 and < 300)
            {
                var resolved = rt.Trim().Trim('"');
                if (!string.IsNullOrWhiteSpace(resolved) && resolved != "null") login = resolved;
            }
        }

        var (code, text) = await RequestAsync("/auth/v1/token?grant_type=password", HttpMethod.Post,
            new { email = login, password }, useAuth: false);
        if (code < 200 || code >= 300)
            throw new Exception(ParseError(text, "Invalid Spectre ID or password."));

        using var doc = JsonDocument.Parse(text);
        var r = doc.RootElement;
        AccessToken = GetStr(r, "access_token");
        RefreshToken = GetStr(r, "refresh_token");
        ExpiresAtEpoch = r.TryGetProperty("expires_at", out var ex) && ex.ValueKind == JsonValueKind.Number
            ? ex.GetInt64()
            : DateTimeOffset.UtcNow.ToUnixTimeSeconds() + 3500;
        if (r.TryGetProperty("user", out var u))
        {
            CurrentUserId = GetStr(u, "id");
            CurrentUserEmail = GetStr(u, "email") ?? login;
        }
        SaveSession();
        return await FetchMyProfileAsync();
    }

    public async Task<bool> VerifyCurrentPasswordAsync(string password)
    {
        if (string.IsNullOrWhiteSpace(CurrentUserEmail)) return false;
        var (code, _) = await SendRawAsync("/auth/v1/token?grant_type=password", HttpMethod.Post,
            JsonSerializer.Serialize(new { email = CurrentUserEmail, password }), useAuth: false);
        return code is >= 200 and < 300;
    }

    public async Task<UserProfile> SignUpAsync(string email, string password, string usernameRaw, string displayName)
    {
        var username = NormalizeUsername(usernameRaw);
        if (username.Length < 3)
            throw new Exception("Username must be at least 3 characters (lowercase letters, numbers, . or _).");
        if (!await CheckUsernameAvailableAsync(username))
            throw new Exception($"@{username} is already taken. Choose another Spectre handle.");

        var (code, text) = await RequestAsync("/auth/v1/signup", HttpMethod.Post, new
        {
            email = email.Trim(),
            password,
            data = new { username, display_name = string.IsNullOrWhiteSpace(displayName) ? username : displayName.Trim() }
        }, useAuth: false);

        if (code < 200 || code >= 300)
            throw new Exception(ParseError(text, "Could not create Spectre ID."));

        using var doc = JsonDocument.Parse(text);
        var r = doc.RootElement;
        AccessToken = GetStr(r, "access_token");
        RefreshToken = GetStr(r, "refresh_token");
        ExpiresAtEpoch = r.TryGetProperty("expires_at", out var ex) && ex.ValueKind == JsonValueKind.Number
            ? ex.GetInt64()
            : DateTimeOffset.UtcNow.ToUnixTimeSeconds() + 3500;
        if (r.TryGetProperty("user", out var u))
        {
            CurrentUserId = GetStr(u, "id");
            CurrentUserEmail = GetStr(u, "email") ?? email.Trim();
        }
        if (string.IsNullOrWhiteSpace(AccessToken))
            throw new Exception("Account created. Check your email to verify your Spectre ID, then sign in.");
        SaveSession();
        return await FetchMyProfileAsync();
    }

    public async Task SendPasswordResetAsync(string identifier)
    {
        var email = identifier.Trim();
        if (!email.Contains('@'))
        {
            var (rc, rt) = await RequestAsync("/rest/v1/rpc/spectre_resolve_login_email", HttpMethod.Post,
                new { login_input = email }, useAuth: false);
            if (rc is >= 200 and < 300)
            {
                var resolved = rt.Trim().Trim('"');
                if (!string.IsNullOrWhiteSpace(resolved) && resolved != "null") email = resolved;
            }
        }
        var (code, text) = await RequestAsync("/auth/v1/recover", HttpMethod.Post, new { email }, useAuth: false);
        if (code < 200 || code >= 300)
            throw new Exception(ParseError(text, "Could not send recovery email."));
    }

    // ─────────────────────────── PROFILE, SECURITY & PRIVACY ───────────────────────────

    public async Task<UserProfile> FetchMyProfileAsync()
    {
        if (!IsSignedIn) throw new Exception("Not signed in.");
        // Run status check asynchronously without blocking profile load
        _ = RequestAsync("/rest/v1/rpc/spectre_check_account_status", HttpMethod.Post, new { });
        var (code, text) = await RequestAsync(
            $"/rest/v1/profiles?id=eq.{CurrentUserId}&select=id,username,display_name,about,avatar_url,phone_number,show_activity,last_seen_at,show_read_receipts,account_status,dormant_at,reactivate_at,deletion_requested_at,show_online_status,show_last_seen,show_chat_read_receipts,show_moment_views,username_changed_at");
        if (code < 200 || code >= 300)
            throw new Exception(ParseError(text, "Could not load Spectre profile."));
        using var doc = JsonDocument.Parse(text);
        if (doc.RootElement.ValueKind != JsonValueKind.Array || doc.RootElement.GetArrayLength() == 0)
            throw new Exception("Profile not found.");
        var profile = ParseProfile(doc.RootElement[0]);
        WriteCache("profile", profile);
        return profile;
    }

    public async Task UpdateProfileAsync(string displayName, string about, string phoneNumber)
    {
        var (code, text) = await RequestAsync($"/rest/v1/profiles?id=eq.{CurrentUserId}", HttpMethod.Patch, new
        {
            display_name = displayName.Trim(),
            about = about.Trim(),
            phone_number = phoneNumber.Trim()
        });
        if (code < 200 || code >= 300) throw new Exception(ParseError(text, "Could not update profile."));
    }

    public async Task<string> ChangeUsernameAsync(string newUsernameRaw)
    {
        var clean = NormalizeUsername(newUsernameRaw);
        var (code, text) = await RequestAsync("/rest/v1/rpc/spectre_change_username", HttpMethod.Post, new { new_username = clean });
        if (code < 200 || code >= 300) throw new Exception(ParseError(text, "Could not change username."));
        return text.Trim().Trim('"');
    }

    public async Task UpdatePasswordVerifiedAsync(string currentPassword, string newPassword)
    {
        if (!await VerifyCurrentPasswordAsync(currentPassword))
            throw new Exception("Current password is incorrect.");
        var (code, text) = await RequestAsync("/auth/v1/user", HttpMethod.Put, new { password = newPassword });
        if (code < 200 || code >= 300) throw new Exception(ParseError(text, "Could not update password."));
    }

    public async Task RequestEmailChangeVerifiedAsync(string currentPassword, string newEmail)
    {
        if (!await VerifyCurrentPasswordAsync(currentPassword))
            throw new Exception("Current password is incorrect.");
        var (code, text) = await RequestAsync("/rest/v1/rpc/spectre_request_email_change", HttpMethod.Post,
            new { new_email = newEmail.Trim() });
        if (code < 200 || code >= 300) throw new Exception(ParseError(text, "Could not submit email change request."));
    }

    public async Task UpdateGranularPrivacyAsync(bool showOnline, bool showLastSeen, bool showChatReceipts, bool showMomentViews)
    {
        var (code, text) = await RequestAsync("/rest/v1/rpc/spectre_update_privacy", HttpMethod.Post, new
        {
            p_show_online = showOnline,
            p_show_last_seen = showLastSeen,
            p_show_chat_receipts = showChatReceipts,
            p_show_moment_views = showMomentViews
        });
        if (code < 200 || code >= 300) throw new Exception(ParseError(text, "Could not save privacy settings."));
    }

    public async Task<string> UploadAvatarAsync(string filePath)
    {
        var bytes = await File.ReadAllBytesAsync(filePath);
        var ext = Path.GetExtension(filePath).ToLowerInvariant();
        var mime = ext == ".png" ? "image/png" : "image/jpeg";
        var objectPath = $"{CurrentUserId}/avatar_{DateTimeOffset.UtcNow.ToUnixTimeMilliseconds()}{ext}";
        await UploadStorageAsync("spectre-avatars", objectPath, bytes, mime);
        var publicUrl = $"{BaseUrl}/storage/v1/object/public/spectre-avatars/{objectPath}";
        var (code, text) = await RequestAsync($"/rest/v1/profiles?id=eq.{CurrentUserId}", HttpMethod.Patch, new { avatar_url = publicUrl });
        if (code < 200 || code >= 300) throw new Exception(ParseError(text, "Could not update avatar."));
        return publicUrl;
    }

    public async Task SetAccountDormantAsync()
    {
        var (code, text) = await RequestAsync("/rest/v1/rpc/spectre_set_account_dormant", HttpMethod.Post, new { });
        if (code < 200 || code >= 300) throw new Exception(ParseError(text, "Could not set account dormant."));
    }

    public async Task<string> RequestAccountReactivationAsync()
    {
        var (code, text) = await RequestAsync("/rest/v1/rpc/spectre_request_account_reactivation", HttpMethod.Post, new { });
        if (code < 200 || code >= 300) throw new Exception(ParseError(text, "Could not request reactivation."));
        return text.Trim().Trim('"');
    }

    public async Task RequestAccountDeletionAsync(string reason)
    {
        var (code, text) = await RequestAsync("/rest/v1/rpc/spectre_request_account_deletion", HttpMethod.Post, new { reason_text = reason });
        if (code < 200 || code >= 300) throw new Exception(ParseError(text, "Could not request deletion."));
    }

    public async Task UpdatePresenceAsync()
    {
        if (!IsSignedIn) return;
        await RequestAsync("/rest/v1/rpc/spectre_update_presence", HttpMethod.Post, new { });
    }

    public async Task<PresenceInfo> FetchPresenceAsync(string peerId)
    {
        var (code, text) = await RequestAsync("/rest/v1/rpc/spectre_get_presence", HttpMethod.Post, new { peer_id = peerId });
        if (code < 200 || code >= 300) return new PresenceInfo();
        using var doc = JsonDocument.Parse(text);
        var el = doc.RootElement.ValueKind == JsonValueKind.Array && doc.RootElement.GetArrayLength() > 0
            ? doc.RootElement[0] : doc.RootElement;
        return new PresenceInfo
        {
            Visible = GetBool(el, "visible"),
            IsOnline = GetBool(el, "is_online"),
            LastSeenAt = GetStr(el, "last_seen_at")
        };
    }

    public async Task LogClientErrorAsync(string screen, string errCode, string detail)
    {
        try
        {
            await RequestAsync("/rest/v1/rpc/spectre_log_client_error", HttpMethod.Post, new
            {
                app_ver = $"win-{SpectreWindowsUpdater.CurrentVersion}",
                screen_name = screen,
                err_code = errCode,
                err_detail = detail.Length > 900 ? detail[..900] : detail
            });
        }
        catch { }
    }

    // ─────────────────────────── CONVERSATIONS & GROUPS ───────────────────────────

    public async Task<List<ConversationItem>> FetchConversationsAsync()
    {
        var (code, text) = await RequestAsync("/rest/v1/rpc/spectre_list_conversations", HttpMethod.Post, new { });
        if (code < 200 || code >= 300) throw new Exception(ParseError(text, "Could not load chats."));
        var list = new List<ConversationItem>();
        using var doc = JsonDocument.Parse(text);
        if (doc.RootElement.ValueKind != JsonValueKind.Array) return list;
        foreach (var o in doc.RootElement.EnumerateArray())
        {
            list.Add(new ConversationItem
            {
                Id = GetStr(o, "id") ?? "",
                Title = GetStr(o, "title") ?? "Conversation",
                IsGroup = GetBool(o, "is_group"),
                DisappearingEnabled = GetBool(o, "disappearing_enabled"),
                DisappearingSeconds = GetNullableInt(o, "disappearing_seconds"),
                PeerUserId = GetStr(o, "peer_user_id"),
                PeerUsername = GetStr(o, "peer_username"),
                PeerAvatarUrl = GetStr(o, "peer_avatar_url"),
                LastMessagePreview = GetStr(o, "last_message_preview"),
                LastMessageAt = GetStr(o, "last_message_at"),
                IsPinned = GetBool(o, "is_pinned"),
                IsUnread = GetBool(o, "is_unread"),
                IsArchived = GetBool(o, "is_archived"),
                IsRestricted = GetBool(o, "is_restricted"),
                UnreadCount = GetInt(o, "unread_count")
            });
        }
        return list;
    }

    public async Task<ConversationItem> StartDirectChatAsync(string peerUserId)
    {
        var (code, text) = await RequestAsync("/rest/v1/rpc/spectre_create_direct_conversation", HttpMethod.Post, new { peer_user_id = peerUserId });
        if (code < 200 || code >= 300) throw new Exception(ParseError(text, "Could not open conversation."));
        using var doc = JsonDocument.Parse(text);
        var el = doc.RootElement.ValueKind == JsonValueKind.Array ? doc.RootElement[0] : doc.RootElement;
        return new ConversationItem
        {
            Id = GetStr(el, "id") ?? "",
            Title = GetStr(el, "title") ?? "Direct Chat",
            PeerUserId = peerUserId
        };
    }

    public async Task<ConversationItem> CreateGroupChatAsync(string groupTitle, List<string> memberIds)
    {
        var (code, text) = await RequestAsync("/rest/v1/rpc/spectre_create_group_conversation", HttpMethod.Post, new
        {
            group_title = groupTitle.Trim(),
            member_ids = memberIds
        });
        if (code < 200 || code >= 300) throw new Exception(ParseError(text, "Could not create group."));
        using var doc = JsonDocument.Parse(text);
        var el = doc.RootElement.ValueKind == JsonValueKind.Array ? doc.RootElement[0] : doc.RootElement;
        return new ConversationItem
        {
            Id = GetStr(el, "id") ?? "",
            Title = GetStr(el, "title") ?? groupTitle.Trim(),
            IsGroup = true
        };
    }

    public async Task TogglePinAsync(string convId) =>
        await RequestAsync("/rest/v1/rpc/spectre_toggle_pin_conversation", HttpMethod.Post, new { conv_id = convId });

    public async Task SetUnreadAsync(string convId, bool unread) =>
        await RequestAsync("/rest/v1/rpc/spectre_set_conversation_unread", HttpMethod.Post, new { conv_id = convId, is_unread = unread });

    public async Task SetArchivedAsync(string convId, bool archived) =>
        await RequestAsync("/rest/v1/rpc/spectre_set_conversation_archived", HttpMethod.Post, new { conv_id = convId, archived });

    public async Task SetRestrictedAsync(string convId, bool restricted)
    {
        await RequestAsync("/rest/v1/rpc/spectre_set_conversation_restricted", HttpMethod.Post, new { conv_id = convId, restricted });
        SetConversationLockedLocal(convId, restricted);
    }

    public async Task SetConversationExpiryAsync(string convId, int? expirySeconds)
    {
        var (code, text) = await RequestAsync("/rest/v1/rpc/spectre_set_conversation_expiry", HttpMethod.Post,
            new { conv_id = convId, expiry_secs = expirySeconds });
        if (code < 200 || code >= 300) throw new Exception(ParseError(text, "Could not update disappearing timer."));
    }

    public async Task<string?> MarkConversationReadAndGetPeerCursorAsync(string convId)
    {
        var (code, text) = await RequestAsync("/rest/v1/rpc/spectre_mark_conversation_read", HttpMethod.Post, new { conversation_id = convId });
        if (code < 200 || code >= 300) return null;
        var clean = text.Trim().Trim('"');
        return string.IsNullOrWhiteSpace(clean) || clean == "null" ? null : clean;
    }

    public async Task ClearConversationAsync(string convId) =>
        await RequestAsync("/rest/v1/rpc/spectre_clear_conversation", HttpMethod.Post, new { conv_id = convId });

    public async Task DeleteConversationForMeAsync(string convId) =>
        await RequestAsync("/rest/v1/rpc/spectre_delete_conversation_for_me", HttpMethod.Post, new { conv_id = convId });

    // ─────────────────────────── MESSAGES & MEDIA ───────────────────────────

    public async Task<List<ChatMessage>> FetchMessagesAsync(string convId)
    {
        var (code, text) = await RequestAsync(
            $"/rest/v1/messages?conversation_id=eq.{convId}&select=*,message_media(id,storage_path,mime_type,size_bytes,remote_available,downloaded_by)&order=created_at.asc&limit=250");
        if (code < 200 || code >= 300) throw new Exception(ParseError(text, "Could not load messages."));
        var list = new List<ChatMessage>();
        using var doc = JsonDocument.Parse(text);
        if (doc.RootElement.ValueKind != JsonValueKind.Array) return list;
        foreach (var o in doc.RootElement.EnumerateArray())
        {
            MessageAttachment? att = null;
            if (o.TryGetProperty("message_media", out var mm) && mm.ValueKind == JsonValueKind.Array && mm.GetArrayLength() > 0)
            {
                var a = mm[0];
                var dlList = new List<string>();
                if (a.TryGetProperty("downloaded_by", out var db) && db.ValueKind == JsonValueKind.Array)
                    foreach (var d in db.EnumerateArray())
                        if (d.GetString() is string ds) dlList.Add(ds);
                att = new MessageAttachment
                {
                    Id = GetStr(a, "id") ?? "",
                    StoragePath = GetStr(a, "storage_path") ?? "",
                    MimeType = GetStr(a, "mime_type") ?? "application/octet-stream",
                    SizeBytes = a.TryGetProperty("size_bytes", out var sb) && sb.ValueKind == JsonValueKind.Number ? sb.GetInt64() : 0,
                    RemoteAvailable = GetBool(a, "remote_available", true),
                    DownloadedBy = dlList
                };
            }
            list.Add(new ChatMessage
            {
                Id = GetStr(o, "id") ?? "",
                ConversationId = GetStr(o, "conversation_id") ?? convId,
                SenderId = GetStr(o, "sender_id") ?? "",
                Body = GetStr(o, "body") ?? "",
                MessageType = GetStr(o, "message_type") ?? "text",
                CreatedAt = GetStr(o, "created_at") ?? "",
                ExpiresAt = GetStr(o, "expires_at"),
                ReplyToId = GetStr(o, "reply_to_id"),
                EditedAt = GetStr(o, "edited_at"),
                IsGhost = GetBool(o, "is_ghost"),
                GhostConsumedAt = GetStr(o, "ghost_consumed_at"),
                ScheduledFor = GetStr(o, "scheduled_for"),
                Attachment = att
            });
        }
        return list;
    }

    public async Task SendTextMessageAsync(
        string convId,
        string body,
        string? replyToId = null,
        int? expirySeconds = null,
        DateTimeOffset? scheduledFor = null)
    {
        var payload = new Dictionary<string, object?>
        {
            ["conversation_id"] = convId,
            ["sender_id"] = CurrentUserId,
            ["body"] = body.Trim(),
            ["message_type"] = "text"
        };
        if (!string.IsNullOrWhiteSpace(replyToId)) payload["reply_to_id"] = replyToId;
        if (expirySeconds is > 0)
            payload["expires_at"] = DateTimeOffset.UtcNow.AddSeconds(expirySeconds.Value).ToString("O");
        if (scheduledFor.HasValue)
            payload["scheduled_for"] = scheduledFor.Value.ToUniversalTime().ToString("O");

        var (code, text) = await RequestAsync("/rest/v1/messages", HttpMethod.Post, payload,
            extraHeaders: new Dictionary<string, string> { ["Prefer"] = "return=representation" });
        if (code < 200 || code >= 300) throw new Exception(ParseError(text, "Could not send message."));
    }

    public async Task SendFileAttachmentAsync(
        string convId,
        string filePath,
        string caption = "",
        bool isGhost = false,
        int? expirySeconds = null)
    {
        var bytes = await File.ReadAllBytesAsync(filePath);
        var fileName = Path.GetFileName(filePath);
        var ext = Path.GetExtension(fileName).ToLowerInvariant();
        var mime = ext switch
        {
            ".png" => "image/png",
            ".jpg" or ".jpeg" => "image/jpeg",
            ".webp" => "image/webp",
            ".gif" => "image/gif",
            ".mp3" => "audio/mpeg",
            ".wav" => "audio/wav",
            ".m4a" => "audio/mp4",
            ".ogg" => "audio/ogg",
            ".mp4" => "video/mp4",
            ".pdf" => "application/pdf",
            _ => "application/octet-stream"
        };
        var msgType = mime.StartsWith("image/") ? "image" : mime.StartsWith("audio/") ? "audio" : "file";
        var objectPath = $"{convId}/{CurrentUserId}_{DateTimeOffset.UtcNow.ToUnixTimeMilliseconds()}_{SanitizeFileName(fileName)}";
        await UploadStorageAsync("spectre-chat", objectPath, bytes, mime);

        var msgPayload = new Dictionary<string, object?>
        {
            ["conversation_id"] = convId,
            ["sender_id"] = CurrentUserId,
            ["body"] = string.IsNullOrWhiteSpace(caption) ? fileName : caption.Trim(),
            ["message_type"] = msgType,
            ["is_ghost"] = isGhost
        };
        if (expirySeconds is > 0)
            msgPayload["expires_at"] = DateTimeOffset.UtcNow.AddSeconds(expirySeconds.Value).ToString("O");

        var (mc, mt) = await RequestAsync("/rest/v1/messages", HttpMethod.Post, msgPayload,
            extraHeaders: new Dictionary<string, string> { ["Prefer"] = "return=representation" });
        if (mc < 200 || mc >= 300) throw new Exception(ParseError(mt, "Could not create attachment message."));

        using var doc = JsonDocument.Parse(mt);
        var msgId = GetStr(doc.RootElement[0], "id") ?? "";
        await RequestAsync("/rest/v1/message_media", HttpMethod.Post, new
        {
            message_id = msgId,
            storage_path = objectPath,
            mime_type = mime,
            size_bytes = bytes.LongLength,
            remote_available = true
        });
        SaveLocalMedia(msgId, fileName, bytes);
    }

    public async Task EditMessageAsync(string messageId, string newText)
    {
        var (code, text) = await RequestAsync($"/rest/v1/messages?id=eq.{messageId}&sender_id=eq.{CurrentUserId}", HttpMethod.Patch, new
        {
            body = newText.Trim(),
            edited_at = DateTimeOffset.UtcNow.ToString("O")
        });
        if (code < 200 || code >= 300) throw new Exception(ParseError(text, "Could not edit message."));
    }

    public async Task DeleteMessagesForMeAsync(List<string> messageIds) =>
        await RequestAsync("/rest/v1/rpc/spectre_delete_messages_for_me", HttpMethod.Post, new { message_ids = messageIds });

    public async Task DeleteMessageForEveryoneAsync(string messageId)
    {
        var (code, text) = await RequestAsync("/rest/v1/rpc/spectre_delete_message_for_everyone", HttpMethod.Post, new { target_message_id = messageId });
        if (code < 200 || code >= 300) throw new Exception(ParseError(text, "Could not delete for everyone (7-day limit)."));
    }

    public string GetLocalMediaPath(string messageId, string fileName) =>
        Path.Combine(_mediaDir, $"{messageId}_{SanitizeFileName(fileName)}");

    public string SaveLocalMedia(string messageId, string fileName, byte[] bytes)
    {
        var path = GetLocalMediaPath(messageId, fileName);
        File.WriteAllBytes(path, bytes);
        return path;
    }

    public List<LocalMediaEntry> ListLocalMediaFiles()
    {
        if (!Directory.Exists(_mediaDir)) return new();
        return new DirectoryInfo(_mediaDir).GetFiles()
            .OrderByDescending(f => f.LastWriteTime)
            .Select(f => new LocalMediaEntry
            {
                FullPath = f.FullName,
                FileName = f.Name,
                SizeBytes = f.Length,
                ModifiedAt = f.LastWriteTime
            }).ToList();
    }

    public long ClearLocalMediaCache()
    {
        long freed = 0;
        if (!Directory.Exists(_mediaDir)) return 0;
        foreach (var f in new DirectoryInfo(_mediaDir).GetFiles())
        {
            try { freed += f.Length; f.Delete(); } catch { }
        }
        return freed;
    }

    public async Task<string> DownloadAttachmentAsync(ChatMessage message)
    {
        if (message.Attachment == null) throw new Exception("No media attached.");
        var fileName = Path.GetFileName(message.Attachment.StoragePath);
        var local = GetLocalMediaPath(message.Id, fileName);
        if (File.Exists(local)) return local;

        if (!message.Attachment.RemoteAvailable)
            throw new Exception("Media was already cleared from cloud storage. Ask the sender to resend.");

        var signedUrl = await CreateSignedUrlAsync("spectre-chat", message.Attachment.StoragePath);
        var bytes = await _http.GetByteArrayAsync(signedUrl);
        if (!message.IsGhost)
        {
            SaveLocalMedia(message.Id, fileName, bytes);
            var (ac, at) = await RequestAsync("/rest/v1/rpc/spectre_ack_attachment_download", HttpMethod.Post, new { message_id = message.Id });
            if (ac is >= 200 and < 300 && at.Contains("true", StringComparison.OrdinalIgnoreCase))
                await DeleteStorageObjectAsync("spectre-chat", message.Attachment.StoragePath);
            return local;
        }
        var tempGhost = Path.Combine(Path.GetTempPath(), $"spectre_ghost_{message.Id}_{SanitizeFileName(fileName)}");
        await File.WriteAllBytesAsync(tempGhost, bytes);
        return tempGhost;
    }

    public async Task ConsumeGhostMessageAsync(ChatMessage message, string? tempFilePath)
    {
        try { if (!string.IsNullOrEmpty(tempFilePath) && File.Exists(tempFilePath)) File.Delete(tempFilePath); } catch { }
        await RequestAsync("/rest/v1/rpc/spectre_consume_ghost_message", HttpMethod.Post, new { target_message_id = message.Id });
        if (message.Attachment != null)
            await DeleteStorageObjectAsync("spectre-chat", message.Attachment.StoragePath);
    }

    // ─────────────────────────── MOMENTS ───────────────────────────

    public async Task<List<MomentItem>> FetchMomentsAsync()
    {
        var (code, text) = await RequestAsync("/rest/v1/rpc/spectre_list_moments", HttpMethod.Post, new { });
        if (code < 200 || code >= 300) throw new Exception(ParseError(text, "Could not load Moments."));
        var list = new List<MomentItem>();
        using var doc = JsonDocument.Parse(text);
        if (doc.RootElement.ValueKind != JsonValueKind.Array) return list;
        foreach (var o in doc.RootElement.EnumerateArray())
        {
            var m = new MomentItem
            {
                Id = GetStr(o, "id") ?? "",
                AuthorId = GetStr(o, "author_id") ?? "",
                AuthorUsername = GetStr(o, "author_username") ?? "",
                AuthorDisplayName = GetStr(o, "author_display_name") ?? "Spectre User",
                AuthorAvatarUrl = GetStr(o, "author_avatar_url") ?? "",
                TextContent = GetStr(o, "text_content") ?? "",
                MediaUrl = GetStr(o, "media_url"),
                CreatedAt = GetStr(o, "created_at") ?? "",
                ExpiresAt = GetStr(o, "expires_at") ?? "",
                ScheduledFor = GetStr(o, "scheduled_for"),
                Privacy = GetStr(o, "privacy") ?? "connections",
                AllowReplies = GetBool(o, "allow_replies", true),
                AllowComments = GetBool(o, "allow_comments", true),
                AllowDownload = GetBool(o, "allow_download", true),
                AllowReshare = GetBool(o, "allow_reshare", true),
                ViewCount = GetInt(o, "view_count"),
                LikeCount = GetInt(o, "like_count"),
                CommentCount = GetInt(o, "comment_count"),
                LikedByMe = GetBool(o, "liked_by_me"),
                ViewedByMe = GetBool(o, "viewed_by_me")
            };
            list.Add(m);
        }
        // Resolve all Moment media signed URLs in PARALLEL instead of sequentially!
        var signTasks = list
            .Where(m => !string.IsNullOrWhiteSpace(m.MediaUrl))
            .Select(async m =>
            {
                try { m.SignedMediaUrl = await CreateSignedUrlAsync("spectre-moments", m.MediaUrl!); } catch { }
            });
        await Task.WhenAll(signTasks);
        WriteCache("moments", list);
        return list;
    }

    public async Task PostMomentAsync(
        string caption,
        string? photoPath,
        string privacy = "connections",
        bool allowReplies = true,
        bool allowComments = true,
        bool allowDownload = true,
        bool allowReshare = true,
        DateTimeOffset? scheduledFor = null)
    {
        string? mediaPath = null;
        if (!string.IsNullOrWhiteSpace(photoPath) && File.Exists(photoPath))
        {
            var bytes = await File.ReadAllBytesAsync(photoPath);
            var ext = Path.GetExtension(photoPath).ToLowerInvariant();
            var mime = ext == ".png" ? "image/png" : "image/jpeg";
            mediaPath = $"{CurrentUserId}/moment_{DateTimeOffset.UtcNow.ToUnixTimeMilliseconds()}{ext}";
            await UploadStorageAsync("spectre-moments", mediaPath, bytes, mime);
        }

        var payload = new Dictionary<string, object?>
        {
            ["author_id"] = CurrentUserId,
            ["text_content"] = caption.Trim(),
            ["media_url"] = mediaPath,
            ["privacy"] = privacy,
            ["allow_replies"] = allowReplies,
            ["allow_comments"] = allowComments,
            ["allow_download"] = allowDownload,
            ["allow_reshare"] = allowReshare,
            ["expires_at"] = (scheduledFor ?? DateTimeOffset.UtcNow).AddHours(24).ToString("O")
        };
        if (scheduledFor.HasValue)
            payload["scheduled_for"] = scheduledFor.Value.ToUniversalTime().ToString("O");

        var (code, text) = await RequestAsync("/rest/v1/statuses", HttpMethod.Post, payload);
        if (code < 200 || code >= 300) throw new Exception(ParseError(text, "Could not publish Moment."));
    }

    public async Task ToggleMomentLikeAsync(string momentId) =>
        await RequestAsync("/rest/v1/rpc/spectre_toggle_moment_like", HttpMethod.Post, new { moment_id = momentId });

    public async Task RecordMomentViewAsync(string momentId) =>
        await RequestAsync("/rest/v1/rpc/spectre_record_moment_view", HttpMethod.Post, new { moment_id = momentId });

    public async Task<List<MomentEngagementItem>> FetchMomentEngagementAsync(string momentId)
    {
        var (code, text) = await RequestAsync("/rest/v1/rpc/spectre_moment_engagement", HttpMethod.Post, new { moment_id = momentId });
        var list = new List<MomentEngagementItem>();
        if (code < 200 || code >= 300) return list;
        using var doc = JsonDocument.Parse(text);
        if (doc.RootElement.ValueKind != JsonValueKind.Array) return list;
        foreach (var o in doc.RootElement.EnumerateArray())
        {
            list.Add(new MomentEngagementItem
            {
                UserId = GetStr(o, "user_id") ?? "",
                Username = GetStr(o, "username") ?? "",
                DisplayName = GetStr(o, "display_name") ?? "Spectre User",
                AvatarUrl = GetStr(o, "avatar_url") ?? "",
                Viewed = GetBool(o, "viewed"),
                Liked = GetBool(o, "liked")
            });
        }
        return list;
    }

    public async Task DeleteMomentAsync(MomentItem moment)
    {
        await RequestAsync($"/rest/v1/statuses?id=eq.{moment.Id}", HttpMethod.Delete);
        if (!string.IsNullOrWhiteSpace(moment.MediaUrl))
            await DeleteStorageObjectAsync("spectre-moments", moment.MediaUrl);
    }

    public async Task ToggleMuteMomentsAsync(string targetUserId) =>
        await RequestAsync("/rest/v1/rpc/spectre_toggle_mute_moments", HttpMethod.Post, new { target_user_id = targetUserId });

    public async Task<string> DownloadMomentPhotoAsync(MomentItem moment, string savePath)
    {
        var url = moment.SignedMediaUrl;
        if (string.IsNullOrWhiteSpace(url) && !string.IsNullOrWhiteSpace(moment.MediaUrl))
            url = await CreateSignedUrlAsync("spectre-moments", moment.MediaUrl);
        if (string.IsNullOrWhiteSpace(url)) throw new Exception("No media in this Moment.");
        var bytes = await _http.GetByteArrayAsync(url);
        await File.WriteAllBytesAsync(savePath, bytes);
        return savePath;
    }

    public async Task<List<MomentCommentItem>> FetchMomentCommentsAsync(string momentId)
    {
        var (code, text) = await RequestAsync("/rest/v1/rpc/spectre_list_moment_comments", HttpMethod.Post, new { moment_id = momentId });
        var list = new List<MomentCommentItem>();
        if (code < 200 || code >= 300) return list;
        using var doc = JsonDocument.Parse(text);
        if (doc.RootElement.ValueKind != JsonValueKind.Array) return list;
        foreach (var o in doc.RootElement.EnumerateArray())
        {
            list.Add(new MomentCommentItem
            {
                Id = GetStr(o, "id") ?? "",
                MomentId = momentId,
                AuthorId = GetStr(o, "author_id") ?? "",
                AuthorUsername = GetStr(o, "author_username") ?? "",
                AuthorDisplayName = GetStr(o, "author_display_name") ?? "User",
                AuthorAvatarUrl = GetStr(o, "author_avatar_url") ?? "",
                Body = GetStr(o, "body") ?? "",
                IsHiddenFromPublic = GetBool(o, "is_hidden_from_public"),
                LikeCount = GetInt(o, "like_count"),
                LikedByMe = GetBool(o, "liked_by_me"),
                CreatedAt = GetStr(o, "created_at") ?? ""
            });
        }
        return list;
    }

    public async Task AddMomentCommentAsync(string momentId, string body) =>
        await RequestAsync("/rest/v1/rpc/spectre_add_moment_comment", HttpMethod.Post, new { moment_id = momentId, comment_body = body.Trim() });

    public async Task ToggleCommentLikeAsync(string commentId) =>
        await RequestAsync("/rest/v1/rpc/spectre_toggle_comment_like", HttpMethod.Post, new { target_comment_id = commentId });

    public async Task ToggleCommentHiddenAsync(string commentId) =>
        await RequestAsync("/rest/v1/rpc/spectre_toggle_comment_hidden", HttpMethod.Post, new { target_comment_id = commentId });

    public async Task DeleteMomentCommentAsync(string commentId) =>
        await RequestAsync("/rest/v1/rpc/spectre_delete_moment_comment", HttpMethod.Post, new { target_comment_id = commentId });

    // ─────────────────────────── PEOPLE, BLOCKING, REPORTING ───────────────────────────

    public async Task<List<UserProfile>> FetchConnectionsAsync() =>
        await ParseProfileListRpcAsync("/rest/v1/rpc/spectre_list_connections", new { });

    public async Task<List<UserProfile>> FetchConnectionRequestsAsync() =>
        await ParseProfileListRpcAsync("/rest/v1/rpc/spectre_list_connection_requests", new { });

    public async Task<List<UserProfile>> SearchProfilesAsync(string query) =>
        await ParseProfileListRpcAsync("/rest/v1/rpc/spectre_search_profiles", new { search_term = query.Trim() });

    public async Task<List<UserProfile>> FetchBlockedUsersAsync() =>
        await ParseProfileListRpcAsync("/rest/v1/rpc/spectre_list_blocked_users", new { });

    public async Task RequestConnectionAsync(string peerId)
    {
        var (code, text) = await RequestAsync("/rest/v1/rpc/spectre_request_connection", HttpMethod.Post, new { peer_id = peerId });
        if (code < 200 || code >= 300) throw new Exception(ParseError(text, "Could not send connection request."));
    }

    public async Task RespondConnectionAsync(string peerId, bool accept) =>
        await RequestAsync("/rest/v1/rpc/spectre_respond_connection", HttpMethod.Post, new { peer_id = peerId, accept_request = accept });

    public async Task BlockUserAsync(string targetUserId) =>
        await RequestAsync("/rest/v1/rpc/spectre_block_user", HttpMethod.Post, new { target_user_id = targetUserId });

    public async Task UnblockUserAsync(string targetUserId) =>
        await RequestAsync("/rest/v1/rpc/spectre_unblock_user", HttpMethod.Post, new { target_user_id = targetUserId });

    public async Task ReportUserAsync(string targetUserId, string reason)
    {
        var (code, text) = await RequestAsync("/rest/v1/rpc/spectre_report_user", HttpMethod.Post,
            new { target_user_id = targetUserId, report_reason = reason.Trim() });
        if (code < 200 || code >= 300) throw new Exception(ParseError(text, "Could not submit report."));
    }

    // ─────────────────────────── NOTIFICATIONS & SUPPORT ───────────────────────────

    public async Task<List<NotificationItem>> FetchNotificationsAsync()
    {
        var (code, text) = await RequestAsync("/rest/v1/rpc/spectre_list_notifications", HttpMethod.Post, new { });
        var list = new List<NotificationItem>();
        if (code < 200 || code >= 300) return list;
        using var doc = JsonDocument.Parse(text);
        if (doc.RootElement.ValueKind != JsonValueKind.Array) return list;
        foreach (var o in doc.RootElement.EnumerateArray())
        {
            list.Add(new NotificationItem
            {
                Id = GetStr(o, "id") ?? "",
                Type = GetStr(o, "type") ?? "info",
                Title = GetStr(o, "title") ?? "Spectre Alert",
                Body = GetStr(o, "body") ?? "",
                RefId = GetStr(o, "ref_id"),
                IsRead = GetBool(o, "is_read"),
                CreatedAt = GetStr(o, "created_at") ?? ""
            });
        }
        return list;
    }

    public async Task<List<SupportMessageItem>> FetchSupportMessagesAsync()
    {
        var (code, text) = await RequestAsync("/rest/v1/rpc/spectre_list_my_support_messages", HttpMethod.Post, new { });
        var list = new List<SupportMessageItem>();
        if (code < 200 || code >= 300) return list;
        using var doc = JsonDocument.Parse(text);
        if (doc.RootElement.ValueKind != JsonValueKind.Array) return list;
        foreach (var o in doc.RootElement.EnumerateArray())
        {
            list.Add(new SupportMessageItem
            {
                Id = GetStr(o, "id") ?? "",
                SenderRole = GetStr(o, "sender_role") ?? "user",
                Body = GetStr(o, "body") ?? "",
                CreatedAt = GetStr(o, "created_at") ?? ""
            });
        }
        return list;
    }

    public async Task SendSupportMessageAsync(string body)
    {
        var (code, text) = await RequestAsync("/rest/v1/rpc/spectre_send_support_message", HttpMethod.Post, new { msg_body = body.Trim() });
        if (code < 200 || code >= 300) throw new Exception(ParseError(text, "Could not send support message."));
    }

    // ─────────────────────────── STORAGE HELPERS ───────────────────────────

    private async Task UploadStorageAsync(string bucket, string objectPath, byte[] bytes, string mimeType)
    {
        await RefreshSessionIfNeededAsync();
        using var req = new HttpRequestMessage(HttpMethod.Post, $"{BaseUrl}/storage/v1/object/{bucket}/{objectPath}");
        req.Headers.Add("apikey", AnonKey);
        req.Headers.Authorization = new AuthenticationHeaderValue("Bearer", AccessToken);
        req.Headers.Add("x-upsert", "true");
        req.Content = new ByteArrayContent(bytes);
        req.Content.Headers.ContentType = new MediaTypeHeaderValue(mimeType);
        using var resp = await _http.SendAsync(req);
        if (!resp.IsSuccessStatusCode)
        {
            var err = await resp.Content.ReadAsStringAsync();
            throw new Exception(ParseError(err, "Media upload failed."));
        }
    }

    private async Task<string> CreateSignedUrlAsync(string bucket, string objectPath)
    {
        var (code, text) = await RequestAsync($"/storage/v1/object/sign/{bucket}/{objectPath}", HttpMethod.Post, new { expiresIn = 3600 });
        if (code < 200 || code >= 300) throw new Exception("Could not authorize media download.");
        using var doc = JsonDocument.Parse(text);
        var signed = GetStr(doc.RootElement, "signedURL") ?? "";
        return signed.StartsWith("http") ? signed : $"{BaseUrl}/storage/v1{signed}";
    }

    private async Task DeleteStorageObjectAsync(string bucket, string objectPath)
    {
        try { await RequestAsync($"/storage/v1/object/{bucket}/{objectPath}", HttpMethod.Delete); } catch { }
    }

    // ─────────────────────────── JSON PARSING ───────────────────────────

    private async Task<List<UserProfile>> ParseProfileListRpcAsync(string path, object body)
    {
        var (code, text) = await RequestAsync(path, HttpMethod.Post, body);
        var list = new List<UserProfile>();
        if (code < 200 || code >= 300) return list;
        using var doc = JsonDocument.Parse(text);
        if (doc.RootElement.ValueKind != JsonValueKind.Array) return list;
        foreach (var o in doc.RootElement.EnumerateArray()) list.Add(ParseProfile(o));
        return list;
    }

    private static UserProfile ParseProfile(JsonElement o) => new()
    {
        Id = GetStr(o, "id") ?? GetStr(o, "user_id") ?? "",
        Username = GetStr(o, "username") ?? "",
        DisplayName = GetStr(o, "display_name") ?? "Spectre User",
        About = GetStr(o, "about") ?? "",
        AvatarUrl = GetStr(o, "avatar_url") ?? "",
        PhoneNumber = GetStr(o, "phone_number") ?? "",
        ShowActivity = GetBool(o, "show_activity", true),
        ShowOnlineStatus = GetBool(o, "show_online_status", GetBool(o, "show_activity", true)),
        ShowLastSeen = GetBool(o, "show_last_seen", GetBool(o, "show_activity", true)),
        ShowReadReceipts = GetBool(o, "show_read_receipts", true),
        ShowChatReadReceipts = GetBool(o, "show_chat_read_receipts", GetBool(o, "show_read_receipts", true)),
        ShowMomentViews = GetBool(o, "show_moment_views", GetBool(o, "show_read_receipts", true)),
        LastSeenAt = GetStr(o, "last_seen_at"),
        AccountStatus = GetStr(o, "account_status") ?? "active",
        DormantAt = GetStr(o, "dormant_at"),
        ReactivateAt = GetStr(o, "reactivate_at"),
        DeletionRequestedAt = GetStr(o, "deletion_requested_at"),
        UsernameChangedAt = GetStr(o, "username_changed_at")
    };

    private static string? GetStr(JsonElement el, string prop)
    {
        if (!el.TryGetProperty(prop, out var v)) return null;
        if (v.ValueKind == JsonValueKind.Null || v.ValueKind == JsonValueKind.Undefined) return null;
        var s = v.ValueKind == JsonValueKind.String ? v.GetString() : v.ToString();
        return string.IsNullOrWhiteSpace(s) || s.Equals("null", StringComparison.OrdinalIgnoreCase) ? null : s;
    }

    private static bool GetBool(JsonElement el, string prop, bool fallback = false)
    {
        if (!el.TryGetProperty(prop, out var v)) return fallback;
        return v.ValueKind == JsonValueKind.True || (v.ValueKind == JsonValueKind.False ? false : fallback);
    }

    private static int GetInt(JsonElement el, string prop) =>
        el.TryGetProperty(prop, out var v) && v.ValueKind == JsonValueKind.Number ? v.GetInt32() : 0;

    private static int? GetNullableInt(JsonElement el, string prop) =>
        el.TryGetProperty(prop, out var v) && v.ValueKind == JsonValueKind.Number ? v.GetInt32() : null;

    private static string SanitizeFileName(string name) =>
        string.Concat(name.Select(c => char.IsLetterOrDigit(c) || c == '.' || c == '-' || c == '_' ? c : '_'));

    private static string ParseError(string raw, string fallback)
    {
        try
        {
            using var doc = JsonDocument.Parse(raw);
            var r = doc.RootElement;
            foreach (var key in new[] { "msg", "message", "error_description", "error" })
            {
                var val = GetStr(r, key);
                if (!string.IsNullOrWhiteSpace(val)) return val;
            }
        }
        catch { }
        return fallback;
    }
}
