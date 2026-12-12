using OBS_Helper.Wpf.Models.Mobile;
using OBS_Helper.Wpf.Services.Mobile;
using OBS_Helper.Wpf.Services.Security;
using Xunit;

namespace OBS_Helper.Wpf.Tests;

public class MobileCoreTests
{
    private static readonly DateTimeOffset Now = new(2026, 10, 30, 12, 0, 0, TimeSpan.FromHours(8));

    [Fact]
    public void PairingSessionExpiresAndIsOneTime()
    {
        var (session, secret) = PairingCore.CreateSession(Now, TimeSpan.FromSeconds(120), "123456", "pair1", "secret-value");
        Assert.Equal(PairOutcome.Ok, PairingCore.Consume(session, secret, Now.AddSeconds(1)));
        Assert.Equal(PairOutcome.Used, PairingCore.Consume(session, secret, Now.AddSeconds(2)));

        var (expired, secret2) = PairingCore.CreateSession(Now, TimeSpan.FromSeconds(1), "654321", "pair2", "s2");
        Assert.Equal(PairOutcome.Expired, PairingCore.Consume(expired, secret2, Now.AddSeconds(2)));
    }

    [Fact]
    public void PairingRejectsWrongSecretAndUnknownSession()
    {
        var (session, _) = PairingCore.CreateSession(Now, pairId: "p", secret: "right");
        Assert.Equal(PairOutcome.BadSecret, PairingCore.Consume(session, "wrong", Now));
        Assert.Equal(PairOutcome.UnknownPair, PairingCore.Consume(null, "right", Now));
    }

    [Fact]
    public void PairUrlKeepsSecretInFragment()
    {
        var url = PairingCore.BuildPairUrl("http://192.168.1.5:8080/", "abc", "topsecret");
        Assert.Equal("http://192.168.1.5:8080/m/abc#topsecret", url);
        Assert.True(PairingCore.TryParsePairUrl(url, out var pairId, out var secret));
        Assert.Equal("abc", pairId);
        Assert.Equal("topsecret", secret);
    }

    [Fact]
    public void CommandWhitelistHasNoRawObsPassthrough()
    {
        Assert.DoesNotContain("obs.request", MobileCommandCore.All);
        Assert.NotNull(MobileCommandCore.Find("scene.set"));
        Assert.Null(MobileCommandCore.Find("obs.request"));
        Assert.True(MobileCommandCore.Find("stream.start")!.Destructive);
    }

    [Fact]
    public void CommandRoleMatrixIsEnforced()
    {
        var request = new MobileCommandRequest { RequestId = "r1", Command = "stream.start" };
        var context = new MobileCommandCore.Context { ObsOnline = true };
        // V3.9.0：开始/停止推流下放到默认角色 operator（原来是 admin，导致 App 里按钮永远点不动）。
        // 破坏性动作仍然要求显式 confirm —— App 的「开始推流」按钮会把 confirm 一起发上来。
        Assert.Equal(FeatureErrors.MobCommandInvalid,
            MobileCommandCore.Validate(request, MobileRole.Operator, context, "r1").Code);
        request.Params["confirm"] = System.Text.Json.JsonSerializer.SerializeToElement(true);
        Assert.True(MobileCommandCore.Validate(request, MobileRole.Operator, context, "r1").Ok);
        Assert.Equal(FeatureErrors.MobRoleDenied,
            MobileCommandCore.Validate(request, MobileRole.Viewer, context, "r1").Code);
        // admin 也必须有 confirm
        request.Params.Remove("confirm");
        Assert.Equal(FeatureErrors.MobCommandInvalid,
            MobileCommandCore.Validate(request, MobileRole.Admin, context, "r1").Code);
        request.Params["confirm"] = System.Text.Json.JsonSerializer.SerializeToElement(true);
        Assert.True(MobileCommandCore.Validate(request, MobileRole.Admin, context, "r1").Ok);
    }

