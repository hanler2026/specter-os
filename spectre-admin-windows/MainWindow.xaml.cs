using System.Windows;
using System.Windows.Controls;
using System.Windows.Input;
using System.Windows.Media;
using System.Windows.Threading;
using SpectreAdmin.Models;
using SpectreAdmin.Services;

namespace SpectreAdmin;

public partial class MainWindow : Window
{
    private readonly SpectreAdminClient _client = new();
    private string _activeSection = "dashboard";

    private DashboardStats _stats = new();
    private List<ManagedUser> _users = new();
    private List<UserReportItem> _reports = new();
    private List<AdminMomentItem> _moments = new();
    private List<ErrorLogItem> _logs = new();
    private List<EmailChangeReqItem> _emailReqs = new();
    private List<AdminMember> _admins = new();
    private List<SupportThreadItem> _supportThreads = new();
    private SupportThreadItem? _activeSupportThread;
    private List<SupportMsg> _activeSupportMsgs = new();
    private PrivateAdminUpdate? _privateUpdate;

    private string _userSearch = "";
    private string _userFilter = "all";

    private static readonly (string Key, string Label)[] Sections =
    {
        ("dashboard", "Overview Dashboard"),
        ("users", "Users & Recovery"),
        ("support", "Client Support Inbox"),
        ("email_reqs", "Email Approvals"),
        ("reports", "Reports & Safety"),
        ("moments", "Moments Moderation"),
        ("broadcast", "Global Broadcast"),
        ("telemetry", "Telemetry & Errors"),
        ("team", "Admin Team & Updates")
    };

    public MainWindow()
    {
        InitializeComponent();
        Loaded += async (_, _) => await BootstrapAsync();
    }

    private void MinBtn_Click(object sender, RoutedEventArgs e) => WindowState = WindowState.Minimized;
    private void MaxBtn_Click(object sender, RoutedEventArgs e) => WindowState = WindowState == WindowState.Maximized ? WindowState.Normal : WindowState.Maximized;
    private void CloseBtn_Click(object sender, RoutedEventArgs e) => Close();

    private void ShowStatus(string msg)
    {
        StatusBanner.Text = msg;
        StatusBanner.Visibility = Visibility.Visible;
        var t = new DispatcherTimer { Interval = TimeSpan.FromSeconds(4) };
        t.Tick += (_, _) => { StatusBanner.Visibility = Visibility.Collapsed; t.Stop(); };
        t.Start();
    }

    private async Task BootstrapAsync()
    {
        if (!_client.IsSignedIn) { ShowAuth(); return; }
        try
        {
            await _client.VerifyAdminAsync();
            EnterAdminShell();
        }
        catch { _client.SignOut(); ShowAuth(); }
    }

    private void ShowAuth()
    {
        AuthPanel.Visibility = Visibility.Visible;
        AdminShell.Visibility = Visibility.Collapsed;
    }

    private void EnterAdminShell()
    {
        AuthPanel.Visibility = Visibility.Collapsed;
        AdminShell.Visibility = Visibility.Visible;
        var id = _client.Identity!;
        HeaderRoleText.Text = $"  |  {id.Role.ToUpperInvariant()}  |  WINDOWS v{SpectreAdminClient.CurrentVersion}";
        AdminIdentityText.Text = $"{id.Email} ({id.Role})";
        RenderSidebar();
        _ = RefreshAllAsync();
    }

    private void PassBox_KeyDown(object sender, KeyEventArgs e)
    {
        if (e.Key == Key.Enter) SignInBtn_Click(sender, e);
    }

    private async void SignInBtn_Click(object sender, RoutedEventArgs e)
    {
        AuthErrorText.Visibility = Visibility.Collapsed;
        SignInBtn.IsEnabled = false;
        SignInBtn.Content = "Verifying Admin Role...";
        try
        {
            await _client.SignInAdminAsync(EmailBox.Text, PassBox.Password);
            PassBox.Clear();
            EnterAdminShell();
        }
        catch (Exception ex)
        {
            AuthErrorText.Text = ex.Message;
            AuthErrorText.Visibility = Visibility.Visible;
        }
        finally
        {
            SignInBtn.IsEnabled = true;
            SignInBtn.Content = "Authenticate Command Center";
        }
    }

    private void SignOutBtn_Click(object sender, RoutedEventArgs e)
    {
        _client.SignOut();
        ShowAuth();
    }

    private async void RefreshAllBtn_Click(object sender, RoutedEventArgs e)
    {
        await RefreshAllAsync();
        ShowStatus("Command Center synced.");
    }

