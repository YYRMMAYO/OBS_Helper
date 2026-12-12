using System.Diagnostics;
using System.IO;
using System.Windows;
using System.Windows.Controls;
using System.Windows.Media;
using System.Windows.Media.Imaging;
using OBS_Helper.Wpf.Models.Mobile;
using OBS_Helper.Wpf.Navigation;
using OBS_Helper.Wpf.Services;
using OBS_Helper.Wpf.Services.Mobile;
using OBS_Helper.Wpf.Services.Security;

namespace OBS_Helper.Wpf.Views;

/// <summary>
/// 手机联动页（V3.4.0 / M01~M12 的桌面入口）。
///
/// 分四段：遥控（配对 + 设备）、摄像头（Wi-Fi / USB 引导）、多机位、设备（快传）。
/// 服务默认不启动；用户点「生成配对码」才绑定端口，离开页面不会自作主张继续开端口。
/// </summary>
public partial class MobileLinkPage : UserControl, INavigationAware
{
    private PairingSession? _pairing;
    private string _cameraQrKey = "";
    private string _cameraWhipQrKey = "";
    private DateTimeOffset _pairingExpiry;
    private System.Windows.Threading.DispatcherTimer? _tick;
    private bool _subscribed;
    private bool _mediaSubscribed;

    public MobileLinkPage()
    {
        InitializeComponent();
        BuildCombos();
        ApplyTab("remote");
    }

    public Task OnNavigatedToAsync(object? parameter)
    {
        if (!_subscribed)
        {
            AppServices.MobileLink.StateChanged += OnServiceChanged;
            _subscribed = true;
        }
        if (!_mediaSubscribed)
        {
            AppServices.MediaServer.StateChanged += OnMediaChanged;
            _mediaSubscribed = true;
        }
        ApplyTab(parameter as string);
        RefreshAll();
        return Task.CompletedTask;
    }

    public Task OnNavigatedFromAsync()
    {
        if (_subscribed)
        {
            AppServices.MobileLink.StateChanged -= OnServiceChanged;
            _subscribed = false;
        }
        if (_mediaSubscribed)
        {
            AppServices.MediaServer.StateChanged -= OnMediaChanged;
            _mediaSubscribed = false;
        }
        _tick?.Stop();
        _tick = null;
        return Task.CompletedTask;
    }

    private void OnServiceChanged() => Dispatcher.BeginInvoke(new Action(RefreshDeviceArea));

    private void OnMediaChanged() => Dispatcher.BeginInvoke(new Action(() =>
    {
        RefreshCamera();
        RefreshMulticam();
    }));

    private void BuildCombos()
    {
        foreach (var quality in PhoneCameraQuality.All)
            QualityCombo.Items.Add(new ComboBoxItem { Content = quality.Id, Tag = quality });
        QualityCombo.SelectedIndex = 0;

        var layouts = new[]
        {
            (PhoneCameraLayout.Fullscreen, Strings.T("mobile.camera.layout") + " · Full"),
            (PhoneCameraLayout.PipBottomRight, "PiP · " + Strings.T("mobile.camera.layout")),
            (PhoneCameraLayout.SideLeftThird, "1/3"),
            (PhoneCameraLayout.PortraitCrop, "9:16"),
        };
        foreach (var (layout, label) in layouts)
            LayoutCombo.Items.Add(new ComboBoxItem { Content = label, Tag = layout });
        LayoutCombo.SelectedIndex = 0;
        foreach (var (layout, label) in layouts)
            MulticamLayoutCombo.Items.Add(new ComboBoxItem { Content = label, Tag = layout });
        MulticamLayoutCombo.SelectedIndex = 0;
    }

    private void ApplyTab(string? tab)
    {
        var key = (tab ?? "remote").Trim().ToLowerInvariant();
        RemotePanel.Visibility = key == "remote" ? Visibility.Visible : Visibility.Collapsed;
        CameraPanel.Visibility = key == "camera" ? Visibility.Visible : Visibility.Collapsed;
        MulticamPanel.Visibility = key == "multicam" ? Visibility.Visible : Visibility.Collapsed;
        DevicesPanel.Visibility = key == "devices" ? Visibility.Visible : Visibility.Collapsed;
        SetTabStyle(RemoteTab, key == "remote");
        SetTabStyle(CameraTab, key == "camera");
        SetTabStyle(MulticamTab, key == "multicam");
        SetTabStyle(DevicesTab, key == "devices");
    }

    private static void SetTabStyle(Button button, bool active)
    {
        button.Style = (Style)Application.Current.FindResource(active ? "PrimaryButton" : "SecondaryButton");
    }

