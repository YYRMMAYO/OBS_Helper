using System.IO;
using System.Text;
using System.Text.Json;
using System.Text.Json.Serialization;
using OBS_Helper.Wpf.Models.Mobile;
using OBS_Helper.Wpf.Services.Live;
using OBS_Helper.Wpf.Services.Obs;
using OBS_Helper.Wpf.Services.Security;

namespace OBS_Helper.Wpf.Services.Mobile;

/// <summary>App 协议 v1 的 HTTP/WS 处理入口（V3.9.0）。</summary>
public sealed class MobileAppProtocol : IDisposable
{
    public const int ProtocolVersion = 1;
    private static readonly TimeSpan AccessTokenLifetime = TimeSpan.FromMinutes(15);
    // 能力位必须与真实实现一致：App 只渲染双方都声明且服务端确实支持的功能。
    // camera.rtmp / upload.resume / mdns 尚未实现，不得出现在这里。
    private static readonly string[] Capabilities =
    {
        "camera.srt", "camera.audio", "camera.layout", "camera.quality",
        "preview.jpeg", "teleprompter", "multicam", "devices", "pair.shortcode",
    };

    private readonly MobileLinkServer _link;
    private readonly MobileSessionStore _sessions;
    private readonly MobileSnapshotService _snapshots;
    private readonly MobileCommandRouter _router;
    private readonly MediaServerManager _media;
    private readonly ObsConnectionService _obs;
    private readonly MobilePreviewService _preview;
    private readonly LanPolicy.RateLimiter _pairLimiter = new(5, TimeSpan.FromSeconds(10));
    // 6 位短码只有 100 万种，必须限速：3 次 / 30 秒 / 设备。
    private readonly LanPolicy.RateLimiter _claimLimiter = new(3, TimeSpan.FromSeconds(30));
    // deviceId 由客户端提供、可以随便换，所以再加一道与设备无关的全局闸门，
    // 防止换 deviceId 绕过上面的限速去枚举短码。
    private readonly LanPolicy.RateLimiter _claimGlobalLimiter = new(10, TimeSpan.FromSeconds(30));
    private readonly object _gate = new();
    private readonly List<AppConnection> _connections = new();
    private readonly DateTimeOffset _startedUtc = DateTimeOffset.UtcNow;

    public MobileAppProtocol(MobileLinkServer link, MobileSessionStore sessions,
        MobileSnapshotService snapshots, MobileCommandRouter router, MediaServerManager media,
        ObsConnectionService obs, MobilePreviewService preview)
    {
        _link = link;
        _sessions = sessions;
        _snapshots = snapshots;
        _router = router;
        _media = media;
        _obs = obs;
        _preview = preview;
        if (_media is not null) _media.StateChanged += OnMediaStateChanged;
    }

    private void OnMediaStateChanged()
    {
        var payload = new
        {
            type = "event",
            name = "camera.sessions.changed",
            data = new { sessions = _media.Sessions.Select(SessionJson).ToArray() },
        };
        List<AppConnection> targets;
        lock (_gate) targets = _connections.ToList();
        foreach (var target in targets) _ = target.SendJsonAsync(payload, CancellationToken.None);
    }

