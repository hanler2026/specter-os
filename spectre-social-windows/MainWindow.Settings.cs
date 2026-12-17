using System.Diagnostics;
using System.IO;
using System.Windows;
using System.Windows.Controls;
using System.Windows.Media;
using Microsoft.Win32;
using SpectreSocial.Services;

namespace SpectreSocial;

public partial class MainWindow
{
    private static readonly (string Key, string Label)[] SettingsNavItems =
    {
        ("profile", "Profile & Identity"),
        ("account", "Account & Security"),
        ("privacy", "Privacy & Safety"),
        ("chats", "Chats & Organization"),
        ("appearance", "Appearance & Themes"),
        ("notifications", "Notifications & Audio"),
        ("storage", "Storage & Media Vault"),
        ("updates", "App Updates"),
        ("help", "Help & Feedback"),
        ("about", "About Spectre Social")
    };

    private void RenderSettingsSidebar()
    {
        SettingsNavPanel.Children.Clear();
        var gold = (Brush)Application.Current.Resources["GoldBrush"];
        var muted = (Brush)Application.Current.Resources["TextMuted"];
        var dim = (Brush)Application.Current.Resources["GoldDimBrush"];

        SettingsNavPanel.Children.Add(new TextBlock
        {
            Text = "SPECTRE SETTINGS",
            Foreground = gold,
            FontSize = 11.5,
            FontWeight = FontWeights.Bold,
            Margin = new Thickness(12, 4, 12, 12)
        });

        foreach (var (key, label) in SettingsNavItems)
        {
            var isSel = _activeSettingsPage == key;
            var btn = new Button
            {
                Content = label,
                Style = (Style)Application.Current.Resources["SettingsNavButton"],
                Background = isSel ? dim : Brushes.Transparent,
                Foreground = isSel ? gold : muted
            };
            btn.Click += (_, _) =>
            {
                _activeSettingsPage = key;
                RenderSettingsSidebar();
                RenderSettingsPage();
            };
            SettingsNavPanel.Children.Add(btn);
        }

        SettingsNavPanel.Children.Add(new Separator { Margin = new Thickness(8, 14, 8, 14), Background = (Brush)Application.Current.Resources["BorderBrush"] });
        var signOut = new Button { Content = "Sign Out", Style = (Style)Application.Current.Resources["DangerButton"], HorizontalAlignment = HorizontalAlignment.Stretch };
        signOut.Click += SignOutBtn_Click;
        SettingsNavPanel.Children.Add(signOut);
    }

    private void RenderSettingsPage()
    {
        SettingsContentPanel.Children.Clear();
        if (_me == null) return;

        switch (_activeSettingsPage)
        {
            case "profile": BuildProfileSettingsPage(); break;
            case "account": BuildAccountSettingsPage(); break;
            case "privacy": BuildPrivacySettingsPage(); break;
            case "chats": BuildChatsSettingsPage(); break;
            case "appearance": BuildAppearanceSettingsPage(); break;
            case "notifications": BuildNotificationsSettingsPage(); break;
            case "storage": BuildStorageSettingsPage(); break;
            case "updates": BuildUpdatesSettingsPage(); break;
            case "help": BuildHelpSettingsPage(); break;
            case "about": BuildAboutSettingsPage(); break;
        }
    }

    private Border MakeSettingsCard(string title, string? subtitle = null)
    {
        var card = new Border
        {
            Background = (Brush)Application.Current.Resources["BgCard"],
            BorderBrush = (Brush)Application.Current.Resources["BorderBrush"],
            BorderThickness = new Thickness(1),
            CornerRadius = new CornerRadius(14),
            Padding = new Thickness(20),
            Margin = new Thickness(0, 0, 0, 16)
        };
        var sp = new StackPanel();
        sp.Children.Add(new TextBlock { Text = title, Foreground = (Brush)Application.Current.Resources["GoldBrush"], FontSize = 14, FontWeight = FontWeights.Bold });
        if (!string.IsNullOrWhiteSpace(subtitle))
            sp.Children.Add(new TextBlock { Text = subtitle, Foreground = (Brush)Application.Current.Resources["TextMuted"], FontSize = 12, TextWrapping = TextWrapping.Wrap, Margin = new Thickness(0, 3, 0, 12) });
        else
            sp.Children.Add(new Border { Height = 10 });
        card.Child = sp;
        return card;
    }

    private void AddPageHeader(string title, string subtitle)
    {
        SettingsContentPanel.Children.Add(new TextBlock { Text = title, Foreground = (Brush)Application.Current.Resources["TextMain"], FontSize = 22, FontWeight = FontWeights.Bold });
        SettingsContentPanel.Children.Add(new TextBlock { Text = subtitle, Foreground = (Brush)Application.Current.Resources["TextMuted"], FontSize = 12.5, Margin = new Thickness(0, 3, 0, 18) });
    }

    // ─────────────────────────── 1. PROFILE & IDENTITY ───────────────────────────