    private void OnTabClick(object sender, RoutedEventArgs e)
        => ApplyTab((sender as Button)?.Tag as string);

    // ------------------------------------------------------------ 刷新

    private void RefreshAll()
    {
        RefreshServerState();
        RefreshDeviceArea();
        RefreshAccessCenter();
        RefreshCamera();
        RefreshMulticam();
        RefreshUploads();
        RefreshUsbGuide();
        RenderQr();
    }

    private void RefreshServerState()
    {
        var link = AppServices.MobileLink;
        var version = typeof(MobileLinkPage).Assembly.GetName().Version?.ToString(3) ?? "";
        ServerStateText.Text = (link.IsRunning
            ? Strings.T("mobile.server.running", link.BaseUrl)
            : Strings.T("mobile.server.stopped"))
            + (version.Length > 0 ? "  ·  v" + version : "");
        StopServerButton.IsEnabled = link.IsRunning;
        HeroStopButton.IsEnabled = link.IsRunning;
    }

    private void RefreshDeviceArea()
    {
        RefreshServerState();
        RefreshDeviceList();
        RefreshAccessCenter();
    }

    private void RefreshDeviceList()
    {
        DeviceList.Children.Clear();
        var devices = AppServices.MobileLink.Devices;
        if (devices.Count == 0)
        {
            DeviceList.Children.Add(new TextBlock
            {
                Text = Strings.T("mobile.devices.empty"),
                Style = (Style)FindResource("MutedText"),
            });
            return;
        }
        foreach (var device in devices)
        {
            var row = new Grid { Margin = new Thickness(0, 4, 0, 4) };
            row.ColumnDefinitions.Add(new ColumnDefinition { Width = new GridLength(1, GridUnitType.Star) });
            row.ColumnDefinitions.Add(new ColumnDefinition { Width = GridLength.Auto });
            row.ColumnDefinitions.Add(new ColumnDefinition { Width = GridLength.Auto });

            var name = new StackPanel();
            name.Children.Add(new TextBlock { Text = device.Name, Style = (Style)FindResource("BodyText") });
            name.Children.Add(new TextBlock
            {
                Text = Strings.T("mobile.devices.lastSeen") + " · " + device.LastSeenUtc.ToLocalTime().ToString("MM-dd HH:mm"),
                Style = (Style)FindResource("CaptionText"),
            });
            row.Children.Add(name);

            var role = new ComboBox { Width = 120, Margin = new Thickness(8, 0, 8, 0), Tag = device.DeviceId };
            foreach (var r in new[] { MobileRole.Viewer, MobileRole.Operator, MobileRole.Admin })
                role.Items.Add(new ComboBoxItem { Content = Strings.T("mobile.devices.role") + " · " + MobileRoles.Name(r), Tag = r });
            role.SelectedIndex = (int)device.ParsedRole;
            role.SelectionChanged += OnRoleChanged;
            Grid.SetColumn(role, 1);
            row.Children.Add(role);

            var revoke = new Button
            {
                Content = Strings.T("mobile.devices.revoke"),
                Style = (Style)FindResource("GhostButton"),
                Tag = device.DeviceId,
            };
            revoke.Click += OnRevokeClick;
            Grid.SetColumn(revoke, 2);
            row.Children.Add(revoke);

            DeviceList.Children.Add(new Border
            {
                BorderBrush = (Brush)FindResource("LineBrush"),
                BorderThickness = new Thickness(0, 0, 0, 1),
                Padding = new Thickness(0, 2, 0, 6),
                Child = row,
            });
        }
    }

    private void OnRoleChanged(object sender, SelectionChangedEventArgs e)
    {
        if (sender is not ComboBox combo || combo.Tag is not string deviceId) return;
        if (combo.SelectedItem is not ComboBoxItem { Tag: MobileRole role }) return;
        if (AppServices.MobileLink.SetRole(deviceId, role))
            AppServices.Toast.Show(Strings.T("mobile.devices.roleChanged"));
    }

    private void OnRevokeClick(object sender, RoutedEventArgs e)
    {
        if (sender is not Button { Tag: string deviceId }) return;
        AppServices.MobileLink.RevokeDevice(deviceId);
        AppServices.Toast.Show(Strings.T("mobile.devices.revoked"));
        RefreshDeviceList();
    }

    private void OnRevokeAllClick(object sender, RoutedEventArgs e)
    {
        AppServices.MobileSessions.RevokeAll();
        foreach (var device in AppServices.MobileLink.Devices) AppServices.MobileLink.RevokeDevice(device.DeviceId);
        RefreshDeviceList();
    }