    [Fact]
    public void CommandParameterValidationUsesCurrentState()
    {
        var context = new MobileCommandCore.Context
        {
            ObsOnline = true,
            Scenes = new[] { "主场景" },
            Audio = new[] { new MobileAudioState { Name = "麦克风" } },
            SceneItemIds = new[] { 3 },
        };
        var scene = new MobileCommandRequest { RequestId = "a", Command = "scene.set" };
        scene.Params["scene"] = System.Text.Json.JsonSerializer.SerializeToElement("不存在");
        Assert.False(MobileCommandCore.Validate(scene, MobileRole.Operator, context, "a").Ok);

        var audio = new MobileCommandRequest { RequestId = "b", Command = "audio.volume" };
        audio.Params["input"] = System.Text.Json.JsonSerializer.SerializeToElement("麦克风");
        audio.Params["volumeDb"] = System.Text.Json.JsonSerializer.SerializeToElement(-6.0);
        Assert.True(MobileCommandCore.Validate(audio, MobileRole.Operator, context, "b").Ok);

        var source = new MobileCommandRequest { RequestId = "c", Command = "source.toggle" };
        source.Params["sceneItemId"] = System.Text.Json.JsonSerializer.SerializeToElement(99);
        source.Params["enabled"] = System.Text.Json.JsonSerializer.SerializeToElement(true);
        Assert.False(MobileCommandCore.Validate(source, MobileRole.Operator, context, "c").Ok);
    }

    [Fact]
    public void VolumeIsClamped()
    {
        Assert.Equal(-100, MobileCommandCore.ClampVolume(double.NaN));
        Assert.Equal(0, MobileCommandCore.ClampVolume(12));
        Assert.Equal(-15, MobileCommandCore.ClampVolume(-15));
    }

    [Fact]
    public void IdempotencyCacheReturnsSameResultAndPrunes()
    {
        var now = Now;
        var cache = new MobileCommandCore.IdempotencyCache(() => now);
        var result = MobileCommandResult.Success("r1");
        cache.Put("dev", "r1", result);
        Assert.True(cache.TryGet("dev", "r1", out var cached));
        Assert.Same(result, cached);
        now = now.AddSeconds(61);
        Assert.False(cache.TryGet("dev", "r1", out _));
    }

    [Fact]
    public void TallyAndElapsedFormatting()
    {
        Assert.Equal("off", MobileStateCore.Tally(false, true, true));
        Assert.Equal("red", MobileStateCore.Tally(true, true, false));
        Assert.Equal("green", MobileStateCore.Tally(true, false, false));
        Assert.Equal("01:02:03", MobileStateCore.FormatElapsed(new TimeSpan(1, 2, 3)));
        Assert.Equal("00:00:00", MobileStateCore.FormatElapsed(TimeSpan.FromSeconds(-5)));
        var (chosen, drift) = MobileStateCore.ReconcileElapsed(TimeSpan.FromSeconds(10), TimeSpan.FromSeconds(10.4));
        Assert.Equal(TimeSpan.FromSeconds(10), chosen);
        Assert.True(drift < 1);
    }

    [Fact]
    public void SessionStoreRegistersAuthenticatesAndRevokes()
    {
        var path = Path.Combine(Path.GetTempPath(), "obshelper-test-" + Guid.NewGuid().ToString("N"), "devices.json");
        var store = new MobileSessionStore(path, () => Now);
        var registered = store.Register("  小明的手机 ", MobileRole.Operator);
        Assert.NotNull(registered);
        var (device, token) = registered!.Value;
        Assert.Equal("小明的手机", device.Name);
        Assert.NotNull(store.Authenticate(token));
        Assert.True(store.Revoke(device.DeviceId));
        Assert.Null(store.Authenticate(token));
        try { Directory.Delete(Path.GetDirectoryName(path)!, true); } catch { }
    }

    [Fact]
    public void SessionStoreEnforcesDeviceLimit()
    {
        var path = Path.Combine(Path.GetTempPath(), "obshelper-test-" + Guid.NewGuid().ToString("N"), "devices.json");
        var store = new MobileSessionStore(path, () => Now);
        for (var i = 0; i < LanPolicy.MaxDevices; i++) Assert.NotNull(store.Register("p" + i, MobileRole.Viewer));
        Assert.Null(store.Register("overflow", MobileRole.Viewer));
        try { Directory.Delete(Path.GetDirectoryName(path)!, true); } catch { }
    }

    [Fact]
    public void RePairingTheSameDeviceRefreshesInsteadOfConsumingASlot()
    {
        var path = Path.Combine(Path.GetTempPath(), "obshelper-test-" + Guid.NewGuid().ToString("N"), "devices.json");
        var store = new MobileSessionStore(path, () => Now);
        var first = store.Register("phone", MobileRole.Operator, "device-1")!.Value;
        for (var i = 0; i < 10; i++)
        {
            var again = store.Register("phone", MobileRole.Operator, "device-1");
            Assert.NotNull(again);
            Assert.Equal("device-1", again!.Value.Device.DeviceId);
        }
        Assert.Single(store.Devices);
        Assert.Null(store.Authenticate(first.Token));
        try { Directory.Delete(Path.GetDirectoryName(path)!, true); } catch { }
    }

