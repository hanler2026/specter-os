using System.Net.WebSockets;
using System.Text;
using System.Text.Json;

namespace SpectreSocial.Services;

/// <summary>
/// Native .NET ClientWebSocket for Supabase Realtime: instant messages, read receipts, and typing indicators.
/// </summary>
public sealed class SpectreRealtimeClient : IDisposable
{
    private const string RealtimeBase = "wss://lvfgxjgzcrezybzsdnen.supabase.co/realtime/v1/websocket";
    private const string AnonKey = "eyJhbGciOiJIUzI1NiIsInR5cCI6IkpXVCJ9.eyJpc3MiOiJzdXBhYmFzZSIsInJlZiI6Imx2Zmd4amd6Y3JlenlienNkbmVuIiwicm9sZSI6ImFub24iLCJpYXQiOjE3NzU5ODAyMjksImV4cCI6MjA5MTU1NjIyOX0.t8b3G7u1W42eM1W0s0eP_4Y6c9M482G1M9k9d6zQ8rM";

    private readonly string _conversationId;
    private readonly string _userId;
    private readonly Func<string?> _getToken;
    private readonly Action _onMessageChange;
    private readonly Action _onReadStateChange;
    private readonly Action<string, bool> _onTyping;

    private readonly CancellationTokenSource _cts = new();
    private ClientWebSocket? _ws;
    private int _refSeq;
    private string Topic => $"realtime:chat:{_conversationId}";
    private DateTime _lastTypingSent = DateTime.MinValue;

    public SpectreRealtimeClient(
        string conversationId,
        string userId,
        Func<string?> getToken,
        Action onMessageChange,
        Action onReadStateChange,
        Action<string, bool> onTyping)
    {
        _conversationId = conversationId;
        _userId = userId;
        _getToken = getToken;
        _onMessageChange = onMessageChange;
        _onReadStateChange = onReadStateChange;
        _onTyping = onTyping;

        _ = Task.Run(RunLoopAsync);
    }

    private async Task RunLoopAsync()
    {
        while (!_cts.IsCancellationRequested)
        {
            try
            {
                using var ws = new ClientWebSocket();
                _ws = ws;
                var uri = new Uri($"{RealtimeBase}?apikey={Uri.EscapeDataString(AnonKey)}&vsn=1.0.0");
                await ws.ConnectAsync(uri, _cts.Token);

                await SendJoinAsync(ws);
                _ = Task.Run(() => HeartbeatLoopAsync(ws, _cts.Token));

                var buf = new byte[16 * 1024];
                var sb = new StringBuilder();
                while (ws.State == WebSocketState.Open && !_cts.IsCancellationRequested)
                {
                    var res = await ws.ReceiveAsync(buf, _cts.Token);
                    if (res.MessageType == WebSocketMessageType.Close) break;
                    sb.Append(Encoding.UTF8.GetString(buf, 0, res.Count));
                    if (res.EndOfMessage)
                    {
                        HandlePacket(sb.ToString());
                        sb.Clear();
                    }
                }
            }
            catch { }
            finally { _ws = null; }

            if (!_cts.IsCancellationRequested)
                await Task.Delay(3000, _cts.Token).ContinueWith(_ => { });
        }
    }

    private async Task SendJoinAsync(ClientWebSocket ws)
    {
        var token = _getToken() ?? "";
        var joinPayload = new
        {
            topic = Topic,
            @event = "phx_join",
            payload = new
            {
                config = new
                {
                    broadcast = new { self = false },
                    presence = new { key = _userId },
                    @private = true,
                    postgres_changes = new object[]
                    {
                        new { @event = "*", schema = "public", table = "messages", filter = $"conversation_id=eq.{_conversationId}" },
                        new { @event = "UPDATE", schema = "public", table = "conversation_members", filter = $"conversation_id=eq.{_conversationId}" }
                    }
                },
                access_token = token
            },
            @ref = Interlocked.Increment(ref _refSeq).ToString(),
            join_ref = "1"
        };
        await SendJsonAsync(ws, joinPayload);
    }

    private async Task HeartbeatLoopAsync(ClientWebSocket ws, CancellationToken ct)
    {
        while (ws.State == WebSocketState.Open && !ct.IsCancellationRequested)
        {
            try
            {
                await Task.Delay(25000, ct);
                if (ws.State != WebSocketState.Open) break;
                await SendJsonAsync(ws, new
                {
                    topic = "phoenix",
                    @event = "heartbeat",
                    payload = new { },
                    @ref = Interlocked.Increment(ref _refSeq).ToString()
                });
            }
            catch { break; }
        }
    }

    public void SendTyping(bool isTyping)
    {
        var ws = _ws;
        if (ws == null || ws.State != WebSocketState.Open) return;
        if (isTyping && (DateTime.UtcNow - _lastTypingSent).TotalMilliseconds < 1500) return;
        _lastTypingSent = DateTime.UtcNow;

        _ = SendJsonAsync(ws, new
        {
            topic = Topic,
            @event = "broadcast",
            payload = new
            {
                type = "broadcast",
                @event = "typing",
                payload = new { user_id = _userId, is_typing = isTyping }
            },
            @ref = Interlocked.Increment(ref _refSeq).ToString()
        });
    }

    private async Task SendJsonAsync(ClientWebSocket ws, object payload)
    {
        try
        {
            if (ws.State != WebSocketState.Open) return;
            var bytes = Encoding.UTF8.GetBytes(JsonSerializer.Serialize(payload));
            await ws.SendAsync(bytes, WebSocketMessageType.Text, true, _cts.Token);
        }
        catch { }
    }

    private void HandlePacket(string json)
    {
        try
        {
            using var doc = JsonDocument.Parse(json);
            var root = doc.RootElement;
            if (!root.TryGetProperty("event", out var evProp)) return;
            var ev = evProp.GetString();

            if (ev == "postgres_changes" && root.TryGetProperty("payload", out var p) && p.TryGetProperty("data", out var d))
            {
                var table = d.TryGetProperty("table", out var t) ? t.GetString() : "";
                if (table == "messages") _onMessageChange();
                else if (table == "conversation_members") _onReadStateChange();
            }
            else if (ev == "broadcast" && root.TryGetProperty("payload", out var bp))
            {
                var subEv = bp.TryGetProperty("event", out var se) ? se.GetString() : "";
                if (subEv == "typing" && bp.TryGetProperty("payload", out var td))
                {
                    var uid = td.TryGetProperty("user_id", out var u) ? u.GetString() ?? "" : "";
                    var typing = td.TryGetProperty("is_typing", out var it) && it.ValueKind == JsonValueKind.True;
                    if (!string.IsNullOrWhiteSpace(uid) && uid != _userId)
                        _onTyping(uid, typing);
                }
            }
        }
        catch { }
    }

    public void Dispose()
    {
        _cts.Cancel();
        try { _ws?.Abort(); } catch { }
        _cts.Dispose();
    }
}
