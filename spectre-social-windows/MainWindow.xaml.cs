using System.Collections.Concurrent;
using System.Diagnostics;
using System.IO;
using System.Media;
using System.Windows;
using System.Windows.Controls;
using System.Windows.Input;
using System.Windows.Media;
using System.Windows.Media.Animation;
using System.Windows.Media.Imaging;
using System.Windows.Threading;
using Microsoft.Win32;
using SpectreSocial.Models;
using SpectreSocial.Services;

namespace SpectreSocial;

public partial class MainWindow : Window
{
    private readonly SpectreCloudClient _cloud = new();
    private readonly SpectreWindowsUpdater _updater = new();
    private readonly WindowsAudioService _audio = new();
    private readonly DispatcherTimer _syncTimer = new();
    private readonly DispatcherTimer _recTimer = new();
    private readonly DispatcherTimer _typingClearTimer = new();
    private SpectreRealtimeClient? _realtime;

    private static readonly ConcurrentDictionary<string, BitmapImage> ImageCache = new();
    private readonly Dictionary<string, string> _chatDrafts = new();
    private string _lastConversationsFingerprint = "";
    private bool _peerIsTyping;
    private CancellationTokenSource? _usernameCheckCts;

    private UserProfile? _me;
    private List<ConversationItem> _conversations = new();
    private List<MomentItem> _moments = new();
    private List<UserProfile> _connections = new();
    private List<UserProfile> _requests = new();
    private List<UserProfile> _searchResults = new();
    private List<UserProfile> _blockedUsers = new();
    private List<NotificationItem> _notifications = new();
    private List<SupportMessageItem> _supportMessages = new();

    private ConversationItem? _activeConv;
    private List<ChatMessage> _activeMessages = new();
    private string? _peerReadCursor;
    private string _activeTab = "chats";
    private string _chatFilter = "all";
    private string _activeSettingsPage = "profile";

    private bool _ghostNextAttachment;
    private ChatMessage? _replyingTo;
    private ChatMessage? _editingMsg;
    private DateTimeOffset? _scheduledSendTime;
    private bool _multiSelectMode;
    private readonly HashSet<string> _selectedMsgIds = new();
    private DateTime _recStartTime;

    private string? _pendingMomentPhoto;
    private DateTimeOffset? _pendingMomentSchedule;
    private AppUpdateInfo? _latestUpdateInfo;
    private bool _syncBusy;
    private string? _lastSeenMsgId;

    public MainWindow()
    {
        InitializeComponent();
        ApplyTheme(_cloud.Prefs.LightTheme);

        _syncTimer.Interval = TimeSpan.FromSeconds(10);
        _syncTimer.Tick += async (_, _) => await BackgroundSyncAsync();

        _typingClearTimer.Interval = TimeSpan.FromSeconds(4);
        _typingClearTimer.Tick += (_, _) =>
        {
            _typingClearTimer.Stop();
            _peerIsTyping = false;
            _ = RefreshActivePeerPresenceAsync();
        };

        _recTimer.Interval = TimeSpan.FromMilliseconds(350);
        _recTimer.Tick += (_, _) =>
        {
            if (_audio.IsRecording)
            {
                var elapsed = DateTime.UtcNow - _recStartTime;
                VoiceRecBtn.Content = $"Stop ({elapsed:mm\\:ss})";
            }
        };

        Loaded += async (_, _) => await BootstrapAsync();
        Closed += (_, _) => { _realtime?.Dispose(); _audio.Dispose(); };
    }

    // ─────────────────────────── WINDOW CHROME & SHORTCUTS ───────────────────────────

    private void MinBtn_Click(object sender, RoutedEventArgs e) => WindowState = WindowState.Minimized;
    private void MaxBtn_Click(object sender, RoutedEventArgs e) => WindowState = WindowState == WindowState.Maximized ? WindowState.Normal : WindowState.Maximized;
    private void CloseBtn_Click(object sender, RoutedEventArgs e) => Close();

    private void ThemeQuickBtn_Click(object sender, RoutedEventArgs e)
    {
        _cloud.Prefs.LightTheme = !_cloud.Prefs.LightTheme;
        _cloud.SavePrefs();
        ApplyTheme(_cloud.Prefs.LightTheme);
        if (_activeTab == "settings") RenderSettingsPage();
        else if (_activeConv != null && _activeTab == "chats") RenderMessages();
        else if (_activeTab == "moments") RenderMomentsFeed();
    }

    private void Window_KeyDown(object sender, KeyEventArgs e)
    {
        if (e.Key == Key.K && Keyboard.Modifiers == ModifierKeys.Control)
        {
            MiddleSearchBox.Focus();
            MiddleSearchBox.SelectAll();
            e.Handled = true;
        }
        else if (e.Key == Key.Escape)
        {
            if (_multiSelectMode) ExitSelectMode();
            else if (_replyingTo != null || _editingMsg != null || _scheduledSendTime != null) ClearComposerContext();
        }
    }

    private void ApplyTheme(bool light)
    {
        var r = Application.Current.Resources;
        if (light)
        {
            r["BgPrimary"] = new SolidColorBrush(Color.FromRgb(246, 244, 239));
            r["BgSurface"] = new SolidColorBrush(Color.FromRgb(255, 255, 255));
            r["BgCard"] = new SolidColorBrush(Color.FromRgb(240, 237, 230));
            r["BgElevated"] = new SolidColorBrush(Color.FromRgb(232, 227, 217));
            r["BorderBrush"] = new SolidColorBrush(Color.FromRgb(212, 206, 194));
            r["TextMain"] = new SolidColorBrush(Color.FromRgb(18, 20, 26));
            r["TextMuted"] = new SolidColorBrush(Color.FromRgb(95, 102, 118));
            ThemeQuickBtn.Content = "Dark";
        }
        else
        {
            r["BgPrimary"] = new SolidColorBrush(Color.FromRgb(6, 7, 10));
            r["BgSurface"] = new SolidColorBrush(Color.FromRgb(15, 17, 23));
            r["BgCard"] = new SolidColorBrush(Color.FromRgb(21, 24, 34));
            r["BgElevated"] = new SolidColorBrush(Color.FromRgb(28, 32, 46));
            r["BorderBrush"] = new SolidColorBrush(Color.FromRgb(38, 43, 58));
            r["TextMain"] = new SolidColorBrush(Color.FromRgb(244, 246, 250));
            r["TextMuted"] = new SolidColorBrush(Color.FromRgb(140, 149, 168));
            ThemeQuickBtn.Content = "Light";
        }
    }

    private void ShowStatus(string message)
    {
        StatusBanner.Text = message;
        StatusBanner.Visibility = Visibility.Visible;
        var t = new DispatcherTimer { Interval = TimeSpan.FromSeconds(4) };
        t.Tick += (_, _) => { StatusBanner.Visibility = Visibility.Collapsed; t.Stop(); };
        t.Start();
    }

    // ─────────────────────────── BOOTSTRAP & AUTH ───────────────────────────

    private async Task BootstrapAsync()
    {
        _ = CheckForUpdatesSilentlyAsync();

        if (!_cloud.IsSignedIn)
        {
            SplashStatusText.Text = "Ready";
            await Task.Delay(650);
            ShowAuthOverlay();
            FadeOutSplash();
            return;
        }

        // Instant disk-cached load (< 50ms) so UI opens immediately without waiting for network!
        var cachedProfile = _cloud.ReadCache<UserProfile>("profile");
        var cachedConvs = _cloud.ReadCache<List<ConversationItem>>("conversations");
        var cachedMoments = _cloud.ReadCache<List<MomentItem>>("moments");
        var cachedConns = _cloud.ReadCache<List<UserProfile>>("connections");
        if (cachedConvs != null) _conversations = cachedConvs;
        if (cachedMoments != null) _moments = cachedMoments;
        if (cachedConns != null) _connections = cachedConns;

        if (cachedProfile != null)
        {
            _me = cachedProfile;
            SplashStatusText.Text = $"Welcome back, @{_me.Username}";
            await Task.Delay(550);
            EnterAuthenticatedShell();
            FadeOutSplash();
            // Refresh profile silently in background
            _ = Task.Run(async () =>
            {
                try
                {
                    var fresh = await _cloud.FetchMyProfileAsync();
                    Dispatcher.Invoke(() => { _me = fresh; if (_me.AccountStatus == "dormant") EnterAuthenticatedShell(); });
                }
                catch { }
            });
            return;
        }

        try
        {
            SplashStatusText.Text = "Connecting to Spectre Cloud...";
            _me = await _cloud.FetchMyProfileAsync();
            EnterAuthenticatedShell();
            FadeOutSplash();
        }
        catch
        {
            _cloud.SignOut();
            ShowAuthOverlay();
            FadeOutSplash();
        }
    }

    private void FadeOutSplash()
    {
        var anim = new DoubleAnimation(1.0, 0.0, TimeSpan.FromMilliseconds(320));
        anim.Completed += (_, _) => SplashOverlay.Visibility = Visibility.Collapsed;
        SplashOverlay.BeginAnimation(OpacityProperty, anim);
    }

    private async void RegUserBox_TextChanged(object sender, TextChangedEventArgs e)
    {
        var raw = RegUserBox.Text.Trim();
        var clean = SpectreCloudClient.NormalizeUsername(raw);
        if (clean.Length < 3)
        {
            UsernameAvailText.Visibility = Visibility.Collapsed;
            return;
        }
        _usernameCheckCts?.Cancel();
        _usernameCheckCts = new CancellationTokenSource();
        var ct = _usernameCheckCts.Token;
        try
        {
            await Task.Delay(350, ct);
            var avail = await _cloud.CheckUsernameAvailableAsync(clean);
            if (ct.IsCancellationRequested) return;
            UsernameAvailText.Text = avail ? $"@{clean} is available" : $"@{clean} is already taken";
            UsernameAvailText.Foreground = avail
                ? (Brush)Application.Current.Resources["OnlineGreen"]
                : (Brush)Application.Current.Resources["DangerRed"];
            UsernameAvailText.Visibility = Visibility.Visible;
        }
        catch { }
    }

    private async Task CheckForUpdatesSilentlyAsync()
    {
        try
        {
            var info = await _updater.CheckForUpdatesAsync();
            _latestUpdateInfo = info;
            if (info.HasUpdate)
            {
                UpdateBannerText.Text = $"Spectre Social v{info.LatestVersion} for Windows is ready (current: v{info.CurrentVersion}).";
                UpdateBanner.Visibility = Visibility.Visible;
            }
        }
        catch { }
    }

    private void BannerUpdateBtn_Click(object sender, RoutedEventArgs e)
    {
        OpenSettingsSection("updates");
    }

    private void DismissUpdateBanner_Click(object sender, RoutedEventArgs e) => UpdateBanner.Visibility = Visibility.Collapsed;

    private void ShowAuthOverlay()
    {
        _syncTimer.Stop();
        AuthPanel.Visibility = Visibility.Visible;
        DormantPanel.Visibility = Visibility.Collapsed;
        MainShell.Visibility = Visibility.Collapsed;
    }

    private void EnterAuthenticatedShell()
    {
        AuthPanel.Visibility = Visibility.Collapsed;
        if (_me?.AccountStatus == "dormant")
        {
            DormantPanel.Visibility = Visibility.Visible;
            MainShell.Visibility = Visibility.Collapsed;
            DormantMessageText.Text = string.IsNullOrWhiteSpace(_me.ReactivateAt)
                ? "Your Spectre account is dormant and hidden from other users. Click Activate Account to restore access."
                : $"Reactivation scheduled. Your account will be active shortly ({FormatRelativeTime(_me.ReactivateAt)}).";
            return;
        }
        DormantPanel.Visibility = Visibility.Collapsed;
        MainShell.Visibility = Visibility.Visible;
        TitleSubText.Text = $"  |  @{_me?.Username}  |  WINDOWS NATIVE v{SpectreWindowsUpdater.CurrentVersion}";
        _syncTimer.Start();
        _ = RefreshAllDataAsync();
        SelectTab("chats");
    }

    private void SwitchToSignUp_Click(object sender, RoutedEventArgs e)
    {
        SignInForm.Visibility = Visibility.Collapsed;
        SignUpForm.Visibility = Visibility.Visible;
        AuthSubtitle.Text = "Claim your unique @username on Spectre Cloud";
        AuthErrorText.Visibility = Visibility.Collapsed;
    }

    private void SwitchToSignIn_Click(object sender, RoutedEventArgs e)
    {
        SignUpForm.Visibility = Visibility.Collapsed;
        SignInForm.Visibility = Visibility.Visible;
        AuthSubtitle.Text = "Sign in with your Spectre ID or email";
        AuthErrorText.Visibility = Visibility.Collapsed;
    }

    private void LoginPassBox_KeyDown(object sender, KeyEventArgs e)
    {
        if (e.Key == Key.Enter) SignInBtn_Click(sender, e);
    }