    private void RefreshAccessCenter()
    {
        var link = AppServices.MobileLink;
        var devices = link.Devices;
        var media = AppServices.MediaServer;
        AccessStatusText.Text = Strings.T("mobile.access.status",
            AppServices.Obs.IsConnected ? Strings.T("feature.status.connected") : Strings.T("feature.status.disconnected"),
            devices.Count,
            media.IsRunning ? Strings.T("feature.status.running") : Strings.T("feature.status.stopped"));

        OnlineDevicesList.Children.Clear();
        if (devices.Count == 0)
        {
            OnlineDevicesList.Children.Add(new TextBlock
            {
                Text = Strings.T("mobile.access.onlineEmpty"),
                Style = (Style)FindResource("MutedText"),
            });
            return;
        }
        foreach (var device in devices)
        {
            var row = new StackPanel { Orientation = Orientation.Horizontal, Margin = new Thickness(0, 3, 0, 3) };
            row.Children.Add(new TextBlock
            {
                Text = device.Name + " · " + MobileRoles.Name(device.ParsedRole),
                Style = (Style)FindResource("BodyText"),
                VerticalAlignment = VerticalAlignment.Center,
            });
            var revoke = new Button
            {
                Content = Strings.T("mobile.devices.revoke"),
                Style = (Style)FindResource("GhostButton"),
                Margin = new Thickness(8, 0, 0, 0),
                Tag = device.DeviceId,
            };
            revoke.Click += (_, _) =>
            {
                AppServices.MobileLink.RevokeDevice(device.DeviceId);
                RefreshAccessCenter();
                RefreshDeviceList();
            };
            row.Children.Add(revoke);
            OnlineDevicesList.Children.Add(row);
        }
    }

    private void OnConnectPhoneClick(object sender, RoutedEventArgs e)
    {
        var started = AppServices.MobileApp.Start();
        if (!started.Ok)
        {
            // 启动失败时把原始错误码写进日志：界面上只显示文案，排查时还需要码。
            FileLogger.Warn("Mobile", $"App Gateway 启动失败：{started.Code}");
            AppServices.Toast.Show(FeatureErrors.Describe(started.Code));
            OnPairClick(sender, e);
            return;
        }

        var (ok, code, session, secret, url) = AppServices.MobileLink.BeginPairing();
        if (!ok || session is null)
        {
            AppServices.Toast.Show(Strings.T("mobile.pair.failed", FeatureErrors.Describe(code)));
            RefreshServerState();
            return;
        }

        _pairing = session;
        _pairingExpiry = session.ExpiresUtc;
        PairCodeText.Text = Strings.T("mobile.pair.shortCode") + " · " + session.ShortCode;
        PairUrlText.Text = url;
        PairExpiryText.Text = "";
        RenderQr();
        StartTick();

        var host = AppServices.MobileApp.Address?.ToString() ?? "";
        var fingerprint = AppServices.MobileApp.SpkiFingerprint;
        if (host.Length > 0 && fingerprint.Length > 0)
        {
            try
            {
                var (payload, isApp) = MobileTlsCore.BuildPairQrPayload(
                    host, AppServices.MobileApp.Port, session.PairId, secret, fingerprint);
                AppPairQrImage.Source = ToBitmap(QrCodeCore.Encode(payload));
                AppPairHint.Text = Strings.T("mobile.access.qrHint")
                    + (isApp ? "" : " · " + Strings.T("mobile.camera.qrFallback"));
            }
            catch (Exception)
            {
                AppPairQrImage.Source = null;
                AppPairHint.Text = Strings.T("mobile.camera.qrFallback");
            }
        }
        RefreshAccessCenter();
        RefreshServerState();
    }

    private void OnWebRemoteClick(object sender, RoutedEventArgs e)
    {
        if (_pairing is null) OnPairClick(sender, e);
        ApplyTab("remote");
    }

    // ------------------------------------------------------------ 配对

    private void OnPairClick(object sender, RoutedEventArgs e)
    {
        var (ok, code, session, _, url) = AppServices.MobileLink.BeginPairing();
        if (!ok || session is null)
        {
            AppServices.Toast.Show(Strings.T("mobile.pair.failed", FeatureErrors.Describe(code)));
            RefreshServerState();
            return;
        }
        _pairing = session;
        _pairingExpiry = session.ExpiresUtc;
        PairCodeText.Text = Strings.T("mobile.pair.shortCode") + " · " + session.ShortCode;
        PairUrlText.Text = url;
        RenderQr();
        StartTick();
        RefreshServerState();
    }