    public async Task HandleHttpAsync(Stream stream, HttpRequest request, CancellationToken ct)
    {
        var path = request.Path;
        if (request.Method == "GET" && path == "/api/v1/info")
        {
            await JsonAsync(stream, 200, new
            {
                ok = true,
                protocolVersion = ProtocolVersion,
                minProtocolVersion = ProtocolVersion,
                maxProtocolVersion = ProtocolVersion,
                serverVersion = ServerVersion(),
                pairingRequired = true,
                capabilities = Capabilities,
            }, ct);
            return;
        }
        if (request.Method == "POST" && path == "/api/v1/pair") { await PairAsync(stream, request, ct); return; }
        if (request.Method == "POST" && path == "/api/v1/pair/claim") { await ClaimAsync(stream, request, ct); return; }
        if (request.Method == "POST" && path == "/api/v1/token/refresh") { await RefreshAsync(stream, request, ct); return; }

        var device = Authenticate(request);
        if (device is null) { await ErrorAsync(stream, 401, FeatureErrors.MobTokenInvalid, ct); return; }

        if (request.Method == "GET" && path == "/api/v1/capabilities")
        {
            await JsonAsync(stream, 200, new
            {
                ok = true,
                capabilities = Capabilities,
                commands = MobileCommandCore.All,
                media = new { srt = true, rtmp = true, whip = false },
                preview = new { jpeg = true },
                maxCameras = MultiCamCore.MaxCameras,
                maxSessions = LanPolicy.MaxSessions,
            }, ct);
            return;
        }
        if (request.Method == "GET" && path == "/api/v1/health")
        {
            await JsonAsync(stream, 200, new
            {
                ok = true,
                obsConnected = _obs.IsConnected,
                sidecarRunning = _media.IsRunning,
                cameraSessions = _media.Sessions.Count,
                uptimeSeconds = (int)(DateTimeOffset.UtcNow - _startedUtc).TotalSeconds,
                lastError = "",
            }, ct);
            return;
        }
        if (request.Method == "GET" && path == "/api/v1/preview.jpg")
        {
            var fps = int.TryParse(request.QueryValue("fps"), out var requested) ? requested : 3;
            var (frame, code) = await _preview.GetFrameAsync(fps, ct).ConfigureAwait(false);
            if (frame is null)
            {
                await ErrorAsync(stream, 502, code.Length > 0 ? code : FeatureErrors.MobPreviewFailed, ct);
                return;
            }
            await WriteBytesAsync(stream, 200, "image/jpeg", frame, ct);
            return;
        }
        if (path == "/api/v1/camera/sessions" || path.StartsWith("/api/v1/camera/sessions/", StringComparison.Ordinal))
        {
            await CameraAsync(stream, request, device, ct);
            return;
        }
        if (path == "/api/v1/devices" || path.StartsWith("/api/v1/devices/", StringComparison.Ordinal))
        {
            await DevicesAsync(stream, request, device, ct);
            return;
        }
        await TextAsync(stream, 404, "Not Found", "not found", ct);
    }

    private async Task PairAsync(Stream stream, HttpRequest request, CancellationToken ct)
    {
        PairBody? body = Read<PairBody>(request.Body);
        if (body is null || string.IsNullOrWhiteSpace(body.PairId) || string.IsNullOrWhiteSpace(body.Secret))
        { await ErrorAsync(stream, 400, FeatureErrors.MobPairBadSecret, ct); return; }
        if (body.Proto < ProtocolVersion)
        {
            await JsonAsync(stream, 426, new
            {
                ok = false, code = FeatureErrors.MobProtocolTooOld,
                minProtocolVersion = ProtocolVersion,
                updateUrl = "https://github.com/YYRMMAYO/OBS_Helper/releases",
            }, ct);
            return;
        }
        if (!_pairLimiter.TryAcquire(string.IsNullOrWhiteSpace(body.DeviceId) ? body.PairId : body.DeviceId))
        { await ErrorAsync(stream, 429, FeatureErrors.MobRateLimited, ct); return; }
        if (!_link.TryConsumePairing(body.PairId, body.Secret))
        { await ErrorAsync(stream, 403, FeatureErrors.MobPairBadSecret, ct); return; }

        var registered = _sessions.RegisterWithRefresh(body.DeviceName, MobileRole.Operator, body.DeviceId);
        if (registered is null) { await ErrorAsync(stream, 409, FeatureErrors.MobDeviceLimit, ct); return; }
        var (device, token, refresh) = registered.Value;
        await JsonAsync(stream, 200, new
        {
            ok = true, token, refreshToken = refresh,
            expiresIn = (int)AccessTokenLifetime.TotalSeconds,
            role = MobileRoles.Name(device.ParsedRole),
            deviceId = device.DeviceId, deviceName = device.Name,
            snapshot = _snapshots.Build(device),
        }, ct);
    }

