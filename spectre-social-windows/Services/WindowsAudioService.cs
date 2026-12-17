using System.IO;
using System.Runtime.InteropServices;
using System.Text;

namespace SpectreSocial.Services;

/// <summary>
/// Zero-dependency native Windows voice note recorder and audio player using winmm.dll MCI.
/// </summary>
public sealed class WindowsAudioService : IDisposable
{
    [DllImport("winmm.dll", EntryPoint = "mciSendStringW", CharSet = CharSet.Unicode)]
    private static extern int MciSendString(string command, StringBuilder? buffer, int bufferSize, IntPtr hwndCallback);

    private string? _recordingFile;
    private string? _playingAlias;
    public bool IsRecording { get; private set; }
    public bool IsPlaying => !string.IsNullOrEmpty(_playingAlias);

    public void StartRecording()
    {
        if (IsRecording) return;
        StopPlayback();

        var tempDir = Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData), "SpectreSocial", "TempAudio");
        Directory.CreateDirectory(tempDir);
        _recordingFile = Path.Combine(tempDir, $"voice_{DateTime.UtcNow:yyyyMMdd_HHmmss}.wav");

        MciSendString("close spectre_rec", null, 0, IntPtr.Zero);
        var openRes = MciSendString("open new Type waveaudio Alias spectre_rec", null, 0, IntPtr.Zero);
        if (openRes != 0) throw new Exception("No microphone detected or audio input is busy.");
        MciSendString("set spectre_rec time format ms bitspersample 16 channels 1 samplespersec 16000", null, 0, IntPtr.Zero);
        var recRes = MciSendString("record spectre_rec", null, 0, IntPtr.Zero);
        if (recRes != 0) throw new Exception("Could not start voice recording.");
        IsRecording = true;
    }

    public string? StopRecordingAndSave()
    {
        if (!IsRecording) return null;
        IsRecording = false;
        var path = _recordingFile;
        MciSendString("stop spectre_rec", null, 0, IntPtr.Zero);
        if (!string.IsNullOrEmpty(path))
        {
            MciSendString($"save spectre_rec \"{path}\"", null, 0, IntPtr.Zero);
        }
        MciSendString("close spectre_rec", null, 0, IntPtr.Zero);
        return (!string.IsNullOrEmpty(path) && File.Exists(path) && new FileInfo(path).Length > 128) ? path : null;
    }

    public void CancelRecording()
    {
        if (!IsRecording) return;
        IsRecording = false;
        MciSendString("stop spectre_rec", null, 0, IntPtr.Zero);
        MciSendString("close spectre_rec", null, 0, IntPtr.Zero);
        try { if (!string.IsNullOrEmpty(_recordingFile) && File.Exists(_recordingFile)) File.Delete(_recordingFile); } catch { }
        _recordingFile = null;
    }

    public void PlayAudio(string filePath)
    {
        StopPlayback();
        if (!File.Exists(filePath)) throw new FileNotFoundException("Audio file not found.", filePath);
        _playingAlias = "spectre_play";
        MciSendString($"open \"{filePath}\" alias {_playingAlias}", null, 0, IntPtr.Zero);
        MciSendString($"play {_playingAlias}", null, 0, IntPtr.Zero);
    }

    public void StopPlayback()
    {
        if (string.IsNullOrEmpty(_playingAlias)) return;
        MciSendString($"stop {_playingAlias}", null, 0, IntPtr.Zero);
        MciSendString($"close {_playingAlias}", null, 0, IntPtr.Zero);
        _playingAlias = null;
    }

    public void Dispose()
    {
        CancelRecording();
        StopPlayback();
    }
}