    private async Task RefreshAllAsync()
    {
        try
        {
            var tStats = _client.FetchDashboardStatsAsync();
            var tUsers = _client.FetchUsersAsync(_userSearch, _userFilter);
            var tReports = _client.FetchReportsAsync();
            var tMoments = _client.FetchActiveMomentsAsync();
            var tLogs = _client.FetchErrorLogsAsync();
            var tEmails = _client.FetchEmailChangeRequestsAsync();
            var tAdmins = _client.FetchAdminsAsync();
            var tThreads = _client.FetchSupportThreadsAsync();
            var tUpd = _client.CheckPrivateUpdateAsync();

            await Task.WhenAll(tStats, tUsers, tReports, tMoments, tLogs, tEmails, tAdmins, tThreads, tUpd);
            _stats = tStats.Result;
            _users = tUsers.Result;
            _reports = tReports.Result;
            _moments = tMoments.Result;
            _logs = tLogs.Result;
            _emailReqs = tEmails.Result;
            _admins = tAdmins.Result;
            _supportThreads = tThreads.Result;
            _privateUpdate = tUpd.Result;

            RenderSidebar();
            RenderCurrentSection();
        }
        catch (Exception ex) { ShowStatus(ex.Message); }
    }

    private void RenderSidebar()
    {
        SidebarNavPanel.Children.Clear();
        var gold = (Brush)Application.Current.Resources["GoldBrush"];
        var muted = (Brush)Application.Current.Resources["TextMuted"];
        var dim = (Brush)Application.Current.Resources["GoldDimBrush"];

        foreach (var (key, label) in Sections)
        {
            var badge = key switch
            {
                "reports" when _reports.Count > 0 => $" ({_reports.Count})",
                "email_reqs" when _emailReqs.Count > 0 => $" ({_emailReqs.Count})",
                "support" when _supportThreads.Count > 0 => $" ({_supportThreads.Count})",
                _ => ""
            };
            var sel = _activeSection == key;
            var btn = new Button
            {
                Content = label + badge,
                Style = (Style)Application.Current.Resources["NavItemButton"],
                Background = sel ? dim : Brushes.Transparent,
                Foreground = sel ? gold : muted
            };
            btn.Click += (_, _) =>
            {
                _activeSection = key;
                RenderSidebar();
                RenderCurrentSection();
            };
            SidebarNavPanel.Children.Add(btn);
        }
    }

    private void RenderCurrentSection()
    {
        if (_activeSection == "support")
        {
            ModuleScroll.Visibility = Visibility.Collapsed;
            SupportInboxGrid.Visibility = Visibility.Visible;
            RenderSupportInbox();
            return;
        }

        SupportInboxGrid.Visibility = Visibility.Collapsed;
        ModuleScroll.Visibility = Visibility.Visible;
        ModuleContentPanel.Children.Clear();

        switch (_activeSection)
        {
            case "dashboard": BuildDashboardView(); break;
            case "users": BuildUsersView(); break;
            case "email_reqs": BuildEmailReqsView(); break;
            case "reports": BuildReportsView(); break;
            case "moments": BuildMomentsModView(); break;
            case "broadcast": BuildBroadcastView(); break;
            case "telemetry": BuildTelemetryView(); break;
            case "team": BuildTeamAndUpdatesView(); break;
        }
    }

    private void AddHeader(string title, string sub)
    {
        ModuleContentPanel.Children.Add(new TextBlock { Text = title, Foreground = (Brush)Application.Current.Resources["TextMain"], FontSize = 22, FontWeight = FontWeights.Bold });
        ModuleContentPanel.Children.Add(new TextBlock { Text = sub, Foreground = (Brush)Application.Current.Resources["TextMuted"], FontSize = 12.5, Margin = new Thickness(0, 3, 0, 18) });
    }

    private Border MakeCard() => new()
    {
        Background = (Brush)Application.Current.Resources["BgCard"],
        BorderBrush = (Brush)Application.Current.Resources["BorderBrush"],
        BorderThickness = new Thickness(1),
        CornerRadius = new CornerRadius(14),
        Padding = new Thickness(18),
        Margin = new Thickness(0, 0, 0, 14)
    };

    // ─────────────────────────── 1. DASHBOARD ───────────────────────────