    [Fact]
    public void RefreshTokenRotatesAndRevokeRejectsFurtherRefresh()
    {
        var path = Path.Combine(Path.GetTempPath(), "obshelper-test-" + Guid.NewGuid().ToString("N"), "devices.json");
        var store = new MobileSessionStore(path, () => Now);
        var first = store.RegisterWithRefresh("phone", MobileRole.Operator, "device-1")!.Value;
        var second = store.RefreshWithRefreshToken(first.RefreshToken, "device-1");
        Assert.NotNull(second);
        Assert.NotEqual(first.RefreshToken, second!.Value.RefreshToken);
        Assert.Null(store.RefreshWithRefreshToken(first.RefreshToken, "device-1"));
        Assert.NotNull(store.RefreshWithRefreshToken(second.Value.RefreshToken, "device-1"));
        Assert.True(store.Revoke("device-1"));
        Assert.Null(store.RefreshWithRefreshToken(second.Value.RefreshToken, "device-1"));
        try { Directory.Delete(Path.GetDirectoryName(path)!, true); } catch { }
    }

    [Fact]
    public void RefreshRotatesTheTokenAndKeepsTheDevice()
    {
        var path = Path.Combine(Path.GetTempPath(), "obshelper-test-" + Guid.NewGuid().ToString("N"), "devices.json");
        var store = new MobileSessionStore(path, () => Now);
        var first = store.Register("phone", MobileRole.Operator)!.Value;
        var refreshed = store.Refresh(first.Token);
        Assert.NotNull(refreshed);
        Assert.Equal(first.Device.DeviceId, refreshed!.Value.Device.DeviceId);
        Assert.NotEqual(first.Token, refreshed.Value.Token);
        Assert.Null(store.Authenticate(first.Token));
        Assert.NotNull(store.Authenticate(refreshed.Value.Token));
        try { Directory.Delete(Path.GetDirectoryName(path)!, true); } catch { }
    }

    [Fact]
    public void SessionStoreExpiresIdleDevices()
    {
        var now = Now;
        var path = Path.Combine(Path.GetTempPath(), "obshelper-test-" + Guid.NewGuid().ToString("N"), "devices.json");
        var store = new MobileSessionStore(path, () => now);
        var registered = store.Register("p", MobileRole.Viewer)!.Value;
        now = now.AddMinutes(LanPolicy.IdleMinutes + 1);
        Assert.Null(store.Authenticate(registered.Token));
        try { Directory.Delete(Path.GetDirectoryName(path)!, true); } catch { }
    }

    [Fact]
    public void CameraUrlsUsePublishKeyAndLoopbackRtsp()
    {
        var key = PhoneCameraCore.NewStreamKey();
        Assert.True(PhoneCameraCore.IsValidKey(key));
        Assert.Equal($"srt://192.168.1.9:9000?streamid=publish:live/{key}", PhoneCameraCore.SrtPublishUrl("192.168.1.9", 9000, key));
        Assert.Equal($"rtmp://192.168.1.9:1935/live/{key}", PhoneCameraCore.RtmpPublishUrl("192.168.1.9", 1935, key));
        Assert.Equal($"rtsp://127.0.0.1:8554/live/{key}", PhoneCameraCore.RtspLoopbackUrl(8554, key));
    }

