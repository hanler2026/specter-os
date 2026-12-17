using System.Diagnostics;
using System.IO;
using System.Windows;
using System.Windows.Controls;
using System.Windows.Media;
using System.Windows.Media.Imaging;
using Microsoft.Win32;
using SpectreSocial.Models;
using SpectreSocial.Services;

namespace SpectreSocial;

public static class SpectreDialogs
{
    private static Brush BgPrimary => (Brush)Application.Current.Resources["BgPrimary"];
    private static Brush BgSurface => (Brush)Application.Current.Resources["BgSurface"];
    private static Brush BgCard => (Brush)Application.Current.Resources["BgCard"];
    private static Brush BorderBrush => (Brush)Application.Current.Resources["BorderBrush"];
    private static Brush GoldBrush => (Brush)Application.Current.Resources["GoldBrush"];
    private static Brush TextMain => (Brush)Application.Current.Resources["TextMain"];
    private static Brush TextMuted => (Brush)Application.Current.Resources["TextMuted"];

    public static string? PromptText(Window owner, string title, string prompt, string initial = "")
    {
        var win = CreateModalWindow(owner, title, 430, 210);
        var stack = new StackPanel { Margin = new Thickness(20) };
        stack.Children.Add(new TextBlock { Text = prompt, Foreground = TextMain, FontSize = 13.5, TextWrapping = TextWrapping.Wrap, Margin = new Thickness(0, 0, 0, 12) });
        var box = new TextBox { Text = initial, Style = (Style)Application.Current.Resources["SpectreInput"] };
        stack.Children.Add(box);
        string? result = null;
        var btns = new StackPanel { Orientation = Orientation.Horizontal, HorizontalAlignment = HorizontalAlignment.Right, Margin = new Thickness(0, 16, 0, 0) };
        var cancel = new Button { Content = "Cancel", Style = (Style)Application.Current.Resources["GlassButton"], Margin = new Thickness(0, 0, 8, 0) };
        cancel.Click += (_, _) => win.Close();
        var ok = new Button { Content = "Confirm", Style = (Style)Application.Current.Resources["GoldButton"] };
        ok.Click += (_, _) => { result = box.Text; win.Close(); };
        btns.Children.Add(cancel);
        btns.Children.Add(ok);
        stack.Children.Add(btns);
        win.Content = stack;
        win.ShowDialog();
        return result;
    }

    public static (string? Pin, bool RecoveredWithPassword) PromptChatPin(Window owner, string title, string subtitle, Func<string, Task<bool>>? recoverWithAccountPassword = null)
    {
        var win = CreateModalWindow(owner, title, 420, 270);
        var stack = new StackPanel { Margin = new Thickness(22) };
        stack.Children.Add(new TextBlock { Text = title, Foreground = GoldBrush, FontSize = 16, FontWeight = FontWeights.Bold });
        stack.Children.Add(new TextBlock { Text = subtitle, Foreground = TextMuted, FontSize = 12.5, TextWrapping = TextWrapping.Wrap, Margin = new Thickness(0, 4, 0, 14) });
        var pinBox = new PasswordBox { Style = (Style)Application.Current.Resources["SpectrePassword"] };
        stack.Children.Add(pinBox);
        var status = new TextBlock { Foreground = new SolidColorBrush(Color.FromRgb(255, 90, 110)), FontSize = 12, Margin = new Thickness(0, 8, 0, 0), Visibility = Visibility.Collapsed };
        stack.Children.Add(status);

        string? enteredPin = null;
        bool recovered = false;

        var row = new StackPanel { Orientation = Orientation.Horizontal, HorizontalAlignment = HorizontalAlignment.Right, Margin = new Thickness(0, 16, 0, 0) };
        if (recoverWithAccountPassword != null)
        {
            var forgot = new Button { Content = "Forgot PIN?", Style = (Style)Application.Current.Resources["GlassButton"], Margin = new Thickness(0, 0, 8, 0) };
            forgot.Click += async (_, _) =>
            {
                var accPass = PromptPassword(win, "Recover Chat PIN", "Enter your Spectre account password to unlock and reset your Chat PIN:");
                if (string.IsNullOrWhiteSpace(accPass)) return;
                forgot.IsEnabled = false;
                var valid = await recoverWithAccountPassword(accPass);
                forgot.IsEnabled = true;
                if (valid)
                {
                    recovered = true;
                    win.Close();
                }
                else
                {
                    status.Text = "Account password did not match.";
                    status.Visibility = Visibility.Visible;
                }
            };
            row.Children.Add(forgot);
        }
        var cancel = new Button { Content = "Cancel", Style = (Style)Application.Current.Resources["GlassButton"], Margin = new Thickness(0, 0, 8, 0) };
        cancel.Click += (_, _) => win.Close();
        var unlock = new Button { Content = "Confirm PIN", Style = (Style)Application.Current.Resources["GoldButton"] };
        unlock.Click += (_, _) =>
        {
            if (pinBox.Password.Trim().Length < 4)
            {
                status.Text = "PIN must be at least 4 digits.";
                status.Visibility = Visibility.Visible;
                return;
            }
            enteredPin = pinBox.Password.Trim();
            win.Close();
        };
        row.Children.Add(cancel);
        row.Children.Add(unlock);
        stack.Children.Add(row);
        win.Content = stack;
        win.ShowDialog();
        return (enteredPin, recovered);
    }