    private void BuildDashboardView()
    {
        AddHeader("Spectre Ecosystem Overview", "Live health metrics across Spectre Social Android & Windows.");
        var wrap = new WrapPanel { Margin = new Thickness(0, 0, 0, 18) };
        var kpis = new[]
        {
            ("Total Users", _stats.TotalUsers.ToString()),
            ("Active Users", _stats.ActiveUsers.ToString()),
            ("Dormant Users", _stats.DormantUsers.ToString()),
            ("Deletion Queue", _stats.DeletionRequested.ToString()),
            ("Open Reports", _stats.OpenReports.ToString()),
            ("Email Approvals", _emailReqs.Count.ToString()),
            ("Active Moments", _stats.ActiveMoments.ToString()),
            ("Client Error Logs", _stats.ErrorLogs.ToString())
        };
        foreach (var (lbl, val) in kpis)
        {
            var tile = new Border
            {
                Width = 215,
                Background = (Brush)Application.Current.Resources["BgCard"],
                BorderBrush = (Brush)Application.Current.Resources["BorderBrush"],
                BorderThickness = new Thickness(1),
                CornerRadius = new CornerRadius(14),
                Padding = new Thickness(16),
                Margin = new Thickness(0, 0, 12, 12)
            };
            var sp = new StackPanel();
            sp.Children.Add(new TextBlock { Text = lbl.ToUpperInvariant(), Foreground = (Brush)Application.Current.Resources["TextMuted"], FontSize = 10.5, FontWeight = FontWeights.Bold });
            sp.Children.Add(new TextBlock { Text = val, Foreground = (Brush)Application.Current.Resources["GoldBrush"], FontSize = 28, FontWeight = FontWeights.Bold, Margin = new Thickness(0, 4, 0, 0) });
            tile.Child = sp;
            wrap.Children.Add(tile);
        }
        ModuleContentPanel.Children.Add(wrap);
    }

    // ─────────────────────────── 2. USERS & RECOVERY ───────────────────────────

    private void BuildUsersView()
    {
        AddHeader("Users & Account Recovery", "Search Spectre IDs, change account states, execute deletions, or recover locked-out accounts.");
        var gold = (Brush)Application.Current.Resources["GoldBrush"];
        var textMain = (Brush)Application.Current.Resources["TextMain"];
        var textMuted = (Brush)Application.Current.Resources["TextMuted"];

        var filterBar = new StackPanel { Orientation = Orientation.Horizontal, Margin = new Thickness(0, 0, 0, 14) };
        var sBox = new TextBox { Text = _userSearch, Width = 260, Style = (Style)Application.Current.Resources["SpectreInput"], Margin = new Thickness(0, 0, 10, 0) };
        var goBtn = new Button { Content = "Search", Style = (Style)Application.Current.Resources["GoldButton"], Margin = new Thickness(0, 0, 10, 0) };
        goBtn.Click += async (_, _) => { _userSearch = sBox.Text.Trim(); _users = await _client.FetchUsersAsync(_userSearch, _userFilter); RenderCurrentSection(); };
        filterBar.Children.Add(sBox);
        filterBar.Children.Add(goBtn);

        foreach (var st in new[] { "all", "active", "dormant", "deletion_requested", "suspended" })
        {
            var b = new Button { Content = st.Replace("_", " "), Style = (Style)Application.Current.Resources[_userFilter == st ? "GoldButton" : "GlassButton"], Margin = new Thickness(0, 0, 6, 0) };
            b.Click += async (_, _) => { _userFilter = st; _users = await _client.FetchUsersAsync(_userSearch, _userFilter); RenderCurrentSection(); };
            filterBar.Children.Add(b);
        }
        ModuleContentPanel.Children.Add(filterBar);

        foreach (var u in _users)
        {
            var card = MakeCard();
            var dp = new DockPanel();
            var btns = new StackPanel { Orientation = Orientation.Horizontal, VerticalAlignment = VerticalAlignment.Center };

            var recBtn = new Button { Content = "Recover", Style = (Style)Application.Current.Resources["GlassButton"], Margin = new Thickness(0, 0, 6, 0) };
            recBtn.Click += async (_, _) =>
            {
                var newEm = PromptInput("Account Recovery", $"New email for @{u.Username} (leave blank to keep {u.Email}):", u.Email);
                if (newEm == null) return;
                var tmpPw = PromptInput("Account Recovery", $"Temporary password for @{u.Username} (min 6 chars):");
                if (string.IsNullOrWhiteSpace(tmpPw)) return;
                try { await _client.RecoverUserAccountAsync(u.Id, newEm, tmpPw); ShowStatus($"Recovered @{u.Username}."); }
                catch (Exception ex) { MessageBox.Show(ex.Message, "Recovery Error"); }
            };
            btns.Children.Add(recBtn);

            if (u.AccountStatus != "active")
            {
                var act = new Button { Content = "Activate", Style = (Style)Application.Current.Resources["GoldButton"], Margin = new Thickness(0, 0, 6, 0) };
                act.Click += async (_, _) => { await _client.SetUserStatusAsync(u.Id, "active"); await RefreshAllAsync(); ShowStatus($"Activated @{u.Username}."); };
                btns.Children.Add(act);
            }
            if (u.AccountStatus != "suspended")
            {
                var sus = new Button { Content = "Suspend", Style = (Style)Application.Current.Resources["DangerButton"], Margin = new Thickness(0, 0, 6, 0) };
                sus.Click += async (_, _) => { await _client.SetUserStatusAsync(u.Id, "suspended"); await RefreshAllAsync(); ShowStatus($"Suspended @{u.Username}."); };
                btns.Children.Add(sus);
            }
            if (u.AccountStatus == "deletion_requested")
            {
                var del = new Button { Content = "Execute Deletion", Style = (Style)Application.Current.Resources["DangerButton"] };
                del.Click += async (_, _) =>
                {
                    if (MessageBox.Show($"Permanently erase @{u.Username}?", "Confirm Deletion", MessageBoxButton.YesNo) != MessageBoxResult.Yes) return;
                    await _client.ExecuteUserDeletionAsync(u.Id);
                    await RefreshAllAsync();
                };
                btns.Children.Add(del);
            }

            DockPanel.SetDock(btns, Dock.Right);
            dp.Children.Add(btns);

            var info = new StackPanel();
            info.Children.Add(new TextBlock { Text = $"{u.DisplayName}  (@{u.Username})  [{u.AccountStatus.ToUpperInvariant()}]", Foreground = textMain, FontSize = 14, FontWeight = FontWeights.Bold });
            info.Children.Add(new TextBlock { Text = u.Email, Foreground = gold, FontSize = 12, Margin = new Thickness(0, 2, 0, 0) });
            info.Children.Add(new TextBlock { Text = $"Joined: {u.CreatedAt}", Foreground = textMuted, FontSize = 11 });
            dp.Children.Add(info);
            card.Child = dp;
            ModuleContentPanel.Children.Add(card);
        }
    }

