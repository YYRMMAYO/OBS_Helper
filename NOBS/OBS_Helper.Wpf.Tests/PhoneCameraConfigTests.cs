using OBS_Helper.Wpf.Services.Mobile;
using Xunit;

namespace OBS_Helper.Wpf.Tests;

/// <summary>
/// mediamtx 配置生成（V3.9.0 回归）：多行原始字符串不含结尾换行，
/// 曾把 "webrtcAllowOrigins: [...]" 和 "authMethod: http" 拼成一行，
/// 导致 mediamtx 解析失败、手机 SRT 推流一直 Poll timed out。
/// 断言前统一把 CRLF 归一化成 LF，避免被源文件的换行风格影响。
/// </summary>
public class PhoneCameraConfigTests
{
    private static string Normalize(string text) => text.Replace("\r\n", "\n");

    [Fact]
    public void WebRtcAndAuthSectionsUseSeparateLines()
    {
        var yml = Normalize(PhoneCameraCore.BuildConfig(8554, 1935, 8890, 9997, 8889, "192.168.31.210", 9998));

        Assert.Contains("webrtcAllowOrigins: [", yml);
        Assert.DoesNotContain("]authMethod", yml);
        Assert.Contains("]\nauthMethod: http", yml);
        Assert.Contains("authHTTPAddress: http://127.0.0.1:9998/auth\n", yml);
        Assert.Contains("  - action: pprof\n", yml);
        Assert.DoesNotContain("pprofapi", yml);
        Assert.Contains("\napi: yes\n", yml);
    }

    [Fact]
    public void WithoutWebRtcAndAuthStillValid()
    {
        var yml = Normalize(PhoneCameraCore.BuildConfig(8554, 1935, 8890, 9997));
        Assert.Contains("webrtc: no\n", yml);
        Assert.Contains("\napi: yes\n", yml);
        Assert.DoesNotContain("authMethod", yml);
        Assert.EndsWith("all_others:", yml.TrimEnd());
    }

    [Fact]
    public void LatencyAndPassphraseKeysPresent()
    {
        var yml = Normalize(PhoneCameraCore.BuildConfig(8554, 1935, 8890, 9997));
        Assert.Contains("srt: yes", yml);
        Assert.Contains("srtAddress: :8890", yml);
        Assert.Contains("paths:", yml);
    }
}