    private void BuildProfileSettingsPage()
    {
        AddPageHeader("Profile & Spectre Identity", "Manage how connections see you across Windows and Mobile.");
        var textMain = (Brush)Application.Current.Resources["TextMain"];
        var textMuted = (Brush)Application.Current.Resources["TextMuted"];
        var gold = (Brush)Application.Current.Resources["GoldBrush"];

        // Identity Banner Card
        var idCard = MakeSettingsCard("Spectre Identity Card");
        var idSp = (StackPanel)idCard.Child;
        var row = new DockPanel();
        var av = BuildAvatarCircle(_me!.AvatarUrl, _me.DisplayName, 68);
        av.Margin = new Thickness(0, 0, 16, 0);
        DockPanel.SetDock(av, Dock.Left);
        row.Children.Add(av);

        var uploadBtn = new Button { Content = "Change Photo", Style = (Style)Application.Current.Resources["GlassButton"], VerticalAlignment = VerticalAlignment.Center };
        uploadBtn.Click += async (_, _) =>
        {
            var dlg = new OpenFileDialog { Filter = "Images|*.png;*.jpg;*.jpeg" };
            if (dlg.ShowDialog() != true) return;
            try
            {
                ShowStatus("Uploading profile photo...");
                await _cloud.UploadAvatarAsync(dlg.FileName);
                _me = await _cloud.FetchMyProfileAsync();
                RenderSettingsPage();
                ShowStatus("Profile photo updated.");
            }
            catch (Exception ex) { MessageBox.Show(ex.Message, "Spectre Profile"); }
        };
        DockPanel.SetDock(uploadBtn, Dock.Right);
        row.Children.Add(uploadBtn);

        var meta = new StackPanel { VerticalAlignment = VerticalAlignment.Center };
        meta.Children.Add(new TextBlock { Text = _me.DisplayName, Foreground = textMain, FontSize = 18, FontWeight = FontWeights.Bold });
        meta.Children.Add(new TextBlock { Text = $"@{_me.Username}  |  {_cloud.CurrentUserEmail}", Foreground = gold, FontSize = 12.5, Margin = new Thickness(0, 2, 0, 4) });
        meta.Children.Add(new TextBlock { Text = $"Connections: {_connections.Count}   |   Active Chats: {_conversations.Count}   |   Moments: {_moments.Count(m => m.AuthorId == _me.Id)}", Foreground = textMuted, FontSize = 11.5 });
        row.Children.Add(meta);
        idSp.Children.Add(row);
        SettingsContentPanel.Children.Add(idCard);

        // Edit Details Card
        var editCard = MakeSettingsCard("Public Details");
        var esp = (StackPanel)editCard.Child;
        esp.Children.Add(new TextBlock { Text = "DISPLAY NAME", Foreground = textMuted, FontSize = 10.5, FontWeight = FontWeights.Bold, Margin = new Thickness(0, 0, 0, 4) });
        var dispBox = new TextBox { Text = _me.DisplayName, Style = (Style)Application.Current.Resources["SpectreInput"], Margin = new Thickness(0, 0, 0, 10) };
        esp.Children.Add(dispBox);

        esp.Children.Add(new TextBlock { Text = "ABOUT / BIO", Foreground = textMuted, FontSize = 10.5, FontWeight = FontWeights.Bold, Margin = new Thickness(0, 0, 0, 4) });
        var aboutBox = new TextBox { Text = _me.About, Style = (Style)Application.Current.Resources["SpectreInput"], Margin = new Thickness(0, 0, 0, 10) };
        esp.Children.Add(aboutBox);

        esp.Children.Add(new TextBlock { Text = "PHONE NUMBER (OPTIONAL)", Foreground = textMuted, FontSize = 10.5, FontWeight = FontWeights.Bold, Margin = new Thickness(0, 0, 0, 4) });
        var phoneBox = new TextBox { Text = _me.PhoneNumber, Style = (Style)Application.Current.Resources["SpectreInput"], Margin = new Thickness(0, 0, 0, 12) };
        esp.Children.Add(phoneBox);

        var saveBtn = new Button { Content = "Save Profile Changes", Style = (Style)Application.Current.Resources["GoldButton"], HorizontalAlignment = HorizontalAlignment.Left };
        saveBtn.Click += async (_, _) =>
        {
            try
            {
                await _cloud.UpdateProfileAsync(dispBox.Text, aboutBox.Text, phoneBox.Text);
                _me = await _cloud.FetchMyProfileAsync();
                ShowStatus("Profile saved.");
                RenderSettingsPage();
            }
            catch (Exception ex) { MessageBox.Show(ex.Message, "Spectre Profile"); }
        };
        esp.Children.Add(saveBtn);
        SettingsContentPanel.Children.Add(editCard);

        // Username 14-day cooldown Card
        var userCard = MakeSettingsCard("Change @username", "Usernames are unique, lowercase only (. or _ allowed), and locked for 14 days after each change.");
        var usp = (StackPanel)userCard.Child;
        var uBox = new TextBox { Text = _me.Username, Style = (Style)Application.Current.Resources["SpectreInput"], Margin = new Thickness(0, 0, 0, 10) };
        usp.Children.Add(uBox);
        var uBtn = new Button { Content = "Update Username", Style = (Style)Application.Current.Resources["GlassButton"], HorizontalAlignment = HorizontalAlignment.Left };
        uBtn.Click += async (_, _) =>
        {
            try
            {
                var updated = await _cloud.ChangeUsernameAsync(uBox.Text);
                _me = await _cloud.FetchMyProfileAsync();
                TitleSubText.Text = $"  |  @{_me.Username}  |  WINDOWS NATIVE v{SpectreWindowsUpdater.CurrentVersion}";
                ShowStatus($"Username changed to @{updated}.");
                RenderSettingsPage();
            }
            catch (Exception ex) { MessageBox.Show(ex.Message, "Username Rule"); }
        };
        usp.Children.Add(uBtn);
        SettingsContentPanel.Children.Add(userCard);
    }