    // ─────────────────────────── 3. CLIENT SUPPORT INBOX ───────────────────────────

    private void RenderSupportInbox()
    {
        SupportThreadsPanel.Children.Clear();
        var gold = (Brush)Application.Current.Resources["GoldBrush"];
        var textMain = (Brush)Application.Current.Resources["TextMain"];
        var textMuted = (Brush)Application.Current.Resources["TextMuted"];
        var cardBg = (Brush)Application.Current.Resources["BgCard"];
        var bdr = (Brush)Application.Current.Resources["BorderBrush"];

        if (_supportThreads.Count == 0)
            SupportThreadsPanel.Children.Add(new TextBlock { Text = "No support threads yet.", Foreground = textMuted, FontSize = 12.5 });

        foreach (var t in _supportThreads)
        {
            var sel = _activeSupportThread?.UserId == t.UserId;
            var card = new Border { Background = sel ? (Brush)Application.Current.Resources["GoldDimBrush"] : cardBg, BorderBrush = sel ? gold : bdr, BorderThickness = new Thickness(1), CornerRadius = new CornerRadius(10), Padding = new Thickness(12, 9, 12, 9), Margin = new Thickness(0, 0, 0, 8), Cursor = Cursors.Hand };
            var sp = new StackPanel();
            sp.Children.Add(new TextBlock { Text = $"{t.DisplayName} (@{t.Username})", Foreground = textMain, FontSize = 13, FontWeight = FontWeights.SemiBold });
            sp.Children.Add(new TextBlock { Text = t.LastMessage, Foreground = textMuted, FontSize = 11.5, TextTrimming = TextTrimming.CharacterEllipsis, Margin = new Thickness(0, 2, 0, 0) });
            card.Child = sp;
            card.MouseLeftButtonUp += async (_, _) =>
            {
                _activeSupportThread = t;
                SupportActivePeerText.Text = $"Support Thread — {t.DisplayName} (@{t.Username})";
                _activeSupportMsgs = await _client.FetchSupportMessagesAsync(t.UserId);
                RenderSupportInbox();
            };
            SupportThreadsPanel.Children.Add(card);
        }

        SupportMessagesPanel.Children.Clear();
        foreach (var m in _activeSupportMsgs)
        {
            var b = new Border
            {
                MaxWidth = 520,
                HorizontalAlignment = m.FromAdmin ? HorizontalAlignment.Right : HorizontalAlignment.Left,
                Background = m.FromAdmin ? new SolidColorBrush(Color.FromArgb(44, 245, 176, 39)) : cardBg,
                BorderBrush = m.FromAdmin ? gold : bdr,
                BorderThickness = new Thickness(1),
                CornerRadius = new CornerRadius(12),
                Padding = new Thickness(12, 8, 12, 8),
                Margin = new Thickness(0, 0, 0, 8)
            };
            var sp = new StackPanel();
            sp.Children.Add(new TextBlock { Text = m.FromAdmin ? "Spectre Admin" : m.SenderLabel, Foreground = gold, FontSize = 10.5, FontWeight = FontWeights.Bold });
            sp.Children.Add(new TextBlock { Text = m.Body, Foreground = textMain, FontSize = 13, TextWrapping = TextWrapping.Wrap, Margin = new Thickness(0, 2, 0, 0) });
            b.Child = sp;
            SupportMessagesPanel.Children.Add(b);
        }
        SupportChatScroll.ScrollToEnd();
    }

