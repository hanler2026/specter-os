namespace SpectreAdmin.Models;

public sealed class AdminIdentity
{
    public string Email { get; set; } = "";
    public string Role { get; set; } = "admin";
    public bool IsSuperAdmin => Role.Equals("super_admin", StringComparison.OrdinalIgnoreCase);
}

public sealed class DashboardStats
{
    public int TotalUsers { get; set; }
    public int ActiveUsers { get; set; }
    public int DormantUsers { get; set; }
    public int DeletionRequested { get; set; }
    public int OpenReports { get; set; }
    public int ActiveMoments { get; set; }
    public int ErrorLogs { get; set; }
    public int TotalMessages { get; set; }
}

public sealed class ManagedUser
{
    public string Id { get; set; } = "";
    public string Username { get; set; } = "";
    public string DisplayName { get; set; } = "";
    public string Email { get; set; } = "";
    public string AccountStatus { get; set; } = "active";
    public string CreatedAt { get; set; } = "";
}

public sealed class UserReportItem
{
    public string Id { get; set; } = "";
    public string ReporterUsername { get; set; } = "";
    public string ReportedId { get; set; } = "";
    public string ReportedUsername { get; set; } = "";
    public string Reason { get; set; } = "";
    public string CreatedAt { get; set; } = "";
}

public sealed class ErrorLogItem
{
    public string Id { get; set; } = "";
    public string Username { get; set; } = "";
    public string AppVersion { get; set; } = "";
    public string Screen { get; set; } = "";
    public string ErrorCode { get; set; } = "";
    public string ErrorDetail { get; set; } = "";
    public string CreatedAt { get; set; } = "";
}

public sealed class AdminMomentItem
{
    public string Id { get; set; } = "";
    public string AuthorUsername { get; set; } = "";
    public string ContentText { get; set; } = "";
    public string MediaType { get; set; } = "";
    public string Visibility { get; set; } = "";
    public string CreatedAt { get; set; } = "";
}

public sealed class AdminMember
{
    public string Id { get; set; } = "";
    public string Email { get; set; } = "";
    public string Role { get; set; } = "admin";
}

public sealed class EmailChangeReqItem
{
    public string Id { get; set; } = "";
    public string UserId { get; set; } = "";
    public string Username { get; set; } = "";
    public string CurrentEmail { get; set; } = "";
    public string RequestedEmail { get; set; } = "";
    public string CreatedAt { get; set; } = "";
}

public sealed class SupportThreadItem
{
    public string UserId { get; set; } = "";
    public string Username { get; set; } = "";
    public string DisplayName { get; set; } = "";
    public string LastMessage { get; set; } = "";
    public string LastAt { get; set; } = "";
}

public sealed class SupportMsg
{
    public string Id { get; set; } = "";
    public bool FromAdmin { get; set; }
    public string SenderLabel { get; set; } = "";
    public string Body { get; set; } = "";
    public string CreatedAt { get; set; } = "";
}

public sealed class PrivateAdminUpdate
{
    public string CurrentVersion { get; set; } = "1.4.0";
    public string LatestVersion { get; set; } = "1.4.0";
    public int VersionCode { get; set; }
    public string StoragePath { get; set; } = "";
    public string ReleaseNotes { get; set; } = "";
    public bool HasUpdate { get; set; }
}