    private void RenderQr()
    {
        if (_pairing is null)
        {
            QrImage.Source = null;
            PairCodeText.Text = Strings.T("mobile.pair.none");
            PairUrlText.Text = "";
            PairExpiryText.Text = "";
            return;
        }
        var url = PairUrlText.Text;
        if (string.IsNullOrWhiteSpace(url)) return;
        try
        {
            var code = QrCodeCore.Encode(url);
            QrImage.Source = ToBitmap(code);
        }
        catch (Exception)
        {
            QrImage.Source = null;
        }
    }

    private static BitmapSource ToBitmap(QrCodeCore.QrCode code)
    {
        const int scale = 6;
        const int quiet = 4;
        var size = code.Size + quiet * 2;
        var pixels = new byte[size * scale * size * scale * 4];
        for (var y = 0; y < size * scale; y++)
        {
            for (var x = 0; x < size * scale; x++)
            {
                var mx = x / scale - quiet;
                var my = y / scale - quiet;
                var dark = mx >= 0 && my >= 0 && mx < code.Size && my < code.Size && code.Modules[my][mx];
                var v = dark ? (byte)0 : (byte)255;
                var i = (y * size * scale + x) * 4;
                pixels[i] = v;
                pixels[i + 1] = v;
                pixels[i + 2] = v;
                pixels[i + 3] = 255;
            }
        }
        return BitmapSource.Create(size * scale, size * scale, 96, 96, PixelFormats.Bgra32, null,
            pixels, size * scale * 4);
    }

    private void StartTick()
    {
        _tick?.Stop();
        _tick = new System.Windows.Threading.DispatcherTimer { Interval = TimeSpan.FromSeconds(1) };
        _tick.Tick += (_, _) =>
        {
            if (_pairing is null) return;
            var left = (int)Math.Ceiling((_pairingExpiry - DateTimeOffset.UtcNow).TotalSeconds);
            if (left <= 0)
            {
                PairExpiryText.Text = Strings.T("err.MOB_PAIR_EXPIRED");
                _tick?.Stop();
            }
            else
            {
                PairExpiryText.Text = Strings.T("mobile.pair.expires", left);
            }
        };
        _tick.Start();
    }

    private void OnStopServerClick(object sender, RoutedEventArgs e)
    {
        AppServices.MobileLink.Stop();
        _pairing = null;
        _tick?.Stop();
        RefreshAll();
    }

    // ------------------------------------------------------------ 摄像头