    public static string? PromptPassword(Window owner, string title, string prompt)
    {
        var win = CreateModalWindow(owner, title, 420, 210);
        var stack = new StackPanel { Margin = new Thickness(20) };
        stack.Children.Add(new TextBlock { Text = prompt, Foreground = TextMain, FontSize = 13, TextWrapping = TextWrapping.Wrap, Margin = new Thickness(0, 0, 0, 12) });
        var box = new PasswordBox { Style = (Style)Application.Current.Resources["SpectrePassword"] };
        stack.Children.Add(box);
        string? result = null;
        var btns = new StackPanel { Orientation = Orientation.Horizontal, HorizontalAlignment = HorizontalAlignment.Right, Margin = new Thickness(0, 16, 0, 0) };
        var cancel = new Button { Content = "Cancel", Style = (Style)Application.Current.Resources["GlassButton"], Margin = new Thickness(0, 0, 8, 0) };
        cancel.Click += (_, _) => win.Close();
        var ok = new Button { Content = "Verify", Style = (Style)Application.Current.Resources["GoldButton"] };
        ok.Click += (_, _) => { result = box.Password; win.Close(); };
        btns.Children.Add(cancel);
        btns.Children.Add(ok);
        stack.Children.Add(btns);
        win.Content = stack;
        win.ShowDialog();
        return result;
    }

    public static DateTimeOffset? PromptScheduleTime(Window owner, string title = "Schedule Send")
    {
        var win = CreateModalWindow(owner, title, 420, 310);
        var stack = new StackPanel { Margin = new Thickness(20) };
        stack.Children.Add(new TextBlock { Text = title, Foreground = GoldBrush, FontSize = 16, FontWeight = FontWeights.Bold });
        stack.Children.Add(new TextBlock { Text = "Choose a quick preset or enter a custom local date & time:", Foreground = TextMuted, FontSize = 12, Margin = new Thickness(0, 4, 0, 12) });

        DateTimeOffset? selected = null;
        var presets = new WrapPanel { Margin = new Thickness(0, 0, 0, 12) };
        foreach (var (lbl, mins) in new[] { ("In 15 min", 15), ("In 1 hour", 60), ("In 3 hours", 180), ("Tomorrow 9:00 AM", -1) })
        {
            var b = new Button { Content = lbl, Style = (Style)Application.Current.Resources["GlassButton"], Margin = new Thickness(0, 0, 8, 8) };
            b.Click += (_, _) =>
            {
                selected = mins > 0
                    ? DateTimeOffset.Now.AddMinutes(mins)
                    : new DateTimeOffset(DateTime.Today.AddDays(1).AddHours(9));
                win.Close();
            };
            presets.Children.Add(b);
        }
        stack.Children.Add(presets);

        stack.Children.Add(new TextBlock { Text = "Custom (YYYY-MM-DD HH:mm):", Foreground = TextMuted, FontSize = 11.5, Margin = new Thickness(0, 0, 0, 4) });
        var customBox = new TextBox { Text = DateTime.Now.AddHours(1).ToString("yyyy-MM-dd HH:mm"), Style = (Style)Application.Current.Resources["SpectreInput"] };
        stack.Children.Add(customBox);

        var row = new StackPanel { Orientation = Orientation.Horizontal, HorizontalAlignment = HorizontalAlignment.Right, Margin = new Thickness(0, 14, 0, 0) };
        var cancel = new Button { Content = "Cancel", Style = (Style)Application.Current.Resources["GlassButton"], Margin = new Thickness(0, 0, 8, 0) };
        cancel.Click += (_, _) => win.Close();
        var setBtn = new Button { Content = "Set Schedule", Style = (Style)Application.Current.Resources["GoldButton"] };
        setBtn.Click += (_, _) =>
        {
            if (DateTime.TryParse(customBox.Text, out var dt) && dt > DateTime.Now)
            {
                selected = new DateTimeOffset(dt);
                win.Close();
            }
            else
            {
                MessageBox.Show("Please enter a valid future date and time.", "Spectre Schedule");
            }
        };
        row.Children.Add(cancel);
        row.Children.Add(setBtn);
        stack.Children.Add(row);
        win.Content = stack;
        win.ShowDialog();
        return selected;
    }