    // ─────────────────────────── 2. ACCOUNT & SECURITY ───────────────────────────

    private void BuildAccountSettingsPage()
    {
        AddPageHeader("Account & Security", "Verified password updates, admin-gated email changes, dormancy, and deletion.");
        var textMuted = (Brush)Application.Current.Resources["TextMuted"];

        // Change Password
        var pwCard = MakeSettingsCard("Change Password", "Your current password must be verified before setting a new password.");
        var psp = (StackPanel)pwCard.Child;
        psp.Children.Add(new TextBlock { Text = "CURRENT PASSWORD", Foreground = textMuted, FontSize = 10.5, FontWeight = FontWeights.Bold, Margin = new Thickness(0, 0, 0, 4) });
        var oldPw = new PasswordBox { Style = (Style)Application.Current.Resources["SpectrePassword"], Margin = new Thickness(0, 0, 0, 10) };
        psp.Children.Add(oldPw);
        psp.Children.Add(new TextBlock { Text = "NEW PASSWORD (min 6 chars)", Foreground = textMuted, FontSize = 10.5, FontWeight = FontWeights.Bold, Margin = new Thickness(0, 0, 0, 4) });
        var newPw = new PasswordBox { Style = (Style)Application.Current.Resources["SpectrePassword"], Margin = new Thickness(0, 0, 0, 12) };
        psp.Children.Add(newPw);
        var pwBtn = new Button { Content = "Verify & Update Password", Style = (Style)Application.Current.Resources["GoldButton"], HorizontalAlignment = HorizontalAlignment.Left };
        pwBtn.Click += async (_, _) =>
        {
            if (newPw.Password.Length < 6) { MessageBox.Show("New password must be at least 6 characters.", "Security"); return; }
            try
            {
                await _cloud.UpdatePasswordVerifiedAsync(oldPw.Password, newPw.Password);
                oldPw.Clear(); newPw.Clear();
                ShowStatus("Password updated securely.");
            }
            catch (Exception ex) { MessageBox.Show(ex.Message, "Security"); }
        };
        psp.Children.Add(pwBtn);
        SettingsContentPanel.Children.Add(pwCard);

        // Email Change Request (Admin-Gated)
        var emCard = MakeSettingsCard("Request Email Change", $"Current email: {_cloud.CurrentUserEmail}. Requests are reviewed by a Spectre Admin to prevent account hijacking.");
        var esp = (StackPanel)emCard.Child;
        esp.Children.Add(new TextBlock { Text = "CURRENT PASSWORD", Foreground = textMuted, FontSize = 10.5, FontWeight = FontWeights.Bold, Margin = new Thickness(0, 0, 0, 4) });
        var emPw = new PasswordBox { Style = (Style)Application.Current.Resources["SpectrePassword"], Margin = new Thickness(0, 0, 0, 10) };
        esp.Children.Add(emPw);
        esp.Children.Add(new TextBlock { Text = "NEW EMAIL ADDRESS", Foreground = textMuted, FontSize = 10.5, FontWeight = FontWeights.Bold, Margin = new Thickness(0, 0, 0, 4) });
        var newEm = new TextBox { Style = (Style)Application.Current.Resources["SpectreInput"], Margin = new Thickness(0, 0, 0, 12) };
        esp.Children.Add(newEm);
        var emBtn = new Button { Content = "Submit Email Change Request", Style = (Style)Application.Current.Resources["GlassButton"], HorizontalAlignment = HorizontalAlignment.Left };
        emBtn.Click += async (_, _) =>
        {
            try
            {
                await _cloud.RequestEmailChangeVerifiedAsync(emPw.Password, newEm.Text);
                emPw.Clear(); newEm.Clear();
                ShowStatus("Email change request submitted for Admin approval.");
            }
            catch (Exception ex) { MessageBox.Show(ex.Message, "Email Change"); }
        };
        esp.Children.Add(emBtn);
        SettingsContentPanel.Children.Add(emCard);

        // Dormant Mode & Account Deletion Guide
        var lifeCard = MakeSettingsCard("Account Dormancy & Permanent Deletion",
            "Dormant Mode temporarily hides your profile and presence from everyone; you can reactivate anytime after a 1-hour security cooldown. Permanent Deletion permanently erases your Spectre ID, messages, and Moments.");
        var lsp = (StackPanel)lifeCard.Child;
        var row = new StackPanel { Orientation = Orientation.Horizontal };
        var dormBtn = new Button { Content = "Set Account Dormant", Style = (Style)Application.Current.Resources["GlassButton"], Margin = new Thickness(0, 0, 10, 0) };
        dormBtn.Click += async (_, _) =>
        {
            if (MessageBox.Show("Put your account into Dormant Mode? You will disappear from Spectre Social until you sign back in and reactivate.", "Dormant Mode", MessageBoxButton.YesNo) != MessageBoxResult.Yes) return;
            await _cloud.SetAccountDormantAsync();
            _me = await _cloud.FetchMyProfileAsync();
            EnterAuthenticatedShell();
        };
        var delBtn = new Button { Content = "Request Permanent Deletion", Style = (Style)Application.Current.Resources["DangerButton"] };
        delBtn.Click += async (_, _) =>
        {
            var reason = SpectreDialogs.PromptText(this, "Permanent Account Deletion", "WARNING: You will lose all chats, Moments, and your @username permanently. Enter a reason to confirm:");
            if (string.IsNullOrWhiteSpace(reason)) return;
            await _cloud.RequestAccountDeletionAsync(reason);
            ShowStatus("Account deletion request submitted.");
        };
        row.Children.Add(dormBtn);
        row.Children.Add(delBtn);
        lsp.Children.Add(row);
        SettingsContentPanel.Children.Add(lifeCard);
    }