    private async void SignInBtn_Click(object sender, RoutedEventArgs e)
    {
        AuthErrorText.Visibility = Visibility.Collapsed;
        SignInBtn.IsEnabled = false;
        SignInBtn.Content = "Signing in...";
        try
        {
            _me = await _cloud.SignInAsync(LoginIdBox.Text, LoginPassBox.Password);
            LoginPassBox.Clear();
            EnterAuthenticatedShell();
        }
        catch (Exception ex)
        {
            AuthErrorText.Text = ex.Message;
            AuthErrorText.Visibility = Visibility.Visible;
        }
        finally
        {
            SignInBtn.IsEnabled = true;
            SignInBtn.Content = "Sign In to Spectre";
        }
    }

    private async void SignUpBtn_Click(object sender, RoutedEventArgs e)
    {
        AuthErrorText.Visibility = Visibility.Collapsed;
        SignUpBtn.IsEnabled = false;
        SignUpBtn.Content = "Creating Spectre ID...";
        try
        {
            _me = await _cloud.SignUpAsync(RegEmailBox.Text, RegPassBox.Password, RegUserBox.Text, RegDisplayBox.Text);
            RegPassBox.Clear();
            EnterAuthenticatedShell();
        }
        catch (Exception ex)
        {
            AuthErrorText.Text = ex.Message;
            AuthErrorText.Visibility = Visibility.Visible;
        }
        finally
        {
            SignUpBtn.IsEnabled = true;
            SignUpBtn.Content = "Claim Spectre ID";
        }
    }

    private async void ForgotPassBtn_Click(object sender, RoutedEventArgs e)
    {
        var id = string.IsNullOrWhiteSpace(LoginIdBox.Text)
            ? SpectreDialogs.PromptText(this, "Password Recovery", "Enter your Spectre username or email:")
            : LoginIdBox.Text;
        if (string.IsNullOrWhiteSpace(id)) return;
        try
        {
            await _cloud.SendPasswordResetAsync(id);
            MessageBox.Show("Password reset link sent to your registered email.", "Spectre Recovery", MessageBoxButton.OK, MessageBoxImage.Information);
        }
        catch (Exception ex)
        {
            AuthErrorText.Text = ex.Message;
            AuthErrorText.Visibility = Visibility.Visible;
        }
    }

    private async void ActivateAccountBtn_Click(object sender, RoutedEventArgs e)
    {
        try
        {
            var res = await _cloud.RequestAccountReactivationAsync();
            MessageBox.Show($"Account reactivation requested: {res}", "Spectre Social");
            _me = await _cloud.FetchMyProfileAsync();
            EnterAuthenticatedShell();
        }
        catch (Exception ex) { MessageBox.Show(ex.Message, "Spectre Social"); }
    }

    private void SignOutBtn_Click(object sender, RoutedEventArgs e)
    {
        _cloud.SignOut();
        _me = null;
        _activeConv = null;
        ShowAuthOverlay();
    }

    // ─────────────────────────── NAVIGATION & SYNC ───────────────────────────

    private void NavChats_Click(object sender, RoutedEventArgs e) => SelectTab("chats");
    private void NavMoments_Click(object sender, RoutedEventArgs e) => SelectTab("moments");
    private void NavCalls_Click(object sender, RoutedEventArgs e) => SelectTab("calls");
    private void NavPeople_Click(object sender, RoutedEventArgs e) => SelectTab("people");
    private void NavAlerts_Click(object sender, RoutedEventArgs e) => SelectTab("alerts");
    private void NavSupport_Click(object sender, RoutedEventArgs e) => SelectTab("support");
    private void NavSettings_Click(object sender, RoutedEventArgs e) => OpenSettingsSection("account");
    private void NavProfile_Click(object sender, RoutedEventArgs e) => OpenSettingsSection("profile");

    private void OpenSettingsSection(string section)
    {
        _activeSettingsPage = section;
        SelectTab("settings");
    }

    private void SelectTab(string tab)
    {
        _activeTab = tab;
        var gold = (Brush)Application.Current.Resources["GoldBrush"];
        var muted = (Brush)Application.Current.Resources["TextMuted"];
        var dim = (Brush)Application.Current.Resources["GoldDimBrush"];

        foreach (var (btn, key) in new[]
        {
            (NavChats, "chats"), (NavMoments, "moments"), (NavCalls, "calls"), (NavPeople, "people"),
            (NavAlerts, "alerts"), (NavSupport, "support"), (NavSettings, "settings"), (NavProfile, "profile")
        })
        {
            var active = key == tab || (tab == "settings" && ((_activeSettingsPage == "profile" && key == "profile") || (_activeSettingsPage != "profile" && key == "settings")));
            btn.Foreground = active ? gold : muted;
            btn.Background = active ? dim : Brushes.Transparent;
        }

        // Collapse middle pane on full-width Settings / Support / Calls views
        var hideMiddle = tab is "settings" or "support" or "calls";
        MiddlePaneCol.Width = hideMiddle ? new GridLength(0) : new GridLength(340);
        MiddlePane.Visibility = hideMiddle ? Visibility.Collapsed : Visibility.Visible;
        ChatFilterBar.Visibility = tab == "chats" ? Visibility.Visible : Visibility.Collapsed;

        EmptyWorkspace.Visibility = Visibility.Collapsed;
        ChatWorkspace.Visibility = Visibility.Collapsed;
        MomentsWorkspace.Visibility = Visibility.Collapsed;
        CallsWorkspace.Visibility = Visibility.Collapsed;
        SettingsWorkspace.Visibility = Visibility.Collapsed;
        SupportWorkspace.Visibility = Visibility.Collapsed;

        MiddleSearchBox.Text = "";
        if (tab == "chats")
        {
            MiddleTitle.Text = "Chats";
            MiddleActionBtn.Content = "+ Group";
            MiddleActionBtn.Visibility = Visibility.Visible;
            UpdateFilterChipsUi();
            RenderMiddleList();
            if (_activeConv != null) ChatWorkspace.Visibility = Visibility.Visible;
            else EmptyWorkspace.Visibility = Visibility.Visible;
        }
        else if (tab == "moments")
        {
            MiddleTitle.Text = "Moments";
            MiddleActionBtn.Content = "+ Moment";
            MiddleActionBtn.Visibility = Visibility.Visible;
            RenderMiddleList();
            MomentsWorkspace.Visibility = Visibility.Visible;
            RenderMomentsFeed();
        }
        else if (tab == "people")
        {
            MiddleTitle.Text = "People";
            MiddleActionBtn.Content = "Refresh";
            MiddleActionBtn.Visibility = Visibility.Visible;
            RenderMiddleList();
            if (_activeConv != null) ChatWorkspace.Visibility = Visibility.Visible;
            else EmptyWorkspace.Visibility = Visibility.Visible;
        }
        else if (tab == "alerts")
        {
            MiddleTitle.Text = "Notifications";
            MiddleActionBtn.Content = "Refresh";
            MiddleActionBtn.Visibility = Visibility.Visible;
            RenderMiddleList();
            if (_activeConv != null) ChatWorkspace.Visibility = Visibility.Visible;
            else EmptyWorkspace.Visibility = Visibility.Visible;
        }
        else if (tab == "calls")
        {
            CallsWorkspace.Visibility = Visibility.Visible;
        }
        else if (tab == "settings")
        {
            SettingsWorkspace.Visibility = Visibility.Visible;
            RenderSettingsSidebar();
            RenderSettingsPage();
        }
        else if (tab == "support")
        {
            SupportWorkspace.Visibility = Visibility.Visible;
            RenderSupportMessages();
        }
    }

    private async void MiddleActionBtn_Click(object sender, RoutedEventArgs e)
    {
        if (_activeTab == "chats")
        {
            if (_connections.Count == 0) _connections = await _cloud.FetchConnectionsAsync();
            var res = SpectreDialogs.PromptCreateGroup(this, _connections);
            if (res == null) return;
            try
            {
                var created = await _cloud.CreateGroupChatAsync(res.Value.Title, res.Value.MemberIds);
                await RefreshAllDataAsync();
                var full = _conversations.FirstOrDefault(c => c.Id == created.Id) ?? created;
                await OpenConversationAsync(full);
                ShowStatus($"Created group \"{full.Title}\".");
            }
            catch (Exception ex) { MessageBox.Show(ex.Message, "Spectre Group"); }
        }
        else if (_activeTab == "moments")
        {
            MomentsWorkspace.ScrollToTop();
            ShowStatus("Use the Moment composer at the top to publish.");
        }
        else
        {
            await RefreshAllDataAsync();
            ShowStatus("Synced with Spectre Cloud.");
        }
    }

    private void ChatFilterChip_Click(object sender, RoutedEventArgs e)
    {
        if (sender is Button b && b.Tag is string tag)
        {
            _chatFilter = tag;
            UpdateFilterChipsUi();
            RenderMiddleList();
        }
    }

    private void UpdateFilterChipsUi()
    {
        var gold = (Brush)Application.Current.Resources["GoldBrush"];
        var muted = (Brush)Application.Current.Resources["TextMuted"];
        var card = (Brush)Application.Current.Resources["BgCard"];
        var dim = (Brush)Application.Current.Resources["GoldDimBrush"];
        foreach (var b in new[] { ChipAll, ChipUnread, ChipPinned, ChipGroups, ChipArchived, ChipLocked })
        {
            var isSel = (b.Tag as string) == _chatFilter;
            b.Background = isSel ? dim : card;
            b.Foreground = isSel ? gold : muted;
            b.BorderBrush = isSel ? gold : (Brush)Application.Current.Resources["BorderBrush"];
        }
    }

    private async Task RefreshAllDataAsync()
    {
        try
        {
            _ = _cloud.UpdatePresenceAsync();
            var convTask = _cloud.FetchConversationsAsync();
            var momTask = _cloud.FetchMomentsAsync();
            var connTask = _cloud.FetchConnectionsAsync();
            var reqTask = _cloud.FetchConnectionRequestsAsync();
            var notifTask = _cloud.FetchNotificationsAsync();
            var suppTask = _cloud.FetchSupportMessagesAsync();
            var blkTask = _cloud.FetchBlockedUsersAsync();

            await Task.WhenAll(convTask, momTask, connTask, reqTask, notifTask, suppTask, blkTask);
            _conversations = convTask.Result;
            _moments = momTask.Result;
            _connections = connTask.Result;
            _requests = reqTask.Result;
            _notifications = notifTask.Result;
            _supportMessages = suppTask.Result;
            _blockedUsers = blkTask.Result;

            _cloud.WriteCache("conversations", _conversations);
            _cloud.WriteCache("connections", _connections);
            _lastConversationsFingerprint = ComputeConversationsFingerprint(_conversations);

            var unreadAlerts = _notifications.Count(n => !n.IsRead) + _requests.Count;
            NavAlerts.Content = unreadAlerts > 0 ? $"Alerts ({unreadAlerts})" : "Alerts";

            RenderMiddleList();
            if (_activeTab == "moments") RenderMomentsFeed();
            if (_activeTab == "support") RenderSupportMessages();
        }
        catch { }
    }

    private static string ComputeConversationsFingerprint(List<ConversationItem> list) =>
        string.Join("|", list.Select(c => $"{c.Id}:{c.LastMessageAt}:{c.UnreadCount}:{c.IsUnread}:{c.IsPinned}:{c.IsArchived}:{c.IsRestricted}"));

    private async Task BackgroundSyncAsync()
    {
        if (_syncBusy || !_cloud.IsSignedIn) return;
        _syncBusy = true;
        try
        {
            var latestConvs = await _cloud.FetchConversationsAsync();
            var fp = ComputeConversationsFingerprint(latestConvs);
            if (fp != _lastConversationsFingerprint)
            {
                _conversations = latestConvs;
                _lastConversationsFingerprint = fp;
                _cloud.WriteCache("conversations", _conversations);
                if (_activeTab == "chats") RenderMiddleList();
            }

            if (_activeConv != null)
            {
                await RefreshActiveConversationSilentAsync(_activeConv.Id);
            }
            if (_activeTab == "support")
            {
                var sup = await _cloud.FetchSupportMessagesAsync();
                if (sup.Count != _supportMessages.Count)
                {
                    _supportMessages = sup;
                    RenderSupportMessages();
                }
            }
        }
        catch { }
        finally { _syncBusy = false; }
    }

