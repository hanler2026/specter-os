using System.Diagnostics;
using System.IO;
using System.Net.Http;
using System.Text.Json;
using SpectreSocial.Models;

namespace SpectreSocial.Services;

public sealed class SpectreWindowsUpdater
{
    public const string CurrentVersion = "2.1.0";
    private const string LatestReleaseApi = "https://api.github.com/repos/hanler2026/specter-os/releases/latest";
    private const string ReleasesPage = "https://github.com/hanler2026/specter-os/releases";

    private readonly HttpClient _http;
    private readonly string _updateDir;

    public SpectreWindowsUpdater()
    {
        _http = new HttpClient { Timeout = TimeSpan.FromSeconds(25) };
        _http.DefaultRequestHeaders.Add("User-Agent", $"SpectreSocial-Windows/{CurrentVersion}");
        _http.DefaultRequestHeaders.Add("Accept", "application/vnd.github+json");
        _updateDir = Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData), "SpectreSocial", "Updates");
        Directory.CreateDirectory(_updateDir);
    }

    public async Task<AppUpdateInfo> CheckForUpdatesAsync()
    {
        try
        {
            using var resp = await _http.GetAsync(LatestReleaseApi);
            var body = await resp.Content.ReadAsStringAsync();

            if ((int)resp.StatusCode == 404)
            {
                return new AppUpdateInfo
                {
                    CurrentVersion = CurrentVersion,
                    LatestVersion = CurrentVersion,
                    ReleaseNotes = "You are running the latest Spectre Social for Windows release.",
                    ReleasePageUrl = ReleasesPage,
                    HasUpdate = false
                };
            }

            if (!resp.IsSuccessStatusCode)
            {
                throw new Exception($"Update service returned HTTP {(int)resp.StatusCode}.");
            }

            using var doc = JsonDocument.Parse(body);
            var root = doc.RootElement;
            var rawTag = root.TryGetProperty("tag_name", out var t) ? t.GetString() ?? "" : "";
            var cleanTag = rawTag.Replace("spectre-social-win-v", "", StringComparison.OrdinalIgnoreCase)
                                 .Replace("spectre-social-v", "", StringComparison.OrdinalIgnoreCase)
                                 .TrimStart('v', 'V')
                                 .Trim();
            var notes = root.TryGetProperty("body", out var b) ? b.GetString() ?? "" : "";
            if (string.IsNullOrWhiteSpace(notes))
                notes = "Stability, security, and performance enhancements for Spectre Social.";
            var htmlUrl = root.TryGetProperty("html_url", out var u) ? u.GetString() ?? ReleasesPage : ReleasesPage;

            string? winUrl = null;
            string? winName = null;
            if (root.TryGetProperty("assets", out var assets) && assets.ValueKind == JsonValueKind.Array)
            {
                foreach (var a in assets.EnumerateArray())
                {
                    var name = a.TryGetProperty("name", out var n) ? n.GetString() ?? "" : "";
                    var lower = name.ToLowerInvariant();
                    if (lower.EndsWith(".exe") || lower.EndsWith(".msi") || (lower.EndsWith(".zip") && lower.Contains("win")))
                    {
                        winUrl = a.TryGetProperty("browser_download_url", out var d) ? d.GetString() : null;
                        winName = name;
                        if (lower.Contains("spectre") && (lower.Contains("social") || lower.Contains("win")))
                            break;
                    }
                }
            }

            var latest = string.IsNullOrWhiteSpace(cleanTag) ? CurrentVersion : cleanTag;
            var isNewer = CompareVersions(latest, CurrentVersion) > 0;

            return new AppUpdateInfo
            {
                CurrentVersion = CurrentVersion,
                LatestVersion = latest,
                ReleaseNotes = notes,
                DownloadUrl = winUrl,
                AssetName = winName,
                ReleasePageUrl = htmlUrl,
                HasUpdate = isNewer && !string.IsNullOrWhiteSpace(winUrl)
            };
        }
        catch (Exception ex)
        {
            throw new Exception($"Unable to check for updates: {ex.Message}");
        }
    }

    public async Task<string> DownloadUpdateAsync(string downloadUrl, string fileName, Action<int>? onProgress = null)
    {
        var safeName = string.IsNullOrWhiteSpace(fileName) ? "SpectreSocial-Update.exe" : Path.GetFileName(fileName);
        var target = Path.Combine(_updateDir, safeName);
        if (File.Exists(target)) File.Delete(target);

        using var resp = await _http.GetAsync(downloadUrl, HttpCompletionOption.ResponseHeadersRead);
        resp.EnsureSuccessStatusCode();

        var total = resp.Content.Headers.ContentLength ?? -1L;
        await using var input = await resp.Content.ReadAsStreamAsync();
        await using var output = File.Create(target);
        var buffer = new byte[32 * 1024];
        long downloaded = 0;
        int read;
        while ((read = await input.ReadAsync(buffer)) > 0)
        {
            await output.WriteAsync(buffer.AsMemory(0, read));
            downloaded += read;
            if (total > 0)
                onProgress?.Invoke((int)Math.Clamp(downloaded * 100 / total, 0, 100));
        }
        onProgress?.Invoke(100);
        return target;
    }

    public void LaunchDownloadedUpdate(string filePath)
    {
        if (!File.Exists(filePath)) throw new FileNotFoundException("Update file not found.", filePath);
        Process.Start(new ProcessStartInfo(filePath) { UseShellExecute = true });
    }

    public void OpenReleasesPage(string? url = null)
    {
        Process.Start(new ProcessStartInfo(string.IsNullOrWhiteSpace(url) ? ReleasesPage : url) { UseShellExecute = true });
    }

    private static int CompareVersions(string a, string b)
    {
        var pa = a.Split('.').Select(s => int.TryParse(new string(s.Where(char.IsDigit).ToArray()), out var v) ? v : 0).ToArray();
        var pb = b.Split('.').Select(s => int.TryParse(new string(s.Where(char.IsDigit).ToArray()), out var v) ? v : 0).ToArray();
        var max = Math.Max(pa.Length, pb.Length);
        for (int i = 0; i < max; i++)
        {
            var va = i < pa.Length ? pa[i] : 0;
            var vb = i < pb.Length ? pb[i] : 0;
            if (va != vb) return va.CompareTo(vb);
        }
        return 0;
    }
}