    public static (string Title, List<string> MemberIds)? PromptCreateGroup(Window owner, List<UserProfile> connections)
    {
        var win = CreateModalWindow(owner, "Create Spectre Group", 460, 480);
        var root = new Grid { Margin = new Thickness(20) };
        root.RowDefinitions.Add(new RowDefinition { Height = GridLength.Auto });
        root.RowDefinitions.Add(new RowDefinition { Height = GridLength.Auto });
        root.RowDefinitions.Add(new RowDefinition { Height = new GridLength(1, GridUnitType.Star) });
        root.RowDefinitions.Add(new RowDefinition { Height = GridLength.Auto });

        var hdr = new StackPanel { Margin = new Thickness(0, 0, 0, 12) };
        hdr.Children.Add(new TextBlock { Text = "Create Group Chat", Foreground = GoldBrush, FontSize = 17, FontWeight = FontWeights.Bold });
        hdr.Children.Add(new TextBlock { Text = "Name your group and select connections to include.", Foreground = TextMuted, FontSize = 12, Margin = new Thickness(0, 2, 0, 0) });
        Grid.SetRow(hdr, 0);
        root.Children.Add(hdr);

        var nameBox = new TextBox { Style = (Style)Application.Current.Resources["SpectreInput"], Margin = new Thickness(0, 0, 0, 12), ToolTip = "Group Name" };
        nameBox.Text = "";
        var nameWrap = new StackPanel { Margin = new Thickness(0, 0, 0, 10) };
        nameWrap.Children.Add(new TextBlock { Text = "GROUP NAME", Foreground = TextMuted, FontSize = 10.5, FontWeight = FontWeights.Bold, Margin = new Thickness(0, 0, 0, 4) });
        nameWrap.Children.Add(nameBox);
        Grid.SetRow(nameWrap, 1);
        root.Children.Add(nameWrap);

        var checks = new List<(CheckBox Box, string Id)>();
        var listPanel = new StackPanel();
        if (connections.Count == 0)
        {
            listPanel.Children.Add(new TextBlock { Text = "Add people in the People tab first to create a group.", Foreground = TextMuted, FontSize = 12.5 });
        }
        else
        {
            foreach (var c in connections)
            {
                var cb = new CheckBox
                {
                    Content = $"{c.DisplayName}  (@{c.Username})",
                    Foreground = TextMain,
                    FontSize = 13,
                    Margin = new Thickness(4, 6, 4, 6)
                };
                checks.Add((cb, c.Id));
                listPanel.Children.Add(cb);
            }
        }
        var sv = new ScrollViewer { Content = listPanel, VerticalScrollBarVisibility = ScrollBarVisibility.Auto };
        var listBorder = new Border { Background = BgCard, BorderBrush = BorderBrush, BorderThickness = new Thickness(1), CornerRadius = new CornerRadius(10), Padding = new Thickness(10), Child = sv };
        Grid.SetRow(listBorder, 2);
        root.Children.Add(listBorder);

        (string Title, List<string> MemberIds)? result = null;
        var btns = new StackPanel { Orientation = Orientation.Horizontal, HorizontalAlignment = HorizontalAlignment.Right, Margin = new Thickness(0, 14, 0, 0) };
        var cancel = new Button { Content = "Cancel", Style = (Style)Application.Current.Resources["GlassButton"], Margin = new Thickness(0, 0, 8, 0) };
        cancel.Click += (_, _) => win.Close();
        var create = new Button { Content = "Create Group", Style = (Style)Application.Current.Resources["GoldButton"] };
        create.Click += (_, _) =>
        {
            var picked = checks.Where(x => x.Box.IsChecked == true).Select(x => x.Id).ToList();
            if (string.IsNullOrWhiteSpace(nameBox.Text)) { MessageBox.Show("Enter a group name.", "Spectre Social"); return; }
            if (picked.Count == 0) { MessageBox.Show("Select at least one member.", "Spectre Social"); return; }
            result = (nameBox.Text.Trim(), picked);
            win.Close();
        };
        btns.Children.Add(cancel);
        btns.Children.Add(create);
        Grid.SetRow(btns, 3);
        root.Children.Add(btns);

        win.Content = root;
        win.ShowDialog();
        return result;
    }