    private void RefreshCamera()
    {
        var manager = AppServices.MediaServer;
        var entry = AppServices.Sidecars.Manifest.Find("mediamtx");
        var installed = entry is not null && AppServices.Sidecars.IsInstalled(entry);
        SidecarButton.Visibility = installed ? Visibility.Collapsed : Visibility.Visible;
        SidecarButton.IsEnabled = entry is not null;
        if (entry is { Manual: true })
        {
            SidecarButton.Content = Strings.T("mobile.camera.openSource");
            var dir = Services.Interop.SidecarCore.InstallDirectory(AppServices.Sidecars.Root, entry) ?? "";
            CameraStatusText.Text = Strings.T("mobile.camera.manual", dir);
        }
        CameraStartButton.IsEnabled = installed;
        CameraStopButton.IsEnabled = manager.IsRunning;

        if (!manager.IsSupported)
        {
            CameraStatusText.Text = Strings.T("mobile.camera.win7");
            CameraStartButton.IsEnabled = false;
            return;
        }
        if (!installed)
        {
            if (entry is not { Manual: true }) CameraStatusText.Text = Strings.T("mobile.camera.sidecarMissing");
            CameraUrlText.Text = entry is null
                ? ""
                : $"{entry.Version} · {entry.License} · {entry.Source}";
            CameraQrImage.Source = null;
            _cameraQrKey = "";
            CameraWhipQrImage.Source = null;
            _cameraWhipQrKey = "";
            return;
        }
        var session = manager.Session;
        if (session is null)
        {
            CameraStatusText.Text = "";
            CameraUrlText.Text = "";
            CameraQrImage.Source = null;
            _cameraQrKey = "";
            CameraWhipQrImage.Source = null;
            _cameraWhipQrKey = "";
            return;
        }

        // 媒体服务先跑起来、OBS 后连接：这里补建来源，成功后状态会从「等待」变成「运行中」。
        if (!session.Ready && AppServices.Obs.IsConnected)
            _ = manager.BindPendingAsync();

        CameraStatusText.Text = session.Ready
            ? Strings.T("mobile.camera.running")
            : Strings.T("mobile.camera.obsPending");
        var srt = PhoneCameraCore.SrtPublishUrl(session.LanAddress, session.SrtPort, session.StreamKey);
        var rtmp = PhoneCameraCore.RtmpPublishUrl(session.LanAddress, session.RtmpPort, session.StreamKey);
        CameraUrlText.Text =
            Strings.T("mobile.camera.srt") + ":\n" + srt +
            "\n" + Strings.T("mobile.camera.rtmp") + ":\n" + rtmp;
        if (session.WebrtcPort > 0)
        {
            CameraUrlText.Text +=
                "\n" + Strings.T("mobile.camera.video") + ":\n" +
                PhoneCameraCore.VideoWatchUrl(session.LanAddress, session.WebrtcPort, session.StreamKey) +
                "\n" + Strings.T("mobile.camera.whip") + ":\n" +
                PhoneCameraCore.WhipPublishUrl(session.LanAddress, session.WebrtcPort, session.StreamKey);
        }

        // V3.7.1：二维码优先放 Larix Grove 深链，扫码即新增连接；容量不够时退回裸 SRT。
        var qr = PhoneCameraCore.BuildLarixQrPayload("OBS Helper " + session.CameraId, srt);
        if (!string.Equals(_cameraQrKey, qr.Payload, StringComparison.Ordinal))
        {
            try
            {
                CameraQrImage.Source = ToBitmap(QrCodeCore.Encode(qr.Payload));
                _cameraQrKey = qr.Payload;
                CameraQrHint.SetResourceReference(TextBlock.TextProperty,
                    qr.IsGrove ? "Loc.mobile.camera.qrGrove" : "Loc.mobile.camera.qrFallback");
            }
            catch (Exception)
            {
                CameraQrImage.Source = null;
                _cameraQrKey = "";
                CameraQrHint.SetResourceReference(TextBlock.TextProperty, "Loc.mobile.camera.qrFallback");
            }
        }

        // WHIP 低延迟二维码：Larix Premium 可直接扫码新增；容量不足时同样回退为复制。
        if (session.WebrtcPort > 0)
        {
            var whip = PhoneCameraCore.WhipPublishUrl(session.LanAddress, session.WebrtcPort, session.StreamKey);
            var whipQr = PhoneCameraCore.BuildLarixQrPayload("OBS Helper WHIP " + session.CameraId, whip);
            if (!string.Equals(_cameraWhipQrKey, whipQr.Payload, StringComparison.Ordinal))
            {
                try
                {
                    CameraWhipQrImage.Source = ToBitmap(QrCodeCore.Encode(whipQr.Payload));
                    _cameraWhipQrKey = whipQr.Payload;
                    CameraWhipQrHint.SetResourceReference(TextBlock.TextProperty,
                        whipQr.IsGrove ? "Loc.mobile.camera.whipQrGrove" : "Loc.mobile.camera.whipQrFallback");
                }
                catch (Exception)
                {
                    CameraWhipQrImage.Source = null;
                    _cameraWhipQrKey = "";
                    CameraWhipQrHint.SetResourceReference(TextBlock.TextProperty, "Loc.mobile.camera.whipQrFallback");
                }
            }
        }
        else
        {
            CameraWhipQrImage.Source = null;
            _cameraWhipQrKey = "";
            CameraWhipQrHint.SetResourceReference(TextBlock.TextProperty, "Loc.mobile.camera.videoUnavailable");
        }
    }

    private async void OnCameraStartClick(object sender, RoutedEventArgs e)
    {
        var lan = AppServices.MobileLink.Address?.ToString() ?? MobileLinkServer.DetectLanAddress() ?? "";
        if (!LanPolicy.IsPrivateAddress(lan))
        {
            AppServices.Toast.Show(FeatureErrors.Describe(FeatureErrors.CamNoPrivateIp));
            return;
        }
        var quality = (QualityCombo.SelectedItem as ComboBoxItem)?.Tag as PhoneCameraQuality ?? PhoneCameraQuality.Hd720;
        var layout = (LayoutCombo.SelectedItem as ComboBoxItem)?.Tag is PhoneCameraLayout l ? l : PhoneCameraLayout.Fullscreen;
        CameraStartButton.IsEnabled = false;
        var (ok, code, _) = await AppServices.MediaServer.StartAsync(lan, quality, layout, AudioCheck.IsChecked == true)
            .ConfigureAwait(true);
        if (!ok)
            AppServices.Toast.Show(Strings.T("mobile.camera.failed", FeatureErrors.Describe(code)));
        RefreshCamera();
    }

    private void OnCameraStopClick(object sender, RoutedEventArgs e)
    {
        AppServices.MediaServer.StopAll();
        RefreshCamera();
    }