    private async Task RefreshActiveConversationSilentAsync(string convId)
    {
        try
        {
            var msgs = await _cloud.FetchMessagesAsync(convId);
            if (_activeConv?.Id != convId) return;
            var newestId = msgs.LastOrDefault()?.Id;
            if (msgs.Count != _activeMessages.Count || newestId != _lastSeenMsgId)
            {
                var incoming = msgs.LastOrDefault();
                if (_lastSeenMsgId != null && incoming != null && incoming.Id != _lastSeenMsgId && incoming.SenderId != _cloud.CurrentUserId)
                {
                    if (_cloud.Prefs.SoundEffects && !_cloud.IsConversationMuted(convId))
                        SystemSounds.Asterisk.Play();
                }
                _activeMessages = msgs;
                _lastSeenMsgId = newestId;
                _cloud.WriteCache($"msgs_{convId}", msgs);
                _peerReadCursor = await _cloud.MarkConversationReadAndGetPeerCursorAsync(convId);
                if (_activeTab == "chats") RenderMessages();
            }
        }
        catch { }
    }

    // ─────────────────────────── MIDDLE LIST PANE ───────────────────────────

    private async void MiddleSearchBox_TextChanged(object sender, TextChangedEventArgs e)
    {
        var q = MiddleSearchBox.Text.Trim();
        if (_activeTab == "people" && q.Length >= 2)
        {
            _searchResults = await _cloud.SearchProfilesAsync(q);
        }
        else if (_activeTab == "people")
        {
            _searchResults.Clear();
        }
        RenderMiddleList();
    }

    private void RenderMiddleList()
    {
        MiddleListPanel.Children.Clear();
        var q = MiddleSearchBox.Text.Trim().ToLowerInvariant();
        var textMain = (Brush)Application.Current.Resources["TextMain"];
        var textMuted = (Brush)Application.Current.Resources["TextMuted"];
        var gold = (Brush)Application.Current.Resources["GoldBrush"];
        var cardBg = (Brush)Application.Current.Resources["BgCard"];
        var bdrBrush = (Brush)Application.Current.Resources["BorderBrush"];

        if (_activeTab == "chats")
        {
            var filtered = _conversations.Where(c =>
            {
                var locked = c.IsRestricted || _cloud.IsConversationLocked(c.Id);
                var matchesTab = _chatFilter switch
                {
                    "unread" => !c.IsArchived && (c.IsUnread || c.UnreadCount > 0),
                    "pinned" => !c.IsArchived && c.IsPinned,
                    "groups" => !c.IsArchived && c.IsGroup,
                    "archived" => c.IsArchived,
                    "locked" => locked,
                    _ => !c.IsArchived && !locked
                };
                if (!matchesTab) return false;
                if (string.IsNullOrEmpty(q)) return true;
                return c.Title.ToLowerInvariant().Contains(q) || (c.PeerUsername?.ToLowerInvariant().Contains(q) ?? false);
            }).OrderByDescending(c => c.IsPinned).ThenByDescending(c => c.LastMessageAt).ToList();

            if (filtered.Count == 0)
            {
                MiddleListPanel.Children.Add(new TextBlock
                {
                    Text = _chatFilter == "all" ? "No active conversations. Add people in the People tab or click + Group." : $"No {_chatFilter} conversations.",
                    Foreground = textMuted,
                    FontSize = 12.5,
                    TextWrapping = TextWrapping.Wrap,
                    Margin = new Thickness(8, 20, 8, 0)
                });
                return;
            }

            foreach (var c in filtered)
            {
                var isSelected = _activeConv?.Id == c.Id;
                var isLocked = c.IsRestricted || _cloud.IsConversationLocked(c.Id);
                var isMuted = _cloud.IsConversationMuted(c.Id);

                var card = new Border
                {
                    Background = isSelected ? (Brush)Application.Current.Resources["GoldDimBrush"] : cardBg,
                    BorderBrush = isSelected ? gold : bdrBrush,
                    BorderThickness = new Thickness(1),
                    CornerRadius = new CornerRadius(12),
                    Padding = new Thickness(12, 10, 12, 10),
                    Margin = new Thickness(0, 0, 0, 8),
                    Cursor = Cursors.Hand
                };
                var dp = new DockPanel();

                var avatar = BuildAvatarCircle(c.PeerAvatarUrl, c.Title, 38);
                avatar.Margin = new Thickness(0, 0, 10, 0);
                DockPanel.SetDock(avatar, Dock.Left);
                dp.Children.Add(avatar);

                var rightCol = new StackPanel { HorizontalAlignment = HorizontalAlignment.Right, VerticalAlignment = VerticalAlignment.Center };
                rightCol.Children.Add(new TextBlock { Text = FormatRelativeTime(c.LastMessageAt), Foreground = textMuted, FontSize = 10.5, HorizontalAlignment = HorizontalAlignment.Right });
                var badges = new StackPanel { Orientation = Orientation.Horizontal, HorizontalAlignment = HorizontalAlignment.Right, Margin = new Thickness(0, 4, 0, 0) };
                if (c.IsPinned) badges.Children.Add(new TextBlock { Text = "PIN", Foreground = gold, FontSize = 9.5, FontWeight = FontWeights.Bold, Margin = new Thickness(0, 0, 5, 0) });
                if (isLocked) badges.Children.Add(new TextBlock { Text = "LOCK", Foreground = gold, FontSize = 9.5, FontWeight = FontWeights.Bold, Margin = new Thickness(0, 0, 5, 0) });
                if (isMuted) badges.Children.Add(new TextBlock { Text = "MUTE", Foreground = textMuted, FontSize = 9.5, Margin = new Thickness(0, 0, 5, 0) });
                if (c.IsUnread || c.UnreadCount > 0)
                {
                    var dot = new Border { Background = gold, CornerRadius = new CornerRadius(8), Padding = new Thickness(6, 1, 6, 1) };
                    dot.Child = new TextBlock { Text = c.UnreadCount > 0 ? c.UnreadCount.ToString() : "NEW", Foreground = Brushes.Black, FontSize = 9.5, FontWeight = FontWeights.Bold };
                    badges.Children.Add(dot);
                }
                rightCol.Children.Add(badges);
                DockPanel.SetDock(rightCol, Dock.Right);
                dp.Children.Add(rightCol);

                var left = new StackPanel { VerticalAlignment = VerticalAlignment.Center };
                left.Children.Add(new TextBlock { Text = c.IsGroup ? $"{c.Title} (Group)" : c.Title, Foreground = textMain, FontSize = 13.5, FontWeight = FontWeights.SemiBold, TextTrimming = TextTrimming.CharacterEllipsis });
                left.Children.Add(new TextBlock
                {
                    Text = isLocked ? "Protected by Chat PIN" : (string.IsNullOrWhiteSpace(c.LastMessagePreview) ? "Start messaging..." : c.LastMessagePreview),
                    Foreground = textMuted,
                    FontSize = 11.5,
                    TextTrimming = TextTrimming.CharacterEllipsis,
                    Margin = new Thickness(0, 2, 8, 0)
                });
                dp.Children.Add(left);
                card.Child = dp;
                card.MouseLeftButtonUp += async (_, _) => await TryOpenConversationAsync(c);
                MiddleListPanel.Children.Add(card);
            }
        }
        else if (_activeTab == "moments")
        {
            MiddleListPanel.Children.Add(new TextBlock { Text = $"Active Moments ({_moments.Count})", Foreground = gold, FontSize = 12, FontWeight = FontWeights.Bold, Margin = new Thickness(4, 2, 4, 8) });
            foreach (var m in _moments)
            {
                if (!string.IsNullOrEmpty(q) && !m.AuthorDisplayName.ToLowerInvariant().Contains(q) && !m.TextContent.ToLowerInvariant().Contains(q)) continue;
                var card = new Border { Background = cardBg, BorderBrush = bdrBrush, BorderThickness = new Thickness(1), CornerRadius = new CornerRadius(12), Padding = new Thickness(11, 9, 11, 9), Margin = new Thickness(0, 0, 0, 8) };
                var sp = new StackPanel();
                sp.Children.Add(new TextBlock { Text = $"{m.AuthorDisplayName} (@{m.AuthorUsername})", Foreground = textMain, FontSize = 12.5, FontWeight = FontWeights.SemiBold });
                sp.Children.Add(new TextBlock { Text = string.IsNullOrWhiteSpace(m.TextContent) ? "[Photo Moment]" : m.TextContent, Foreground = textMuted, FontSize = 11.5, TextTrimming = TextTrimming.CharacterEllipsis, Margin = new Thickness(0, 2, 0, 0) });
                sp.Children.Add(new TextBlock { Text = $"{m.LikeCount} likes  |  {m.ViewCount} views  |  {FormatRelativeTime(m.CreatedAt)}", Foreground = gold, FontSize = 10.5, Margin = new Thickness(0, 4, 0, 0) });
                card.Child = sp;
                MiddleListPanel.Children.Add(card);
            }
        }
        else if (_activeTab == "people")
        {
            if (_searchResults.Count > 0)
            {
                MiddleListPanel.Children.Add(new TextBlock { Text = "SEARCH RESULTS", Foreground = gold, FontSize = 11, FontWeight = FontWeights.Bold, Margin = new Thickness(4, 4, 4, 6) });
                foreach (var u in _searchResults) MiddleListPanel.Children.Add(BuildPersonCard(u, "search"));
            }
            if (_requests.Count > 0)
            {
                MiddleListPanel.Children.Add(new TextBlock { Text = $"CONNECTION REQUESTS ({_requests.Count})", Foreground = gold, FontSize = 11, FontWeight = FontWeights.Bold, Margin = new Thickness(4, 10, 4, 6) });
                foreach (var r in _requests) MiddleListPanel.Children.Add(BuildPersonCard(r, "request"));
            }
            MiddleListPanel.Children.Add(new TextBlock { Text = $"YOUR CONNECTIONS ({_connections.Count})", Foreground = textMuted, FontSize = 11, FontWeight = FontWeights.Bold, Margin = new Thickness(4, 10, 4, 6) });
            if (_connections.Count == 0)
                MiddleListPanel.Children.Add(new TextBlock { Text = "Search by @username above to find and connect with people.", Foreground = textMuted, FontSize = 12, TextWrapping = TextWrapping.Wrap, Margin = new Thickness(4, 6, 4, 0) });
            foreach (var c in _connections)
            {
                if (!string.IsNullOrEmpty(q) && !c.DisplayName.ToLowerInvariant().Contains(q) && !c.Username.ToLowerInvariant().Contains(q)) continue;
                MiddleListPanel.Children.Add(BuildPersonCard(c, "connection"));
            }
        }
        else if (_activeTab == "alerts")
        {
            if (_notifications.Count == 0)
            {
                MiddleListPanel.Children.Add(new TextBlock { Text = "No notifications yet.", Foreground = textMuted, FontSize = 12.5, Margin = new Thickness(6, 16, 6, 0) });
                return;
            }
            foreach (var n in _notifications)
            {
                var card = new Border { Background = cardBg, BorderBrush = n.IsRead ? bdrBrush : gold, BorderThickness = new Thickness(1), CornerRadius = new CornerRadius(12), Padding = new Thickness(12, 10, 12, 10), Margin = new Thickness(0, 0, 0, 8), Cursor = Cursors.Hand };
                var sp = new StackPanel();
                sp.Children.Add(new TextBlock { Text = n.Title, Foreground = gold, FontSize = 12.5, FontWeight = FontWeights.Bold });
                sp.Children.Add(new TextBlock { Text = n.Body, Foreground = textMain, FontSize = 12, TextWrapping = TextWrapping.Wrap, Margin = new Thickness(0, 3, 0, 0) });
                sp.Children.Add(new TextBlock { Text = FormatRelativeTime(n.CreatedAt) + "  —  Click to open", Foreground = textMuted, FontSize = 10.5, Margin = new Thickness(0, 4, 0, 0) });
                card.Child = sp;
                card.MouseLeftButtonUp += async (_, _) => await HandleNotificationClickAsync(n);
                MiddleListPanel.Children.Add(card);
            }
        }
    }

    private async Task HandleNotificationClickAsync(NotificationItem n)
    {
        var type = n.Type.ToLowerInvariant();
        if (type.Contains("moment"))
        {
            SelectTab("moments");
            if (!string.IsNullOrWhiteSpace(n.RefId))
            {
                var m = _moments.FirstOrDefault(x => x.Id == n.RefId);
                if (m != null && m.AuthorId == _cloud.CurrentUserId)
                {
                    var eng = await _cloud.FetchMomentEngagementAsync(m.Id);
                    SpectreDialogs.ShowMomentEngagement(this, m, eng);
                }
            }
        }
        else if (type.Contains("connection") || type.Contains("friend"))
        {
            SelectTab("people");
        }
        else if (type.Contains("support"))
        {
            SelectTab("support");
        }
        else if (!string.IsNullOrWhiteSpace(n.RefId))
        {
            var conv = _conversations.FirstOrDefault(c => c.Id == n.RefId);
            if (conv != null)
            {
                SelectTab("chats");
                await TryOpenConversationAsync(conv);
            }
        }
    }

