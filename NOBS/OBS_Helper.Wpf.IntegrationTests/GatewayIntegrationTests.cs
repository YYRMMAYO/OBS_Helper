using System.IO;
using System.Net;
using System.Net.Security;
using System.Net.Sockets;
using System.Security.Authentication;
using System.Security.Cryptography.X509Certificates;
using System.Text;
using OBS_Helper.Wpf.Models.Mobile;
using OBS_Helper.Wpf.Services.Mobile;
using Xunit;

namespace OBS_Helper.Wpf.IntegrationTests;

public class GatewayIntegrationTests
{
    private static MobileAppProtocol NullProtocol()
        => new(null!, null!, null!, null!, null!, null!);

    [Fact]
    public async Task HttpsInfoReturnsProtocolVersion()
    {
        await using var server = await StartServerAsync();
        var response = await RequestAsync(server.Port, "GET", "/api/v1/info", null);
        Assert.Contains("200 OK", response);
        Assert.Contains("\"protocolVersion\":1", response);
    }

    [Fact]
    public async Task Diagnostic_ServerErrorIsEmpty()
    {
        await using var server = await StartServerAsync();
        try { _ = await RequestAsync(server.Port, "GET", "/api/v1/info", null); }
        catch (Exception ex) { Assert.True(false, "client=" + ex.Message + " server=" + server.LastError); }
        Assert.True(string.IsNullOrEmpty(server.LastError), server.LastError);
    }

    [Fact]
    public async Task WrongCertificatePinIsRejected()
    {
        await using var server = await StartServerAsync();
        await Assert.ThrowsAnyAsync<AuthenticationException>(() =>
            RequestAsync(server.Port, "GET", "/api/v1/info", null, trustCertificate: false));
    }

    [Fact]
    public async Task OldProtocolReturns426()
    {
        await using var server = await StartServerAsync();
        var body = "{\"pairId\":\"p\",\"secret\":\"s\",\"proto\":0}";
        var response = await RequestAsync(server.Port, "POST", "/api/v1/pair", body);
        Assert.Contains("426 Upgrade Required", response);
        Assert.Contains("MOB_PROTOCOL_TOO_OLD", response);
    }

    [Fact]
    public async Task MalformedPairJsonReturns400()
    {
        await using var server = await StartServerAsync();
        var response = await RequestAsync(server.Port, "POST", "/api/v1/pair", "{");
        Assert.Contains("400 Bad Request", response);
    }

    [Fact]
    public async Task PlainHttpToTlsPortDoesNotLeakProtocolOrToken()
    {
        await using var server = await StartServerAsync();
        using var client = new TcpClient();
        await client.ConnectAsync(IPAddress.Loopback, server.Port);
        using var stream = client.GetStream();
        var request = Encoding.ASCII.GetBytes(@"GET /api/v1/info HTTP/1.1
Host: obs-helper.local
Connection: close

");
        await stream.WriteAsync(request);
        var buffer = new byte[512];
        var read = 0;
        try { read = await stream.ReadAsync(buffer); } catch (IOException) { }
        var text = Encoding.ASCII.GetString(buffer, 0, read);
        Assert.DoesNotContain("protocolVersion", text, StringComparison.OrdinalIgnoreCase);
        Assert.DoesNotContain("token", text, StringComparison.OrdinalIgnoreCase);
    }

    [Fact]
    public async Task UnauthorizedHealthReturns401()
    {
        await using var server = await StartServerAsync();
        var response = await RequestAsync(server.Port, "GET", "/api/v1/health", null);
        Assert.Contains("401 Unauthorized", response);
    }

    [Fact]
    public async Task UnknownPathWithoutTokenReturns401()
    {
        await using var server = await StartServerAsync();
        var response = await RequestAsync(server.Port, "GET", "/api/v1/nope", null);
        Assert.Contains("401 Unauthorized", response);
    }

    [Fact]
    public void ExpiredRefreshTokenIsRejected()
    {
        var now = new DateTimeOffset(2026, 12, 12, 12, 0, 0, TimeSpan.FromHours(8));
        var dir = Path.Combine(Path.GetTempPath(), "obshelper-it-" + Guid.NewGuid().ToString("N"));
        var store = new MobileSessionStore(Path.Combine(dir, "devices.json"), () => now);
        var registered = store.RegisterWithRefresh("phone", MobileRole.Operator, "device-1")!.Value;
        now = now.AddDays(31);
        Assert.Null(store.RefreshWithRefreshToken(registered.RefreshToken, "device-1"));
        try { Directory.Delete(dir, true); } catch { }
    }

    private static async Task<TestServer> StartServerAsync()
    {
        var dir = Path.Combine(Path.GetTempPath(), "obshelper-gateway-" + Guid.NewGuid().ToString("N"));
        var certificates = new MobileCertificateStore(dir);
        var gateway = new MobileAppGateway(certificates, NullProtocol());
        var started = gateway.Start(IPAddress.Loopback, 0);
        Assert.True(started.Ok, started.Code + " " + gateway.LastError);
        await Task.Delay(150);
        return new TestServer(gateway, dir);
    }

    private static async Task<string> RequestAsync(
        int port, string method, string path, string? body, bool trustCertificate = true)
    {
        using var client = new TcpClient();
        await client.ConnectAsync(IPAddress.Loopback, port);
        using var ssl = new SslStream(client.GetStream(), false,
            (_, _, _, _) => trustCertificate);
        await ssl.AuthenticateAsClientAsync(new SslClientAuthenticationOptions
        {
            TargetHost = "obs-helper.local",
        });

        var payload = body is null ? "" : body;
        var request = $"{method} {path} HTTP/1.1\r\nHost: obs-helper.local\r\nConnection: close\r\n" +
                      $"Content-Type: application/json\r\nContent-Length: {Encoding.UTF8.GetByteCount(payload)}\r\n\r\n{payload}";
        await ssl.WriteAsync(Encoding.UTF8.GetBytes(request));
        await ssl.FlushAsync();
        using var reader = new StreamReader(ssl, Encoding.UTF8);
        return await reader.ReadToEndAsync();
    }

    private sealed class TestServer : IAsyncDisposable
    {
        private readonly MobileAppGateway _gateway;
        private readonly string _directory;

        public TestServer(MobileAppGateway gateway, string directory)
        {
            _gateway = gateway;
            _directory = directory;
            Port = gateway.Port;
        }

        public int Port { get; }
        public string LastError => _gateway.LastError;

        public ValueTask DisposeAsync()
        {
            _gateway.Dispose();
            try { Directory.Delete(_directory, true); } catch { }
            return ValueTask.CompletedTask;
        }
    }
}
