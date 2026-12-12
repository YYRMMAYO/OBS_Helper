# OBS帮助助手 V3.9.1

**这一版把手机端真正补上了：Android App 首次随版发布，手机可以扫码配对、当 Wi-Fi 摄像头推流、遥控 OBS、看监看、当提词器。**

V3.9.0 只做了电脑端的协议与入口；V3.9.1 把手机 App 做出来并修掉了联调中发现的三个真故障。

---

## 1. 新增：Android App（`OBS_Helper_Mobile_3.9.1.apk`，arm64-v8a，20.2 MB）

- **扫码即连**：电脑端「手机联动 → 安装 App」生成 `obshelper://pair?...&fp=...` 二维码，App 只信任该证书指纹；也支持旧网页链接与手动输入 IP + 6 位短码。
- **手机当摄像头**：CameraX 采集 + H.264/AAC 硬编，SRT 推回电脑 mediamtx，OBS 自动建源。
  - 推流画面**固定 16:9**（1920×1080 / 1280×720，30 fps，2.5–5 Mbps），与电脑画布一致，不随手机横竖屏翻转。
  - 进页面即可**本地预览**，不需要先推流；前后摄、闪光灯、变焦、采集声音在预览态就能用。
- **遥控**：场景切换、开始/停止录制、开始/停止推流、虚拟摄像头、工作室模式、音频静音与 ±3 dB、tally 灯。
- **监看 / 提词 / 设备 / 诊断 / 开播前检查**：3 fps JPEG 监看、提词器（音量键翻页、镜像）、设备改名与撤销、能力位与 RTT 诊断、9 项开播前检查。
- **常驻推流**：camera/microphone 前台服务 + 常驻通知（码率 / 时长 / 停止）。
- **图标**：X 系列同款（黑底圆角 + 白色 OBS + 青绿 helper 弧线）。
- **中文 / 英文**：243 条文案成对。

## 2. 修复（联调中定位）

- **手机推流一直 `Poll timed out`**：mediamtx 配置生成时少了一个换行，`webrtcAllowOrigins: [...]authMethod: http` 被拼成一行，mediamtx 解析失败直接退出。已改为显式换行，并新增 3 项回归单测。
- **扫码配对「请求超时」**：旧网页二维码里的端口是网页服务端口，App 之前拿它做 HTTPS 连接。已改为固定连网关 17654。
- **界面只显示「未定义的错误码」**：补上 `MOB_TLS_FAILED` / `MOB_GATEWAY_PORT_IN_USE` / `MOB_PROTOCOL_TOO_OLD` 的中英文案。
- **「开始推流」是死按钮**：该命令原来要求 admin 角色，而默认配对角色是 operator；已降为 operator，并要求显式 `confirm`（App 会带上）。
- **摄像头页面必须推流才有画面 / 进页面就显示「推流中断」**：预览与推流解耦，新增「预览中」状态。
- **黑屏与竖排按钮**：SurfaceView 等 `surfaceCreated` 再挂预览；控制区改为主按钮整行、次按钮等宽。

## 3. 电脑端

- 新增 `GET /api/v1/preview.jpg`（监看用）、`POST /api/v1/pair/claim`（6 位短码，设备级 + 全局双层限速）。
- 能力位去掉了未实现的 `camera.rtmp` / `upload.resume`，新增 `pair.shortcode`。
- 文案表 3655 条（中英一致）；单测 **1927 项**。

## 4. 兼容性与升级

- PC 端支持增量升级；设置、配对设备、快传文件与 `%LocalAppData%\OBS_Helper` 均保留。
- 手机 App 首次发布，无升级路径；Android 8.0+，仅 arm64-v8a。
- 旧网页遥控仍可用；协议 v1 与 v0 并存。

## 5. 下载与校验

- `OBS_Helper_Setup_3.9.1.exe` — 安装包（Windows 10/11）
- `OBS_Helper_Setup_3.9.1_win7.exe` — 安装包（Win7 兼容构建）
- `OBS_Helper_Portable_3.9.1.zip` / `..._win7.zip` — 便携包
- `OBS_Helper_Update_3.9.1.zip` — 增量更新包
- `OBS_Helper_Mobile_3.9.1.apk` — **Android App**（arm64-v8a）
  - 安装：手机浏览器打开 Release 页下载 → 允许"安装未知来源应用" → 安装；也可由电脑端「手机联动」页展示的下载二维码进入。
  - 校验：同目录 `SHA256SUMS.txt`；`certutil -hashfile OBS_Helper_Mobile_3.9.1.apk SHA256`
  - 签名证书 SHA-256：`7c16057e692ba4a2060cb17723ac7d69ad2a363f1a978860f0ac0e028b96c37c`
- `OBS_Helper_Knowledge_3.9.1*.json` — 随包知识库资产

资产 SHA-256 由 CI 发版时自动追加到 Release 正文与 `SHA256SUMS.txt`。

## 6. 已知边界

- 手机 App 未做 mDNS 自动发现（用扫码 / 链接 / 手动 IP）；WHIP 低延迟档未启用，WHEP 监看不在本版。
- 锁屏继续推流依赖厂商 ROM，需真机矩阵验证；自动降档已实现（拥塞 3 次降一档）。
- OBS 端画面比例建议使用「全屏」布局（OBS 按比例内接，不会拉伸）；竖屏画布会留黑边。