    public static void ShowImageLightbox(Window owner, string imageSourceOrPath, string caption = "")
    {
        var win = CreateModalWindow(owner, string.IsNullOrWhiteSpace(caption) ? "Spectre Media Viewer" : caption, 820, 620);
        var root = new Grid { Margin = new Thickness(16) };
        root.RowDefinitions.Add(new RowDefinition { Height = new GridLength(1, GridUnitType.Star) });
        root.RowDefinitions.Add(new RowDefinition { Height = GridLength.Auto });

        var img = new Image { Stretch = Stretch.Uniform, Margin = new Thickness(4) };
        try
        {
            var bmp = new BitmapImage();
            bmp.BeginInit();
            bmp.CacheOption = BitmapCacheOption.OnLoad;
            bmp.UriSource = new Uri(imageSourceOrPath, UriKind.Absolute);
            bmp.EndInit();
            img.Source = bmp;
        }
        catch { }
        Grid.SetRow(img, 0);
        root.Children.Add(img);

        var footer = new DockPanel { Margin = new Thickness(0, 12, 0, 0) };
        if (!string.IsNullOrWhiteSpace(caption))
        {
            var cap = new TextBlock { Text = caption, Foreground = TextMain, FontSize = 13, VerticalAlignment = VerticalAlignment.Center, TextTrimming = TextTrimming.CharacterEllipsis };
            DockPanel.SetDock(cap, Dock.Left);
            footer.Children.Add(cap);
        }
        var actions = new StackPanel { Orientation = Orientation.Horizontal, HorizontalAlignment = HorizontalAlignment.Right };
        if (File.Exists(imageSourceOrPath))
        {
            var openExt = new Button { Content = "Open in Photos", Style = (Style)Application.Current.Resources["GlassButton"], Margin = new Thickness(0, 0, 8, 0) };
            openExt.Click += (_, _) => Process.Start(new ProcessStartInfo(imageSourceOrPath) { UseShellExecute = true });
            actions.Children.Add(openExt);

            var saveAs = new Button { Content = "Save As...", Style = (Style)Application.Current.Resources["GoldButton"], Margin = new Thickness(0, 0, 8, 0) };
            saveAs.Click += (_, _) =>
            {
                var dlg = new SaveFileDialog { FileName = Path.GetFileName(imageSourceOrPath), Filter = "Images|*.png;*.jpg;*.jpeg;*.webp|All Files|*.*" };
                if (dlg.ShowDialog() == true) File.Copy(imageSourceOrPath, dlg.FileName, true);
            };
            actions.Children.Add(saveAs);
        }
        var close = new Button { Content = "Close", Style = (Style)Application.Current.Resources["GlassButton"] };
        close.Click += (_, _) => win.Close();
        actions.Children.Add(close);
        footer.Children.Add(actions);
        Grid.SetRow(footer, 1);
        root.Children.Add(footer);

        win.Content = root;
        win.ShowDialog();
    }