    private async void OnCheckCameraPublish(object sender, RoutedEventArgs e)
    {
        CameraCheckButton.IsEnabled = false;
        try
        {
            var (ok, code, publishing) = await AppServices.MediaServer
                .CheckPublishAsync(CancellationToken.None).ConfigureAwait(true);
            if (!ok)
            {
                CameraCheckText.Text = Strings.T("mobile.camera.checkFailed", FeatureErrors.Describe(code));
                CameraCheckText.SetResourceReference(TextBlock.ForegroundProperty, "WarnBrush");
                return;
            }
            CameraCheckText.Text = publishing
                ? Strings.T("mobile.camera.publishing")
                : Strings.T("mobile.camera.notPublishing");
            CameraCheckText.SetResourceReference(TextBlock.ForegroundProperty,
                publishing ? "OkBrush" : "WarnBrush");
        }
        finally
        {
            CameraCheckButton.IsEnabled = true;
        }
    }

    private void OnCopySrt(object sender, RoutedEventArgs e) => CopyCameraUrl(srt: true);

    private void OnCopyRtmp(object sender, RoutedEventArgs e) => CopyCameraUrl(srt: false);

    private void OnCopyVideo(object sender, RoutedEventArgs e) => CopyCameraExtra(watch: true);

    private void OnCopyWhip(object sender, RoutedEventArgs e) => CopyCameraExtra(watch: false);

    private void CopyCameraExtra(bool watch)
    {
        var session = AppServices.MediaServer.Session;
        if (session is null)
        {
            AppServices.Toast.Show(Strings.T("mobile.camera.sidecarMissing"));
            return;
        }
        if (session.WebrtcPort <= 0)
        {
            AppServices.Toast.Show(Strings.T("mobile.camera.videoUnavailable"));
            return;
        }
        var url = watch
            ? PhoneCameraCore.VideoWatchUrl(session.LanAddress, session.WebrtcPort, session.StreamKey)
            : PhoneCameraCore.WhipPublishUrl(session.LanAddress, session.WebrtcPort, session.StreamKey);
        try
        {
            Clipboard.SetText(url);
            AppServices.Toast.Show(Strings.T("mobile.camera.copied"));
        }
        catch (Exception)
        {
            AppServices.Toast.Show(Strings.T("common.failed", ""));
        }
    }

    private void CopyCameraUrl(bool srt)
    {
        var session = AppServices.MediaServer.Session;
        if (session is null)
        {
            AppServices.Toast.Show(Strings.T("mobile.camera.sidecarMissing"));
            return;
        }
        var url = srt
            ? PhoneCameraCore.SrtPublishUrl(session.LanAddress, session.SrtPort, session.StreamKey)
            : PhoneCameraCore.RtmpPublishUrl(session.LanAddress, session.RtmpPort, session.StreamKey);
        try
        {
            Clipboard.SetText(url);
            AppServices.Toast.Show(Strings.T("mobile.camera.copied"));
        }
        catch (Exception)
        {
            AppServices.Toast.Show(Strings.T("common.failed", ""));
        }
    }

    private async void OnOpenLarixIos(object sender, RoutedEventArgs e)
        => await OpenCameraLinkAsync(PhoneCameraLinks.LarixIos);

    private async void OnOpenLarixAndroid(object sender, RoutedEventArgs e)
        => await OpenCameraLinkAsync(PhoneCameraLinks.LarixAndroid);

    private async void OnOpenLarixApk(object sender, RoutedEventArgs e)
        => await OpenCameraLinkAsync(PhoneCameraLinks.LarixApk);

    private async Task OpenCameraLinkAsync(string url)
    {
        if (!await AppServices.Host.OpenExternalAsync(url).ConfigureAwait(true))
            AppServices.Toast.Show(Strings.T("common.openLinkFailed"), "warn");
    }

    private async void OnCameraFirewall(object sender, RoutedEventArgs e)
    {
        var entry = AppServices.Sidecars.Manifest.Find("mediamtx");
        var exe = entry is null ? null : AppServices.Sidecars.InstalledExecutable(entry);
        if (string.IsNullOrWhiteSpace(exe))
        {
            CameraCheckText.Text = Strings.T("mobile.camera.sidecarMissing");
            return;
        }

        CameraFirewallButton.IsEnabled = false;
        CameraCheckText.Text = Strings.T("common.busy");
        try
        {
            var (ok, error) = await FirewallHelper
                .AllowMediamtxAsync(exe, AppServices.Sidecars.Root, CancellationToken.None)
                .ConfigureAwait(true);
            CameraCheckText.Text = ok
                ? Strings.T("mobile.camera.firewallDone")
                : Strings.T("mobile.camera.firewallFailed", error) + "\n" + Strings.T("mobile.camera.firewallManual");
            CameraCheckText.SetResourceReference(TextBlock.ForegroundProperty, ok ? "OkBrush" : "WarnBrush");
        }
        finally
        {
            CameraFirewallButton.IsEnabled = true;
        }
    }