    // ─────────────────────────── 3. PRIVACY & SAFETY ───────────────────────────

    private void BuildPrivacySettingsPage()
    {
        AddPageHeader("Privacy & Safety", "Independently control every visibility signal, manage Chat Lock PIN, and review blocked users.");
        var textMain = (Brush)Application.Current.Resources["TextMain"];
        var textMuted = (Brush)Application.Current.Resources["TextMuted"];

        // 4 Independent Granular Privacy Switches
        var pCard = MakeSettingsCard("Granular Visibility Controls", "Each privacy setting is completely independent — turn off one without affecting the others.");
        var psp = (StackPanel)pCard.Child;
        var cbOnline = new CheckBox { Content = "Show Online / Activity Status", IsChecked = _me!.ShowOnlineStatus, Foreground = textMain, FontSize = 13, Margin = new Thickness(0, 4, 0, 8) };
        var cbLastSeen = new CheckBox { Content = "Show Last Seen Timestamp", IsChecked = _me.ShowLastSeen, Foreground = textMain, FontSize = 13, Margin = new Thickness(0, 4, 0, 8) };
        var cbReceipts = new CheckBox { Content = "Send Chat Read Receipts", IsChecked = _me.ShowChatReadReceipts, Foreground = textMain, FontSize = 13, Margin = new Thickness(0, 4, 0, 8) };
        var cbMoments = new CheckBox { Content = "Show My Views on Moments", IsChecked = _me.ShowMomentViews, Foreground = textMain, FontSize = 13, Margin = new Thickness(0, 4, 0, 14) };
        psp.Children.Add(cbOnline);
        psp.Children.Add(cbLastSeen);
        psp.Children.Add(cbReceipts);
        psp.Children.Add(cbMoments);

        var savePriv = new Button { Content = "Save Privacy Settings", Style = (Style)Application.Current.Resources["GoldButton"], HorizontalAlignment = HorizontalAlignment.Left };
        savePriv.Click += async (_, _) =>
        {
            try
            {
                await _cloud.UpdateGranularPrivacyAsync(cbOnline.IsChecked == true, cbLastSeen.IsChecked == true, cbReceipts.IsChecked == true, cbMoments.IsChecked == true);
                _me = await _cloud.FetchMyProfileAsync();
                ShowStatus("Privacy preferences saved.");
            }
            catch (Exception ex) { MessageBox.Show(ex.Message, "Privacy"); }
        };
        psp.Children.Add(savePriv);
        SettingsContentPanel.Children.Add(pCard);

        // Chat Lock PIN
        var pinCard = MakeSettingsCard("Chat Lock PIN", _cloud.HasChatLockPin ? "A Chat Lock PIN is active on this PC. If you ever forget it, you can recover it with your Spectre account password." : "Set a 4+ digit PIN to protect private chats on this computer.");
        var pinSp = (StackPanel)pinCard.Child;
        var pinBtn = new Button { Content = _cloud.HasChatLockPin ? "Change Chat Lock PIN" : "Set Chat Lock PIN", Style = (Style)Application.Current.Resources["GlassButton"], HorizontalAlignment = HorizontalAlignment.Left };
        pinBtn.Click += (_, _) =>
        {
            var (pin, _) = SpectreDialogs.PromptChatPin(this, "Set Chat Lock PIN", "Enter a new 4+ digit numeric PIN:");
            if (!string.IsNullOrWhiteSpace(pin))
            {
                _cloud.SetChatLockPin(pin);
                ShowStatus("Chat Lock PIN updated.");
                RenderSettingsPage();
            }
        };
        pinSp.Children.Add(pinBtn);
        SettingsContentPanel.Children.Add(pinCard);

        // Blocked Users
        var blkCard = MakeSettingsCard($"Blocked Users ({_blockedUsers.Count})", "Blocked accounts cannot message you, view your Moments, or see your online status.");
        var bsp = (StackPanel)blkCard.Child;
        if (_blockedUsers.Count == 0)
        {
            bsp.Children.Add(new TextBlock { Text = "You have not blocked anyone.", Foreground = textMuted, FontSize = 12.5 });
        }
        else
        {
            foreach (var u in _blockedUsers)
            {
                var row = new DockPanel { Margin = new Thickness(0, 4, 0, 6) };
                var unblk = new Button { Content = "Unblock", Style = (Style)Application.Current.Resources["GlassButton"], Padding = new Thickness(10, 4, 10, 4), FontSize = 11.5 };
                unblk.Click += async (_, _) => { await _cloud.UnblockUserAsync(u.Id); await RefreshAllDataAsync(); RenderSettingsPage(); ShowStatus($"Unblocked @{u.Username}."); };
                DockPanel.SetDock(unblk, Dock.Right);
                row.Children.Add(unblk);
                row.Children.Add(new TextBlock { Text = $"{u.DisplayName} (@{u.Username})", Foreground = textMain, FontSize = 13, VerticalAlignment = VerticalAlignment.Center });
                bsp.Children.Add(row);
            }
        }
        SettingsContentPanel.Children.Add(blkCard);
    }