    /// <summary>
    /// 6 位短码领取配对（App 手动输入 IP 场景）。
    /// 短码空间只有 100 万，因此叠加设备级限速 + 一次性消费 + 120 秒 TTL；失败不区分原因。
    /// </summary>
    private async Task ClaimAsync(Stream stream, HttpRequest request, CancellationToken ct)
    {
        var body = Read<ClaimBody>(request.Body);
        if (body is null || string.IsNullOrWhiteSpace(body.Code) || body.Code.Trim().Length != 6)
        { await ErrorAsync(stream, 400, FeatureErrors.MobPairBadSecret, ct); return; }
        if (body.Proto < ProtocolVersion)
        {
            await JsonAsync(stream, 426, new
            {
                ok = false, code = FeatureErrors.MobProtocolTooOld,
                minProtocolVersion = ProtocolVersion,
                updateUrl = "https://github.com/YYRMAYO/OBS_Helper/releases",
            }, ct);
            return;
        }
        if (!_claimGlobalLimiter.TryAcquire("claim"))
        { await ErrorAsync(stream, 429, FeatureErrors.MobRateLimited, ct); return; }
        if (!_claimLimiter.TryAcquire(string.IsNullOrWhiteSpace(body.DeviceId) ? body.Code : body.DeviceId))
        { await ErrorAsync(stream, 429, FeatureErrors.MobRateLimited, ct); return; }
        if (!_link.TryConsumeShortCode(body.Code))
        { await ErrorAsync(stream, 403, FeatureErrors.MobPairBadSecret, ct); return; }

        var registered = _sessions.RegisterWithRefresh(body.DeviceName, MobileRole.Operator, body.DeviceId);
        if (registered is null) { await ErrorAsync(stream, 409, FeatureErrors.MobDeviceLimit, ct); return; }
        var (device, token, refresh) = registered.Value;
        await JsonAsync(stream, 200, new
        {
            ok = true, token, refreshToken = refresh,
            expiresIn = (int)AccessTokenLifetime.TotalSeconds,
            role = MobileRoles.Name(device.ParsedRole),
            deviceId = device.DeviceId, deviceName = device.Name,
            snapshot = _snapshots.Build(device),
        }, ct);
    }

    private async Task RefreshAsync(Stream stream, HttpRequest request, CancellationToken ct)
    {
        var body = Read<RefreshBody>(request.Body);
        var refreshed = _sessions.RefreshWithRefreshToken(body?.RefreshToken, body?.DeviceId);
        if (refreshed is null) { await ErrorAsync(stream, 401, FeatureErrors.MobTokenInvalid, ct); return; }
        var (device, token, refresh) = refreshed.Value;
        await JsonAsync(stream, 200, new
        {
            ok = true, token, refreshToken = refresh,
            expiresIn = (int)AccessTokenLifetime.TotalSeconds,
            role = MobileRoles.Name(device.ParsedRole), deviceId = device.DeviceId,
        }, ct);
    }