    private void SupportReplyBox_KeyDown(object sender, KeyEventArgs e)
    {
        if (e.Key == Key.Enter) SendAdminReplyBtn_Click(sender, e);
    }

    private async void SendAdminReplyBtn_Click(object sender, RoutedEventArgs e)
    {
        if (_activeSupportThread == null || string.IsNullOrWhiteSpace(SupportReplyBox.Text)) return;
        var text = SupportReplyBox.Text.Trim();
        SupportReplyBox.Clear();
        try
        {
            await _client.ReplySupportAsync(_activeSupportThread.UserId, text);
            _activeSupportMsgs = await _client.FetchSupportMessagesAsync(_activeSupportThread.UserId);
            RenderSupportInbox();
        }
        catch (Exception ex) { MessageBox.Show(ex.Message, "Support Reply"); }
    }

    // ─────────────────────────── 4. EMAIL APPROVALS ───────────────────────────

    private void BuildEmailReqsView()
    {
        AddHeader("Email Change Gatekeeper", "Approve or reject user requests to update their login email.");
        if (_emailReqs.Count == 0)
        {
            ModuleContentPanel.Children.Add(new TextBlock { Text = "No pending email change requests.", Foreground = (Brush)Application.Current.Resources["TextMuted"], FontSize = 13 });
            return;
        }
        foreach (var r in _emailReqs)
        {
            var card = MakeCard();
            var dp = new DockPanel();
            var btns = new StackPanel { Orientation = Orientation.Horizontal, VerticalAlignment = VerticalAlignment.Center };
            var app = new Button { Content = "Approve", Style = (Style)Application.Current.Resources["GoldButton"], Margin = new Thickness(0, 0, 8, 0) };
            app.Click += async (_, _) => { await _client.ReviewEmailChangeRequestAsync(r.Id, true); await RefreshAllAsync(); ShowStatus($"Approved email change for @{r.Username}."); };
            var rej = new Button { Content = "Reject", Style = (Style)Application.Current.Resources["DangerButton"] };
            rej.Click += async (_, _) => { await _client.ReviewEmailChangeRequestAsync(r.Id, false); await RefreshAllAsync(); ShowStatus($"Rejected email change for @{r.Username}."); };
            btns.Children.Add(app);
            btns.Children.Add(rej);
            DockPanel.SetDock(btns, Dock.Right);
            dp.Children.Add(btns);

            var sp = new StackPanel();
            sp.Children.Add(new TextBlock { Text = $"@{r.Username}", Foreground = (Brush)Application.Current.Resources["GoldBrush"], FontSize = 14, FontWeight = FontWeights.Bold });
            sp.Children.Add(new TextBlock { Text = $"{r.CurrentEmail}  ->  {r.RequestedEmail}", Foreground = (Brush)Application.Current.Resources["TextMain"], FontSize = 13, Margin = new Thickness(0, 3, 0, 0) });
            dp.Children.Add(sp);
            card.Child = dp;
            ModuleContentPanel.Children.Add(card);
        }
    }

    // ─────────────────────────── 5. REPORTS ───────────────────────────