    private Border BuildPersonCard(UserProfile u, string mode)
    {
        var card = new Border
        {
            Background = (Brush)Application.Current.Resources["BgCard"],
            BorderBrush = (Brush)Application.Current.Resources["BorderBrush"],
            BorderThickness = new Thickness(1),
            CornerRadius = new CornerRadius(12),
            Padding = new Thickness(11, 9, 11, 9),
            Margin = new Thickness(0, 0, 0, 8)
        };
        var dp = new DockPanel();
        var av = BuildAvatarCircle(u.AvatarUrl, u.DisplayName, 34);
        av.Margin = new Thickness(0, 0, 10, 0);
        DockPanel.SetDock(av, Dock.Left);
        dp.Children.Add(av);

        var btns = new StackPanel { Orientation = Orientation.Horizontal, VerticalAlignment = VerticalAlignment.Center };
        if (mode == "search")
        {
            var add = new Button { Content = "Connect", Style = (Style)Application.Current.Resources["GoldButton"], Padding = new Thickness(10, 5, 10, 5), FontSize = 11.5 };
            add.Click += async (_, _) =>
            {
                try { await _cloud.RequestConnectionAsync(u.Id); ShowStatus($"Connection request sent to @{u.Username}."); }
                catch (Exception ex) { MessageBox.Show(ex.Message, "Spectre Social"); }
            };
            btns.Children.Add(add);
        }
        else if (mode == "request")
        {
            var acc = new Button { Content = "Accept", Style = (Style)Application.Current.Resources["GoldButton"], Padding = new Thickness(9, 5, 9, 5), FontSize = 11, Margin = new Thickness(0, 0, 5, 0) };
            acc.Click += async (_, _) => { await _cloud.RespondConnectionAsync(u.Id, true); await RefreshAllDataAsync(); ShowStatus($"Connected with @{u.Username}."); };
            var dec = new Button { Content = "Decline", Style = (Style)Application.Current.Resources["GlassButton"], Padding = new Thickness(9, 5, 9, 5), FontSize = 11 };
            dec.Click += async (_, _) => { await _cloud.RespondConnectionAsync(u.Id, false); await RefreshAllDataAsync(); };
            btns.Children.Add(acc);
            btns.Children.Add(dec);
        }
        else
        {
            var msg = new Button { Content = "Message", Style = (Style)Application.Current.Resources["GlassButton"], Padding = new Thickness(10, 5, 10, 5), FontSize = 11.5 };
            msg.Click += async (_, _) =>
            {
                try
                {
                    var conv = await _cloud.StartDirectChatAsync(u.Id);
                    conv.Title = u.DisplayName;
                    conv.PeerUsername = u.Username;
                    conv.PeerAvatarUrl = u.AvatarUrl;
                    SelectTab("chats");
                    await OpenConversationAsync(conv);
                }
                catch (Exception ex) { MessageBox.Show(ex.Message, "Spectre Social"); }
            };
            btns.Children.Add(msg);
        }
        DockPanel.SetDock(btns, Dock.Right);
        dp.Children.Add(btns);

        var info = new StackPanel { VerticalAlignment = VerticalAlignment.Center };
        info.Children.Add(new TextBlock { Text = u.DisplayName, Foreground = (Brush)Application.Current.Resources["TextMain"], FontSize = 13, FontWeight = FontWeights.SemiBold, TextTrimming = TextTrimming.CharacterEllipsis });
        info.Children.Add(new TextBlock { Text = "@" + u.Username, Foreground = (Brush)Application.Current.Resources["TextMuted"], FontSize = 11 });
        dp.Children.Add(info);
        card.Child = dp;
        return card;
    }

    // ─────────────────────────── CHAT WORKSPACE ───────────────────────────

    private async Task TryOpenConversationAsync(ConversationItem conv)
    {
        var locked = conv.IsRestricted || _cloud.IsConversationLocked(conv.Id);
        if (locked)
        {
            if (!_cloud.HasChatLockPin)
            {
                var (newPin, _) = SpectreDialogs.PromptChatPin(this, "Set Chat Lock PIN", "Create a 4+ digit PIN to protect your locked chats:");
                if (string.IsNullOrWhiteSpace(newPin)) return;
                _cloud.SetChatLockPin(newPin);
            }
            var (entered, recovered) = SpectreDialogs.PromptChatPin(
                this,
                "Unlock Protected Chat",
                $"Enter your Chat PIN to open \"{conv.Title}\":",
                pwd => _cloud.VerifyCurrentPasswordAsync(pwd));

            if (recovered)
            {
                var (resetPin, _) = SpectreDialogs.PromptChatPin(this, "Reset Chat Lock PIN", "Account verified. Set a new 4+ digit Chat PIN:");
                if (!string.IsNullOrWhiteSpace(resetPin)) _cloud.SetChatLockPin(resetPin);
            }
            else if (entered == null)
            {
                return;
            }
            else if (!_cloud.VerifyChatLockPin(entered))
            {
                MessageBox.Show("Incorrect Chat PIN.", "Spectre Security", MessageBoxButton.OK, MessageBoxImage.Warning);
                return;
            }
        }
        await OpenConversationAsync(conv);
    }

    private async Task OpenConversationAsync(ConversationItem conv)
    {
        // Save current chat's unsent draft before switching
        if (_activeConv != null)
            _chatDrafts[_activeConv.Id] = MessageInputBox.Text;

        _realtime?.Dispose();
        _realtime = null;
        _peerIsTyping = false;

        _activeConv = conv;
        ExitSelectMode();
        ClearComposerContext();
        MessageInputBox.Text = _chatDrafts.TryGetValue(conv.Id, out var draft) ? draft : "";

        EmptyWorkspace.Visibility = Visibility.Collapsed;
        ChatWorkspace.Visibility = Visibility.Visible;
        ChatPeerTitle.Text = conv.IsGroup ? $"{conv.Title} (Group)" : conv.Title;
        ChatPeerSub.Text = !string.IsNullOrWhiteSpace(conv.PeerUsername) ? $"@{conv.PeerUsername}" : "Spectre Encrypted Thread";
        UpdateChatTimerBadge();
        ApplyChatWallpaper(conv.Id);
        RenderMiddleList();

        // INSTANT disk-cached messages so switching chats feels 0ms!
        var cachedMsgs = _cloud.ReadCache<List<ChatMessage>>($"msgs_{conv.Id}");
        if (cachedMsgs != null && cachedMsgs.Count > 0)
        {
            _activeMessages = cachedMsgs;
            _lastSeenMsgId = _activeMessages.LastOrDefault()?.Id;
            RenderMessages();
        }
        else
        {
            MessagesPanel.Children.Clear();
        }

        // Subscribe to LIVE WebSocket Realtime for instant messages, read receipts & typing!
        if (!string.IsNullOrWhiteSpace(_cloud.CurrentUserId))
        {
            _realtime = new SpectreRealtimeClient(
                conv.Id,
                _cloud.CurrentUserId,
                () => _cloud.AccessToken,
                onMessageChange: () => Dispatcher.InvokeAsync(() => _ = RefreshActiveConversationSilentAsync(conv.Id)),
                onReadStateChange: () => Dispatcher.InvokeAsync(async () =>
                {
                    if (_activeConv?.Id != conv.Id) return;
                    _peerReadCursor = await _cloud.MarkConversationReadAndGetPeerCursorAsync(conv.Id);
                    RenderMessages();
                }),
                onTyping: (remoteUid, typing) => Dispatcher.Invoke(() =>
                {
                    if (_activeConv?.Id != conv.Id) return;
                    _peerIsTyping = typing;
                    if (typing)
                    {
                        ChatPeerSub.Text = $"@{conv.PeerUsername}  |  typing...";
                        _typingClearTimer.Stop();
                        _typingClearTimer.Start();
                    }
                    else
                    {
                        _ = RefreshActivePeerPresenceAsync();
                    }
                }));
        }

        // Fetch fresh messages + read cursor + presence in parallel
        try
        {
            var tMsgs = _cloud.FetchMessagesAsync(conv.Id);
            var tRead = _cloud.MarkConversationReadAndGetPeerCursorAsync(conv.Id);
            var tPres = RefreshActivePeerPresenceAsync();
            await Task.WhenAll(tMsgs, tRead, tPres);
            if (_activeConv?.Id != conv.Id) return;
            _activeMessages = tMsgs.Result;
            _lastSeenMsgId = _activeMessages.LastOrDefault()?.Id;
            _peerReadCursor = tRead.Result;
            _cloud.WriteCache($"msgs_{conv.Id}", _activeMessages);
            RenderMessages();
        }
        catch (Exception ex) { ShowStatus(ex.Message); }
    }

    private void UpdateChatTimerBadge()
    {
        if (_activeConv?.DisappearingSeconds is > 0)
        {
            ChatTimerBadge.Text = $"[AUTO-EXPIRE: {FormatDuration(_activeConv.DisappearingSeconds.Value)}]";
            ChatTimerBadge.Visibility = Visibility.Visible;
        }
        else
        {
            ChatTimerBadge.Visibility = Visibility.Collapsed;
        }
    }

    private void ApplyChatWallpaper(string convId)
    {
        var theme = _cloud.GetChatTheme(convId);
        ChatScroll.Background = theme switch
        {
            "midnight_gold" => new LinearGradientBrush(Color.FromRgb(12, 10, 6), Color.FromRgb(26, 20, 8), 45),
            "royal_emerald" => new LinearGradientBrush(Color.FromRgb(6, 16, 14), Color.FromRgb(10, 28, 22), 45),
            "deep_crimson" => new LinearGradientBrush(Color.FromRgb(18, 7, 10), Color.FromRgb(30, 10, 14), 45),
            "arctic_glass" => new LinearGradientBrush(Color.FromRgb(10, 16, 26), Color.FromRgb(16, 26, 40), 45),
            _ => Brushes.Transparent
        };
    }

    private async Task RefreshActivePeerPresenceAsync()
    {
        if (_activeConv == null || string.IsNullOrWhiteSpace(_activeConv.PeerUserId)) return;
        try
        {
            var p = await _cloud.FetchPresenceAsync(_activeConv.PeerUserId);
            if (!p.Visible) ChatPeerSub.Text = "@" + _activeConv.PeerUsername;
            else if (p.IsOnline) ChatPeerSub.Text = $"@{_activeConv.PeerUsername}  |  Online now";
            else ChatPeerSub.Text = $"@{_activeConv.PeerUsername}  |  Last seen {FormatRelativeTime(p.LastSeenAt)}";
        }
        catch { }
    }