    private async Task CameraAsync(Stream stream, HttpRequest request, MobileDevice device, CancellationToken ct)
    {
        if (!MobileRoles.Allows(device.ParsedRole, MobileRole.Operator))
        { await ErrorAsync(stream, 403, FeatureErrors.MobRoleDenied, ct); return; }

        var parts = request.Path.Split('/', StringSplitOptions.RemoveEmptyEntries);
        if (parts.Length == 4 && request.Method == "GET")
        {
            var sessions = _media.Sessions.Select(SessionJson).ToArray();
            await JsonAsync(stream, 200, new { ok = true, sessions }, ct);
            return;
        }
        if (parts.Length == 4 && request.Method == "POST")
        {
            var body = Read<CameraBody>(request.Body) ?? new CameraBody();
            var lan = MobileLinkServer.DetectLanAddress();
            if (string.IsNullOrWhiteSpace(lan)) { await ErrorAsync(stream, 409, FeatureErrors.CamNoPrivateIp, ct); return; }
            var started = await _media.StartAsync(lan, PhoneCameraQuality.Parse(body.QualityId),
                ParseLayout(body.Layout), body.WithAudio, body.CameraId, ct);
            if (!started.Ok || started.Session is null) { await ErrorAsync(stream, 409, started.Code, ct); return; }
            await JsonAsync(stream, 200, CameraJson(started.Session), ct);
            return;
        }
        if (parts.Length < 5)
        { await TextAsync(stream, 404, "Not Found", "not found", ct); return; }

        var cameraId = Uri.UnescapeDataString(parts[4]);
        var session = _media.Sessions.FirstOrDefault(s => string.Equals(s.CameraId, cameraId, StringComparison.Ordinal));
        if (session is null) { await TextAsync(stream, 404, "Not Found", "camera not found", ct); return; }

        if (parts.Length == 6 && parts[5].Equals("status", StringComparison.OrdinalIgnoreCase) && request.Method == "GET")
        {
            var (ok, code, publishing) = await _media.CheckPublishAsync(ct);
            await JsonAsync(stream, ok ? 200 : 502, new
            {
                ok, code = ok ? "" : code, publishing, protocol = "srt",
                bitrateKbps = session.Quality.BitrateKbps, fps = session.Quality.Fps,
                resolution = $"{session.Quality.Width}x{session.Quality.Height}",
                audio = session.WithAudio,
                lastPacketUtc = publishing ? DateTimeOffset.UtcNow : (DateTimeOffset?)null,
            }, ct);
            return;
        }
        if (parts.Length == 5 && request.Method == "DELETE")
        {
            await _media.StopCameraAsync(cameraId);
            await JsonAsync(stream, 200, new { ok = true }, ct);
            return;
        }
        if (parts.Length == 5 && request.Method == "PATCH")
        {
            var body = Read<CameraBody>(request.Body);
            if (body is null) { await ErrorAsync(stream, 400, FeatureErrors.MobCommandInvalid, ct); return; }
            var layout = ParseLayout(body.Layout, session.Layout);
            var quality = string.IsNullOrWhiteSpace(body.QualityId) ? session.Quality : PhoneCameraQuality.Parse(body.QualityId);
            if (quality.Id != session.Quality.Id || body.WithAudio != session.WithAudio)
            {
                var lan = MobileLinkServer.DetectLanAddress();
                if (string.IsNullOrWhiteSpace(lan)) { await ErrorAsync(stream, 409, FeatureErrors.CamNoPrivateIp, ct); return; }
                await _media.StopCameraAsync(cameraId);
                var restarted = await _media.StartAsync(lan, quality, layout, body.WithAudio, cameraId, ct);
                if (!restarted.Ok || restarted.Session is null) { await ErrorAsync(stream, 409, restarted.Code, ct); return; }
                await JsonAsync(stream, 200, CameraJson(restarted.Session), ct);
                return;
            }
            var updated = await _media.SetLayoutAsync(cameraId, layout);
            if (!updated.Ok) { await ErrorAsync(stream, 409, updated.Code, ct); return; }
            await JsonAsync(stream, 200, CameraJson(session), ct);
            return;
        }
        await TextAsync(stream, 404, "Not Found", "not found", ct);
    }

    private async Task DevicesAsync(Stream stream, HttpRequest request, MobileDevice device, CancellationToken ct)
    {
        if (request.Method == "GET" && request.Path == "/api/v1/devices")
        {
            var devices = _sessions.Devices.Select(d => new
            {
                deviceId = d.DeviceId, name = d.Name, role = MobileRoles.Name(d.ParsedRole),
                lastSeenUtc = d.LastSeenUtc,
                current = string.Equals(d.DeviceId, device.DeviceId, StringComparison.Ordinal),
            }).ToArray();
            await JsonAsync(stream, 200, new { ok = true, devices }, ct);
            return;
        }
        if (request.Method == "POST" && request.Path == "/api/v1/devices/self/revoke")
        {
            Revoke(device.DeviceId);
            await JsonAsync(stream, 200, new { ok = true }, ct);
            return;
        }
        if (!MobileRoles.Allows(device.ParsedRole, MobileRole.Admin))
        { await ErrorAsync(stream, 403, FeatureErrors.MobRoleDenied, ct); return; }

        var parts = request.Path.Split('/', StringSplitOptions.RemoveEmptyEntries);
        if (parts.Length != 5) { await TextAsync(stream, 404, "Not Found", "not found", ct); return; }
        var id = Uri.UnescapeDataString(parts[4]);
        if (request.Method == "DELETE")
        {
            Revoke(id);
            await JsonAsync(stream, 200, new { ok = true }, ct);
            return;
        }
        if (request.Method == "PATCH")
        {
            var body = Read<DevicePatchBody>(request.Body);
            if (body is null) { await ErrorAsync(stream, 400, FeatureErrors.MobCommandInvalid, ct); return; }
            if (!string.IsNullOrWhiteSpace(body.Name)) _sessions.Rename(id, body.Name);
            if (!string.IsNullOrWhiteSpace(body.Role) && Enum.TryParse<MobileRole>(body.Role, true, out var role))
                _sessions.SetRole(id, role);
            await JsonAsync(stream, 200, new { ok = true }, ct);
            return;
        }
        await TextAsync(stream, 404, "Not Found", "not found", ct);
    }