    // ─────────────────────────── 4. CHATS & ORGANIZATION ───────────────────────────

    private void BuildChatsSettingsPage()
    {
        AddPageHeader("Chats & Organization", "Manage archived threads, locked conversations, and global disappearing message defaults.");
        var textMain = (Brush)Application.Current.Resources["TextMain"];
        var textMuted = (Brush)Application.Current.Resources["TextMuted"];

        // Default Disappearing Timer
        var timerCard = MakeSettingsCard("Default Disappearing Message Timer", "Automatically set an expiry timer on new messages you send.");
        var tsp = (StackPanel)timerCard.Child;
        var row = new WrapPanel();
        foreach (var (lbl, secs) in new[] { ("Off", 0), ("5 Minutes", 300), ("1 Hour", 3600), ("24 Hours", 86400), ("7 Days", 604800) })
        {
            var sel = _cloud.Prefs.DefaultDisappearingSeconds == secs;
            var b = new Button { Content = lbl, Style = (Style)Application.Current.Resources[sel ? "GoldButton" : "GlassButton"], Margin = new Thickness(0, 0, 8, 8) };
            b.Click += (_, _) => { _cloud.Prefs.DefaultDisappearingSeconds = secs; _cloud.SavePrefs(); RenderSettingsPage(); ShowStatus($"Default timer set to {lbl}."); };
            row.Children.Add(b);
        }
        tsp.Children.Add(row);
        SettingsContentPanel.Children.Add(timerCard);

        // Archived Chats
        var archived = _conversations.Where(c => c.IsArchived).ToList();
        var archCard = MakeSettingsCard($"Archived Chats ({archived.Count})");
        var asp = (StackPanel)archCard.Child;
        if (archived.Count == 0)
            asp.Children.Add(new TextBlock { Text = "No archived conversations.", Foreground = textMuted, FontSize = 12.5 });
        else
        {
            foreach (var c in archived)
            {
                var r = new DockPanel { Margin = new Thickness(0, 4, 0, 6) };
                var un = new Button { Content = "Unarchive", Style = (Style)Application.Current.Resources["GlassButton"], Padding = new Thickness(10, 4, 10, 4), FontSize = 11.5 };
                un.Click += async (_, _) => { await _cloud.SetArchivedAsync(c.Id, false); await RefreshAllDataAsync(); RenderSettingsPage(); };
                DockPanel.SetDock(un, Dock.Right);
                r.Children.Add(un);
                r.Children.Add(new TextBlock { Text = c.Title, Foreground = textMain, FontSize = 13, VerticalAlignment = VerticalAlignment.Center });
                asp.Children.Add(r);
            }
        }
        SettingsContentPanel.Children.Add(archCard);
    }

    // ─────────────────────────── 5. APPEARANCE & THEMES ───────────────────────────

    private void BuildAppearanceSettingsPage()
    {
        AddPageHeader("Appearance & Personalization", "Switch between Obsidian Dark and Ivory Light, customize chat wallpapers, and tune layout density.");
        var textMain = (Brush)Application.Current.Resources["TextMain"];

        var modeCard = MakeSettingsCard("App Theme Mode");
        var msp = (StackPanel)modeCard.Child;
        var mRow = new StackPanel { Orientation = Orientation.Horizontal };
        var darkBtn = new Button { Content = "Obsidian Dark", Style = (Style)Application.Current.Resources[!_cloud.Prefs.LightTheme ? "GoldButton" : "GlassButton"], Margin = new Thickness(0, 0, 10, 0) };
        darkBtn.Click += (_, _) => { _cloud.Prefs.LightTheme = false; _cloud.SavePrefs(); ApplyTheme(false); RenderSettingsPage(); };
        var lightBtn = new Button { Content = "Ivory Light", Style = (Style)Application.Current.Resources[_cloud.Prefs.LightTheme ? "GoldButton" : "GlassButton"] };
        lightBtn.Click += (_, _) => { _cloud.Prefs.LightTheme = true; _cloud.SavePrefs(); ApplyTheme(true); RenderSettingsPage(); };
        mRow.Children.Add(darkBtn);
        mRow.Children.Add(lightBtn);
        msp.Children.Add(mRow);
        SettingsContentPanel.Children.Add(modeCard);

        var wallCard = MakeSettingsCard("Global Chat Wallpaper Theme", "Applied to all chats unless overridden individually in Chat Info.");
        var wsp = (StackPanel)wallCard.Child;
        var wWrap = new WrapPanel();
        foreach (var (key, lbl) in new[] { ("obsidian", "Obsidian Pure"), ("midnight_gold", "Midnight Gold"), ("royal_emerald", "Royal Emerald"), ("deep_crimson", "Deep Crimson"), ("arctic_glass", "Arctic Glass") })
        {
            var sel = _cloud.Prefs.GlobalChatTheme == key;
            var b = new Button { Content = lbl, Style = (Style)Application.Current.Resources[sel ? "GoldButton" : "GlassButton"], Margin = new Thickness(0, 0, 8, 8) };
            b.Click += (_, _) => { _cloud.Prefs.GlobalChatTheme = key; _cloud.SavePrefs(); RenderSettingsPage(); ShowStatus($"Global chat theme set to {lbl}."); };
            wWrap.Children.Add(b);
        }
        wsp.Children.Add(wWrap);
        SettingsContentPanel.Children.Add(wallCard);

        var densCard = MakeSettingsCard("Message Density");
        var dsp = (StackPanel)densCard.Child;
        var cbCompact = new CheckBox { Content = "Use Compact Message Bubbles (fit more messages on screen)", IsChecked = _cloud.Prefs.CompactDensity, Foreground = textMain, FontSize = 13 };
        cbCompact.Click += (_, _) => { _cloud.Prefs.CompactDensity = cbCompact.IsChecked == true; _cloud.SavePrefs(); ShowStatus("Density preference updated."); };
        dsp.Children.Add(cbCompact);
        SettingsContentPanel.Children.Add(densCard);
    }