    private void RenderMessages()
    {
        MessagesPanel.Children.Clear();
        var textMain = (Brush)Application.Current.Resources["TextMain"];
        var textMuted = (Brush)Application.Current.Resources["TextMuted"];
        var gold = (Brush)Application.Current.Resources["GoldBrush"];
        var cardBg = (Brush)Application.Current.Resources["BgCard"];
        var bdrBrush = (Brush)Application.Current.Resources["BorderBrush"];
        var compact = _cloud.Prefs.CompactDensity;

        foreach (var m in _activeMessages)
        {
            var isMine = m.SenderId == _cloud.CurrentUserId;
            var isSelected = _selectedMsgIds.Contains(m.Id);

            var rowWrap = new StackPanel
            {
                Orientation = Orientation.Horizontal,
                HorizontalAlignment = isMine ? HorizontalAlignment.Right : HorizontalAlignment.Left,
                Margin = new Thickness(0, 0, 0, compact ? 5 : 9)
            };

            if (_multiSelectMode)
            {
                var cb = new CheckBox { IsChecked = isSelected, VerticalAlignment = VerticalAlignment.Center, Margin = new Thickness(0, 0, 8, 0) };
                cb.Checked += (_, _) => { _selectedMsgIds.Add(m.Id); MultiSelectCountText.Text = $"{_selectedMsgIds.Count} messages selected"; };
                cb.Unchecked += (_, _) => { _selectedMsgIds.Remove(m.Id); MultiSelectCountText.Text = $"{_selectedMsgIds.Count} messages selected"; };
                rowWrap.Children.Add(cb);
            }

            var bubble = new Border
            {
                MaxWidth = 560,
                Background = isMine ? new SolidColorBrush(Color.FromArgb(46, 245, 176, 39)) : cardBg,
                BorderBrush = isSelected ? gold : (isMine ? gold : bdrBrush),
                BorderThickness = new Thickness(isSelected ? 2 : 1),
                CornerRadius = new CornerRadius(14),
                Padding = compact ? new Thickness(11, 6, 11, 6) : new Thickness(14, 9, 14, 9)
            };

            var sp = new StackPanel();

            // Reply preview
            if (!string.IsNullOrWhiteSpace(m.ReplyToId))
            {
                var orig = _activeMessages.FirstOrDefault(x => x.Id == m.ReplyToId);
                var rep = new Border { Background = new SolidColorBrush(Color.FromArgb(30, 255, 255, 255)), BorderBrush = gold, BorderThickness = new Thickness(2, 0, 0, 0), Padding = new Thickness(8, 4, 8, 4), Margin = new Thickness(0, 0, 0, 6), CornerRadius = new CornerRadius(4) };
                rep.Child = new TextBlock { Text = orig != null ? $"Replying to: {orig.Body}" : "Replying to message", Foreground = textMuted, FontSize = 11, TextTrimming = TextTrimming.CharacterEllipsis };
                sp.Children.Add(rep);
            }

            // Ghost Mode Attachment
            if (m.IsGhost)
            {
                var consumed = !string.IsNullOrWhiteSpace(m.GhostConsumedAt);
                sp.Children.Add(new TextBlock
                {
                    Text = consumed ? "GHOST MEDIA — Opened & Destroyed" : $"GHOST MODE ({m.MessageType.ToUpperInvariant()}) — One-Time View",
                    Foreground = consumed ? textMuted : gold,
                    FontWeight = FontWeights.Bold,
                    FontSize = 12.5
                });
                if (!consumed && m.Attachment != null)
                {
                    var openGhost = new Button { Content = "Open Ghost Media", Style = (Style)Application.Current.Resources["GoldButton"], Margin = new Thickness(0, 8, 0, 2), HorizontalAlignment = HorizontalAlignment.Left };
                    openGhost.Click += async (_, _) => await OpenGhostMediaAsync(m);
                    sp.Children.Add(openGhost);
                }
            }
            else if (m.Attachment != null)
            {
                var fname = Path.GetFileName(m.Attachment.StoragePath);
                var localPath = _cloud.GetLocalMediaPath(m.Id, fname);
                var hasLocal = File.Exists(localPath);

                if (m.MessageType == "image" && hasLocal)
                {
                    try
                    {
                        var img = new Image { MaxWidth = 340, MaxHeight = 240, Stretch = Stretch.Uniform, Cursor = Cursors.Hand, Margin = new Thickness(0, 0, 0, 6) };
                        var bmp = new BitmapImage();
                        bmp.BeginInit();
                        bmp.CacheOption = BitmapCacheOption.OnLoad;
                        bmp.UriSource = new Uri(localPath);
                        bmp.EndInit();
                        img.Source = bmp;
                        img.MouseLeftButtonUp += (_, _) => SpectreDialogs.ShowImageLightbox(this, localPath, m.Body);
                        sp.Children.Add(img);
                    }
                    catch { }
                }

                sp.Children.Add(new TextBlock { Text = m.Body, Foreground = textMain, FontSize = 13.5, TextWrapping = TextWrapping.Wrap });

                var mediaRow = new StackPanel { Orientation = Orientation.Horizontal, Margin = new Thickness(0, 6, 0, 2) };
                if (m.MessageType == "audio" && hasLocal)
                {
                    var playBtn = new Button { Content = "Play Voice Note", Style = (Style)Application.Current.Resources["GoldButton"], Padding = new Thickness(10, 4, 10, 4), FontSize = 11.5, Margin = new Thickness(0, 0, 6, 0) };
                    playBtn.Click += (_, _) => { try { _audio.PlayAudio(localPath); ShowStatus("Playing voice note..."); } catch (Exception ex) { ShowStatus(ex.Message); } };
                    var stopBtn = new Button { Content = "Stop", Style = (Style)Application.Current.Resources["GlassButton"], Padding = new Thickness(10, 4, 10, 4), FontSize = 11.5 };
                    stopBtn.Click += (_, _) => _audio.StopPlayback();
                    mediaRow.Children.Add(playBtn);
                    mediaRow.Children.Add(stopBtn);
                }
                else
                {
                    var btn = new Button
                    {
                        Content = hasLocal ? "Open File" : (m.Attachment.RemoteAvailable ? $"Download ({FormatBytes(m.Attachment.SizeBytes)})" : "Media Cleared — Ask Sender"),
                        Style = (Style)Application.Current.Resources["GlassButton"],
                        IsEnabled = hasLocal || m.Attachment.RemoteAvailable,
                        Padding = new Thickness(10, 4, 10, 4),
                        FontSize = 11.5
                    };
                    btn.Click += async (_, _) => await DownloadOrOpenAttachmentAsync(m);
                    mediaRow.Children.Add(btn);
                }
                sp.Children.Add(mediaRow);
            }
            else
            {
                sp.Children.Add(new TextBlock { Text = m.Body, Foreground = textMain, FontSize = 13.5, TextWrapping = TextWrapping.Wrap });
            }

            // Metadata line (time, edited, scheduled, expiring, read receipt)
            var metaParts = new List<string> { FormatClock(m.CreatedAt) };
            if (!string.IsNullOrWhiteSpace(m.EditedAt)) metaParts.Add("Edited");
            if (!string.IsNullOrWhiteSpace(m.ExpiresAt)) metaParts.Add("Disappearing");
            if (!string.IsNullOrWhiteSpace(m.ScheduledFor)) metaParts.Add($"Scheduled {FormatRelativeTime(m.ScheduledFor)}");
            if (isMine)
            {
                var isRead = !string.IsNullOrWhiteSpace(_peerReadCursor) && string.Compare(_peerReadCursor, m.CreatedAt, StringComparison.Ordinal) >= 0;
                metaParts.Add(isRead ? "Read" : "Delivered");
            }
            sp.Children.Add(new TextBlock
            {
                Text = string.Join("  |  ", metaParts),
                Foreground = textMuted,
                FontSize = 10,
                HorizontalAlignment = HorizontalAlignment.Right,
                Margin = new Thickness(0, 4, 0, 0)
            });

            // Right-click message actions
            var ctx = new ContextMenu();
            var mReply = new MenuItem { Header = "Reply" };
            mReply.Click += (_, _) => SetReplyTarget(m);
            ctx.Items.Add(mReply);

            var mCopy = new MenuItem { Header = "Copy Text" };
            mCopy.Click += (_, _) => { Clipboard.SetText(m.Body); ShowStatus("Copied to clipboard."); };
            ctx.Items.Add(mCopy);

            if (isMine && m.MessageType == "text")
            {
                var mEdit = new MenuItem { Header = "Edit Message" };
                mEdit.Click += (_, _) => SetEditTarget(m);
                ctx.Items.Add(mEdit);
            }

            var mDelMe = new MenuItem { Header = "Delete for Me" };
            mDelMe.Click += async (_, _) =>
            {
                await _cloud.DeleteMessagesForMeAsync(new List<string> { m.Id });
                _activeMessages.RemoveAll(x => x.Id == m.Id);
                RenderMessages();
            };
            ctx.Items.Add(mDelMe);

            if (isMine)
            {
                var mDelAll = new MenuItem { Header = "Delete for Everyone (7-day window)" };
                mDelAll.Click += async (_, _) =>
                {
                    try
                    {
                        await _cloud.DeleteMessageForEveryoneAsync(m.Id);
                        _activeMessages.RemoveAll(x => x.Id == m.Id);
                        RenderMessages();
                        ShowStatus("Message deleted for everyone.");
                    }
                    catch (Exception ex) { MessageBox.Show(ex.Message, "Spectre Social"); }
                };
                ctx.Items.Add(mDelAll);
            }

            bubble.ContextMenu = ctx;
            bubble.Child = sp;
            rowWrap.Children.Add(bubble);
            MessagesPanel.Children.Add(rowWrap);
        }
        ChatScroll.ScrollToEnd();
    }

    private void SetReplyTarget(ChatMessage m)
    {
        _editingMsg = null;
        _replyingTo = m;
        UpdateComposerContextBanner();
        MessageInputBox.Focus();
    }

    private void SetEditTarget(ChatMessage m)
    {
        _replyingTo = null;
        _editingMsg = m;
        MessageInputBox.Text = m.Body;
        UpdateComposerContextBanner();
        MessageInputBox.Focus();
    }

    private void ClearComposerContext()
    {
        _replyingTo = null;
        _editingMsg = null;
        _scheduledSendTime = null;
        ComposerContextBanner.Visibility = Visibility.Collapsed;
    }

    private void UpdateComposerContextBanner()
    {
        if (_editingMsg != null)
        {
            ComposerContextText.Text = $"Editing message: {_editingMsg.Body}";
            ComposerContextBanner.Visibility = Visibility.Visible;
        }
        else if (_replyingTo != null)
        {
            ComposerContextText.Text = $"Replying to: {_replyingTo.Body}";
            ComposerContextBanner.Visibility = Visibility.Visible;
        }
        else if (_scheduledSendTime != null)
        {
            ComposerContextText.Text = $"Scheduled send: {_scheduledSendTime.Value.LocalDateTime:yyyy-MM-dd HH:mm}";
            ComposerContextBanner.Visibility = Visibility.Visible;
        }
        else
        {
            ComposerContextBanner.Visibility = Visibility.Collapsed;
        }
    }

    private void CancelContextBtn_Click(object sender, RoutedEventArgs e)
    {
        if (_editingMsg != null) MessageInputBox.Clear();
        ClearComposerContext();
    }

    private void MessageInputBox_KeyDown(object sender, KeyEventArgs e)
    {
        if (e.Key == Key.Enter) SendMsgBtn_Click(sender, e);
    }

    private void MessageInputBox_TextChanged(object sender, TextChangedEventArgs e)
    {
        if (_activeConv != null)
        {
            _chatDrafts[_activeConv.Id] = MessageInputBox.Text;
            _realtime?.SendTyping(!string.IsNullOrWhiteSpace(MessageInputBox.Text));
        }
    }

    private async void SendMsgBtn_Click(object sender, RoutedEventArgs e)
    {
        if (_activeConv == null) return;
        var convId = _activeConv.Id;
        var text = MessageInputBox.Text.Trim();
        if (string.IsNullOrWhiteSpace(text)) return;
        MessageInputBox.Clear();
        _chatDrafts.Remove(convId);
        _realtime?.SendTyping(false);

        try
        {
            if (_editingMsg != null)
            {
                var editId = _editingMsg.Id;
                _editingMsg.Body = text;
                _editingMsg.EditedAt = DateTimeOffset.UtcNow.ToString("O");
                ClearComposerContext();
                RenderMessages();
                await _cloud.EditMessageAsync(editId, text);
            }
            else
            {
                var replyId = _replyingTo?.Id;
                var sched = _scheduledSendTime;
                var exp = _activeConv.DisappearingSeconds ?? (_cloud.Prefs.DefaultDisappearingSeconds > 0 ? _cloud.Prefs.DefaultDisappearingSeconds : (int?)null);
                ClearComposerContext();

                // Optimistic instant render so sending feels 0ms!
                var optimistic = new ChatMessage
                {
                    Id = "opt_" + Guid.NewGuid().ToString("N"),
                    ConversationId = convId,
                    SenderId = _cloud.CurrentUserId ?? "",
                    Body = text,
                    MessageType = "text",
                    CreatedAt = DateTimeOffset.UtcNow.ToString("O"),
                    ReplyToId = replyId,
                    ScheduledFor = sched?.ToUniversalTime().ToString("O")
                };
                _activeMessages.Add(optimistic);
                RenderMessages();

                await _cloud.SendTextMessageAsync(convId, text, replyId, exp, sched);
                if (sched != null) ShowStatus($"Message scheduled for {sched.Value.LocalDateTime:HH:mm}.");
            }
            _ = RefreshActiveConversationSilentAsync(convId);
        }
        catch (Exception ex) { MessageBox.Show(ex.Message, "Spectre Social"); }
    }

    private void GhostToggleBtn_Click(object sender, RoutedEventArgs e)
    {
        _ghostNextAttachment = !_ghostNextAttachment;
        GhostToggleBtn.Content = _ghostNextAttachment ? "Ghost: ON" : "Ghost: OFF";
        GhostToggleBtn.Foreground = _ghostNextAttachment
            ? (Brush)Application.Current.Resources["GoldBrush"]
            : (Brush)Application.Current.Resources["TextMain"];
    }

    private void ScheduleMsgBtn_Click(object sender, RoutedEventArgs e)
    {
        var dt = SpectreDialogs.PromptScheduleTime(this, "Schedule Message");
        if (dt != null)
        {
            _scheduledSendTime = dt;
            UpdateComposerContextBanner();
        }
    }

    private async void AttachFileBtn_Click(object sender, RoutedEventArgs e)
    {
        if (_activeConv == null) return;
        var dlg = new OpenFileDialog { Title = "Attach File to Spectre Chat", Filter = "All Files (*.*)|*.*|Images|*.png;*.jpg;*.jpeg;*.webp|Audio|*.mp3;*.wav;*.m4a;*.ogg|Documents|*.pdf;*.docx;*.txt" };
        if (dlg.ShowDialog() != true) return;
        await SendAttachmentPathAsync(dlg.FileName);
    }