    private void Revoke(string deviceId)
    {
        _sessions.Revoke(deviceId);
        _link.RevokeDevice(deviceId);
        List<AppConnection> targets;
        lock (_gate) targets = _connections.Where(c => c.Device.DeviceId == deviceId).ToList();
        foreach (var target in targets)
            _ = target.SendCloseAsync(4001, "revoked", CancellationToken.None);
    }

    // ---------------------------------------------------------------- WebSocket

    public async Task HandleWebSocketAsync(Stream stream, HttpRequest request, CancellationToken ct)
    {
        if (!WebSocketFrameCore.IsValidHandshake(request, out var acceptKey))
        { await TextAsync(stream, 400, "Bad Request", "bad websocket handshake", ct); return; }
        await stream.WriteAsync(WebSocketFrameCore.BuildHandshakeResponse(acceptKey), ct);
        await stream.FlushAsync(ct);

        var buffer = new MemoryStream();
        using var authTimeout = CancellationTokenSource.CreateLinkedTokenSource(ct);
        authTimeout.CancelAfter(TimeSpan.FromSeconds(5));
        WsFrame? first;
        try { first = await ReadFrameAsync(stream, buffer, authTimeout.Token); }
        catch (OperationCanceledException) { await SendCloseAsync(stream, 4001, "auth timeout", ct); return; }
        if (first is null || first.Opcode != WsOpcode.Text)
        { await SendCloseAsync(stream, 4001, "hello required", ct); return; }

        WsHello? hello;
        try { hello = JsonSerializer.Deserialize<WsHello>(first.Payload, MobileStateCore.JsonOptions); }
        catch (JsonException) { hello = null; }
        if (hello is null || string.IsNullOrWhiteSpace(hello.Token))
        { await SendCloseAsync(stream, 4001, "auth required", ct); return; }
        if (hello.Proto < ProtocolVersion)
        { await SendCloseAsync(stream, 4002, "protocol too old", ct); return; }
        var device = _sessions.Authenticate(hello.Token);
        if (device is null) { await SendCloseAsync(stream, 4001, "invalid token", ct); return; }

        lock (_gate)
        {
            if (_connections.Count >= LanPolicy.MaxSessions)
            {
                _ = SendCloseAsync(stream, 4029, "too many sessions", ct);
                return;
            }
        }

        var connection = new AppConnection(stream, device, _snapshots);
        lock (_gate) _connections.Add(connection);
        try
        {
            await connection.SendJsonAsync(new
            {
                type = "hello", proto = ProtocolVersion, serverVersion = ServerVersion(),
                capabilities = Capabilities, deviceId = device.DeviceId,
                serverTime = DateTimeOffset.UtcNow, state = _snapshots.Build(device),
            }, ct);
            using var linked = CancellationTokenSource.CreateLinkedTokenSource(ct);
            var push = connection.PushStateLoopAsync(linked.Token);
            await ReadLoopAsync(connection, buffer, linked.Token);
            linked.Cancel();
            try { await push; } catch (OperationCanceledException) { }
        }
        finally
        {
            lock (_gate) _connections.Remove(connection);
            connection.Close();
        }
    }