    [Fact]
    public void CameraQrUsesLarixGroveAndFallsBackWhenTooLong()
    {
        var key = PhoneCameraCore.NewStreamKey();
        var srt = PhoneCameraCore.SrtPublishUrl("192.168.1.9", 9000, key);
        var grove = PhoneCameraCore.LarixGroveUrl("OBS Helper cam1", srt);

        Assert.StartsWith("larix://set/v1?conn[][url]=srt%3A%2F%2F", grove);
        Assert.Contains("&conn[][name]=OBS%20Helper%20cam1", grove);
        Assert.Contains(Uri.EscapeDataString(srt), grove);

        var (payload, isGrove) = PhoneCameraCore.BuildLarixQrPayload("OBS Helper cam1", srt);
        Assert.True(isGrove);
        Assert.Equal(grove, payload);
        Assert.InRange(QrCodeCore.Encode(payload).Version, 1, 10);

        // Grove 链接超出 V10/M 容量时，必须回退成仍然能扫的裸 SRT 地址。
        var longUrl = "srt://" + new string('a', 160);
        var (fallback, fallbackIsGrove) = PhoneCameraCore.BuildLarixQrPayload("OBS Helper cam1", longUrl);
        Assert.False(fallbackIsGrove);
        Assert.Equal(longUrl, fallback);
        Assert.InRange(QrCodeCore.Encode(fallback).Version, 1, 10);

        var whip = PhoneCameraCore.WhipPublishUrl("192.168.1.9", 8889, key);
        var (whipPayload, whipIsGrove) = PhoneCameraCore.BuildLarixQrPayload("OBS Helper WHIP cam1", whip);
        Assert.True(whipIsGrove);
        Assert.Contains(Uri.EscapeDataString(whip), whipPayload);
        Assert.InRange(QrCodeCore.Encode(whipPayload).Version, 1, 10);
    }

    [Fact]
    public void CameraOnlyAcceptsPrivatePublishers()
    {
        Assert.True(PhoneCameraCore.AllowsPublishFrom("192.168.1.20"));
        Assert.False(PhoneCameraCore.AllowsPublishFrom("8.8.8.8"));
        Assert.False(PhoneCameraCore.AllowsPublishFrom(null));
        Assert.False(PhoneCameraCore.IsValidKey("short"));
        Assert.False(PhoneCameraCore.IsValidKey("../../etc"));
    }

    [Fact]
    public void CameraLayoutsFitInsideCanvas()
    {
        foreach (PhoneCameraLayout layout in Enum.GetValues<PhoneCameraLayout>())
        {
            var (x, y, w, h) = PhoneCameraCore.ComputeBounds(1920, 1080, 1280, 720, layout);
            Assert.True(x >= 0 && y >= 0, layout.ToString());
            Assert.True(x + w <= 1920, layout.ToString());
            Assert.True(y + h <= 1080, layout.ToString());
            Assert.True(w > 0 && h > 0, layout.ToString());
        }
        var portrait = PhoneCameraCore.ComputeBounds(1920, 1080, 720, 1280, PhoneCameraLayout.PortraitCrop);
        Assert.True(Math.Abs(portrait.Width * 16 - portrait.Height * 9) <= 16);
    }

    [Fact]
    public void MediaServerConfigBindsApiToLoopbackAndDisablesWebrtc()
    {
        var yml = PhoneCameraCore.BuildConfig(8554, 1935, 8890, 9997);
        Assert.Contains("rtsp: yes", yml);
        Assert.Contains("srt: yes", yml);
        Assert.Contains("hls: no", yml);
        Assert.Contains("webrtc: no", yml);
        Assert.Contains("apiAddress: 127.0.0.1:9997", yml);
        Assert.DoesNotContain("0.0.0.0", yml);
    }

    [Fact]
    public void MediaServerConfigWithWebRtcEnablesWatchAndWhip()
    {
        var yml = PhoneCameraCore.BuildConfig(8554, 1935, 8890, 9997, 8889, "192.168.1.10", 9998);
        Assert.Contains("webrtc: yes", yml);
        Assert.Contains("webrtcAddress: :8889", yml);
        Assert.Contains("webrtcIPsFromInterfaces: yes", yml);
        Assert.Contains("webrtcAllowOrigins: ['http://127.0.0.1:8889', 'http://localhost:8889', 'http://192.168.1.10:8889']", yml);
        Assert.DoesNotContain("'*'", yml);
        Assert.Contains("authMethod: http", yml);
        Assert.Contains("authHTTPAddress: http://127.0.0.1:9998/auth", yml);
        Assert.Contains("  - action: api", yml);
        Assert.Equal("http://192.168.1.10:8889/live/key",
            PhoneCameraCore.VideoWatchUrl("192.168.1.10", 8889, "key"));
        Assert.Equal("http://192.168.1.10:8889/live/key/whip",
            PhoneCameraCore.WhipPublishUrl("192.168.1.10", 8889, "key"));
    }