    private async void ChatWorkspace_Drop(object sender, DragEventArgs e)
    {
        if (_activeConv == null) return;
        if (e.Data.GetDataPresent(DataFormats.FileDrop))
        {
            var files = (string[])e.Data.GetData(DataFormats.FileDrop);
            foreach (var f in files.Take(5))
            {
                if (File.Exists(f)) await SendAttachmentPathAsync(f);
            }
        }
    }

    private async Task SendAttachmentPathAsync(string filePath)
    {
        if (_activeConv == null) return;
        try
        {
            ShowStatus($"Uploading {Path.GetFileName(filePath)}...");
            var exp = _activeConv.DisappearingSeconds ?? (_cloud.Prefs.DefaultDisappearingSeconds > 0 ? _cloud.Prefs.DefaultDisappearingSeconds : (int?)null);
            await _cloud.SendFileAttachmentAsync(_activeConv.Id, filePath, MessageInputBox.Text.Trim(), _ghostNextAttachment, exp);
            MessageInputBox.Clear();
            _ghostNextAttachment = false;
            GhostToggleBtn.Content = "Ghost: OFF";
            GhostToggleBtn.Foreground = (Brush)Application.Current.Resources["TextMain"];
            _activeMessages = await _cloud.FetchMessagesAsync(_activeConv.Id);
            _lastSeenMsgId = _activeMessages.LastOrDefault()?.Id;
            RenderMessages();
            ShowStatus("Media sent.");
        }
        catch (Exception ex) { MessageBox.Show(ex.Message, "Upload Failed"); }
    }

    private async void VoiceRecBtn_Click(object sender, RoutedEventArgs e)
    {
        if (_activeConv == null) return;
        if (!_audio.IsRecording)
        {
            try
            {
                _audio.StartRecording();
                _recStartTime = DateTime.UtcNow;
                _recTimer.Start();
                VoiceRecBtn.Content = "Stop (00:00)";
                VoiceRecBtn.Foreground = (Brush)Application.Current.Resources["DangerRed"];
                ShowStatus("Recording voice note... Click Stop to send.");
            }
            catch (Exception ex) { MessageBox.Show(ex.Message, "Microphone Error"); }
        }
        else
        {
            _recTimer.Stop();
            VoiceRecBtn.Content = "Voice";
            VoiceRecBtn.Foreground = (Brush)Application.Current.Resources["TextMain"];
            var wav = _audio.StopRecordingAndSave();
            if (!string.IsNullOrEmpty(wav))
            {
                await SendAttachmentPathAsync(wav);
                try { File.Delete(wav); } catch { }
            }
            else
            {
                ShowStatus("Recording too short.");
            }
        }
    }

    private async Task DownloadOrOpenAttachmentAsync(ChatMessage m)
    {
        try
        {
            ShowStatus("Preparing media...");
            var path = await _cloud.DownloadAttachmentAsync(m);
            if (m.MessageType == "image")
                SpectreDialogs.ShowImageLightbox(this, path, m.Body);
            else if (m.MessageType == "audio")
                _audio.PlayAudio(path);
            else
                Process.Start(new ProcessStartInfo(path) { UseShellExecute = true });
            RenderMessages();
        }
        catch (Exception ex) { MessageBox.Show(ex.Message, "Spectre Media"); }
    }

    private async Task OpenGhostMediaAsync(ChatMessage m)
    {
        try
        {
            ShowStatus("Opening Ghost Mode media...");
            var tempPath = await _cloud.DownloadAttachmentAsync(m);
            SpectreDialogs.ShowGhostViewer(this, m, tempPath, _audio);
            await _cloud.ConsumeGhostMessageAsync(m, tempPath);
            if (_activeConv != null)
            {
                _activeMessages = await _cloud.FetchMessagesAsync(_activeConv.Id);
                RenderMessages();
            }
            ShowStatus("Ghost media destroyed.");
        }
        catch (Exception ex) { MessageBox.Show(ex.Message, "Ghost Mode"); }
    }

    // ─────────────────────────── MULTI-SELECT & CHAT OPTIONS ───────────────────────────

    private void ChatSelectModeBtn_Click(object sender, RoutedEventArgs e)
    {
        _multiSelectMode = !_multiSelectMode;
        _selectedMsgIds.Clear();
        MultiSelectBar.Visibility = _multiSelectMode ? Visibility.Visible : Visibility.Collapsed;
        MultiSelectCountText.Text = "0 messages selected";
        RenderMessages();
    }

    private void ExitSelectMode()
    {
        _multiSelectMode = false;
        _selectedMsgIds.Clear();
        MultiSelectBar.Visibility = Visibility.Collapsed;
    }

    private void ExitSelectMode_Click(object sender, RoutedEventArgs e)
    {
        ExitSelectMode();
        RenderMessages();
    }

    private void CopySelectedMsgs_Click(object sender, RoutedEventArgs e)
    {
        var lines = _activeMessages.Where(m => _selectedMsgIds.Contains(m.Id)).Select(m => m.Body);
        var joined = string.Join(Environment.NewLine, lines);
        if (!string.IsNullOrWhiteSpace(joined))
        {
            Clipboard.SetText(joined);
            ShowStatus($"Copied {_selectedMsgIds.Count} messages.");
        }
        ExitSelectMode();
        RenderMessages();
    }

    private async void DeleteSelectedMsgs_Click(object sender, RoutedEventArgs e)
    {
        if (_selectedMsgIds.Count == 0) return;
        await _cloud.DeleteMessagesForMeAsync(_selectedMsgIds.ToList());
        _activeMessages.RemoveAll(m => _selectedMsgIds.Contains(m.Id));
        ExitSelectMode();
        RenderMessages();
        ShowStatus("Deleted selected messages for you.");
    }

    private void ChatHeader_Click(object sender, MouseButtonEventArgs e) => ChatInfoBtn_Click(sender, e);

    private void ChatInfoBtn_Click(object sender, RoutedEventArgs e)
    {
        if (_activeConv == null) return;
        var c = _activeConv;
        var win = SpectreDialogs.CreateModalWindow(this, $"{c.Title} — Chat Info", 460, 500);
        var stack = new StackPanel { Margin = new Thickness(22) };
        var av = BuildAvatarCircle(c.PeerAvatarUrl, c.Title, 64);
        av.HorizontalAlignment = HorizontalAlignment.Center;
        stack.Children.Add(av);
        stack.Children.Add(new TextBlock { Text = c.Title, Foreground = (Brush)Application.Current.Resources["TextMain"], FontSize = 18, FontWeight = FontWeights.Bold, HorizontalAlignment = HorizontalAlignment.Center, Margin = new Thickness(0, 10, 0, 2) });
        stack.Children.Add(new TextBlock { Text = c.IsGroup ? "Spectre Encrypted Group" : $"@{c.PeerUsername}", Foreground = (Brush)Application.Current.Resources["GoldBrush"], FontSize = 12.5, HorizontalAlignment = HorizontalAlignment.Center, Margin = new Thickness(0, 0, 0, 16) });

        var sharedMediaCount = _activeMessages.Count(m => m.Attachment != null);
        stack.Children.Add(new TextBlock { Text = $"Messages Loaded: {_activeMessages.Count}   |   Shared Media: {sharedMediaCount}", Foreground = (Brush)Application.Current.Resources["TextMuted"], FontSize = 12, HorizontalAlignment = HorizontalAlignment.Center, Margin = new Thickness(0, 0, 0, 18) });

        stack.Children.Add(new TextBlock { Text = "CUSTOM CHAT WALLPAPER", Foreground = (Brush)Application.Current.Resources["TextMuted"], FontSize = 10.5, FontWeight = FontWeights.Bold, Margin = new Thickness(0, 0, 0, 6) });
        var themes = new WrapPanel { Margin = new Thickness(0, 0, 0, 16) };
        foreach (var (key, label) in new[] { ("obsidian", "Obsidian"), ("midnight_gold", "Midnight Gold"), ("royal_emerald", "Emerald"), ("deep_crimson", "Crimson"), ("arctic_glass", "Arctic") })
        {
            var b = new Button { Content = label, Style = (Style)Application.Current.Resources["GlassButton"], Margin = new Thickness(0, 0, 6, 6), Padding = new Thickness(10, 5, 10, 5) };
            b.Click += (_, _) => { _cloud.SetChatTheme(c.Id, key); ApplyChatWallpaper(c.Id); ShowStatus($"Applied {label} theme to this chat."); };
            themes.Children.Add(b);
        }
        stack.Children.Add(themes);

        var muteBtn = new Button { Content = _cloud.IsConversationMuted(c.Id) ? "Unmute Notifications" : "Mute Notifications", Style = (Style)Application.Current.Resources["GlassButton"], Margin = new Thickness(0, 0, 0, 8) };
        muteBtn.Click += (_, _) =>
        {
            var next = !_cloud.IsConversationMuted(c.Id);
            _cloud.SetConversationMuted(c.Id, next);
            muteBtn.Content = next ? "Unmute Notifications" : "Mute Notifications";
            RenderMiddleList();
        };
        stack.Children.Add(muteBtn);

        if (!string.IsNullOrWhiteSpace(c.PeerUserId))
        {
            var repBtn = new Button { Content = "Report User to Spectre Admin", Style = (Style)Application.Current.Resources["DangerButton"], Margin = new Thickness(0, 0, 0, 8) };
            repBtn.Click += async (_, _) =>
            {
                var reason = SpectreDialogs.PromptText(win, "Report User", "Describe the issue for Spectre moderation:");
                if (string.IsNullOrWhiteSpace(reason)) return;
                await _cloud.ReportUserAsync(c.PeerUserId, reason);
                ShowStatus("Report submitted to Spectre Admin.");
                win.Close();
            };
            stack.Children.Add(repBtn);
        }

        var closeBtn = new Button { Content = "Close", Style = (Style)Application.Current.Resources["GoldButton"], Margin = new Thickness(0, 8, 0, 0) };
        closeBtn.Click += (_, _) => win.Close();
        stack.Children.Add(closeBtn);

        win.Content = stack;
        win.ShowDialog();
    }

    private void ChatMenuBtn_Click(object sender, RoutedEventArgs e)
    {
        if (_activeConv == null) return;
        var c = _activeConv;
        var isLocked = c.IsRestricted || _cloud.IsConversationLocked(c.Id);
        var menu = new ContextMenu();

        void AddItem(string header, Action action)
        {
            var mi = new MenuItem { Header = header };
            mi.Click += (_, _) => action();
            menu.Items.Add(mi);
        }

        AddItem(c.IsPinned ? "Unpin Chat" : "Pin Chat (max 3)", async () => { await _cloud.TogglePinAsync(c.Id); await RefreshAllDataAsync(); });
        AddItem(c.IsArchived ? "Unarchive Chat" : "Archive Chat", async () => { await _cloud.SetArchivedAsync(c.Id, !c.IsArchived); await RefreshAllDataAsync(); ShowStatus(c.IsArchived ? "Chat unarchived." : "Chat archived."); });
        AddItem(isLocked ? "Unlock Chat (Remove PIN Lock)" : "Lock Chat with PIN", async () =>
        {
            if (!isLocked && !_cloud.HasChatLockPin)
            {
                var (pin, _) = SpectreDialogs.PromptChatPin(this, "Create Chat Lock PIN", "Set a 4+ digit PIN to protect locked chats:");
                if (string.IsNullOrWhiteSpace(pin)) return;
                _cloud.SetChatLockPin(pin);
            }
            await _cloud.SetRestrictedAsync(c.Id, !isLocked);
            await RefreshAllDataAsync();
            ShowStatus(isLocked ? "Chat unlocked." : "Chat locked with PIN.");
        });
        AddItem("Mark as Unread", async () => { await _cloud.SetUnreadAsync(c.Id, true); await RefreshAllDataAsync(); });

        // Disappearing Timer Submenu
        var timerMenu = new MenuItem { Header = "Disappearing Messages Timer" };
        foreach (var (lbl, secs) in new[] { ("Off", (int?)null), ("5 Minutes", 300), ("1 Hour", 3600), ("24 Hours", 86400), ("7 Days", 604800) })
        {
            var ti = new MenuItem { Header = lbl };
            ti.Click += async (_, _) =>
            {
                try
                {
                    await _cloud.SetConversationExpiryAsync(c.Id, secs);
                    c.DisappearingSeconds = secs;
                    UpdateChatTimerBadge();
                    ShowStatus($"Disappearing timer set to {lbl}.");
                }
                catch (Exception ex) { MessageBox.Show(ex.Message, "Spectre Timer"); }
            };
            timerMenu.Items.Add(ti);
        }
        menu.Items.Add(timerMenu);
        menu.Items.Add(new Separator());

        AddItem("Clear Chat History", async () =>
        {
            if (MessageBox.Show("Clear all messages in this conversation?", "Clear Chat", MessageBoxButton.YesNo) != MessageBoxResult.Yes) return;
            await _cloud.ClearConversationAsync(c.Id);
            _activeMessages.Clear();
            RenderMessages();
        });
        AddItem("Delete Chat for Me", async () =>
        {
            if (MessageBox.Show("Remove this conversation from your list?", "Delete Chat", MessageBoxButton.YesNo) != MessageBoxResult.Yes) return;
            await _cloud.DeleteConversationForMeAsync(c.Id);
            _activeConv = null;
            ChatWorkspace.Visibility = Visibility.Collapsed;
            EmptyWorkspace.Visibility = Visibility.Visible;
            await RefreshAllDataAsync();
        });
        if (!string.IsNullOrWhiteSpace(c.PeerUserId))
        {
            AddItem("Block User", async () =>
            {
                if (MessageBox.Show($"Block {c.Title}?", "Block User", MessageBoxButton.YesNo) != MessageBoxResult.Yes) return;
                await _cloud.BlockUserAsync(c.PeerUserId);
                await RefreshAllDataAsync();
                ShowStatus($"Blocked {c.Title}.");
            });
        }

        menu.PlacementTarget = ChatMenuBtn;
        menu.IsOpen = true;
    }