    public static void ShowGhostViewer(Window owner, ChatMessage msg, string tempPath, WindowsAudioService audio)
    {
        var win = CreateModalWindow(owner, "GHOST MODE — ONE-TIME VIEW", 640, 520);
        var root = new Grid { Margin = new Thickness(20) };
        root.RowDefinitions.Add(new RowDefinition { Height = GridLength.Auto });
        root.RowDefinitions.Add(new RowDefinition { Height = new GridLength(1, GridUnitType.Star) });
        root.RowDefinitions.Add(new RowDefinition { Height = GridLength.Auto });

        var banner = new Border { Background = new SolidColorBrush(Color.FromArgb(40, 245, 176, 39)), CornerRadius = new CornerRadius(10), Padding = new Thickness(12, 8, 12, 8), Margin = new Thickness(0, 0, 0, 12) };
        banner.Child = new TextBlock { Text = "GHOST MODE ACTIVE — Closing this window permanently destroys this media locally and in Spectre Cloud.", Foreground = GoldBrush, FontSize = 12, FontWeight = FontWeights.SemiBold, TextWrapping = TextWrapping.Wrap };
        Grid.SetRow(banner, 0);
        root.Children.Add(banner);

        if (msg.MessageType == "image" && File.Exists(tempPath))
        {
            var img = new Image { Stretch = Stretch.Uniform };
            try
            {
                var bmp = new BitmapImage();
                bmp.BeginInit();
                bmp.CacheOption = BitmapCacheOption.OnLoad;
                bmp.UriSource = new Uri(tempPath);
                bmp.EndInit();
                img.Source = bmp;
            }
            catch { }
            Grid.SetRow(img, 1);
            root.Children.Add(img);
        }
        else if (msg.MessageType == "audio" && File.Exists(tempPath))
        {
            var audioBox = new StackPanel { VerticalAlignment = VerticalAlignment.Center, HorizontalAlignment = HorizontalAlignment.Center };
            audioBox.Children.Add(new TextBlock { Text = "GHOST VOICE NOTE", Foreground = GoldBrush, FontSize = 18, FontWeight = FontWeights.Bold, HorizontalAlignment = HorizontalAlignment.Center });
            audioBox.Children.Add(new TextBlock { Text = msg.Body, Foreground = TextMuted, FontSize = 13, Margin = new Thickness(0, 6, 0, 16), HorizontalAlignment = HorizontalAlignment.Center });
            var playRow = new StackPanel { Orientation = Orientation.Horizontal, HorizontalAlignment = HorizontalAlignment.Center };
            var playBtn = new Button { Content = "Play Voice Note", Style = (Style)Application.Current.Resources["GoldButton"], Margin = new Thickness(0, 0, 10, 0) };
            playBtn.Click += (_, _) => { try { audio.PlayAudio(tempPath); } catch { } };
            var stopBtn = new Button { Content = "Stop", Style = (Style)Application.Current.Resources["GlassButton"] };
            stopBtn.Click += (_, _) => audio.StopPlayback();
            playRow.Children.Add(playBtn);
            playRow.Children.Add(stopBtn);
            audioBox.Children.Add(playRow);
            Grid.SetRow(audioBox, 1);
            root.Children.Add(audioBox);
        }
        else
        {
            var txt = new TextBlock { Text = msg.Body, Foreground = TextMain, FontSize = 14, VerticalAlignment = VerticalAlignment.Center, HorizontalAlignment = HorizontalAlignment.Center, TextWrapping = TextWrapping.Wrap };
            Grid.SetRow(txt, 1);
            root.Children.Add(txt);
        }

        var closeBtn = new Button { Content = "Close & Permanently Destroy", Style = (Style)Application.Current.Resources["DangerButton"], HorizontalAlignment = HorizontalAlignment.Center, Margin = new Thickness(0, 14, 0, 0) };
        closeBtn.Click += (_, _) => { audio.StopPlayback(); win.Close(); };
        Grid.SetRow(closeBtn, 2);
        root.Children.Add(closeBtn);

        win.Closing += (_, _) => audio.StopPlayback();
        win.Content = root;
        win.ShowDialog();
    }