    private void BuildReportsView()
    {
        AddHeader("User Reports & Safety", "Review submitted abuse reports and take moderation action.");
        if (_reports.Count == 0)
        {
            ModuleContentPanel.Children.Add(new TextBlock { Text = "No open reports. The platform is clean.", Foreground = (Brush)Application.Current.Resources["TextMuted"], FontSize = 13 });
            return;
        }
        foreach (var r in _reports)
        {
            var card = MakeCard();
            var dp = new DockPanel();
            var btns = new StackPanel { Orientation = Orientation.Horizontal, VerticalAlignment = VerticalAlignment.Center };
            var sus = new Button { Content = "Suspend User", Style = (Style)Application.Current.Resources["DangerButton"], Margin = new Thickness(0, 0, 8, 0) };
            sus.Click += async (_, _) => { await _client.SetUserStatusAsync(r.ReportedId, "suspended"); await _client.ResolveReportAsync(r.Id); await RefreshAllAsync(); };
            var dis = new Button { Content = "Dismiss", Style = (Style)Application.Current.Resources["GlassButton"] };
            dis.Click += async (_, _) => { await _client.ResolveReportAsync(r.Id); await RefreshAllAsync(); };
            btns.Children.Add(sus);
            btns.Children.Add(dis);
            DockPanel.SetDock(btns, Dock.Right);
            dp.Children.Add(btns);

            var sp = new StackPanel();
            sp.Children.Add(new TextBlock { Text = $"@{r.ReporterUsername} reported @{r.ReportedUsername}", Foreground = (Brush)Application.Current.Resources["GoldBrush"], FontSize = 13.5, FontWeight = FontWeights.Bold });
            sp.Children.Add(new TextBlock { Text = r.Reason, Foreground = (Brush)Application.Current.Resources["TextMain"], FontSize = 13, TextWrapping = TextWrapping.Wrap, Margin = new Thickness(0, 4, 0, 0) });
            dp.Children.Add(sp);
            card.Child = dp;
            ModuleContentPanel.Children.Add(card);
        }
    }

    // ─────────────────────────── 6. MOMENTS MODERATION ───────────────────────────

    private void BuildMomentsModView()
    {
        AddHeader("Active Moments Moderation", "Monitor live Moments and remove policy-violating posts.");
        if (_moments.Count == 0)
        {
            ModuleContentPanel.Children.Add(new TextBlock { Text = "No active Moments right now.", Foreground = (Brush)Application.Current.Resources["TextMuted"], FontSize = 13 });
            return;
        }
        foreach (var m in _moments)
        {
            var card = MakeCard();
            var dp = new DockPanel();
            var del = new Button { Content = "Remove Moment", Style = (Style)Application.Current.Resources["DangerButton"], VerticalAlignment = VerticalAlignment.Center };
            del.Click += async (_, _) => { await _client.DeleteMomentAsync(m.Id); await RefreshAllAsync(); ShowStatus("Moment removed."); };
            DockPanel.SetDock(del, Dock.Right);
            dp.Children.Add(del);

            var sp = new StackPanel();
            sp.Children.Add(new TextBlock { Text = $"@{m.AuthorUsername}  ({m.Visibility})", Foreground = (Brush)Application.Current.Resources["GoldBrush"], FontSize = 13, FontWeight = FontWeights.Bold });
            sp.Children.Add(new TextBlock { Text = string.IsNullOrWhiteSpace(m.ContentText) ? "[Media Moment]" : m.ContentText, Foreground = (Brush)Application.Current.Resources["TextMain"], FontSize = 13, TextWrapping = TextWrapping.Wrap, Margin = new Thickness(0, 3, 0, 0) });
            dp.Children.Add(sp);
            card.Child = dp;
            ModuleContentPanel.Children.Add(card);
        }
    }

    // ─────────────────────────── 7. BROADCAST ───────────────────────────

    private void BuildBroadcastView()
    {
        AddHeader("Global Broadcast Center", "Push an official announcement to every Spectre Social user's Alerts feed.");
        var card = MakeCard();
        var sp = new StackPanel();
        sp.Children.Add(new TextBlock { Text = "ANNOUNCEMENT TITLE", Foreground = (Brush)Application.Current.Resources["TextMuted"], FontSize = 10.5, FontWeight = FontWeights.Bold, Margin = new Thickness(0, 0, 0, 5) });
        var titleBox = new TextBox { Style = (Style)Application.Current.Resources["SpectreInput"], Margin = new Thickness(0, 0, 0, 12) };
        sp.Children.Add(titleBox);
        sp.Children.Add(new TextBlock { Text = "MESSAGE BODY", Foreground = (Brush)Application.Current.Resources["TextMuted"], FontSize = 10.5, FontWeight = FontWeights.Bold, Margin = new Thickness(0, 0, 0, 5) });
        var bodyBox = new TextBox { Style = (Style)Application.Current.Resources["SpectreInput"], AcceptsReturn = true, Height = 110, TextWrapping = TextWrapping.Wrap, Margin = new Thickness(0, 0, 0, 14) };
        sp.Children.Add(bodyBox);
        var send = new Button { Content = "Publish Global Broadcast", Style = (Style)Application.Current.Resources["GoldButton"], HorizontalAlignment = HorizontalAlignment.Left };
        send.Click += async (_, _) =>
        {
            if (string.IsNullOrWhiteSpace(titleBox.Text) || string.IsNullOrWhiteSpace(bodyBox.Text)) return;
            await _client.SendBroadcastAsync(titleBox.Text, bodyBox.Text);
            titleBox.Clear(); bodyBox.Clear();
            ShowStatus("Global broadcast delivered.");
        };
        sp.Children.Add(send);
        card.Child = sp;
        ModuleContentPanel.Children.Add(card);
    }