    // ─────────────────────────── MOMENTS STUDIO & FEED ───────────────────────────

    private void RenderMomentsFeed()
    {
        MomentsFeedPanel.Children.Clear();
        var gold = (Brush)Application.Current.Resources["GoldBrush"];
        var textMain = (Brush)Application.Current.Resources["TextMain"];
        var textMuted = (Brush)Application.Current.Resources["TextMuted"];
        var cardBg = (Brush)Application.Current.Resources["BgCard"];
        var bdrBrush = (Brush)Application.Current.Resources["BorderBrush"];

        // Rich Moment Composer Card
        var composer = new Border { Background = cardBg, BorderBrush = gold, BorderThickness = new Thickness(1), CornerRadius = new CornerRadius(16), Padding = new Thickness(18), Margin = new Thickness(0, 0, 0, 20) };
        var cs = new StackPanel();
        cs.Children.Add(new TextBlock { Text = "CREATE A MOMENT", Foreground = gold, FontSize = 12.5, FontWeight = FontWeights.Bold, Margin = new Thickness(0, 0, 0, 8) });
        var capBox = new TextBox { Style = (Style)Application.Current.Resources["SpectreInput"], AcceptsReturn = true, Height = 64, TextWrapping = TextWrapping.Wrap, ToolTip = "Share a thought, update, or photo Moment (expires in 24h)..." };
        cs.Children.Add(capBox);

        var photoPreview = new TextBlock
        {
            Text = string.IsNullOrWhiteSpace(_pendingMomentPhoto) ? "" : $"Attached photo: {Path.GetFileName(_pendingMomentPhoto)}",
            Foreground = gold,
            FontSize = 11.5,
            Margin = new Thickness(0, 6, 0, 0),
            Visibility = string.IsNullOrWhiteSpace(_pendingMomentPhoto) ? Visibility.Collapsed : Visibility.Visible
        };
        cs.Children.Add(photoPreview);

        // Privacy & Permission Toggles
        var toggles = new WrapPanel { Margin = new Thickness(0, 10, 0, 8) };
        var cbReplies = new CheckBox { Content = "Allow Replies", IsChecked = true, Foreground = textMuted, FontSize = 11.5, Margin = new Thickness(0, 0, 14, 4) };
        var cbComments = new CheckBox { Content = "Allow Comments", IsChecked = true, Foreground = textMuted, FontSize = 11.5, Margin = new Thickness(0, 0, 14, 4) };
        var cbDownload = new CheckBox { Content = "Allow Download", IsChecked = true, Foreground = textMuted, FontSize = 11.5, Margin = new Thickness(0, 0, 14, 4) };
        var cbReshare = new CheckBox { Content = "Allow Reshare", IsChecked = true, Foreground = textMuted, FontSize = 11.5, Margin = new Thickness(0, 0, 14, 4) };
        toggles.Children.Add(cbReplies);
        toggles.Children.Add(cbComments);
        toggles.Children.Add(cbDownload);
        toggles.Children.Add(cbReshare);
        cs.Children.Add(toggles);

        var cRow = new DockPanel { Margin = new Thickness(0, 6, 0, 0) };
        var leftBtns = new StackPanel { Orientation = Orientation.Horizontal };
        var pickPhoto = new Button { Content = "Attach Photo", Style = (Style)Application.Current.Resources["GlassButton"], Margin = new Thickness(0, 0, 8, 0) };
        pickPhoto.Click += (_, _) =>
        {
            var dlg = new OpenFileDialog { Filter = "Images|*.png;*.jpg;*.jpeg;*.webp" };
            if (dlg.ShowDialog() == true)
            {
                _pendingMomentPhoto = dlg.FileName;
                photoPreview.Text = $"Attached photo: {Path.GetFileName(_pendingMomentPhoto)}";
                photoPreview.Visibility = Visibility.Visible;
            }
        };
        var schedBtn = new Button { Content = _pendingMomentSchedule == null ? "Schedule" : $"Sched: {_pendingMomentSchedule.Value.LocalDateTime:MM-dd HH:mm}", Style = (Style)Application.Current.Resources["GlassButton"] };
        schedBtn.Click += (_, _) =>
        {
            _pendingMomentSchedule = SpectreDialogs.PromptScheduleTime(this, "Schedule Moment");
            schedBtn.Content = _pendingMomentSchedule == null ? "Schedule" : $"Sched: {_pendingMomentSchedule.Value.LocalDateTime:MM-dd HH:mm}";
        };
        leftBtns.Children.Add(pickPhoto);
        leftBtns.Children.Add(schedBtn);
        DockPanel.SetDock(leftBtns, Dock.Left);
        cRow.Children.Add(leftBtns);

        var postBtn = new Button { Content = "Publish Moment", Style = (Style)Application.Current.Resources["GoldButton"], HorizontalAlignment = HorizontalAlignment.Right };
        postBtn.Click += async (_, _) =>
        {
            if (string.IsNullOrWhiteSpace(capBox.Text) && string.IsNullOrWhiteSpace(_pendingMomentPhoto)) return;
            postBtn.IsEnabled = false;
            try
            {
                await _cloud.PostMomentAsync(capBox.Text, _pendingMomentPhoto, "connections",
                    cbReplies.IsChecked == true, cbComments.IsChecked == true, cbDownload.IsChecked == true, cbReshare.IsChecked == true,
                    _pendingMomentSchedule);
                _pendingMomentPhoto = null;
                _pendingMomentSchedule = null;
                await RefreshAllDataAsync();
                ShowStatus("Moment published.");
            }
            catch (Exception ex) { MessageBox.Show(ex.Message, "Moment Error"); }
            finally { postBtn.IsEnabled = true; }
        };
        cRow.Children.Add(postBtn);
        cs.Children.Add(cRow);
        composer.Child = cs;
        MomentsFeedPanel.Children.Add(composer);

        // Feed Cards
        foreach (var m in _moments)
        {
            if (!m.ViewedByMe && m.AuthorId != _cloud.CurrentUserId) _ = _cloud.RecordMomentViewAsync(m.Id);

            var card = new Border { Background = cardBg, BorderBrush = bdrBrush, BorderThickness = new Thickness(1), CornerRadius = new CornerRadius(16), Padding = new Thickness(18), Margin = new Thickness(0, 0, 0, 14) };
            var sp = new StackPanel();

            var hdr = new DockPanel();
            var av = BuildAvatarCircle(m.AuthorAvatarUrl, m.AuthorDisplayName, 36);
            av.Margin = new Thickness(0, 0, 10, 0);
            DockPanel.SetDock(av, Dock.Left);
            hdr.Children.Add(av);

            var rightHdr = new StackPanel { Orientation = Orientation.Horizontal, VerticalAlignment = VerticalAlignment.Center };
            rightHdr.Children.Add(new TextBlock { Text = FormatRelativeTime(m.CreatedAt), Foreground = textMuted, FontSize = 11, Margin = new Thickness(0, 0, 8, 0), VerticalAlignment = VerticalAlignment.Center });
            if (m.AuthorId == _cloud.CurrentUserId)
            {
                var del = new Button { Content = "Delete", Style = (Style)Application.Current.Resources["DangerButton"], Padding = new Thickness(9, 4, 9, 4), FontSize = 11 };
                del.Click += async (_, _) => { await _cloud.DeleteMomentAsync(m); await RefreshAllDataAsync(); ShowStatus("Moment deleted."); };
                rightHdr.Children.Add(del);
            }
            else
            {
                var mute = new Button { Content = "Mute", Style = (Style)Application.Current.Resources["GlassButton"], Padding = new Thickness(9, 4, 9, 4), FontSize = 11 };
                mute.Click += async (_, _) => { await _cloud.ToggleMuteMomentsAsync(m.AuthorId); await RefreshAllDataAsync(); ShowStatus($"Toggled mute for @{m.AuthorUsername}'s Moments."); };
                rightHdr.Children.Add(mute);
            }
            DockPanel.SetDock(rightHdr, Dock.Right);
            hdr.Children.Add(rightHdr);

            var authorInfo = new StackPanel { VerticalAlignment = VerticalAlignment.Center };
            authorInfo.Children.Add(new TextBlock { Text = m.AuthorDisplayName, Foreground = textMain, FontSize = 14, FontWeight = FontWeights.Bold });
            authorInfo.Children.Add(new TextBlock { Text = "@" + m.AuthorUsername, Foreground = textMuted, FontSize = 11.5 });
            hdr.Children.Add(authorInfo);
            sp.Children.Add(hdr);

            if (!string.IsNullOrWhiteSpace(m.TextContent))
                sp.Children.Add(new TextBlock { Text = m.TextContent, Foreground = textMain, FontSize = 14, TextWrapping = TextWrapping.Wrap, Margin = new Thickness(0, 12, 0, 8) });

            if (!string.IsNullOrWhiteSpace(m.SignedMediaUrl))
            {
                try
                {
                    var img = new Image { MaxHeight = 360, Stretch = Stretch.Uniform, Margin = new Thickness(0, 4, 0, 10), Cursor = Cursors.Hand };
                    img.Source = new BitmapImage(new Uri(m.SignedMediaUrl));
                    img.MouseLeftButtonUp += (_, _) => SpectreDialogs.ShowImageLightbox(this, m.SignedMediaUrl, $"{m.AuthorDisplayName} — {m.TextContent}");
                    sp.Children.Add(img);
                }
                catch { }
            }

            // Actions Bar
            var actions = new WrapPanel { Margin = new Thickness(0, 6, 0, 0) };
            var likeBtn = new Button { Content = m.LikedByMe ? $"Liked ({m.LikeCount})" : $"Like ({m.LikeCount})", Style = (Style)Application.Current.Resources[m.LikedByMe ? "GoldButton" : "GlassButton"], Padding = new Thickness(11, 5, 11, 5), FontSize = 11.5, Margin = new Thickness(0, 0, 8, 6) };
            likeBtn.Click += async (_, _) => { await _cloud.ToggleMomentLikeAsync(m.Id); await RefreshAllDataAsync(); };
            actions.Children.Add(likeBtn);

            if (m.AllowComments)
            {
                var cmtBtn = new Button { Content = $"Comments ({m.CommentCount})", Style = (Style)Application.Current.Resources["GlassButton"], Padding = new Thickness(11, 5, 11, 5), FontSize = 11.5, Margin = new Thickness(0, 0, 8, 6) };
                cmtBtn.Click += async (_, _) => await ShowMomentCommentsDialogAsync(m);
                actions.Children.Add(cmtBtn);
            }

            if (m.AllowReplies && m.AuthorId != _cloud.CurrentUserId)
            {
                var repBtn = new Button { Content = "Reply in Chat", Style = (Style)Application.Current.Resources["GlassButton"], Padding = new Thickness(11, 5, 11, 5), FontSize = 11.5, Margin = new Thickness(0, 0, 8, 6) };
                repBtn.Click += async (_, _) =>
                {
                    var replyText = SpectreDialogs.PromptText(this, $"Reply to {m.AuthorDisplayName}'s Moment", "Your reply will be sent directly to their inbox:");
                    if (string.IsNullOrWhiteSpace(replyText)) return;
                    var conv = await _cloud.StartDirectChatAsync(m.AuthorId);
                    await _cloud.SendTextMessageAsync(conv.Id, $"[Replied to Moment]: {replyText}");
                    ShowStatus("Reply sent to inbox.");
                };
                actions.Children.Add(repBtn);
            }

            if (m.AuthorId == _cloud.CurrentUserId)
            {
                var viewBtn = new Button { Content = $"Viewers ({m.ViewCount})", Style = (Style)Application.Current.Resources["GlassButton"], Padding = new Thickness(11, 5, 11, 5), FontSize = 11.5, Margin = new Thickness(0, 0, 8, 6) };
                viewBtn.Click += async (_, _) =>
                {
                    var eng = await _cloud.FetchMomentEngagementAsync(m.Id);
                    SpectreDialogs.ShowMomentEngagement(this, m, eng);
                };
                actions.Children.Add(viewBtn);
            }

            if (m.AllowDownload && !string.IsNullOrWhiteSpace(m.SignedMediaUrl))
            {
                var dlBtn = new Button { Content = "Download", Style = (Style)Application.Current.Resources["GlassButton"], Padding = new Thickness(11, 5, 11, 5), FontSize = 11.5, Margin = new Thickness(0, 0, 8, 6) };
                dlBtn.Click += async (_, _) =>
                {
                    var dlg = new SaveFileDialog { FileName = $"moment_{m.AuthorUsername}.jpg", Filter = "Images|*.jpg;*.png" };
                    if (dlg.ShowDialog() == true)
                    {
                        await _cloud.DownloadMomentPhotoAsync(m, dlg.FileName);
                        ShowStatus("Moment photo saved.");
                    }
                };
                actions.Children.Add(dlBtn);
            }

            sp.Children.Add(actions);
            card.Child = sp;
            MomentsFeedPanel.Children.Add(card);
        }
    }