    [Theory]
    [InlineData("publish", "srt", "live/key", "192.168.1.20", true, true)]
    [InlineData("publish", "rtmp", "live/key", "192.168.1.20", true, true)]
    [InlineData("publish", "webrtc", "live/key", "192.168.1.20", true, true)]
    [InlineData("read", "rtsp", "live/key", "127.0.0.1", true, true)]
    [InlineData("read", "webrtc", "live/key", "192.168.1.20", true, true)]
    [InlineData("publish", "srt", "live/other", "192.168.1.20", false, false)]
    [InlineData("publish", "srt", "live/key", "8.8.8.8", true, false)]
    [InlineData("publish", "srt", "live/key", "192.168.1.20", false, false)]
    [InlineData("api", "http", "live/key", "127.0.0.1", true, false)]
    [InlineData("playback", "http", "live/key", "127.0.0.1", true, false)]
    public void CameraAuthOnlyAllowsActivePrivatePaths(
        string action, string protocol, string path, string ip, bool active, bool expected)
        => Assert.Equal(expected, PhoneCameraAuthCore.IsAllowed(action, protocol, path, ip, active));

    [Fact]
    public void CameraAuthServerBindsLoopbackAndStopsCleanly()
    {
        using var server = new PhoneCameraAuthServer(_ => true);
        var (ok, code) = server.Start();
        Assert.True(ok, code);
        Assert.True(server.Port > 0);
        server.Stop();
        Assert.False(server.IsRunning);
    }

    [Theory]
    [InlineData("https://192.168.1.5:8443/", true)]
    [InlineData("http://localhost:8080/", true)]
    [InlineData("http://127.0.0.1:8080/", true)]
    [InlineData("http://192.168.1.5:8080/", false)]
    [InlineData("http://example.com/", false)]
    [InlineData("not a url", false)]
    public void BrowserCameraOnlyAllowedInSecureContext(string url, bool expected)
        => Assert.Equal(expected, PhoneCameraCore.IsBrowserCameraSecureContext(url));

    [Fact]
    public void NotifyCoreBlocksSensitiveContent()
    {
        Assert.True(MobileNotifyCore.IsSensitive("验证码 123456"));
        Assert.True(MobileNotifyCore.IsSensitive("password: hunter2"));
        Assert.True(MobileNotifyCore.IsSensitive("6222 0212 3456 7890"));
        Assert.False(MobileNotifyCore.IsSensitive("今天直播很不错"));
        Assert.False(MobileNotifyCore.TryPrepare("验证码 123456", out _));
        Assert.True(MobileNotifyCore.TryPrepare("大家好", out var prepared));
        Assert.Equal("大家好", prepared);
        Assert.Equal("ab************yz", MobileNotifyCore.Redact("abcdefghijklmnopqrstuvwxyz"));
    }

    [Fact]
    public void MobilePagesAreSelfContainedAndAccessible()
    {
        foreach (var html in new[] { MobilePageAssets.AppHtml(), MobilePageAssets.LightHtml() })
        {
            Assert.Contains("name=\"viewport\"", html);
            Assert.Contains("width=device-width", html);
            Assert.DoesNotContain("innerHTML", html);
            Assert.DoesNotContain("http://", html.Replace("xmlns=\"http://www.w3.org/2000/svg\"", ""));
            Assert.DoesNotContain("https://", html);
            Assert.Contains("textContent", html);
        }
        var app = MobilePageAssets.AppHtml();
        Assert.Contains("min-height:44px", app);
        Assert.Contains("min-height:52px", app);
        Assert.Contains("textContent", app);
        var light = MobilePageAssets.LightHtml();
        Assert.DoesNotContain("fetch(", light);
        Assert.DoesNotContain("XMLHttpRequest", light);
        Assert.DoesNotContain("EventSource", light);
    }

    [Fact]
    public void TeleprompterCommandsWorkWhenObsIsOffline()
    {
        var context = new MobileCommandCore.Context { ObsOnline = false };
        foreach (var command in new[] { "state.get", "teleprompter.play", "teleprompter.pause", "teleprompter.restart", "teleprompter.speed" })
        {
            var request = new MobileCommandRequest { RequestId = "r", Command = command };
            request.Params["speed"] = System.Text.Json.JsonSerializer.SerializeToElement(5.0);
            Assert.True(MobileCommandCore.Validate(request, MobileRole.Operator, context, "r").Ok, command);
        }

        var scene = new MobileCommandRequest { RequestId = "s", Command = "scene.set" };
        scene.Params["scene"] = System.Text.Json.JsonSerializer.SerializeToElement("主场景");
        var denied = MobileCommandCore.Validate(scene, MobileRole.Operator, context, "s");
        Assert.False(denied.Ok);
        Assert.Equal(FeatureErrors.MobObsOffline, denied.Code);

        Assert.False(MobileCommandCore.RequiresObs("state.get"));
        Assert.False(MobileCommandCore.RequiresObs("teleprompter.offset"));
        Assert.True(MobileCommandCore.RequiresObs("scene.set"));
        Assert.True(MobileCommandCore.RequiresObs("record.toggle"));
    }