    // ─────────────────────────── 6. NOTIFICATIONS & AUDIO ───────────────────────────

    private void BuildNotificationsSettingsPage()
    {
        AddPageHeader("Notifications & Audio", "Configure sound chimes and desktop alerts for messages, Moments, and connection requests.");
        var textMain = (Brush)Application.Current.Resources["TextMain"];

        var card = MakeSettingsCard("Alert Preferences");
        var sp = (StackPanel)card.Child;

        void AddToggle(string text, bool initial, Action<bool> onChanged)
        {
            var cb = new CheckBox { Content = text, IsChecked = initial, Foreground = textMain, FontSize = 13, Margin = new Thickness(0, 4, 0, 10) };
            cb.Click += (_, _) => { onChanged(cb.IsChecked == true); _cloud.SavePrefs(); };
            sp.Children.Add(cb);
        }

        AddToggle("Play Windows chime when new messages arrive", _cloud.Prefs.SoundEffects, v => _cloud.Prefs.SoundEffects = v);
        AddToggle("Show desktop alerts for incoming messages", _cloud.Prefs.DesktopAlerts, v => _cloud.Prefs.DesktopAlerts = v);
        AddToggle("Notify on Moment likes, comments, and replies", _cloud.Prefs.MomentAlerts, v => _cloud.Prefs.MomentAlerts = v);
        AddToggle("Notify on new connection requests", _cloud.Prefs.ConnectionAlerts, v => _cloud.Prefs.ConnectionAlerts = v);

        SettingsContentPanel.Children.Add(card);
    }

    // ─────────────────────────── 7. STORAGE & MEDIA VAULT ───────────────────────────

    private void BuildStorageSettingsPage()
    {
        AddPageHeader("Storage & Media Vault", "Media is stored locally on your PC after download and cleared from Spectre Cloud to keep storage lean.");
        var textMain = (Brush)Application.Current.Resources["TextMain"];
        var textMuted = (Brush)Application.Current.Resources["TextMuted"];

        // Auto-Download Prefs
        var autoCard = MakeSettingsCard("Auto-Download & Quality");
        var asp = (StackPanel)autoCard.Child;
        void AddToggle(string text, bool initial, Action<bool> onChanged)
        {
            var cb = new CheckBox { Content = text, IsChecked = initial, Foreground = textMain, FontSize = 13, Margin = new Thickness(0, 3, 0, 8) };
            cb.Click += (_, _) => { onChanged(cb.IsChecked == true); _cloud.SavePrefs(); };
            asp.Children.Add(cb);
        }
        AddToggle("Auto-download Images", _cloud.Prefs.AutoDownloadImages, v => _cloud.Prefs.AutoDownloadImages = v);
        AddToggle("Auto-download Voice Notes & Audio", _cloud.Prefs.AutoDownloadAudio, v => _cloud.Prefs.AutoDownloadAudio = v);
        AddToggle("Auto-download Documents & Files", _cloud.Prefs.AutoDownloadDocs, v => _cloud.Prefs.AutoDownloadDocs = v);
        AddToggle("Upload photos in HD quality", _cloud.Prefs.HdMediaUploads, v => _cloud.Prefs.HdMediaUploads = v);
        SettingsContentPanel.Children.Add(autoCard);

        // Local Vault Files
        var files = _cloud.ListLocalMediaFiles();
        var totalBytes = files.Sum(f => f.SizeBytes);
        var vaultCard = MakeSettingsCard($"Local Media Vault ({files.Count} files — {FormatBytes(totalBytes)})", $"Folder: {_cloud.MediaDirectory}");
        var vsp = (StackPanel)vaultCard.Child;

        var topBtns = new StackPanel { Orientation = Orientation.Horizontal, Margin = new Thickness(0, 0, 0, 12) };
        var openDir = new Button { Content = "Open Folder in Explorer", Style = (Style)Application.Current.Resources["GlassButton"], Margin = new Thickness(0, 0, 8, 0) };
        openDir.Click += (_, _) => Process.Start(new ProcessStartInfo(_cloud.MediaDirectory) { UseShellExecute = true });
        var clearAll = new Button { Content = "Clear All Cached Media", Style = (Style)Application.Current.Resources["DangerButton"] };
        clearAll.Click += (_, _) =>
        {
            var freed = _cloud.ClearLocalMediaCache();
            ShowStatus($"Freed {FormatBytes(freed)} of local media storage.");
            RenderSettingsPage();
        };
        topBtns.Children.Add(openDir);
        topBtns.Children.Add(clearAll);
        vsp.Children.Add(topBtns);

        foreach (var f in files.Take(25))
        {
            var row = new DockPanel { Margin = new Thickness(0, 3, 0, 5) };
            var del = new Button { Content = "Delete", Style = (Style)Application.Current.Resources["DangerButton"], Padding = new Thickness(8, 3, 8, 3), FontSize = 11, Margin = new Thickness(6, 0, 0, 0) };
            del.Click += (_, _) => { try { File.Delete(f.FullPath); } catch { } RenderSettingsPage(); };
            var open = new Button { Content = "Open", Style = (Style)Application.Current.Resources["GlassButton"], Padding = new Thickness(8, 3, 8, 3), FontSize = 11 };
            open.Click += (_, _) => Process.Start(new ProcessStartInfo(f.FullPath) { UseShellExecute = true });
            DockPanel.SetDock(del, Dock.Right);
            DockPanel.SetDock(open, Dock.Right);
            row.Children.Add(del);
            row.Children.Add(open);
            row.Children.Add(new TextBlock { Text = $"{f.FileName}  ({FormatBytes(f.SizeBytes)})", Foreground = textMain, FontSize = 12, TextTrimming = TextTrimming.CharacterEllipsis, VerticalAlignment = VerticalAlignment.Center });
            vsp.Children.Add(row);
        }
        if (files.Count == 0) vsp.Children.Add(new TextBlock { Text = "No local cached media files yet.", Foreground = textMuted, FontSize = 12.5 });
        SettingsContentPanel.Children.Add(vaultCard);
    }