    private async void OnSidecarClick(object sender, RoutedEventArgs e)
    {
        var entry = AppServices.Sidecars.Manifest.Find("mediamtx");
        if (entry is null)
        {
            AppServices.Toast.Show(FeatureErrors.Describe(FeatureErrors.CamSidecarMissing));
            return;
        }
        if (entry.Manual)
        {
            try { Process.Start(new ProcessStartInfo(entry.Source) { UseShellExecute = true }); }
            catch (Exception) { AppServices.Toast.Show(Strings.T("common.openLinkFailed")); }
            RefreshCamera();
            return;
        }
        SidecarButton.IsEnabled = false;
        CameraStatusText.Text = Strings.T("common.busy");
        var (ok, code, _) = await AppServices.Sidecars.InstallAsync(entry).ConfigureAwait(true);
        if (!ok) AppServices.Toast.Show(FeatureErrors.Describe(code));
        RefreshCamera();
    }

    private async void OnApplySyncClick(object sender, RoutedEventArgs e)
    {
        var session = AppServices.MediaServer.Session;
        if (session is null)
        {
            AppServices.Toast.Show(Strings.T("mobile.camera.sidecarMissing"));
            return;
        }
        if (!int.TryParse(SyncOffsetBox.Text.Trim(), out var offset) || offset is < -500 or > 500)
        {
            AppServices.Toast.Show(Strings.T("mobile.camera.syncRange"));
            return;
        }
        var result = await AppServices.Obs.SetAudioSyncOffsetMsAsync(session.SourceName, offset).ConfigureAwait(true);
        AppServices.Toast.Show(result.Ok ? Strings.T("common.saved") : result.Comment ?? Strings.T("common.failed", ""));
    }

    private void RefreshMulticam()
    {
        MulticamList.Children.Clear();
        var sessions = AppServices.MediaServer.Sessions;
        var devices = AppServices.MobileLink.Devices;
        MulticamNote.Text = Strings.T("mobile.multicam.active", AppServices.MobileLink.ActiveSessions, devices.Count);
        if (sessions.Count == 0)
        {
            MulticamList.Children.Add(new TextBlock
            {
                Text = Strings.T("mobile.multicam.none"),
                Style = (Style)FindResource("MutedText"),
            });
        }
        foreach (var session in sessions)
        {
            var row = new StackPanel { Orientation = Orientation.Horizontal, Margin = new Thickness(0, 2, 0, 2) };
            row.Children.Add(new TextBlock
            {
                Text = $"{session.CameraId} · {session.Quality.Id} · {session.Layout} · SRT {session.SrtPort}",
                Style = (Style)FindResource("BodyText"),
                VerticalAlignment = VerticalAlignment.Center,
            });
            var stop = new Button
            {
                Content = Strings.T("mobile.multicam.stop"),
                Style = (Style)FindResource("GhostButton"),
                Tag = session.CameraId,
                Margin = new Thickness(8, 0, 0, 0),
            };
            stop.Click += async (_, _) =>
            {
                await AppServices.MediaServer.StopCameraAsync(session.CameraId).ConfigureAwait(true);
                RefreshCamera();
                RefreshMulticam();
            };
            row.Children.Add(stop);
            MulticamList.Children.Add(row);
        }
        foreach (var device in devices)
        {
            MulticamList.Children.Add(new TextBlock
            {
                Text = $"{device.Name} · {MobileRoles.Name(device.ParsedRole)}",
                Style = (Style)FindResource("MutedText"),
                Margin = new Thickness(0, 2, 0, 2),
            });
        }
    }

    private async void OnAddCameraClick(object sender, RoutedEventArgs e)
    {
        var lan = AppServices.MobileLink.Address?.ToString() ?? MobileLinkServer.DetectLanAddress() ?? "";
        if (!LanPolicy.IsPrivateAddress(lan))
        {
            AppServices.Toast.Show(FeatureErrors.Describe(FeatureErrors.CamNoPrivateIp));
            return;
        }
        var quality = (QualityCombo.SelectedItem as ComboBoxItem)?.Tag as PhoneCameraQuality ?? PhoneCameraQuality.Hd720;
        var layout = (MulticamLayoutCombo.SelectedItem as ComboBoxItem)?.Tag is PhoneCameraLayout l ? l : PhoneCameraLayout.Fullscreen;
        var (ok, code, _) = await AppServices.MediaServer.StartAsync(lan, quality, layout, AudioCheck.IsChecked == true)
            .ConfigureAwait(true);
        if (!ok) AppServices.Toast.Show(Strings.T("mobile.camera.failed", FeatureErrors.Describe(code)));
        RefreshCamera();
        RefreshMulticam();
    }