    // ─────────────────────────── 8. TELEMETRY & ERROR LOGS ───────────────────────────

    private void BuildTelemetryView()
    {
        AddHeader("Telemetry & Client Error Logs", "Live error diagnostics and user feedback from Android and Windows clients.");
        var clearBtn = new Button { Content = "Clear All Logs", Style = (Style)Application.Current.Resources["DangerButton"], HorizontalAlignment = HorizontalAlignment.Left, Margin = new Thickness(0, 0, 0, 14) };
        clearBtn.Click += async (_, _) => { await _client.ClearErrorLogsAsync(); await RefreshAllAsync(); ShowStatus("Telemetry logs cleared."); };
        ModuleContentPanel.Children.Add(clearBtn);

        if (_logs.Count == 0)
        {
            ModuleContentPanel.Children.Add(new TextBlock { Text = "No client error logs recorded.", Foreground = (Brush)Application.Current.Resources["TextMuted"], FontSize = 13 });
            return;
        }
        foreach (var l in _logs)
        {
            var card = MakeCard();
            var sp = new StackPanel();
            sp.Children.Add(new TextBlock { Text = $"[{l.ErrorCode}]  @{l.Username}  |  {l.AppVersion}  |  {l.Screen}", Foreground = (Brush)Application.Current.Resources["GoldBrush"], FontSize = 12, FontWeight = FontWeights.Bold });
            sp.Children.Add(new TextBlock { Text = l.ErrorDetail, Foreground = (Brush)Application.Current.Resources["TextMain"], FontSize = 12.5, TextWrapping = TextWrapping.Wrap, Margin = new Thickness(0, 4, 0, 0) });
            card.Child = sp;
            ModuleContentPanel.Children.Add(card);
        }
    }

    // ─────────────────────────── 9. ADMIN TEAM & PRIVATE UPDATES ───────────────────────────