    // ─────────────────────────── 8. IN-APP WINDOWS UPDATER ───────────────────────────

    private void BuildUpdatesSettingsPage()
    {
        AddPageHeader("App Updates", "Check for and install the latest Spectre Social for Windows releases directly from GitHub.");
        var textMain = (Brush)Application.Current.Resources["TextMain"];
        var textMuted = (Brush)Application.Current.Resources["TextMuted"];
        var gold = (Brush)Application.Current.Resources["GoldBrush"];

        var card = MakeSettingsCard("Spectre Social Windows Updater");
        var sp = (StackPanel)card.Child;

        var verText = new TextBlock { Text = $"Installed Version: v{SpectreWindowsUpdater.CurrentVersion}", Foreground = textMain, FontSize = 14, FontWeight = FontWeights.SemiBold };
        var latestText = new TextBlock
        {
            Text = _latestUpdateInfo == null
                ? "Click Check for Updates to query the Spectre release channel."
                : (_latestUpdateInfo.HasUpdate ? $"New Release Available: v{_latestUpdateInfo.LatestVersion}" : $"Up to date (Latest: v{_latestUpdateInfo.LatestVersion})"),
            Foreground = _latestUpdateInfo?.HasUpdate == true ? gold : textMuted,
            FontSize = 13,
            Margin = new Thickness(0, 4, 0, 8)
        };
        var notesText = new TextBlock
        {
            Text = _latestUpdateInfo?.ReleaseNotes ?? "",
            Foreground = textMuted,
            FontSize = 12,
            TextWrapping = TextWrapping.Wrap,
            Margin = new Thickness(0, 0, 0, 12)
        };
        var progress = new ProgressBar { Height = 8, Minimum = 0, Maximum = 100, Visibility = Visibility.Collapsed, Margin = new Thickness(0, 0, 0, 10), Foreground = gold };

        sp.Children.Add(verText);
        sp.Children.Add(latestText);
        if (!string.IsNullOrWhiteSpace(notesText.Text)) sp.Children.Add(notesText);
        sp.Children.Add(progress);

        var row = new StackPanel { Orientation = Orientation.Horizontal };
        var checkBtn = new Button { Content = "Check for Updates", Style = (Style)Application.Current.Resources["GoldButton"], Margin = new Thickness(0, 0, 10, 0) };
        checkBtn.Click += async (_, _) =>
        {
            checkBtn.IsEnabled = false;
            checkBtn.Content = "Checking...";
            try
            {
                _latestUpdateInfo = await _updater.CheckForUpdatesAsync();
                RenderSettingsPage();
            }
            catch (Exception ex) { MessageBox.Show(ex.Message, "Spectre Updater"); }
            finally { checkBtn.IsEnabled = true; checkBtn.Content = "Check for Updates"; }
        };
        row.Children.Add(checkBtn);

        if (_latestUpdateInfo?.HasUpdate == true && !string.IsNullOrWhiteSpace(_latestUpdateInfo.DownloadUrl))
        {
            var dlBtn = new Button { Content = $"Download & Install v{_latestUpdateInfo.LatestVersion}", Style = (Style)Application.Current.Resources["GoldButton"], Margin = new Thickness(0, 0, 10, 0) };
            dlBtn.Click += async (_, _) =>
            {
                dlBtn.IsEnabled = false;
                progress.Visibility = Visibility.Visible;
                try
                {
                    var file = await _updater.DownloadUpdateAsync(_latestUpdateInfo.DownloadUrl, _latestUpdateInfo.AssetName ?? "SpectreSocial-Update.exe",
                        pct => Dispatcher.Invoke(() => progress.Value = pct));
                    _updater.LaunchDownloadedUpdate(file);
                    ShowStatus("Update installer launched.");
                }
                catch (Exception ex) { MessageBox.Show(ex.Message, "Update Download Failed"); }
                finally { dlBtn.IsEnabled = true; }
            };
            row.Children.Add(dlBtn);
        }

        var pageBtn = new Button { Content = "Open Releases Page", Style = (Style)Application.Current.Resources["GlassButton"] };
        pageBtn.Click += (_, _) => _updater.OpenReleasesPage(_latestUpdateInfo?.ReleasePageUrl);
        row.Children.Add(pageBtn);

        sp.Children.Add(row);
        SettingsContentPanel.Children.Add(card);
    }