    private async void OnRestartCameraClick(object sender, RoutedEventArgs e)
    {
        var session = AppServices.MediaServer.Session;
        if (session is null) return;
        var restarted = await AppServices.MediaServer.RestartAsync(session.CameraId);
        if (!restarted.Ok) AppServices.Toast.Show(FeatureErrors.Describe(restarted.Code));
        RefreshCamera();
        RefreshMulticam();
        RefreshAccessCenter();
    }

    private async void OnStopCameraClick(object sender, RoutedEventArgs e)
    {
        var session = AppServices.MediaServer.Sessions.LastOrDefault();
        if (session is null) return;
        await AppServices.MediaServer.StopCameraAsync(session.CameraId).ConfigureAwait(true);
        RefreshCamera();
        RefreshMulticam();
    }

    private async void OnApplyLayoutClick(object sender, RoutedEventArgs e)
    {
        var session = AppServices.MediaServer.Sessions.FirstOrDefault();
        if (session is null) return;
        var layout = (MulticamLayoutCombo.SelectedItem as ComboBoxItem)?.Tag is PhoneCameraLayout l ? l : PhoneCameraLayout.Fullscreen;
        var (ok, code) = await AppServices.MediaServer.SetLayoutAsync(session.CameraId, layout).ConfigureAwait(true);
        if (!ok) AppServices.Toast.Show(FeatureErrors.Describe(code));
        RefreshMulticam();
    }

    private void RefreshUsbGuide()
    {
        var guide = AppServices.UsbCamera;
        UsbDetectText.Text = guide.AdbFound
            ? Strings.T("mobile.usb.detected", guide.AdbPath ?? "")
            : Strings.T("mobile.usb.notDetected");
        AndroidStepsText.Text = string.Join("\n", guide.AndroidSteps);
        IosStepsText.Text = string.Join("\n", guide.IosSteps);
    }

    private void RefreshUploads()
    {
        UploadList.Children.Clear();
        var files = AppServices.MobileUploads.List(20);
        if (files.Count == 0)
        {
            UploadList.Children.Add(new TextBlock
            {
                Text = Strings.T("mobile.upload.empty"),
                Style = (Style)FindResource("MutedText"),
            });
            return;
        }
        foreach (var info in files)
        {
            var row = new Grid { Margin = new Thickness(0, 4, 0, 4) };
            row.ColumnDefinitions.Add(new ColumnDefinition { Width = new GridLength(1, GridUnitType.Star) });
            row.ColumnDefinitions.Add(new ColumnDefinition { Width = GridLength.Auto });
            var text = new StackPanel();
            text.Children.Add(new TextBlock { Text = info.FileName, Style = (Style)FindResource("BodyText") });
            text.Children.Add(new TextBlock
            {
                Text = $"{info.Kind} · {info.Size / 1024} KB · {info.UploadedUtc:MM-dd HH:mm}",
                Style = (Style)FindResource("CaptionText"),
            });
            row.Children.Add(text);
            var add = new Button
            {
                Content = Strings.T("mobile.upload.add"),
                Style = (Style)FindResource("SecondaryButton"),
                Tag = info,
            };
            add.Click += OnAddUploadClick;
            Grid.SetColumn(add, 1);
            row.Children.Add(add);
            UploadList.Children.Add(row);
        }
    }

    private async void OnAddUploadClick(object sender, RoutedEventArgs e)
    {
        if (sender is not Button { Tag: MobileUploadInfo info }) return;
        var result = await AppServices.MobileUploads.AddToObsAsync(AppServices.Obs, info).ConfigureAwait(true);
        AppServices.Toast.Show(result.Ok
            ? Strings.T("mobile.upload.added")
            : Strings.T("mobile.upload.failed", result.Comment ?? FeatureErrors.Describe(FeatureErrors.MobObsOffline)));
    }

    private void OnOpenUploadsClick(object sender, RoutedEventArgs e)
    {
        try
        {
            Directory.CreateDirectory(AppServices.MobileUploads.DirectoryPath);
            Process.Start(new ProcessStartInfo("explorer.exe", AppServices.MobileUploads.DirectoryPath)
            {
                UseShellExecute = true,
            });
        }
        catch (Exception)
        {
            AppServices.Toast.Show(Strings.T("common.openLinkFailed"));
        }
    }
}