    private void BuildTeamAndUpdatesView()
    {
        AddHeader("Admin Team & Private Updates", "Manage RBAC admin roles (Super Admin only) and install private Spectre Admin updates.");
        var gold = (Brush)Application.Current.Resources["GoldBrush"];
        var textMain = (Brush)Application.Current.Resources["TextMain"];
        var textMuted = (Brush)Application.Current.Resources["TextMuted"];

        // Private Admin Updater Card
        var updCard = MakeCard();
        var usp = new StackPanel();
        usp.Children.Add(new TextBlock { Text = "PRIVATE ADMIN WINDOWS UPDATER", Foreground = gold, FontSize = 13, FontWeight = FontWeights.Bold });
        usp.Children.Add(new TextBlock { Text = $"Current Build: v{SpectreAdminClient.CurrentVersion} (Code {SpectreAdminClient.CurrentVersionCode})", Foreground = textMain, FontSize = 13, Margin = new Thickness(0, 6, 0, 4) });
        usp.Children.Add(new TextBlock { Text = _privateUpdate?.ReleaseNotes ?? "Private release channel ready.", Foreground = textMuted, FontSize = 12, TextWrapping = TextWrapping.Wrap, Margin = new Thickness(0, 0, 0, 12) });
        var uRow = new StackPanel { Orientation = Orientation.Horizontal };
        var chk = new Button { Content = "Check Private Channel", Style = (Style)Application.Current.Resources["GlassButton"], Margin = new Thickness(0, 0, 8, 0) };
        chk.Click += async (_, _) => { _privateUpdate = await _client.CheckPrivateUpdateAsync(); RenderCurrentSection(); ShowStatus("Checked private admin channel."); };
        uRow.Children.Add(chk);
        if (_privateUpdate?.HasUpdate == true)
        {
            var dl = new Button { Content = $"Download & Install v{_privateUpdate.LatestVersion}", Style = (Style)Application.Current.Resources["GoldButton"] };
            dl.Click += async (_, _) =>
            {
                try { await _client.DownloadAndLaunchPrivateUpdateAsync(_privateUpdate.StoragePath); ShowStatus("Private admin update launched."); }
                catch (Exception ex) { MessageBox.Show(ex.Message, "Private Update"); }
            };
            uRow.Children.Add(dl);
        }
        usp.Children.Add(uRow);
        updCard.Child = usp;
        ModuleContentPanel.Children.Add(updCard);

        // Super Admin Role Manager
        if (_client.Identity?.IsSuperAdmin == true)
        {
            var grantCard = MakeCard();
            var gsp = new StackPanel();
            gsp.Children.Add(new TextBlock { Text = "GRANT ADMIN ACCESS (SUPER ADMIN)", Foreground = gold, FontSize = 13, FontWeight = FontWeights.Bold, Margin = new Thickness(0, 0, 0, 10) });
            var row = new StackPanel { Orientation = Orientation.Horizontal };
            var emBox = new TextBox { Width = 280, Style = (Style)Application.Current.Resources["SpectreInput"], Margin = new Thickness(0, 0, 8, 0), ToolTip = "Admin Email" };
            var roleBox = new ComboBox { Width = 140, Margin = new Thickness(0, 0, 8, 0) };
            roleBox.Items.Add("admin");
            roleBox.Items.Add("moderator");
            roleBox.Items.Add("support");
            roleBox.SelectedIndex = 0;
            var grantBtn = new Button { Content = "Grant Role", Style = (Style)Application.Current.Resources["GoldButton"] };
            grantBtn.Click += async (_, _) =>
            {
                if (string.IsNullOrWhiteSpace(emBox.Text)) return;
                try { await _client.GrantAdminAsync(emBox.Text, roleBox.SelectedItem?.ToString() ?? "admin"); emBox.Clear(); await RefreshAllAsync(); ShowStatus("Admin role granted."); }
                catch (Exception ex) { MessageBox.Show(ex.Message, "RBAC Error"); }
            };
            row.Children.Add(emBox);
            row.Children.Add(roleBox);
            row.Children.Add(grantBtn);
            gsp.Children.Add(row);
            grantCard.Child = gsp;
            ModuleContentPanel.Children.Add(grantCard);
        }

        foreach (var a in _admins)
        {
            var card = MakeCard();
            var dp = new DockPanel();
            if (_client.Identity?.IsSuperAdmin == true && !a.Role.Equals("super_admin", StringComparison.OrdinalIgnoreCase))
            {
                var rev = new Button { Content = "Revoke", Style = (Style)Application.Current.Resources["DangerButton"] };
                rev.Click += async (_, _) => { await _client.RevokeAdminAsync(a.Email); await RefreshAllAsync(); ShowStatus($"Revoked {a.Email}."); };
                DockPanel.SetDock(rev, Dock.Right);
                dp.Children.Add(rev);
            }
            dp.Children.Add(new TextBlock { Text = $"{a.Email}   —   {a.Role.ToUpperInvariant()}", Foreground = textMain, FontSize = 13.5, FontWeight = FontWeights.SemiBold, VerticalAlignment = VerticalAlignment.Center });
            card.Child = dp;
            ModuleContentPanel.Children.Add(card);
        }
    }

    private string? PromptInput(string title, string prompt, string initial = "")
    {
        var win = new Window { Title = title, Width = 430, Height = 200, Owner = this, WindowStartupLocation = WindowStartupLocation.CenterOwner, Background = (Brush)Application.Current.Resources["BgPrimary"], ResizeMode = ResizeMode.NoResize };
        var sp = new StackPanel { Margin = new Thickness(20) };
        sp.Children.Add(new TextBlock { Text = prompt, Foreground = (Brush)Application.Current.Resources["TextMain"], FontSize = 13, TextWrapping = TextWrapping.Wrap, Margin = new Thickness(0, 0, 0, 10) });
        var box = new TextBox { Text = initial, Style = (Style)Application.Current.Resources["SpectreInput"] };
        sp.Children.Add(box);
        string? res = null;
        var row = new StackPanel { Orientation = Orientation.Horizontal, HorizontalAlignment = HorizontalAlignment.Right, Margin = new Thickness(0, 14, 0, 0) };
        var c = new Button { Content = "Cancel", Style = (Style)Application.Current.Resources["GlassButton"], Margin = new Thickness(0, 0, 8, 0) };
        c.Click += (_, _) => win.Close();
        var o = new Button { Content = "Confirm", Style = (Style)Application.Current.Resources["GoldButton"] };
        o.Click += (_, _) => { res = box.Text; win.Close(); };
        row.Children.Add(c); row.Children.Add(o);
        sp.Children.Add(row);
        win.Content = sp;
        win.ShowDialog();
        return res;
    }
}