    private async Task ShowMomentCommentsDialogAsync(MomentItem m)
    {
        var comments = await _cloud.FetchMomentCommentsAsync(m.Id);
        var win = SpectreDialogs.CreateModalWindow(this, $"Comments — {m.AuthorDisplayName}'s Moment", 500, 520);
        var root = new Grid { Margin = new Thickness(20) };
        root.RowDefinitions.Add(new RowDefinition { Height = GridLength.Auto });
        root.RowDefinitions.Add(new RowDefinition { Height = new GridLength(1, GridUnitType.Star) });
        root.RowDefinitions.Add(new RowDefinition { Height = GridLength.Auto });

        var hdr = new TextBlock { Text = $"Comments ({comments.Count})", Foreground = (Brush)Application.Current.Resources["GoldBrush"], FontSize = 16, FontWeight = FontWeights.Bold, Margin = new Thickness(0, 0, 0, 10) };
        Grid.SetRow(hdr, 0);
        root.Children.Add(hdr);

        var listSp = new StackPanel();
        void PopulateComments(List<MomentCommentItem> list)
        {
            listSp.Children.Clear();
            hdr.Text = $"Comments ({list.Count})";
            if (list.Count == 0)
            {
                listSp.Children.Add(new TextBlock { Text = "No comments yet. Start the conversation below.", Foreground = (Brush)Application.Current.Resources["TextMuted"], FontSize = 12.5 });
                return;
            }
            foreach (var c in list)
            {
                var card = new Border { Background = (Brush)Application.Current.Resources["BgCard"], BorderBrush = (Brush)Application.Current.Resources["BorderBrush"], BorderThickness = new Thickness(1), CornerRadius = new CornerRadius(10), Padding = new Thickness(12, 9, 12, 9), Margin = new Thickness(0, 0, 0, 8) };
                var sp = new StackPanel();
                sp.Children.Add(new TextBlock { Text = $"{c.AuthorDisplayName} (@{c.AuthorUsername})" + (c.IsHiddenFromPublic ? "  [HIDDEN]" : ""), Foreground = (Brush)Application.Current.Resources["GoldBrush"], FontSize = 11.5, FontWeight = FontWeights.Bold });
                sp.Children.Add(new TextBlock { Text = c.Body, Foreground = (Brush)Application.Current.Resources["TextMain"], FontSize = 13, TextWrapping = TextWrapping.Wrap, Margin = new Thickness(0, 3, 0, 6) });
                var row = new StackPanel { Orientation = Orientation.Horizontal };
                var lBtn = new Button { Content = c.LikedByMe ? $"Liked ({c.LikeCount})" : $"Like ({c.LikeCount})", Style = (Style)Application.Current.Resources["GlassButton"], Padding = new Thickness(8, 3, 8, 3), FontSize = 11, Margin = new Thickness(0, 0, 6, 0) };
                lBtn.Click += async (_, _) => { await _cloud.ToggleCommentLikeAsync(c.Id); PopulateComments(await _cloud.FetchMomentCommentsAsync(m.Id)); };
                row.Children.Add(lBtn);

                if (m.AuthorId == _cloud.CurrentUserId)
                {
                    var hBtn = new Button { Content = c.IsHiddenFromPublic ? "Unhide" : "Hide", Style = (Style)Application.Current.Resources["GlassButton"], Padding = new Thickness(8, 3, 8, 3), FontSize = 11, Margin = new Thickness(0, 0, 6, 0) };
                    hBtn.Click += async (_, _) => { await _cloud.ToggleCommentHiddenAsync(c.Id); PopulateComments(await _cloud.FetchMomentCommentsAsync(m.Id)); };
                    row.Children.Add(hBtn);
                }
                if (c.AuthorId == _cloud.CurrentUserId || m.AuthorId == _cloud.CurrentUserId)
                {
                    var dBtn = new Button { Content = "Delete", Style = (Style)Application.Current.Resources["DangerButton"], Padding = new Thickness(8, 3, 8, 3), FontSize = 11 };
                    dBtn.Click += async (_, _) => { await _cloud.DeleteMomentCommentAsync(c.Id); PopulateComments(await _cloud.FetchMomentCommentsAsync(m.Id)); };
                    row.Children.Add(dBtn);
                }
                sp.Children.Add(row);
                card.Child = sp;
                listSp.Children.Add(card);
            }
        }
        PopulateComments(comments);

        var sv = new ScrollViewer { Content = listSp, VerticalScrollBarVisibility = ScrollBarVisibility.Auto };
        Grid.SetRow(sv, 1);
        root.Children.Add(sv);

        var addRow = new DockPanel { Margin = new Thickness(0, 12, 0, 0) };
        var box = new TextBox { Style = (Style)Application.Current.Resources["SpectreInput"] };
        var send = new Button { Content = "Post", Style = (Style)Application.Current.Resources["GoldButton"], Margin = new Thickness(8, 0, 0, 0) };
        send.Click += async (_, _) =>
        {
            if (string.IsNullOrWhiteSpace(box.Text)) return;
            await _cloud.AddMomentCommentAsync(m.Id, box.Text);
            box.Clear();
            PopulateComments(await _cloud.FetchMomentCommentsAsync(m.Id));
            await RefreshAllDataAsync();
        };
        DockPanel.SetDock(send, Dock.Right);
        addRow.Children.Add(send);
        addRow.Children.Add(box);
        Grid.SetRow(addRow, 2);
        root.Children.Add(addRow);

        win.Content = root;
        win.ShowDialog();
    }

    // ─────────────────────────── SUPPORT CHAT ───────────────────────────

    private void RenderSupportMessages()
    {
        SupportMessagesPanel.Children.Clear();
        var textMain = (Brush)Application.Current.Resources["TextMain"];
        var textMuted = (Brush)Application.Current.Resources["TextMuted"];
        var gold = (Brush)Application.Current.Resources["GoldBrush"];
        var cardBg = (Brush)Application.Current.Resources["BgCard"];

        if (_supportMessages.Count == 0)
        {
            SupportMessagesPanel.Children.Add(new TextBlock { Text = "Send a message below to contact the Spectre Admin support team directly.", Foreground = textMuted, FontSize = 13 });
            return;
        }
        foreach (var s in _supportMessages)
        {
            var isUser = s.SenderRole == "user";
            var b = new Border
            {
                MaxWidth = 520,
                HorizontalAlignment = isUser ? HorizontalAlignment.Right : HorizontalAlignment.Left,
                Background = isUser ? new SolidColorBrush(Color.FromArgb(44, 245, 176, 39)) : cardBg,
                BorderBrush = isUser ? gold : (Brush)Application.Current.Resources["BorderBrush"],
                BorderThickness = new Thickness(1),
                CornerRadius = new CornerRadius(14),
                Padding = new Thickness(14, 9, 14, 9),
                Margin = new Thickness(0, 0, 0, 10)
            };
            var sp = new StackPanel();
            sp.Children.Add(new TextBlock { Text = isUser ? "You" : "Spectre Admin Support", Foreground = gold, FontSize = 10.5, FontWeight = FontWeights.Bold });
            sp.Children.Add(new TextBlock { Text = s.Body, Foreground = textMain, FontSize = 13.5, TextWrapping = TextWrapping.Wrap, Margin = new Thickness(0, 3, 0, 2) });
            sp.Children.Add(new TextBlock { Text = FormatRelativeTime(s.CreatedAt), Foreground = textMuted, FontSize = 10, HorizontalAlignment = HorizontalAlignment.Right });
            b.Child = sp;
            SupportMessagesPanel.Children.Add(b);
        }
        SupportScroll.ScrollToEnd();
    }

    private void SupportInputBox_KeyDown(object sender, KeyEventArgs e)
    {
        if (e.Key == Key.Enter) SendSupportBtn_Click(sender, e);
    }

    private async void SendSupportBtn_Click(object sender, RoutedEventArgs e)
    {
        var txt = SupportInputBox.Text.Trim();
        if (string.IsNullOrWhiteSpace(txt)) return;
        SupportInputBox.Clear();
        try
        {
            await _cloud.SendSupportMessageAsync(txt);
            _supportMessages = await _cloud.FetchSupportMessagesAsync();
            RenderSupportMessages();
        }
        catch (Exception ex) { MessageBox.Show(ex.Message, "Spectre Support"); }
    }

    // ─────────────────────────── VISUAL & FORMAT HELPERS ───────────────────────────

    private static BitmapImage? GetCachedImage(string url, int decodeWidth = 96)
    {
        var key = $"{url}|{decodeWidth}";
        if (ImageCache.TryGetValue(key, out var existing)) return existing;
        try
        {
            var bmp = new BitmapImage();
            bmp.BeginInit();
            bmp.UriSource = new Uri(url, UriKind.Absolute);
            bmp.DecodePixelWidth = decodeWidth;
            bmp.CacheOption = BitmapCacheOption.OnLoad;
            bmp.CreateOptions = BitmapCreateOptions.IgnoreColorProfile;
            bmp.EndInit();
            ImageCache[key] = bmp;
            return bmp;
        }
        catch { return null; }
    }

    private static Border BuildAvatarCircle(string? url, string fallbackLabel, double size)
    {
        var circle = new Border
        {
            Width = size,
            Height = size,
            CornerRadius = new CornerRadius(size / 2),
            Background = new SolidColorBrush(Color.FromArgb(42, 245, 176, 39)),
            BorderBrush = (Brush)Application.Current.Resources["GoldBrush"],
            BorderThickness = new Thickness(1.2),
            ClipToBounds = true
        };
        if (!string.IsNullOrWhiteSpace(url))
        {
            var bmp = GetCachedImage(url, (int)Math.Max(64, size * 2));
            if (bmp != null)
            {
                circle.Child = new Image { Source = bmp, Stretch = Stretch.UniformToFill };
                return circle;
            }
        }
        var ch = string.IsNullOrWhiteSpace(fallbackLabel) ? "S" : fallbackLabel.Trim()[0].ToString().ToUpperInvariant();
        circle.Child = new TextBlock
        {
            Text = ch,
            Foreground = (Brush)Application.Current.Resources["GoldBrush"],
            FontSize = size * 0.42,
            FontWeight = FontWeights.Bold,
            HorizontalAlignment = HorizontalAlignment.Center,
            VerticalAlignment = VerticalAlignment.Center
        };
        return circle;
    }

    private static string FormatRelativeTime(string? iso)
    {
        if (string.IsNullOrWhiteSpace(iso) || !DateTimeOffset.TryParse(iso, out var dt)) return "";
        var diff = DateTimeOffset.UtcNow - dt.ToUniversalTime();
        if (diff.TotalSeconds < 60) return "just now";
        if (diff.TotalMinutes < 60) return $"{(int)diff.TotalMinutes}m ago";
        if (diff.TotalHours < 24) return $"{(int)diff.TotalHours}h ago";
        if (diff.TotalDays < 7) return $"{(int)diff.TotalDays}d ago";
        return dt.ToLocalTime().ToString("MMM d");
    }

    private static string FormatClock(string? iso) =>
        DateTimeOffset.TryParse(iso, out var dt) ? dt.ToLocalTime().ToString("HH:mm") : "";

    private static string FormatDuration(int secs) => secs switch
    {
        < 3600 => $"{secs / 60}m",
        < 86400 => $"{secs / 3600}h",
        _ => $"{secs / 86400}d"
    };

    private static string FormatBytes(long bytes)
    {
        if (bytes < 1024) return $"{bytes} B";
        if (bytes < 1024 * 1024) return $"{bytes / 1024.0:F1} KB";
        return $"{bytes / (1024.0 * 1024.0):F2} MB";
    }
}
