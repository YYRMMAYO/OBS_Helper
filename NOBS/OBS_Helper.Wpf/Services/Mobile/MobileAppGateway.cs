using System.IO;
using System.Collections.Concurrent;
using System.Net;
using System.Net.Security;
using System.Net.Sockets;
using System.Security.Authentication;
using System.Security.Cryptography.X509Certificates;
using OBS_Helper.Wpf.Services.Security;

namespace OBS_Helper.Wpf.Services.Mobile;

/// <summary>
/// App Gateway（V3.9.0）：固定端口的 HTTPS/WSS 控制面。
/// 用 SslStream 包装现有 TcpListener + HttpWireCore，不依赖 netsh 证书绑定，也不需要管理员权限。
/// 旧网页 HTTP 服务（MobileLinkServer）继续使用随机端口，两者互不影响。
/// </summary>
public sealed class MobileAppGateway : IDisposable
{
    public const int DefaultPort = 17654;

    private readonly MobileCertificateStore _certificates;
    private readonly MobileAppProtocol _protocol;
    private readonly object _gate = new();
    private readonly ConcurrentDictionary<TcpClient, byte> _clients = new();
    private TcpListener? _listener;
    private CancellationTokenSource? _cts;
    private X509Certificate2? _certificate;

    public MobileAppGateway(MobileCertificateStore certificates, MobileAppProtocol protocol)
    {
        _certificates = certificates;
        _protocol = protocol;
    }

    public bool IsRunning { get; private set; }
    public string LastError { get; private set; } = "";
    public IPAddress? Address { get; private set; }
    public int Port { get; private set; }
    public string BaseUrl => Address is null || Port == 0 ? "" : $"https://{Address}:{Port}";
    public string SpkiFingerprint => _certificate is null ? "" : MobileCertificateStore.SpkiFingerprint(_certificate);

    public (bool Ok, string Code) Start(IPAddress? address = null, int port = DefaultPort)
    {
        lock (_gate)
        {
            // 临时诊断（联调用）：确认 Start 真的被调到。
            try { System.IO.File.AppendAllText(@"F:\OBS\NOBS\PAKE\gateway-probe.txt", DateTime.Now.ToString("HH:mm:ss") + " start-enter\n"); } catch (Exception) { }
            if (IsRunning) return (true, "");
            address ??= LanPolicy.PickLanAddress(LanPolicy.LocalAddresses());
            if (address is null) return (false, FeatureErrors.MobNoLan);

            try
            {
                _certificate = _certificates.LoadOrCreate();
            }
            catch (Exception ex)
            {
                LastError = ex.ToString();
                FileLogger.Warn("Mobile", $"App Gateway 证书加载失败：{ex.GetType().Name}");
                // 临时诊断（本轮联调用）：证书/目录失败时把根因写出来。
                // 同时尝试临时目录与工作区，能区分「全局不可写」与「只是 AppData 不可写」。
                foreach (var path in new[]
                         {
                             System.IO.Path.Combine(System.IO.Path.GetTempPath(), "obs-gateway-error.txt"),
                             @"F:\OBS\NOBS\PAKE\gateway-error.txt",
                         })
                {
                    try { System.IO.File.WriteAllText(path, ex.ToString()); } catch (Exception) { }
                }
                return (false, FeatureErrors.MobTlsFailed);
            }

            try
            {
                var listener = new TcpListener(address, port);
                listener.Start();
                _listener = listener;
                _cts = new CancellationTokenSource();
                Address = address;
                Port = ((IPEndPoint)listener.LocalEndpoint).Port;
                IsRunning = true;
                _ = Task.Run(() => AcceptLoopAsync(listener, _cts.Token));
                return (true, "");
            }
            catch (SocketException)
            {
                _certificate = null;
                return (false, FeatureErrors.MobGatewayPortInUse);
            }
        }
    }

    public void Stop()
    {
        lock (_gate)
        {
            if (!IsRunning) return;
            IsRunning = false;
            try { _cts?.Cancel(); } catch (Exception) { }
            try { _listener?.Stop(); } catch (Exception) { }
            _listener = null;
            _cts?.Dispose();
            _cts = null;
            Address = null;
            Port = 0;
            _certificate = null;
        }
        foreach (var client in _clients.Keys)
        {
            try { client.Close(); } catch (Exception) { }
        }
        _clients.Clear();
    }

    private async Task AcceptLoopAsync(TcpListener listener, CancellationToken ct)
    {
        while (!ct.IsCancellationRequested)
        {
            TcpClient client;
            try
            {
                client = await listener.AcceptTcpClientAsync(ct).ConfigureAwait(false);
            }
            catch (OperationCanceledException) { break; }
            catch (ObjectDisposedException) { break; }
            catch (SocketException) { break; }

            _clients[client] = 0;
            _ = Task.Run(() => HandleClientAsync(client, ct), ct);
        }
    }

    private async Task HandleClientAsync(TcpClient client, CancellationToken ct)
    {
        try
        {
            client.NoDelay = true;
            if (client.Client.RemoteEndPoint is IPEndPoint remote && !LanPolicy.IsPrivateAddress(remote.Address))
            {
                LastError = "remote address is not private";
                return;
            }

            var certificate = _certificate;
            if (certificate is null)
            {
                LastError = "gateway certificate is null";
                return;
            }

            await using var ssl = new SslStream(client.GetStream(), leaveInnerStreamOpen: false);
            await ssl.AuthenticateAsServerAsync(new SslServerAuthenticationOptions
            {
                ServerCertificate = certificate,
                ClientCertificateRequired = false,
                EnabledSslProtocols = SslProtocols.Tls12 | SslProtocols.Tls13,
                CertificateRevocationCheckMode = X509RevocationMode.NoCheck,
            }, ct).ConfigureAwait(false);

            var (request, error) = await HttpWireCore.ReadRequestAsync(ssl, ct).ConfigureAwait(false);
            if (request is null)
            {
                await WriteErrorAsync(ssl, 400, "Bad Request", error ?? "bad request", ct).ConfigureAwait(false);
                return;
            }

            if (string.Equals(request.Path, "/api/v1/ws", StringComparison.Ordinal))
                await _protocol.HandleWebSocketAsync(ssl, request, ct).ConfigureAwait(false);
            else
                await _protocol.HandleHttpAsync(ssl, request, ct).ConfigureAwait(false);
        }
        catch (OperationCanceledException) { }
        catch (AuthenticationException ex)
        {
            LastError = ex.Message;
            FileLogger.Warn("Mobile", $"App Gateway TLS 握手失败：{ex.Message}");
        }
        catch (IOException ex)
        {
            LastError = ex.Message;
        }
        catch (Exception ex)
        {
            LastError = ex.Message;
            FileLogger.Warn("Mobile", $"App Gateway 请求失败：{ex.GetType().Name}: {ex.Message}");
        }
        finally
        {
            _clients.TryRemove(client, out _);
            try { client.Close(); } catch (Exception) { }
        }
    }

    private static async Task WriteErrorAsync(Stream stream, int status, string reason, string text, CancellationToken ct)
    {
        var payload = HttpWireCore.BuildResponse(status, reason, "text/plain; charset=utf-8",
            System.Text.Encoding.UTF8.GetBytes(text),
            new Dictionary<string, string> { ["Cache-Control"] = "no-store" });
        await stream.WriteAsync(payload, ct).ConfigureAwait(false);
        await stream.FlushAsync(ct).ConfigureAwait(false);
    }

    public void Dispose() => Stop();
}