    private async Task ReadLoopAsync(AppConnection connection, MemoryStream buffer, CancellationToken ct)
    {
        while (connection.IsOpen && !ct.IsCancellationRequested)
        {
            WsFrame? frame;
            try { frame = await ReadFrameAsync(connection.Stream, buffer, ct); }
            catch (HttpFormatException) { await connection.SendCloseAsync(1002, "bad frame", ct); break; }
            if (frame is null) break;
            if (frame.Opcode == WsOpcode.Close) break;
            if (frame.Opcode == WsOpcode.Ping)
            { await connection.SendAsync(WebSocketFrameCore.Encode(WsOpcode.Pong, frame.Payload), ct); continue; }
            if (frame.Opcode != WsOpcode.Text) continue;

            MobileCommandRequest? command;
            try { command = JsonSerializer.Deserialize<MobileCommandRequest>(frame.Payload, MobileStateCore.JsonOptions); }
            catch (JsonException)
            {
                await connection.SendJsonAsync(new
                {
                    type = "error", code = FeatureErrors.MobCommandInvalid,
                    message = FeatureErrors.Describe(FeatureErrors.MobCommandInvalid),
                }, ct);
                continue;
            }
            if (command is null) continue;
            if (command.Command.Equals("ping", StringComparison.OrdinalIgnoreCase))
            { await connection.SendJsonAsync(new { type = "pong" }, ct); continue; }
            var result = await _router.ExecuteAsync(connection.Device, command, ct);
            await connection.SendJsonAsync(result, ct);
        }
    }

    public void Dispose()
    {
        if (_media is not null) _media.StateChanged -= OnMediaStateChanged;
        List<AppConnection> targets;
        lock (_gate) { targets = _connections.ToList(); _connections.Clear(); }
        foreach (var target in targets) target.Close();
    }

    // ---------------------------------------------------------------- 工具

    private MobileDevice? Authenticate(HttpRequest request)
    {
        var header = request.Header("Authorization") ?? "";
        if (!header.StartsWith("Bearer ", StringComparison.OrdinalIgnoreCase)) return null;
        return _sessions.Authenticate(header["Bearer ".Length..].Trim());
    }

    private static string ServerVersion()
        => typeof(MobileAppProtocol).Assembly.GetName().Version?.ToString(3) ?? "3.9.0";

    private static PhoneCameraLayout ParseLayout(string? value, PhoneCameraLayout fallback = PhoneCameraLayout.Fullscreen)
        => value?.Trim().ToLowerInvariant() switch
        {
            "fullscreen" => PhoneCameraLayout.Fullscreen,
            "pip-bottom-right" => PhoneCameraLayout.PipBottomRight,
            "side-left-third" => PhoneCameraLayout.SideLeftThird,
            "portrait-crop" => PhoneCameraLayout.PortraitCrop,
            _ => fallback,
        };

    private static string LayoutId(PhoneCameraLayout layout) => layout switch
    {
        PhoneCameraLayout.PipBottomRight => "pip-bottom-right",
        PhoneCameraLayout.SideLeftThird => "side-left-third",
        PhoneCameraLayout.PortraitCrop => "portrait-crop",
        _ => "fullscreen",
    };

    private static object SessionJson(PhoneCameraSession session) => new
    {
        cameraId = session.CameraId, protocol = "srt", layout = LayoutId(session.Layout),
        qualityId = session.Quality.Id, withAudio = session.WithAudio,
        obs = new { sceneName = session.SceneName, sourceName = session.SourceName },
    };

    private static object CameraJson(PhoneCameraSession session) => new
    {
        ok = true, cameraId = session.CameraId, protocol = "srt",
        publish = new
        {
            url = PhoneCameraCore.SrtPublishUrl(session.LanAddress, session.SrtPort, session.StreamKey),
            streamId = "live/" + session.StreamKey, key = session.StreamKey, passphrase = (string?)null,
        },
        expiresAt = session.StartedUtc.AddHours(LanPolicy.SessionHours),
        obs = new { sceneName = session.SceneName, sourceName = session.SourceName },
        layout = LayoutId(session.Layout), qualityId = session.Quality.Id, withAudio = session.WithAudio,
    };