    public static void ShowMomentEngagement(Window owner, MomentItem moment, List<MomentEngagementItem> items)
    {
        var win = CreateModalWindow(owner, "Moment Viewers & Likes", 440, 480);
        var root = new Grid { Margin = new Thickness(20) };
        root.RowDefinitions.Add(new RowDefinition { Height = GridLength.Auto });
        root.RowDefinitions.Add(new RowDefinition { Height = new GridLength(1, GridUnitType.Star) });
        root.RowDefinitions.Add(new RowDefinition { Height = GridLength.Auto });

        var hdr = new StackPanel { Margin = new Thickness(0, 0, 0, 12) };
        hdr.Children.Add(new TextBlock { Text = "Moment Activity", Foreground = GoldBrush, FontSize = 17, FontWeight = FontWeights.Bold });
        hdr.Children.Add(new TextBlock { Text = $"{moment.ViewCount} views  |  {moment.LikeCount} likes  |  {moment.CommentCount} comments", Foreground = TextMuted, FontSize = 12, Margin = new Thickness(0, 2, 0, 0) });
        Grid.SetRow(hdr, 0);
        root.Children.Add(hdr);

        var sp = new StackPanel();
        if (items.Count == 0)
            sp.Children.Add(new TextBlock { Text = "No viewers or likes recorded yet.", Foreground = TextMuted, FontSize = 13, Margin = new Thickness(4) });
        else
        {
            foreach (var it in items)
            {
                var card = new Border { Background = BgCard, BorderBrush = BorderBrush, BorderThickness = new Thickness(1), CornerRadius = new CornerRadius(10), Padding = new Thickness(12, 9, 12, 9), Margin = new Thickness(0, 0, 0, 8) };
                var dp = new DockPanel();
                var tags = new StackPanel { Orientation = Orientation.Horizontal, VerticalAlignment = VerticalAlignment.Center };
                if (it.Liked) tags.Children.Add(new TextBlock { Text = "LIKED", Foreground = GoldBrush, FontSize = 10.5, FontWeight = FontWeights.Bold, Margin = new Thickness(0, 0, 8, 0) });
                if (it.Viewed) tags.Children.Add(new TextBlock { Text = "VIEWED", Foreground = TextMuted, FontSize = 10.5, FontWeight = FontWeights.SemiBold });
                DockPanel.SetDock(tags, Dock.Right);
                dp.Children.Add(tags);

                var info = new StackPanel();
                info.Children.Add(new TextBlock { Text = it.DisplayName, Foreground = TextMain, FontSize = 13, FontWeight = FontWeights.SemiBold });
                info.Children.Add(new TextBlock { Text = "@" + it.Username, Foreground = TextMuted, FontSize = 11 });
                dp.Children.Add(info);
                card.Child = dp;
                sp.Children.Add(card);
            }
        }
        var sv = new ScrollViewer { Content = sp, VerticalScrollBarVisibility = ScrollBarVisibility.Auto };
        Grid.SetRow(sv, 1);
        root.Children.Add(sv);

        var close = new Button { Content = "Close", Style = (Style)Application.Current.Resources["GlassButton"], HorizontalAlignment = HorizontalAlignment.Right, Margin = new Thickness(0, 12, 0, 0) };
        close.Click += (_, _) => win.Close();
        Grid.SetRow(close, 2);
        root.Children.Add(close);

        win.Content = root;
        win.ShowDialog();
    }

    public static Window CreateModalWindow(Window owner, string title, double width, double height) => new()
    {
        Title = title,
        Width = width,
        Height = height,
        Owner = owner,
        WindowStartupLocation = WindowStartupLocation.CenterOwner,
        Background = BgPrimary,
        ResizeMode = ResizeMode.NoResize
    };
}
