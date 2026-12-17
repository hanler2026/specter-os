namespace SpectreSocial.Models;

public sealed class UserProfile
{
    public string Id { get; set; } = "";
    public string Username { get; set; } = "";
    public string DisplayName { get; set; } = "";
    public string About { get; set; } = "";
    public string AvatarUrl { get; set; } = "";
    public string PhoneNumber { get; set; } = "";
    public bool ShowActivity { get; set; } = true;
    public bool ShowOnlineStatus { get; set; } = true;
    public bool ShowLastSeen { get; set; } = true;
    public bool ShowReadReceipts { get; set; } = true;
    public bool ShowChatReadReceipts { get; set; } = true;
    public bool ShowMomentViews { get; set; } = true;
    public string? LastSeenAt { get; set; }
    public string AccountStatus { get; set; } = "active";
    public string? DormantAt { get; set; }
    public string? ReactivateAt { get; set; }
    public string? DeletionRequestedAt { get; set; }
    public string? UsernameChangedAt { get; set; }
}

public sealed class ConversationItem
{
    public string Id { get; set; } = "";
    public string Title { get; set; } = "";
    public bool IsGroup { get; set; }
    public bool DisappearingEnabled { get; set; }
    public int? DisappearingSeconds { get; set; }
    public string? PeerUserId { get; set; }
    public string? PeerUsername { get; set; }
    public string? PeerAvatarUrl { get; set; }
    public string? LastMessagePreview { get; set; }
    public string? LastMessageAt { get; set; }
    public bool IsPinned { get; set; }
    public bool IsUnread { get; set; }
    public bool IsArchived { get; set; }
    public bool IsRestricted { get; set; }
    public int UnreadCount { get; set; }
}

public sealed class MessageAttachment
{
    public string Id { get; set; } = "";
    public string StoragePath { get; set; } = "";
    public string MimeType { get; set; } = "application/octet-stream";
    public long SizeBytes { get; set; }
    public bool RemoteAvailable { get; set; } = true;
    public List<string> DownloadedBy { get; set; } = new();
}

public sealed class ChatMessage
{
    public string Id { get; set; } = "";
    public string ConversationId { get; set; } = "";
    public string SenderId { get; set; } = "";
    public string Body { get; set; } = "";
    public string MessageType { get; set; } = "text";
    public string CreatedAt { get; set; } = "";
    public string? ExpiresAt { get; set; }
    public string? ReplyToId { get; set; }
    public string? EditedAt { get; set; }
    public bool IsGhost { get; set; }
    public string? GhostConsumedAt { get; set; }
    public string? ScheduledFor { get; set; }
    public MessageAttachment? Attachment { get; set; }
}

public sealed class PresenceInfo
{
    public bool Visible { get; set; }
    public bool IsOnline { get; set; }
    public string? LastSeenAt { get; set; }
}

public sealed class MomentItem
{
    public string Id { get; set; } = "";
    public string AuthorId { get; set; } = "";
    public string AuthorUsername { get; set; } = "";
    public string AuthorDisplayName { get; set; } = "";
    public string AuthorAvatarUrl { get; set; } = "";
    public string TextContent { get; set; } = "";
    public string? MediaUrl { get; set; }
    public string? SignedMediaUrl { get; set; }
    public string CreatedAt { get; set; } = "";
    public string ExpiresAt { get; set; } = "";
    public string? ScheduledFor { get; set; }
    public string Privacy { get; set; } = "connections";
    public bool AllowReplies { get; set; } = true;
    public bool AllowComments { get; set; } = true;
    public bool AllowDownload { get; set; } = true;
    public bool AllowReshare { get; set; } = true;
    public int ViewCount { get; set; }
    public int LikeCount { get; set; }
    public int CommentCount { get; set; }
    public bool LikedByMe { get; set; }
    public bool ViewedByMe { get; set; }
}

public sealed class MomentCommentItem
{
    public string Id { get; set; } = "";
    public string MomentId { get; set; } = "";
    public string AuthorId { get; set; } = "";
    public string AuthorUsername { get; set; } = "";
    public string AuthorDisplayName { get; set; } = "";
    public string AuthorAvatarUrl { get; set; } = "";
    public string Body { get; set; } = "";
    public bool IsHiddenFromPublic { get; set; }
    public int LikeCount { get; set; }
    public bool LikedByMe { get; set; }
    public string CreatedAt { get; set; } = "";
}

public sealed class MomentEngagementItem
{
    public string UserId { get; set; } = "";
    public string Username { get; set; } = "";
    public string DisplayName { get; set; } = "";
    public string AvatarUrl { get; set; } = "";
    public bool Viewed { get; set; }
    public bool Liked { get; set; }
}

public sealed class NotificationItem
{
    public string Id { get; set; } = "";
    public string Type { get; set; } = "";
    public string Title { get; set; } = "";
    public string Body { get; set; } = "";
    public string? RefId { get; set; }
    public bool IsRead { get; set; }
    public string CreatedAt { get; set; } = "";
}

public sealed class SupportMessageItem
{
    public string Id { get; set; } = "";
    public string SenderRole { get; set; } = "user";
    public string Body { get; set; } = "";
    public string CreatedAt { get; set; } = "";
}

public sealed class AppUpdateInfo
{
    public string CurrentVersion { get; set; } = "2.0.0";
    public string LatestVersion { get; set; } = "2.0.0";
    public string ReleaseNotes { get; set; } = "";
    public string? DownloadUrl { get; set; }
    public string? AssetName { get; set; }
    public string ReleasePageUrl { get; set; } = "https://github.com/hanler2026/specter-os/releases";
    public bool HasUpdate { get; set; }
}

public sealed class LocalMediaEntry
{
    public string FullPath { get; set; } = "";
    public string FileName { get; set; } = "";
    public long SizeBytes { get; set; }
    public DateTime ModifiedAt { get; set; }
}

public sealed class DesktopPrefs
{
    public bool LightTheme { get; set; } = false;
    public string GlobalChatTheme { get; set; } = "obsidian";
    public bool CompactDensity { get; set; } = false;
    public bool SoundEffects { get; set; } = true;
    public bool DesktopAlerts { get; set; } = true;
    public bool MomentAlerts { get; set; } = true;
    public bool ConnectionAlerts { get; set; } = true;
    public bool AutoDownloadImages { get; set; } = true;
    public bool AutoDownloadAudio { get; set; } = true;
    public bool AutoDownloadDocs { get; set; } = false;
    public bool HdMediaUploads { get; set; } = true;
    public int DefaultDisappearingSeconds { get; set; } = 0;
    public string? ChatLockPin { get; set; }
    public List<string> LockedConversationIds { get; set; } = new();
    public List<string> MutedConversationIds { get; set; } = new();
    public Dictionary<string, string> ChatThemes { get; set; } = new();
}
