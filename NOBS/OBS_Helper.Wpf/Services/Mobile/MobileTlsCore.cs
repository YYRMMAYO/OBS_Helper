using System.Security.Cryptography;
using OBS_Helper.Wpf.Services.Security;

namespace OBS_Helper.Wpf.Services.Mobile;

/// <summary>
/// App 配对载荷与 SPKI 指纹（V3.9.0，纯 BCL）。
/// App 二维码优先使用 <c>obshelper://pair?...</c>；容量不足时回退旧网页 URL。
/// </summary>
public static class MobileTlsCore
{
    public const string Scheme = "obshelper";
    public const string PairHost = "pair";
    public const int ProtocolVersion = 1;

    /// <summary>证书 SPKI-SHA256 的前 8 字节，Base64Url（无填充）。</summary>
    public static string SpkiFingerprint(ReadOnlySpan<byte> subjectPublicKeyInfo)
    {
        if (subjectPublicKeyInfo.Length == 0) return "";
        var hash = SHA256.HashData(subjectPublicKeyInfo);
        return LanPolicy.Base64Url(hash[..8]);
    }

    /// <summary>构造 App 配对深链。</summary>
    public static string BuildAppPairUri(string host, int port, string pairId, string secret, string spkiFingerprint)
    {
        if (string.IsNullOrWhiteSpace(host)) throw new ArgumentException("Host is required.", nameof(host));
        if (port is < 1 or > 65535) throw new ArgumentOutOfRangeException(nameof(port));
        if (string.IsNullOrWhiteSpace(pairId)) throw new ArgumentException("PairId is required.", nameof(pairId));
        if (string.IsNullOrWhiteSpace(secret)) throw new ArgumentException("Secret is required.", nameof(secret));
        if (string.IsNullOrWhiteSpace(spkiFingerprint))
            throw new ArgumentException("SPKI fingerprint is required.", nameof(spkiFingerprint));

        return $"{Scheme}://{PairHost}?h={Uri.EscapeDataString(host)}&p={port}" +
               $"&id={Uri.EscapeDataString(pairId)}&s={Uri.EscapeDataString(secret)}" +
               $"&fp={Uri.EscapeDataString(spkiFingerprint)}&v={ProtocolVersion}";
    }

    /// <summary>解析 App 配对深链；旧网页 URL 请用 <see cref="PairingCore.TryParsePairUrl"/>。</summary>
    public static bool TryParseAppPairUri(string? value, out string host, out int port,
        out string pairId, out string secret, out string spkiFingerprint)
    {
        host = "";
        port = 0;
        pairId = "";
        secret = "";
        spkiFingerprint = "";
        if (string.IsNullOrWhiteSpace(value)) return false;
        if (!Uri.TryCreate(value.Trim(), UriKind.Absolute, out var uri)) return false;
        if (!string.Equals(uri.Scheme, Scheme, StringComparison.OrdinalIgnoreCase)) return false;
        if (!string.Equals(uri.Host, PairHost, StringComparison.OrdinalIgnoreCase)) return false;

        var query = HttpWireCore.ParseQuery(uri.Query.TrimStart('?'));
        if (!query.TryGetValue("h", out var h) || string.IsNullOrWhiteSpace(h)) return false;
        if (!int.TryParse(query.GetValueOrDefault("p"), out var p) || p is < 1 or > 65535) return false;
        if (!query.TryGetValue("id", out var id) || string.IsNullOrWhiteSpace(id)) return false;
        if (!query.TryGetValue("s", out var s) || string.IsNullOrWhiteSpace(s)) return false;
        if (!query.TryGetValue("fp", out var fp) || string.IsNullOrWhiteSpace(fp)) return false;
        if (!int.TryParse(query.GetValueOrDefault("v"), out var v) || v != ProtocolVersion) return false;

        host = h;
        port = p;
        pairId = id;
        secret = s;
        spkiFingerprint = fp;
        return true;
    }

    /// <summary>
    /// 选择二维码内容：App 深链能编码就用深链，否则回退旧网页 URL。
    /// 返回 <c>IsApp=false</c> 时界面必须提示用户用网页/手动方式。
    /// </summary>
    public static (string Payload, bool IsApp) BuildPairQrPayload(
        string host, int port, string pairId, string secret, string spkiFingerprint)
    {
        var app = BuildAppPairUri(host, port, pairId, secret, spkiFingerprint);
        try
        {
            _ = QrCodeCore.Encode(app);
            return (app, true);
        }
        catch (QrCodeCore.QrTooLongException)
        {
            var web = PairingCore.BuildPairUrl($"http://{host}:{port}", pairId, secret);
            return (web, false);
        }
    }

    /// <summary>把旧网页 URL 转成同等信息的 App 深链（兼容旧二维码）。</summary>
    public static string? UpgradeLegacyUrl(string? legacyUrl, string spkiFingerprint)
    {
        if (!PairingCore.TryParsePairUrl(legacyUrl, out var pairId, out var secret)) return null;
        var uri = new Uri(legacyUrl!.Trim());
        var host = uri.Host;
        var port = uri.Port > 0 ? uri.Port : 80;
        return BuildAppPairUri(host, port, pairId, secret, spkiFingerprint);
    }
}