    [Fact]
    public void TeleprompterSetValidatesTextAndRole()
    {
        var context = new MobileCommandCore.Context { ObsOnline = false };
        var request = new MobileCommandRequest { RequestId = "set", Command = MobileCommandCore.TeleprompterSet };
        request.Params["text"] = System.Text.Json.JsonSerializer.SerializeToElement("新的提词稿\n第二行");

        Assert.True(MobileCommandCore.Validate(request, MobileRole.Operator, context, "set").Ok);
        Assert.False(MobileCommandCore.RequiresObs(MobileCommandCore.TeleprompterSet));

        var viewer = MobileCommandCore.Validate(request, MobileRole.Viewer, context, "set");
        Assert.False(viewer.Ok);
        Assert.Equal(FeatureErrors.MobRoleDenied, viewer.Code);

        request.Params["text"] = System.Text.Json.JsonSerializer.SerializeToElement("");
        Assert.False(MobileCommandCore.Validate(request, MobileRole.Operator, context, "set").Ok);

        request.Params["text"] = System.Text.Json.JsonSerializer.SerializeToElement(new string('x', 20_001));
        Assert.False(MobileCommandCore.Validate(request, MobileRole.Operator, context, "set").Ok);
    }

    [Fact]
    public void NewMobileErrorCodesHaveCopy()
    {
        var undefined = OBS_Helper.Wpf.Localization.Strings.T("err.undefined");
        foreach (var code in new[] { FeatureErrors.MobObsRequestFailed, FeatureErrors.MobCommandFailed })
        {
            var text = FeatureErrors.Describe(code);
            Assert.False(string.IsNullOrWhiteSpace(text), code);
            Assert.NotEqual(undefined, text);
            Assert.NotEqual("err." + code, text);
        }
    }

    [Fact]
    public void MobileI18nHasBothLanguages()
    {
        foreach (var (key, value) in MobilePageAssets.I18n)
        {
            Assert.False(string.IsNullOrWhiteSpace(value.Zh), key);
            Assert.False(string.IsNullOrWhiteSpace(value.En), key);
        }
    }

    [Fact]
    public void MobilePageEmbedsReadableI18n()
    {
        // 回归：V3.4.0 把元组字典直接序列化，注入页面的 I18N 全是 {}，导致整页文案为 undefined。
        var html = MobilePageAssets.AppHtml();
        var start = html.IndexOf("const I18N = ", StringComparison.Ordinal);
        Assert.True(start >= 0);
        start += "const I18N = ".Length;
        var end = html.IndexOf("\nconst lang", start, StringComparison.Ordinal);
        Assert.True(end > start);
        var json = html[start..end].Trim().TrimEnd(';');

        var parsed = System.Text.Json.JsonSerializer.Deserialize<Dictionary<string, string[]>>(json);
        Assert.NotNull(parsed);
        Assert.Equal(MobilePageAssets.I18n.Count, parsed!.Count);
        foreach (var (key, value) in MobilePageAssets.I18n)
        {
            Assert.True(parsed.TryGetValue(key, out var pair), key);
            Assert.Equal(new[] { value.Zh, value.En }, pair);
        }
        Assert.DoesNotContain("\":{}", json);
    }

    [Fact]
    public void MobilePageShowsServingVersion()
    {
        var html = MobilePageAssets.AppHtml("zh-Hans", "3.4.1.0");
        Assert.Contains("id=\"ver\"", html);
        Assert.Contains("v3.4.1.0", html);
        Assert.DoesNotContain("__VERSION__", html);
        Assert.Contains("i18nReady", html);
        Assert.Contains("vdev", MobilePageAssets.AppHtml());
    }

    [Fact]
    public void MobilePageSupportsThemeSwitchAndStreamStop()
    {
        var html = MobilePageAssets.AppHtml();
        Assert.Contains("id=\"theme\"", html);
        Assert.Contains("data-theme", html);
        Assert.Contains("prefers-color-scheme", html);
        Assert.Contains("obshelper.theme", html);
        Assert.Contains("\"stream.stop\"", html);
        Assert.Contains("confirmStopStream", html);
        Assert.Contains("img-src 'self' data: blob:", LanPolicy.PageCsp);
    }

