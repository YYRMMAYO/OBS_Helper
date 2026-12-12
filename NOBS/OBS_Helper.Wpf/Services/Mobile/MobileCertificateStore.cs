using System.IO;
using System.Security.Cryptography;
using System.Security.Cryptography.X509Certificates;
using System.Text;
using OBS_Helper.Wpf.Services.Host;
using OBS_Helper.Wpf.Services.Security;

namespace OBS_Helper.Wpf.Services.Mobile;

/// <summary>
/// App Gateway 的 TLS 证书（V3.9.0）。
/// ECDSA P-256 自签，私钥导出为 PFX；PFX 密码用 DPAPI（CurrentUser + 应用熵）保护。
/// 证书只用于局域网 App 控制面，不进入系统证书库、不上传。
/// </summary>
public sealed class MobileCertificateStore
{
    private static readonly byte[] Entropy = Encoding.UTF8.GetBytes("OBS_Helper.mobile.gateway.v1");
    private readonly string _directory;
    private readonly object _gate = new();
    private X509Certificate2? _cached;

    public MobileCertificateStore(string? directory = null)
        => _directory = directory ?? Path.Combine(HostBridge.AppDataDirectory, "mobile", "gateway");

    public string CertificatePath => Path.Combine(_directory, "gateway.pfx");
    private string KeyPath => CertificatePath + ".key";

    /// <summary>读取现有证书；不存在/损坏/临近过期时重新生成。</summary>
    public X509Certificate2 LoadOrCreate()
    {
        lock (_gate)
        {
            if (_cached is not null) return _cached;
            Directory.CreateDirectory(_directory);
            var existing = TryLoad();
            if (existing is not null)
            {
                _cached = existing;
                return existing;
            }
            _cached = CreateAndSave();
            return _cached;
        }
    }

    /// <summary>删除旧证书并生成新证书（旧 pin 立即失效，App 必须重新扫码）。</summary>
    public X509Certificate2 Reset()
    {
        lock (_gate)
        {
            _cached = null;
            try { if (File.Exists(CertificatePath)) File.Delete(CertificatePath); } catch (Exception) { }
            try { if (File.Exists(KeyPath)) File.Delete(KeyPath); } catch (Exception) { }
            return LoadOrCreate();
        }
    }

    /// <summary>SPKI-SHA256 的前 8 字节，Base64Url；二维码里的 fp。</summary>
    public static string SpkiFingerprint(X509Certificate2 certificate)
        => MobileTlsCore.SpkiFingerprint(certificate.PublicKey.ExportSubjectPublicKeyInfo());

    public static string Sha256Fingerprint(X509Certificate2 certificate)
        => Convert.ToHexString(SHA256.HashData(certificate.RawData)).ToLowerInvariant();

    private static X509Certificate2 ImportPfx(byte[] pfx, string password)
    {
        var attempts = new[]
        {
            X509KeyStorageFlags.UserKeySet | X509KeyStorageFlags.PersistKeySet,
            X509KeyStorageFlags.MachineKeySet | X509KeyStorageFlags.PersistKeySet,
            X509KeyStorageFlags.DefaultKeySet,
        };
        Exception? last = null;
        foreach (var flags in attempts)
        {
            try { return new X509Certificate2(pfx, password, flags); }
            catch (Exception ex) { last = ex; }
        }
        throw last ?? new CryptographicException("Unable to import TLS certificate.");
    }

    private X509Certificate2? TryLoad()
    {
        try
        {
            if (!File.Exists(CertificatePath) || !File.Exists(KeyPath)) return null;
            var protectedPassword = File.ReadAllBytes(KeyPath);
            var passwordBytes = ProtectedData.Unprotect(protectedPassword, Entropy, DataProtectionScope.CurrentUser);
            var password = Encoding.UTF8.GetString(passwordBytes);
            var certificate = ImportPfx(File.ReadAllBytes(CertificatePath), password);
            if (!certificate.HasPrivateKey || certificate.NotAfter.ToUniversalTime() < DateTime.UtcNow.AddDays(30))
            {
                certificate.Dispose();
                return null;
            }
            return certificate;
        }
        catch (Exception)
        {
            return null;
        }
    }

    private X509Certificate2 CreateAndSave()
    {
        using var key = ECDsa.Create(ECCurve.NamedCurves.nistP256);
        var request = new CertificateRequest("CN=OBS Helper Mobile", key, HashAlgorithmName.SHA256);
        request.CertificateExtensions.Add(new X509BasicConstraintsExtension(false, false, 0, false));
        request.CertificateExtensions.Add(new X509KeyUsageExtension(X509KeyUsageFlags.DigitalSignature, false));
        request.CertificateExtensions.Add(new X509EnhancedKeyUsageExtension(
            new OidCollection { new Oid("1.3.6.1.5.5.7.3.1") }, false));
        var san = new SubjectAlternativeNameBuilder();
        san.AddDnsName("obs-helper.local");
        request.CertificateExtensions.Add(san.Build());

        var generated = request.CreateSelfSigned(
            DateTimeOffset.UtcNow.AddDays(-1), DateTimeOffset.UtcNow.AddYears(2));
        var password = Convert.ToBase64String(RandomNumberGenerator.GetBytes(32));
        var pfx = generated.Export(X509ContentType.Pfx, password);
        var protectedPassword = ProtectedData.Protect(
            Encoding.UTF8.GetBytes(password), Entropy, DataProtectionScope.CurrentUser);

        var pfxTemp = CertificatePath + ".tmp";
        var keyTemp = KeyPath + ".tmp";
        File.WriteAllBytes(pfxTemp, pfx);
        File.WriteAllBytes(keyTemp, protectedPassword);
        File.Move(pfxTemp, CertificatePath, overwrite: true);
        File.Move(keyTemp, KeyPath, overwrite: true);

        return ImportPfx(pfx, password);
    }
}