    // ─────────────────────────── 9. HELP & FEEDBACK ───────────────────────────

    private void BuildHelpSettingsPage()
    {
        AddPageHeader("Help, Support & Feedback", "Reach the Spectre Admin team directly or submit diagnostic feedback.");
        var textMuted = (Brush)Application.Current.Resources["TextMuted"];

        var supCard = MakeSettingsCard("Direct Spectre Support", "Open a private encrypted chat directly with Spectre Administrators.");
        var ssp = (StackPanel)supCard.Child;
        var openSup = new Button { Content = "Open Spectre Support Chat", Style = (Style)Application.Current.Resources["GoldButton"], HorizontalAlignment = HorizontalAlignment.Left };
        openSup.Click += (_, _) => SelectTab("support");
        ssp.Children.Add(openSup);
        SettingsContentPanel.Children.Add(supCard);

        var bugCard = MakeSettingsCard("Report a Bug or Feature Idea", "Sent directly to the Spectre Admin telemetry queue.");
        var bsp = (StackPanel)bugCard.Child;
        var bugBox = new TextBox { Style = (Style)Application.Current.Resources["SpectreInput"], AcceptsReturn = true, Height = 80, TextWrapping = TextWrapping.Wrap, Margin = new Thickness(0, 0, 0, 10) };
        bsp.Children.Add(bugBox);
        var sendBug = new Button { Content = "Submit Report", Style = (Style)Application.Current.Resources["GlassButton"], HorizontalAlignment = HorizontalAlignment.Left };
        sendBug.Click += async (_, _) =>
        {
            if (string.IsNullOrWhiteSpace(bugBox.Text)) return;
            await _cloud.LogClientErrorAsync("windows-feedback", "USER_FEEDBACK", bugBox.Text.Trim());
            bugBox.Clear();
            ShowStatus("Feedback submitted to Spectre Admin.");
        };
        bsp.Children.Add(sendBug);
        SettingsContentPanel.Children.Add(bugCard);

        var faqCard = MakeSettingsCard("Frequently Asked Questions");
        var fsp = (StackPanel)faqCard.Child;
        foreach (var (q, a) in new[]
        {
            ("How does Ghost Mode work?", "Toggle Ghost: ON before attaching an image or recording a voice note. Once the recipient views or plays it and closes the viewer, it is permanently erased locally and from Spectre Cloud."),
            ("Why can't I change my username right away?", "To prevent impersonation, Spectre Social enforces a 14-day cooldown between username changes."),
            ("How do I recover a forgotten Chat Lock PIN?", "Click 'Forgot PIN?' on the PIN prompt and verify your Spectre account password to reset your Chat PIN.")
        })
        {
            fsp.Children.Add(new TextBlock { Text = q, Foreground = (Brush)Application.Current.Resources["TextMain"], FontWeight = FontWeights.SemiBold, FontSize = 13, Margin = new Thickness(0, 6, 0, 2) });
            fsp.Children.Add(new TextBlock { Text = a, Foreground = textMuted, FontSize = 12, TextWrapping = TextWrapping.Wrap, Margin = new Thickness(0, 0, 0, 8) });
        }
        SettingsContentPanel.Children.Add(faqCard);
    }

    // ─────────────────────────── 10. ABOUT SPECTRE SOCIAL ───────────────────────────

    private void BuildAboutSettingsPage()
    {
        AddPageHeader("About Spectre Social", "Native Windows Desktop Client for the Spectre Ecosystem.");
        var textMain = (Brush)Application.Current.Resources["TextMain"];
        var textMuted = (Brush)Application.Current.Resources["TextMuted"];

        var card = MakeSettingsCard($"Spectre Social for Windows — v{SpectreWindowsUpdater.CurrentVersion}", "LIMITLESS BY DESIGN — Built natively in C# / WPF on .NET 10.");
        var sp = (StackPanel)card.Child;
        sp.Children.Add(new TextBlock { Text = "What's New in v2.0.0:", Foreground = textMain, FontWeight = FontWeights.Bold, FontSize = 13, Margin = new Thickness(0, 4, 0, 6) });
        sp.Children.Add(new TextBlock
        {
            Text = "• Full 10-section Settings Hub matching Android APK parity\n" +
                   "• Native Windows Voice Note recording & inline playback\n" +
                   "• In-app Windows Auto-Updater via GitHub Releases\n" +
                   "• Group Chat creation, Chat Lock PIN with account password recovery, Archived & Filtered chats\n" +
                   "• Scheduled Messages & Scheduled Moments, Disappearing Timers, Ghost Mode media\n" +
                   "• Local Media Vault explorer, Drag-and-Drop file upload, and Image Lightbox",
            Foreground = textMuted,
            FontSize = 12.5,
            TextWrapping = TextWrapping.Wrap,
            Margin = new Thickness(0, 0, 0, 14)
        });
        sp.Children.Add(new TextBlock { Text = "Keyboard Shortcuts:", Foreground = textMain, FontWeight = FontWeights.Bold, FontSize = 13, Margin = new Thickness(0, 4, 0, 4) });
        sp.Children.Add(new TextBlock { Text = "Ctrl + K : Focus Search   |   Enter : Send Message   |   Esc : Cancel Reply / Edit / Multi-Select", Foreground = textMuted, FontSize = 12 });
        SettingsContentPanel.Children.Add(card);
    }
}