    [Theory]
    [InlineData(1920, 1080, 0, 0, 1920, 1080)]
    [InlineData(1280, 720, 870, 489, 384, 216)]
    [InlineData(1920, 1080, 0, 0, 640, 1080)]
    public void CameraLayoutsUseTheWholeCanvasWhereExpected(int cw, int ch, int x, int y, int w, int h)
    {
        var layout = w == cw && h == ch ? PhoneCameraLayout.Fullscreen
            : w == 640 ? PhoneCameraLayout.SideLeftThird
            : PhoneCameraLayout.PipBottomRight;
        var bounds = PhoneCameraCore.ComputeBounds(cw, ch, 1280, 720, layout);
        Assert.Equal((x, y, w, h), bounds);
    }

    [Fact]
    public void FullscreenLayoutIsNotAQuarterGrid()
    {
        var full = PhoneCameraCore.ComputeBounds(1920, 1080, 1280, 720, PhoneCameraLayout.Fullscreen);
        Assert.Equal((0, 0, 1920, 1080), full);
        var pip = PhoneCameraCore.ComputeBounds(1920, 1080, 1280, 720, PhoneCameraLayout.PipBottomRight);
        Assert.Equal((1305, 734, 576, 324), pip);
    }

    [Fact]
    public void PortraitCropFitsNineBySixteenAndHandlesEmptyCanvas()
    {
        var bounds = PhoneCameraCore.ComputeBounds(1920, 1080, 1280, 720, PhoneCameraLayout.PortraitCrop);
        Assert.Equal(607, bounds.Width);
        Assert.Equal(1079, bounds.Height);
        Assert.Equal(656, bounds.X);
        Assert.Equal(0, bounds.Y);
        Assert.Equal((0, 0, 0, 0), PhoneCameraCore.ComputeBounds(0, 1080, 1280, 720, PhoneCameraLayout.Fullscreen));
    }

    [Fact]
    public void AppPairUriRoundTripsHostPortSecretAndFingerprint()
    {
        var uri = MobileTlsCore.BuildAppPairUri("192.168.1.9", 17654, "pair1", "secret-value", "abcdEF12");
        Assert.StartsWith("obshelper://pair?", uri);
        Assert.True(MobileTlsCore.TryParseAppPairUri(uri, out var host, out var port,
            out var pairId, out var secret, out var fingerprint));
        Assert.Equal("192.168.1.9", host);
        Assert.Equal(17654, port);
        Assert.Equal("pair1", pairId);
        Assert.Equal("secret-value", secret);
        Assert.Equal("abcdEF12", fingerprint);
    }

    [Fact]
    public void AppPairQrFallsBackToLegacyUrlWhenPayloadIsTooLong()
    {
        var secret = new string('a', 300);
        var (payload, isApp) = MobileTlsCore.BuildPairQrPayload("192.168.1.9", 17654, "pair1", secret, "abcdEF12");
        Assert.False(isApp);
        Assert.Contains("/m/pair1#", payload);
    }

    [Fact]
    public void SpkiFingerprintIsEightBytesBase64Url()
    {
        var fingerprint = MobileTlsCore.SpkiFingerprint(new byte[] { 1, 2, 3, 4, 5 });
        Assert.Equal(11, fingerprint.Length);
        Assert.DoesNotContain("=", fingerprint);
        Assert.DoesNotContain("+", fingerprint);
        Assert.DoesNotContain("/", fingerprint);
    }

    [Fact]
    public void LegacyPairUrlCanBeUpgradedToAppUri()
    {
        var legacy = PairingCore.BuildPairUrl("http://192.168.1.9:8080", "pair1", "secret-value");
        var upgraded = MobileTlsCore.UpgradeLegacyUrl(legacy, "abcdEF12");
        Assert.NotNull(upgraded);
        Assert.True(MobileTlsCore.TryParseAppPairUri(upgraded, out var host, out var port,
            out var pairId, out var secret, out var fingerprint));
        Assert.Equal("192.168.1.9", host);
        Assert.Equal(8080, port);
        Assert.Equal("pair1", pairId);
        Assert.Equal("secret-value", secret);
        Assert.Equal("abcdEF12", fingerprint);
    }
}