    private static T? Read<T>(byte[] body) where T : class
    {
        try { return JsonSerializer.Deserialize<T>(body, MobileStateCore.JsonOptions); }
        catch (JsonException) { return null; }
    }

    private static async Task<WsFrame?> ReadFrameAsync(Stream stream, MemoryStream buffer, CancellationToken ct)
    {
        var chunk = new byte[4096];
        while (true)
        {
            var span = buffer.GetBuffer().AsSpan(0, (int)buffer.Length);
            if (WebSocketFrameCore.TryDecode(span, out var frame, out var consumed))
            {
                var rest = span[consumed..].ToArray();
                buffer.SetLength(0);
                buffer.Write(rest);
                return frame;
            }
            var read = await stream.ReadAsync(chunk.AsMemory(0, chunk.Length), ct);
            if (read <= 0) return null;
            buffer.Write(chunk, 0, read);
            if (buffer.Length > WebSocketFrameCore.MaxFrameBytes * 2L) throw new HttpFormatException("frame too large");
        }
    }

    private static async Task SendCloseAsync(Stream stream, int code, string reason, CancellationToken ct)
    {
        try
        {
            await stream.WriteAsync(WebSocketFrameCore.EncodeClose(code, reason), ct);
            await stream.FlushAsync(ct);
        }
        catch (Exception) { }
    }

    private static Task JsonAsync(Stream stream, int status, object payload, CancellationToken ct)
        => WriteAsync(stream, status, "application/json; charset=utf-8",
            JsonSerializer.Serialize(payload, MobileStateCore.JsonOptions), ct, null);

    private static Task ErrorAsync(Stream stream, int status, string code, CancellationToken ct)
        => JsonAsync(stream, status, new { ok = false, code, message = FeatureErrors.Describe(code) }, ct);

    private static Task TextAsync(Stream stream, int status, string reason, string text, CancellationToken ct)
        => WriteAsync(stream, status, "text/plain; charset=utf-8", text, ct, reason);

    private static async Task WriteBytesAsync(Stream stream, int status, string contentType, byte[] payload,
        CancellationToken ct)
    {
        var headers = new Dictionary<string, string>
        {
            ["Cache-Control"] = "no-store",
            ["X-Content-Type-Options"] = "nosniff",
        };
        var response = HttpWireCore.BuildResponse(status, Reason(status), contentType, payload, headers);
        await stream.WriteAsync(response, ct);
        await stream.FlushAsync(ct);
    }

    private static async Task WriteAsync(Stream stream, int status, string contentType, string text,
        CancellationToken ct, string? reason)
    {
        var headers = new Dictionary<string, string>
        {
            ["Cache-Control"] = "no-store",
            ["X-Content-Type-Options"] = "nosniff",
        };
        var response = HttpWireCore.BuildResponse(status, reason ?? Reason(status), contentType,
            Encoding.UTF8.GetBytes(text), headers);
        await stream.WriteAsync(response, ct);
        await stream.FlushAsync(ct);
    }

    private static string Reason(int status) => status switch
    {
        200 => "OK", 400 => "Bad Request", 401 => "Unauthorized", 403 => "Forbidden",
        404 => "Not Found", 409 => "Conflict", 426 => "Upgrade Required",
        429 => "Too Many Requests", 502 => "Bad Gateway", _ => "Error",
    };

    private sealed class PairBody
    {
        public string PairId { get; set; } = "";
        public string Secret { get; set; } = "";
        public string DeviceId { get; set; } = "";
        public string DeviceName { get; set; } = "";
        public int Proto { get; set; } = ProtocolVersion;
    }

    private sealed class ClaimBody
    {
        public string Code { get; set; } = "";
        public string DeviceId { get; set; } = "";
        public string DeviceName { get; set; } = "";
        public string AppVersion { get; set; } = "";
        public string Platform { get; set; } = "android";
        public int Proto { get; set; } = ProtocolVersion;
    }

    private sealed class RefreshBody
    {
        public string RefreshToken { get; set; } = "";
        public string DeviceId { get; set; } = "";
    }

    private sealed class CameraBody
    {
        public string CameraId { get; set; } = "";
        public string QualityId { get; set; } = "720p30";
        public string Layout { get; set; } = "fullscreen";
        public bool WithAudio { get; set; } = true;
    }

    private sealed class DevicePatchBody
    {
        public string Name { get; set; } = "";
        public string Role { get; set; } = "";
    }

    private sealed class WsHello
    {
        [JsonPropertyName("type")] public string Type { get; set; } = "";
        [JsonPropertyName("proto")] public int Proto { get; set; } = ProtocolVersion;
        [JsonPropertyName("token")] public string Token { get; set; } = "";
    }

    private sealed class AppConnection
    {
        private readonly SemaphoreSlim _writeGate = new(1, 1);
        private readonly MobileSnapshotService _snapshots;
        private string _lastState = "";
        private MobileSnapshot? _lastSnapshot;
        private DateTimeOffset _lastPushUtc;

        public AppConnection(Stream stream, MobileDevice device, MobileSnapshotService snapshots)
        {
            Stream = stream;
            Device = device;
            _snapshots = snapshots;
        }

        public Stream Stream { get; }
        public MobileDevice Device { get; }
        public bool IsOpen { get; private set; } = true;

        public Task SendJsonAsync(object payload, CancellationToken ct)
            => SendAsync(WebSocketFrameCore.EncodeText(JsonSerializer.Serialize(payload, MobileStateCore.JsonOptions)), ct);

        public async Task SendAsync(byte[] payload, CancellationToken ct)
        {
            if (!IsOpen) return;
            using var timeout = CancellationTokenSource.CreateLinkedTokenSource(ct);
            timeout.CancelAfter(TimeSpan.FromSeconds(2));
            try
            {
                await _writeGate.WaitAsync(timeout.Token);
                try { await Stream.WriteAsync(payload, timeout.Token); }
                finally { _writeGate.Release(); }
            }
            catch (Exception) { Close(); }
        }

        public async Task SendCloseAsync(int code, string reason, CancellationToken ct)
        {
            if (!IsOpen) return;
            await SendAsync(WebSocketFrameCore.EncodeClose(code, reason), ct);
            Close();
        }

        public async Task PushStateLoopAsync(CancellationToken ct)
        {
            while (IsOpen && !ct.IsCancellationRequested)
            {
                await Task.Delay(TimeSpan.FromSeconds(1), ct);
                if (!IsOpen) break;
                var snapshot = _snapshots.Build(Device);
                var json = MobileStateCore.Serialize(snapshot);
                if (json == _lastState && DateTimeOffset.UtcNow - _lastPushUtc < TimeSpan.FromSeconds(5)) continue;
                var prev = _lastSnapshot;
                var onlyClockChanged = prev is not null
                    && prev.CurrentScene == snapshot.CurrentScene
                    && prev.Recording == snapshot.Recording
                    && prev.Streaming == snapshot.Streaming
                    && prev.Tally == snapshot.Tally
                    && prev.Teleprompter.Playing == snapshot.Teleprompter.Playing
                    && (prev.RecordTime != snapshot.RecordTime || prev.StreamTime != snapshot.StreamTime);
                _lastState = json;
                _lastSnapshot = snapshot;
                _lastPushUtc = DateTimeOffset.UtcNow;
                if (onlyClockChanged)
                {
                    await SendJsonAsync(new
                    {
                        type = "state.patch",
                        patch = new
                        {
                            recordTime = snapshot.RecordTime,
                            streamTime = snapshot.StreamTime,
                            timer = snapshot.Timer,
                            system = snapshot.System,
                        },
                    }, ct);
                }
                else
                {
                    await SendJsonAsync(snapshot, ct);
                }
            }
        }

        public void Close()
        {
            if (!IsOpen) return;
            IsOpen = false;
            try { Stream.Dispose(); } catch (Exception) { }
        }
    }
}
