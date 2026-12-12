# OBS 帮助助手 V3.9.0 版本规划

> **版本**：V3.9.0（手机端 App + 手机摄像头主链路 + 质量/UI 整理）
> **基线**：V3.7.3（OBS_Helper.Wpf/OBS_Helper.Wpf.csproj:37），net10.0-windows 主构建 + net6.0-windows Win7 兼容构建
> **文档日期**：2026-12-12
> **文档状态**：规划。V3.9.0 的 PC 端 P0 修复与 UI 洁净已按本计划实施（见 [V3.9.0_IMPLEMENTATION_STATUS.md](V3.9.0_IMPLEMENTATION_STATUS.md)）；Android App、协议 v1 与 TLS 仍按本计划后续里程碑推进，未交付前不得在 UI 或发布说明中承诺。
> **配套文档**：[V3.9.0_MOBILE_APP_TECH.md](V3.9.0_MOBILE_APP_TECH.md)（手机端技术方案与协议）、[V3.9.0_CODE_AUDIT.md](V3.9.0_CODE_AUDIT.md)（本次代码审查全量证据）

---

## 0. 结论速览

V3.9.0 只做三件事，但三件都要做完才算发布：

1. **手机端有官方 App（Android v1）**：打开 App 扫码，手机同时成为「摄像头 + 麦克风 + 遥控器 + 提词屏 + 监看屏」，不再依赖 Larix 等第三方推流 App，不再手抄 SRT/RTMP 地址。
2. **PC 端配套改造**：手机联动页重排为「手机接入中心」，新增 App 专用协议 v1（配对/设备身份/令牌续期/摄像头会话/状态），并把现有媒体服务与 OBS 布局的硬缺陷修好。
3. **质量与 UI 洁净**：修掉本轮代码审查发现的 P0 缺陷；把功能中心里「规划中 / 实验性 / 内部开发指引」等未完成内容从用户界面彻底移除；把已有但对用户无效的入口改成真实可用或下架。

**关键数字**：

| 指标 | 现状 | V3.9.0 目标 |
|---|---|---|
| 手机当摄像头步骤 | 7 步、跨 2 台设备、依赖第三方 App | **2 步**（装 App、扫码） |
| 摄像头首次出画面 | 依赖 Larix 中再点一次「开始」+ 回电脑点「检测推流」 | **≤10 秒**，自动确认 |
| 网络中断恢复 | 需重新扫码/重开链路 | **≤5 秒**自动重连 |
| 手机端能力入口 | 网页版，浏览器后台即断 | 原生 App，前台服务持续推流 |
| 功能中心未完成标签 | 1 项「规划中」+ 15 项「实验性」+ 2 项「本地」直接渲染 | **0 项**；只展示已交付能力 |
| 单测 | 1912 项（V3.7.3 基线，本地全绿） | ≥1970 项，新增手机协议/会话/安全用例 |
| 发布可信度 | CI 缺内置免费 AI 密钥、产物未签名 | CI 产物与本地一致、签名流程就绪 |

**UI 铁律（本版最高优先级）**：用户界面**不得出现**「此项还未做好 / 规划中 / 实验性 / 开发中 / 敬请期待 / 先放在这里铺垫 / 详见内部开发指引」等内容。一个入口要么指向真实可完成的功能，要么不存在。发布门槛见 §10.5。

**估算口径**：1 人日 ≈ 6 小时；按「1 名全职开发 + 0.5 名测试/验收」估算，V3.9.0 约 **88 人日（含 10% 缓冲）/ 12 周**（§9）。若只有 1 人且只能用业余时间，按里程碑顺延，不允许为赶版本把未完成入口塞进 UI。

**需求对照**：

| 需求 | 本文位置 |
|---|---|
| 开发手机端配套 App，打开后连电脑、直接当摄像头 | §3、§4、§5；技术方案见 [V3.9.0_MOBILE_APP_TECH.md](V3.9.0_MOBILE_APP_TECH.md) |
| 审查现有代码，找可优化点 | §2.2、§6；完整证据见 [V3.9.0_CODE_AUDIT.md](V3.9.0_CODE_AUDIT.md) |
| 可以添加的功能 | §7（本版交付）与 §7.3（明确不进入本版 UI） |
| UI 不准出现「还未做好、先放着」这类内容 | §2.3、§8、§10.5 |

---

## 1. 版本定位与基线

### 1.1 版本号说明

- 本计划按需求使用 **V3.9.0**。
- **3.8.x 保留为 V3.7.3 的维护线**（只修缺陷与安全、不引入新功能）；V3.9.0 是「手机 App」特性版本。
- 安装目录、程序集名、数据目录（%LocalAppData%\OBS_Helper）不变；升级链路沿用现有增量更新。
- 手机 App 使用独立版本号（versionName 3.9.0、versionCode 3090000），与 PC 端协议版本分开；兼容矩阵见 §11.3。

### 1.2 基线事实（已核对）

| 项 | 事实 | 证据 |
|---|---|---|
| 版本 | 3.7.3 | OBS_Helper.Wpf/OBS_Helper.Wpf.csproj:37 |
| 单测 | 1912 用例通过（本次实测；需可写的 TEMP） | dotnet test OBS_Helper.Wpf.Tests |
| 架构 | 单 WPF 进程；AppServices 98 个 Lazy 单例；25 个路由；16 项一级导航 | AppServices.cs、Navigation/Routes.cs、MainWindow.xaml |
| 手机服务 | 内置 HTTP+WS 服务，随机端口，Bearer token，27 条白名单命令，角色 viewer/operator/admin | Services/Mobile/MobileLinkServer.cs、MobileCore.cs |
| 手机摄像头 | mediamtx sidecar（固定 1.21.3，MIT，SHA-256 校验），手机推 SRT/RTMP/WHIP，OBS 从回环 RTSP 拉流 | Assets/sidecars.json、MobileServices.cs |
| 手机端形态 | 纯网页（/m/{pairId}），无原生工程、无摄像头采集 | MobilePageAssets.cs、全仓无 Android/iOS 工程 |
| 功能中心 | 11 模块 / 89 项能力；18 项被标为非 stable 并在 UI 上显示状态 | Services/Shell/FeatureCatalog.cs:194-215、FeatureHubPage.xaml.cs:243-250 |
| 中英文案 | 3667 : 3667 完全对齐 | StringTableZhHans.cs / StringTableEnUs.cs |

### 1.3 目标

- **G1 手机端有官方 App**：Android 安装后可完成配对、摄像头推流、遥控、监看、提词、Tally、状态诊断；iPhone 用户继续使用现有网页遥控（不承诺 iOS App）。
- **G2 一步到位**：扫码后手机自动取推流参数、自动开始、PC 自动确认；用户不需要理解 SRT/RTMP/WHIP/mediamtx 等术语。
- **G3 链路可用**：修掉「全屏只占 1/4 屏」「停止机位后 mediamtx 残留导致下次不可用」「推送被僵死连接拖死」等 P0 缺陷。
- **G4 安全可交代**：设备身份稳定、令牌可续期可撤销、App 控制面走 TLS + 证书固定、媒体可选加密、仅私网、无公网暴露。
- **G5 UI 只讲真话**：功能中心、手机联动页、首页、帮助文案里不出现任何未完成标签；新增能力必须通过 FEATURE_MODULES 登记并可点达。
- **G6 发布可信**：CI 能产出与本地一致、带内置免费 AI 密钥的包；APK 有 SHA-256 与签名指纹；文档数字与实际一致。
- **G7 向后兼容**：旧网页端（v0 接口）至少保留 2 个 minor 版本；旧版手机网页在新版 PC 上仍可用。

### 1.4 非目标（本版明确不做，也不在 UI 出现）

- iOS 原生 App（需要 Mac、Apple 开发者账号与审核；放到后续版本评估）。
- 浏览器直采摄像头（局域网 HTTP 下 getUserMedia 不可用；本版用原生 App 解决，旧「浏览器直采」说明整段删除）。
- 远程嘉宾媒体链路（当前媒体未启用：RemoteGuestService.cs:42 明说需要自备 TLS/SFU；本版**隐藏该区块并下架对应能力**，不保留「待启用」）。
- 手机通知/剪贴板上屏（M11 当前只通过 ADB 读取且未进 OBS；本版**下架**，不保留半成品入口）。
- WHIP 低延迟档（列为 3.9.x 的技术储备；3.9.0 用 SRT 主 / RTMP 备）。
- mDNS 自动发现、6 位短码配对、断点续传、WHEP 监看：只有在本版核心提前完成且通过验收时才进入 3.9.0，否则记入后续版本，**不得在 UI 留入口**。
- 云端账号、远程公网访问、跨公网中继。

---

## 2. 现状：手机当摄像头到底卡在哪

### 2.1 现有链路的真实步骤（从代码还原）

| # | 用户动作 | 需要的知识 | 代码位置 | 失败时的表现 |
|---|---|---|---|---|
| 1 | 装 MediaMTX（点按钮下载/校验/解压） | 知道「媒体服务」是什么 | MobileLinkPage.xaml.cs:315-348、FeatureHubPage.xaml.cs:253-278 | 没装则「启动摄像头」灰掉 |
| 2 | 点「启动摄像头链路」 | 选画质/布局/音频 | MobileLinkPage.xaml.cs:431-447、MobileServices.cs:615-705 | 失败只给错误码 |
| 3 | 手机装 Larix Broadcaster | 知道要装第三方 App | MobileLinkPage.xaml:164-177、PhoneCameraCore.cs:10-17 | 不装无法继续 |
| 4 | 扫二维码导入 SRT 地址 | 扫到的是 Larix 深链 | MobileLinkPage.xaml.cs:382-399、PhoneCameraCore.cs:33-58 | 二维码容量不足时退回裸地址 |
| 5 | 在 Larix 里再点「开始」 | 知道扫码≠开始推流 | StringTableZhHans.cs:3127 | 用户以为已开始，实际没推 |
| 6 | 回电脑点「检测手机推流」 | 知道要回来确认 | MobileLinkPage.xaml.cs:455-478 | 不点就不知道成功与否 |
| 7 | 等 OBS 连接后自动补建来源 | 先开链路还是先开 OBS 有讲究 | MobileServices.cs:686-704,722-740 | 未连接时只显示「等待」 |

**结论**：这是一条「工程师可用、普通主播容易卡住」的链路。手机端缺的是**自有采集与推流**，PC 端缺的是**自动确认与状态回显**，而不是继续堆说明文字。

### 2.2 代码审查发现的关键缺陷（详见 V3.9.0_CODE_AUDIT.md）

| ID | 级别 | 问题 | 证据 | 影响 |
|---|---|---|---|---|
| C1 | P0 | 停最后一台机位时 StopAll 先清空会话再判断 count > 0，导致 mediamtx 不停；下次启动复用旧进程/旧端口，摄像头永久不可用直到重启应用 | MobileServices.cs:804-822、SidecarManager.cs:44 | 用户「关了再开就没画面」 |
| C2 | P0 | 4 种布局实际只有 2 种；「全屏」被映射为 4 宫格左上 1/4；PhoneCameraCore.ComputeBounds 是死代码 | MobileServices.cs:926-957、MultiCamCore.cs:22-35、PhoneCameraCore.cs:104-130 | 选「全屏」只占左上角 |
| C3 | P0 | 手机状态推送在定时器线程里同步阻塞写，无超时；一个僵死客户端可拖停所有手机 | MobileLinkServer.cs:651-671、ClientConnection.SendAsync | 手机集体「不动了」 |
| C4 | P0 | 更新非事务：逐文件复制失败不回滚，ERROR 标记从未写入 | UpdaterBootstrap.cs:120-140,195-208 | 可能留下「新 DLL + 旧 exe」半更新目录 |
| C5 | P0 | 功能中心直接渲染「规划中 / 实验性 / 详见 X1031Y3 开发指引」，其中 M04「手机麦克风」代码里不存在 | FeatureCatalog.cs:197、FeatureHubPage.xaml.cs:243-250、StringTableZhHans.cs:3518-3520,3530 | 直接违反本版 UI 铁律 |
| C6 | P1 | 令牌 12 小时硬过期 + 30 分钟空闲过期，且无续期；同一手机反复扫码会占用 5 台设备名额 | MobileCore.cs:428-467、LanPolicy.cs:26-30 | 每天重扫、第 6 次配对失败 |
| C7 | P1 | 手机接口无协议版本/能力协商；网页端 capabilities 被服务端丢弃 | MobileLinkServer.cs:719-724 | App 无法判断 PC 支持什么 |
| C8 | P1 | 控制面与媒体全明文（HTTP/SRT 无口令/RTMP），同网段可嗅探 token | MobileLinkServer.cs:68、PhoneCameraCore.cs:60-74 | 局域网内可被接管 |
| C9 | P1 | 上传无配额/无清理/同步写盘 50MB | MobileServices.cs:208-276 | 吃盘、阻塞 |
| C10 | P1 | 端口随机、无发现、无固定端口；重启后旧地址失效 | MobileLinkServer.cs:97-102 | 手机无法自动重连 |
| C11 | P1 | 「画质」下拉只存不生效；「音频」勾选只存不生效 | MobileServices.cs:594-598,677 | UI 承诺与实际不符 |
| C12 | P2 | 服务层硬编码中文直接进 UI（远程嘉宾、弹幕敏感词） | RemoteGuestService.cs:42、ChatCore.cs:181/192 | 英文界面混中文 |
| C13 | P2 | 功能中心 89 个能力 chip 不可点击，40 项能力只能靠「打开模块」 | FeatureHubPage.xaml.cs:199-216 | 用户看得到、点不到 |
| C14 | P2 | 行日志一次一开文件、日志分析逐行 39 条正则 | FileLogger.cs:23-26、ObsLogAnalyzer.cs:517-521 | 大日志卡顿、IO 抖动 |

### 2.3 现有 UI 里「未完成内容」的准确位置

这些必须在 V3.9.0 从用户界面移除（不是改个说法，而是要么做完、要么不出现）：

| 位置 | 内容 | 处置 |
|---|---|---|
| FeatureHubPage.xaml:58 + StringTableZhHans.cs:3530 | 「标注『实验性 / 规划中 / 本地』的能力与完整实现有差距，详见 X1031Y3 开发指引」 | 删除整句、删除状态 chip；能力要么做完要么下架 |
| FeatureCatalog.cs:194-215 + FeatureHubPage.xaml.cs:243-250 | 18 项能力显示「实验性 / 规划中 / 本地」 | 移除状态渲染；逐项验收后决定保留/下架（§8.2） |
| FeatureCatalog.cs:197 + 首页/功能中心文案 StringTableZhHans.cs:3495,3532,3542 | 宣传「手机麦克风」但 M04 无实现 | 改为「手机画面+声音随摄像头」并确保 App 真带音频；独立麦克风能力不承诺 |
| MobileLinkPage.xaml:179-188 + StringTableZhHans.cs:3132-3134 | 「浏览器直采（不默认提供）」+「实验性网页直采」 | 整段删除（本版用原生 App 实现采集） |
| MobileLinkPage.xaml:243-252 + RemoteGuestService.cs:42 | 「远程嘉宾」+「请自备 HTTPS 反向代理或 LiveKit/mediasoup」 | 隐藏区块、下架 M10 能力 |
| MobileLinkPage.xaml:206-223 + MobileServices.cs:975-1032 | 「手机通知/剪贴板上屏」实际只读一次 ADB 剪贴板 | 隐藏区块、下架 M11 能力 |
| StringTableZhHans.cs:3154,3330 | 「多机位在批次 3 交付」「嘉宾媒体未启用」等死文案 | 删除键值或改为已交付能力描述 |
| MobileLinkPage.xaml:229 | 6 位短码只展示、无消费入口 | V3.9.0 若不做短码配对，就不展示短码（只显示二维码） |
| 全仓 StringTableZhHans.cs | feature.status.*、feature.hub.statusNote、feature.hub.new/common 等死键 | 清理并加「未引用文案键」检查 |

---

## 3. 总体方案：一机一 App，一套协议

### 3.1 设计原则

1. **App 只做「必须原生」的事**：相机采集、编码、推流、前台服务、低延迟监看；遥控/提词/状态复用现有 HTTP+WS 协议，不重造控制面。
2. **PC 端已有能力优先复用**：配对、命令白名单、角色权限、快照推送、mediamtx、OBS 源创建与布局，能复用就不改；只补 App 需要的协议与状态。
3. **旧网页端保留为兜底**：iPhone、临时电脑、装不了 App 的场景继续用 /m/{pairId} 网页；旧接口冻结为 v0。
4. **能力位驱动 UI**：App 与服务端通过 capabilities 协商；服务端不支持的入口不渲染，而不是渲染后提示「暂不支持」。
5. **先验证再承诺**：延迟、SRT 加密、TLS pinning 等外部行为先在 M0 实测，再把数字写进验收与文案。

### 3.2 架构

~~~text
┌──────────────────────────── 手机 App（Android v1） ────────────────────────────┐
│  配对/发现  │  摄像头（CameraX → MediaCodec）  │  遥控/提词/监看/Tally/诊断     │
└───────┬──────────────────────┬───────────────────────────┬────────────────────┘
        │ HTTPS + WSS（TLS pin）│ SRT 主 / RTMP 备（媒体）   │ mDNS（后续）
        ▼                      ▼                           ▼
┌──────────────────────┐  ┌──────────────────────────────────────────────┐
│ App Gateway（新）     │  │ mediamtx（sidecar，现有）                     │
│ /api/v1 + /ws (TLS)  │  │  publish: live/KEY（SRT/RTMP/将来 WHIP）    │
│ 设备/令牌/摄像头会话  │  │  read:    回环 RTSP → OBS                     │
└──────────┬───────────┘  └──────────────────────┬───────────────────────┘
           │ 复用现有领域服务                        │
           ▼                                        ▼
┌─────────────────────────────────────────────────────────────────────────────┐
│ MobileLinkServer / MobileCommandRouter / MobileSnapshot / MediaServerManager │
│ ObsConnectionService（场景/录制/推流/音频）                                 │
└─────────────────────────────────────────────────────────────────────────────┘
~~~

### 3.3 技术选型结论

| 项 | 结论 | 理由 |
|---|---|---|
| 平台 | **Android 原生（Kotlin + Jetpack Compose）**，minSdk 26、target 36 | 本机无 iOS 构建链；Android 可用 APK 直接分发，不依赖商店 |
| 相机 | CameraX 1.7.0 | 生命周期/前后摄/变焦/闪光灯成熟，硬编 Surface 零拷贝 |
| 推流 | **SRT 主 + RTMP 备**（RootEncoder 2.8.2，Apache-2.0） | PC 端 mediamtx 与鉴权钩子已支持；改动最小、稳定性最好；WHIP 推后 |
| 低延迟 | 3.9.0 目标 SRT 端到端 300～900ms（OBS 缓冲是主要变量）；WHIP 150～400ms 留给后续 | 不拿未实测的毫秒数做宣传 |
| 控制面 | 复用现有命令协议；新增 /api/v1 + TLS + 能力协商 | 不复制第二套遥控逻辑 |
| 网页兜底 | 现有 /m/ 保留（HTTP），仅用于临时/iPhone 遥控与提词 | 兼容与降级 |
| iOS | 不在 3.9.0；不出现任何 iOS App 文案 | 无 Mac/开发者账号，无法承诺 |
| WHIP | 不在 3.9.0 UI 出现 | 需 libwebrtc 与 Opus→OBS 实测，列 P2 |

详细对比、库版本、许可与链接见 [V3.9.0_MOBILE_APP_TECH.md](V3.9.0_MOBILE_APP_TECH.md)。

### 3.4 用户旅程（改造后）

**首次使用**
1. PC「手机接入中心」→ 点「连接手机」→ 显示二维码（含 App 下载入口与配对信息）。
2. 手机装 App（一次性）→ 打开 App → 扫码 → 自动配对成功。
3. 用户点「开始摄像头」→ App 自动取推流参数并开始 → PC 3 秒内显示「已收到画面」→ OBS 来源自动出现。

**日常使用**
1. 打开 App → 自动连上一次的 PC（≤3 秒）→ 进入「遥控/监看/提词」。
2. 点「开始摄像头」→ 自动推流；PC 显示分辨率/帧率/码率/延迟。
3. 结束时点「停止」或直接退出 App → PC 立即收尾、撤销推流 key、清理 OBS 源（可选保留场景）。

**兜底**
- iPhone / 临时设备：PC 切到「网页遥控」→ 扫第二个二维码打开网页 → 遥控/提词/监看（不承诺网页采集摄像头）。
- 第三方推流 App（Larix）：保留在「兼容模式」折叠区，作为 Android App 装不上时的备用路径；文案只陈述「可用」，不出现「推荐/以后会更好」。

---

## 4. 手机 App v1 规格

### 4.1 产品形态

- 名称：**OBS 帮助助手 · 手机端**（英文 OBS Helper Mobile）。
- 平台：Android 8.0+（API 26+），arm64-v8a 为主，可选 armeabi-v7a 分包。
- 安装：GitHub Releases 直链 APK + PC 端下载二维码；首版不上架 Google Play，避免审核周期与隐私政策成本；F-Droid/Play 放到后续版本。
- 体积目标：≤15MB（SRT/RTMP 版；WHIP 档另计）。
- 语言：简体中文 / English，跟随系统，可手动切换。
- 隐私：不上传任何画面/音频到云端；不采集分析数据；权限与用途在首次使用时说明。

### 4.2 页面与能力

| 页面 | 内容 | 验收 |
|---|---|---|
| 配对页 | 扫码（相机权限）、手动 IP:端口、最近设备、证书指纹校验失败提示 | 扫码→配对 ≤10s；错误可读 |
| 首页/遥控 | OBS 连接状态、场景切换、录制/推流/虚拟摄像头、音频静音与音量、Tally、计时器 | 与 PC 控制台同源；越权提示准确 |
| 摄像头 | 预览、前后摄切换、画质（540p/720p/1080p）、横竖屏、闪光灯、变焦、麦克风开关、画质降档提示、开始/停止 | 开始后 PC 自动出现来源；参数与实际一致 |
| 监看 | 节目画面（3.9.0 用 3～5fps JPEG；WHEP 后续）、Tally、录制/推流时长 | 画面刷新稳定；后台切回可恢复 |
| 提词器 | 全屏提词、播放/暂停/复位、速度/字号/镜像、音量键翻页（可选） | 改动 1 秒内同步到 PC |
| 设备/设置 | 当前设备、角色、令牌状态、撤销本机、检查更新、开源许可、诊断信息 | 撤销后立即断开；无未实现项 |
| 诊断 | 协议版本、PC 版本、码率/延迟/丢包/温度、最近错误、复制诊断信息 | 用户可自助区分「没连上/没推流/网络差」 |

> 首版不做：多机位切换 UI（PC 端做）、云台/多摄并发、通知上屏、剪贴板上屏、AI 功能。**不做就不出现。**

### 4.3 摄像头链路

- 采集：CameraX Preview + VideoCapture（Surface 给编码器），默认 720p30、可切 1080p30；竖屏直播默认 720×1280。
- 编码：H.264 硬编 + AAC 128kbps；GOP 1～2 秒；码率 720p 2.5Mbps / 1080p 4.5Mbps，可降档。
- 推流：SRT（srt://IP:PORT?streamid=publish:live/KEY）优先；失败自动切 RTMP（rtmp://IP:PORT/live/KEY）；两端参数由 PC 的 /api/v1/camera/sessions 下发，用户不可见。
- 音频：默认随画面推手机麦克风；可在 App 内关闭；关闭后 OBS 该源无音轨。
- 音画同步：同一时间轴写入；OBS 侧提供 0～200ms 手动偏移（复用现有偏移设置）。
- 断线：0.5/1/2/4/8 秒退避重连；网络切换（Wi-Fi↔5G）主动重建；重连前校验令牌与推流 key 是否仍有效。
- 后台：前台服务 + 常驻通知（含「停止推流」）；锁屏继续推流；被系统杀死后不自动复活（避免隐私问题），回 App 提示重新开始。
- 画质/音频开关必须真实生效：App 端参数直接进入编码器，PC 端不再出现「只存不生效」的下拉。

### 4.4 状态机与失败恢复

~~~text
Idle → Pairing → Paired → CameraPreparing → Publishing → Stopping → Paired
                    │            │               │
                    └─ 失败 ─────┴─ 失败 ────────┴─ 可读错误 + 重试按钮
~~~

- 每个失败都有面向用户的错误码与下一步（不是异常堆栈）。
- 连续 3 次推流失败：停止重试，提示检查「同一 Wi-Fi / PC 防火墙 / 媒体服务是否运行」，并提供「复制诊断信息」。
- 令牌过期：优先静默 refresh；refresh 失败才要求重新扫码。
- PC 端被撤销：立即断开并清空本地 token，提示重新配对。

### 4.5 权限、后台与合规

- 权限：CAMERA、RECORD_AUDIO、POST_NOTIFICATIONS、FOREGROUND_SERVICE + FOREGROUND_SERVICE_CAMERA + FOREGROUND_SERVICE_MICROPHONE；不申请存储权限（上传走系统文件选择器）。
- Android 14+：camera/microphone 类型前台服务只能在 App 前台时创建；因此「开始推流」必须由用户点击，不做开机自启推流。
- 明文流量：App 控制面只允许 HTTPS；媒体 SRT/RTMP 不是 HTTP，不受 usesCleartextTraffic 影响。若 M0 判定 TLS 不可行，按 §12 风险表退回受控方案并顺延发版，不带病发布。
- 隐私：不申请「读取通知」「读取剪贴板」等与功能无关权限；诊断信息不含 token、密钥、完整路径。

### 4.6 能力位驱动（从机制上杜绝占位）

- App 启动握手 hello 携带 appVersion/proto/capabilities；PC 返回 serverVersion/proto/capabilities。
- UI 由能力位渲染：不支持的能力**不生成按钮/页面**，也不出现「暂不支持」这类提示。
- 服务端与 App 都维护同一份能力名表（字符串数组，未知能力忽略）。
- 每个能力位必须有一个对应的自动化测试：能力位缺失时控件不存在。

### 4.7 性能预算（M0 实机校准后写死）

| 场景 | 目标 |
|---|---|
| 720p30 / 2.5Mbps | CPU ≤15%（中端机）、耗电 ≤12%/h、30 分钟温升 ≤8℃ |
| 1080p30 / 4.5Mbps | CPU ≤25%、耗电 ≤18%/h、30 分钟温升 ≤10℃ |
| 首帧出画 | 配对后 ≤10 秒 |
| 断线恢复 | ≤5 秒 |
| 连续推流 | 30 分钟无断流、无 OOM |
| 音频延迟 | OBS 内音画偏差 ≤80ms（M0 实测定义） |

### 4.8 文案与无障碍

- 全部文案走资源表，中英成对；App 端不允许硬编码中文。
- 触控目标 ≥44dp；颜色对比度按 WCAG AA；真机开启字体放大 200% 不裁切。
- 摄像头页必须显示「正在使用摄像头/麦克风」的常驻通知，符合 Android 要求。

---

## 5. PC 端配套改造

### 5.1 「手机接入中心」页面重构

现有 MobileLinkPage 有 4 个平行 Tab（遥控/摄像头/多机位/设备），摄像头 Tab 塞了 Larix 安装、浏览器边界、USB 引导、通知上屏等内容，首屏超过 3 屏。V3.9.0 改为：

~~~text
┌ 手机接入中心 ──────────────────────────────────────────────┐
│ 状态条：OBS 已连接 · 手机 2 台在线 · 媒体服务运行中          │
│ [连接手机]（主按钮）  [网页遥控]（次按钮）                   │
├────────────────────────────────────────────────────────────┤
│ ① 安装 App   ② 扫码连接   ③ 开始摄像头                       │
│   （只展开当前步骤，其余折叠为一行说明）                      │
├────────────────────────────────────────────────────────────┤
│ 在线设备：Pixel 8（推流中 1080p/30 · 4.2Mbps · 320ms）[停止] │
│ 在线设备：iPhone（网页遥控）[查看]                            │
└────────────────────────────────────────────────────────────┘
~~~

- 主路径只保留「App + 扫码 + 开始」；技术参数、SRT/RTMP 地址、手动 IP 全部收进「高级」折叠区。
- 第三方 App（Larix）保留在「兼容模式」折叠区，作为兜底；不再出现在主路径。
- 网页遥控保留独立入口（第二二维码），并明确「网页只遥控/提词/监看，不采集摄像头」。
- 设备列表、改角色、撤销、全部撤销、会话上限说明集中在「设备」区；「全部撤销」不再放在快传 Tab。
- 状态条可操作：媒体服务未安装→就地安装；OBS 未连接→跳控制台；手机未连接→生成二维码。

### 5.2 协议 v1（摘要，详见技术方案 §5）

- 传输：HTTPS + WSS（自签证书 + SPKI pinning）；旧网页继续 HTTP。
- 基础端点：/api/v1/info、/api/v1/pair、/api/v1/token/refresh、/api/v1/capabilities、/api/v1/health。
- 摄像头端点：POST/GET/PATCH/DELETE /api/v1/camera/sessions、/api/v1/camera/sessions/{id}/status。
- 设备端点：GET /api/v1/devices、PATCH/DELETE /api/v1/devices/{id}、POST /api/v1/devices/self/revoke。
- WS：hello / state / state.patch / command / result / event / error / ping / pong；关闭码 4001 未认证、4002 协议过旧、4029 并发超限、1000 正常。
- 版本协商：protocolVersion 整数单调增；服务端维护 min/max；过旧返回 426 + 升级提示，不静默降级。
- 旧 v0 接口冻结：至少保留 2 个 minor 版本，只修安全不加功能。

### 5.3 配对、设备身份与令牌

- 二维码两种载荷：
  - App：obshelper://pair?h=IP&p=PORT&id=PAIRID&s=SECRET&fp=SPKI_FP&v=1（SPKI_FP = 证书 SPKI-SHA256 前 8 字节的 Base64Url；容量不足时退回旧 URL，App 兼容解析）。
  - 网页：沿用 http://IP:PORT/m/PAIRID#SECRET。
- 设备身份：App 首次生成 UUID deviceId 并持久化；配对时带上，PC 以 deviceId 更新已有记录而不是新增；同一设备重复扫码不会占名额。
- 令牌：access token 15 分钟 + refresh token 30 天（轮换、哈希存储）；心跳/刷新都更新 LastSeen；撤销设备立即关闭 WS 并拒绝 refresh。
- 设备上限 5 台在 UI 显示；第 6 台提示先移除旧设备，而不是只给错误码。
- 短码：V3.9.0 不展示（无消费入口）；若后续做，必须同时做「PC 弹确认 + App 领 token」的完整流程。

### 5.4 媒体会话与 OBS

- camera/sessions 由 App 发起（替代用户手抄地址）：PC 分配 cameraId、随机 streamKey、协议地址、过期时间，返回 OBS 场景/源名。
- 一个 App 一次只推一路；多机位 = 多台手机各自一路，PC 管理 1～4 路。
- OBS 源继续用回环 RTSP 媒体源（ffmpeg_source），便于音频与低延迟；创建/清理幂等。
- 布局修复：使用 PhoneCameraCore.ComputeBounds 真正实现 4 种布局（全屏 / 右下 PiP / 左侧 1/3 / 竖屏 9:16 居中裁切）；OBS 离线时返回失败而不是假成功。
- 场景归属：默认在「手机机位」场景；允许用户选择「作为当前场景的画中画」；停止时询问是否保留场景/源（记住选择）。
- 状态回显：每秒从 mediamtx API 读 path 状态，展示分辨率/帧率/码率/最后收包时间；sidecar 退出立即变红并可一键重启。

### 5.5 网络、端口、防火墙与 TLS

- 固定 App 端口（默认 17654，可在设置改；占用时回退并提示），旧网页端口继续随机；固定端口是 App「自动重连」的前提。
- 首次启用 App 时生成自签 ECDSA P-256 证书（私钥 DPAPI 保护）；二维码带 SPKI 指纹，App 只信任该指纹。
- 防火墙一键放行 OBS_Helper.exe（App 端口）与 mediamtx.exe（媒体端口）；停止链路/退出时可选移除规则（默认保留，避免反复弹窗）。
- 只绑私网地址；不做 UPnP、不做公网转发；PC 端明确显示当前使用的网卡与 IP，双网卡可切换。

### 5.6 诊断与可观测性

- PC：手机接入中心显示每台设备的 RTT、最近推送时刻、推流参数、最近错误、被踢原因。
- App：诊断页显示协议版本、PC 版本、码率/延迟/丢包/温度、最近 20 条事件；一键复制（不含 token/密钥）。
- 日志：手机链路事件写入 FileLogger（脱敏），诊断包附带手机接入段。
- 断言：手机断网后 PC 3 秒内显示「设备无响应」；sidecar 被杀 3 秒内显示「媒体服务已停止」。

---

## 6. 代码优化项（本版必须处理的）

> 完整列表与证据见 [V3.9.0_CODE_AUDIT.md](V3.9.0_CODE_AUDIT.md)。这里只列 V3.9.0 范围内必须做的，按「不修就会挡住 App」排序。

### 6.1 手机链路（P0/P1）

| # | 优化 | 证据 | 验收 | 人日 |
|---|---|---|---|---|
| M1 | mediamtx 生命周期：StopAll 无条件幂等停机；Start 前清理残留；参数指纹变化则重启；订阅进程退出；Job Object 保证父进程死亡时子进程退出 | MobileServices.cs:804-822、SidecarManager.cs:44 | 停→启 3 次均可用；杀 NOBS 5 秒内 mediamtx 退出；无残留进程/端口 | 2.0 |
| M2 | 布局真正生效：4 种布局用 ComputeBounds；失败返回原因；OBS 离线显示「未应用」 | MobileServices.cs:926-957、PhoneCameraCore.cs:104 | 4 布局 × 2 画布单测断言；全屏=满画布 | 1.0 |
| M3 | 推送异步化：每连接有界队列 + 2 秒写超时 + 慢客户端断开；快照变化才发 + 5 秒心跳 | MobileLinkServer.cs:651-671 | 注入不读 socket 的客户端，其余手机推送 ≤1.2 秒 | 1.0 |
| M4 | 摄像头参数真实生效：画质进编码器、音频开关进音轨、偏移按机位保存 | MobileServices.cs:594-598,677 | 540p 不出现 1080p 流；关音频后无音轨 | 1.0 |
| M5 | 布局/源归属/停止清理：允许指定目标场景；Stop 等待 RemoveInput；重复 cameraId 拒绝 | MobileServices.cs:590-602,742-753 | 4 路→停 2→再启 2，无孤儿源 | 1.5 |
| M6 | 摄像头状态与健康：按 cameraId 查状态；sidecar 退出变红；一键重启；诊断抽屉 | MobileServices.cs:769-802 | 手动 kill mediamtx 3 秒内 UI 变红 | 1.5 |
| M7 | 令牌/设备身份/续期：稳定 deviceId、refresh、撤销、设备上限 UI | MobileCore.cs:428-467 | 同机扫码 10 次仍 1 条；24h 监看不掉线 | 2.0 |
| M8 | TLS + pinning + 能力协商 + 协议版本 | §5.2/5.5 | 抓包无明文 token；旧 App 被 426 拒绝 | 5.0 |
| M9 | 上传配额/清理/异步写；快传文件默认 7 天清理 + 一键清空 | MobileServices.cs:208-276 | 超配额拒绝且磁盘不增长 | 1.0 |
| M10 | 死代码/半成品处置：ReconcileElapsed、MultiViewerCore、MultiCamCore.Validate/Switch、QrCodeCore.ToSvg、SuggestedBitrate 要么接线要么删除 | MobileCore.cs:339、MultiCamCore.cs:125 | 生产代码无未调用符号 | 0.5 |

小计：**16.5 人日**。

### 6.2 OBS / 桌面可靠性（P0/P1）

| # | 优化 | 证据 | 验收 | 人日 |
|---|---|---|---|---|
| O1 | 更新事务化：记录原哈希、逐文件替换、失败逆序回滚、写 ERROR、下次启动提示 | UpdaterBootstrap.cs:120-208 | 注入第 57/100 文件失败，目录哈希回到更新前 | 2.0 |
| O2 | 音量表按需订阅；StateChanged 不被高频事件空转；控制台渲染 ≤10Hz | ObsProtocol.cs:83、ObsConnectionService.cs:1269 | 空闲 10 分钟无变化时 StateChanged=0 | 1.0 |
| O3 | 连接/一键录制并发：ConnectAsync 入闸 + 世代号 | ObsConnectionService.cs:246-252,343-346 | 20 次并发无「连接被拆」 | 1.0 |
| O4 | OBS 重启后自动恢复：Failed 状态低频探测 | ObsConnectionService.cs:430,465-469 | 关 OBS 3 分钟再开，30 秒内自动连上 | 0.5 |
| O5 | 日志分析预筛：字面量 Contains 后再跑正则 | ObsLogAnalyzer.cs:517-521 | 8MB 日志 ≤400ms，结果与旧版一致 | 1.5 |
| O6 | prefs 去抖 + 档案拆分：每次 SetItem 不再整份写盘 | LocalStore.cs:82-110 | 连点 50 次打点，prefs 写 ≤2 次 | 1.5 |
| O7 | FileLogger 常驻写 + 有界队列 + 20MB 滚动 | FileLogger.cs:23-26 | 10 万行内存增量 ≤5MB | 1.0 |
| O8 | 系统监控采样移出 UI 线程；磁盘 30 秒一次 | SystemMonitorService.cs:64,160-186 | UI 线程单次 ≤0.3ms | 1.0 |

小计：**9.5 人日**（可裁剪 O7/O8，但 O1–O5 必须做）。

### 6.3 UI / 功能中心 / 文案

| # | 优化 | 证据 | 验收 | 人日 |
|---|---|---|---|---|
| U1 | 删除「规划中/实验性/本地」状态渲染与内部指引；18 项非 stable 逐项处置 | FeatureHubPage.xaml:58、FeatureCatalog.cs:194-215 | UI 可达文案 grep 0 命中 | 2.0 |
| U2 | 功能中心 chip 可点击（40 项深层能力可直达）；11 模块入口与首页/侧栏同源 | FeatureHubPage.xaml.cs:199-216 | 清理后剩余 chip 全部可点（当前 89，移除未交付能力后约 88）且目标正确 | 1.5 |
| U3 | 手机页重构为接入中心（§5.1）；删除 Larix 主路径/浏览器直采/远程嘉宾/通知上屏区块 | MobileLinkPage.xaml 全文 | 摄像头首屏 ≤1.5 屏；主路径 3 步 | 4.0 |
| U4 | 清除死文案、硬编码中文、内部任务号；加「未引用文案键」检查 | §2.3、RemoteGuestService.cs:42、ChatCore.cs:181 | 新检查通过；英文界面无中文 | 1.5 |
| U5 | 无障碍：ButtonMinSize 真正生效；焦点环不位移；二维码有可访问名称 | Themes/Controls.xaml:270-273、MobileLinkPage.xaml:61,147,153 | 所有可点元素 ≥44；截图 diff 0 | 1.0 |

小计：**10.0 人日**。

### 6.4 工程 / 发布 / 文档

| # | 优化 | 证据 | 验收 | 人日 |
|---|---|---|---|---|
| E1 | CI 注入内置免费 AI 密钥；签名流程参数化（密码不进命令行） | ci.yml、build.ps1:164 | CI 产物含内置通道；全资产可签名 | 2.0 |
| E2 | 依赖/工具链钉版本；增量清单入库；Win7 包也跑自检 | ci.yml、build.ps1:273-405 | 干净构建可复现；Win7 37 项自检通过 | 1.5 |
| E3 | check_docs.py 进 CI + 英文 README + badge + 测试数校验；CODEBASE 补 119 个文件 | check_docs.py | PR 改坏数字必红 | 1.5 |
| E4 | 测试补齐：手机协议/会话/安全/上传/媒体服务 + 更新事务 + 日志滚动 | 测试工程 | 新增 ≥60 用例，全绿 | 4.0 |
| E5 | 仓库卫生：嵌套仓库、构建产物、PAKE 过大 | PRNOBS、build_out.txt | git status 干净；产物目录可控 | 0.5 |

小计：**9.5 人日**。

**6 节合计：45.5 人日**，加上 App 开发（§4）与测试/文档/联调，即 §9 的总估算。

---

## 7. 新增功能清单（V3.9.0 交付）

### 7.1 本版目标交付（F1–F5 为发布门槛，F6–F9 视进度）

| # | 功能 | 用户价值 | 验收 | 人日 |
|---|---|---|---|---|
| F1 | **Android App v1**：配对、摄像头、遥控、监看、提词、Tally、诊断 | 从 7 步到 2 步，摆脱第三方 App | §4.2 全部验收 | 20.0 |
| F2 | **PC 手机接入中心**：3 步向导 + 在线设备 + 实时状态 + 高级折叠 | 用户知道「现在到哪一步」 | 新用户 3 次点击内开始推流 | 4.0 |
| F3 | **协议 v1 + 设备身份 + 令牌续期 + TLS pinning** | 自动重连、长期可用、安全可交代 | 24h 监看不掉线；抓包无明文 token | 8.0 |
| F4 | **摄像头媒体链路修复**（M1–M6） | 全屏真全屏、停止真停止、状态真状态 | §6.1 验收 | 5.0 |
| F5 | **功能中心与 UI 洁净**（U1/U2/U4） | 界面只讲真话，能力可点达 | §8 验收 | 4.0 |
| F6 | **多机位（多台手机）**：PC 管理 1–4 路；手机端可切场景/显隐来源 | 多机位不再只能 PC 操作 | 4 路同时推流/停止无残留 | 6.0 |
| F7 | **提词器手机端全屏 + 硬件键翻页**（可选） | 主持人只看手机 | 播放/暂停/翻页 1 秒内同步 | 1.5 |
| F8 | **快传 2.0**：配额、7 天清理、一键清空、上传进度 | 不悄悄吃盘 | 30 天前文件自动清理 | 2.0 |
| F9 | **发布可信**（E1/E2/E3 + APK 签名/校验） | 安装包不被替换、更新可信 | 全资产哈希/签名可验证 | 4.0 |

> 注意：上表人日与 §6 有重叠（如 F3 与 M8、F4 与 M1–M6），排期按 §9 的去重总量执行，不重复累加。F1–F5 未全部完成则不发布；F6–F9 未完成时对应 UI 不出现、发布说明不写。

### 7.2 同版可选（只有核心提前完成才做；未完成不出现 UI）

- 设备「最近使用/重命名/角色」完整页。
- 一键开播前手机检查（复用 PC 的 checklist）。
- 上传断点续传。
- mDNS 自动发现、短码配对。
- WHIP 低延迟档（能力位控制，失败自动回 SRT）。

### 7.3 明确不进入 3.9.0 UI 的能力

| 能力 | 原因 | 后续 |
|---|---|---|
| iOS App | 无构建/审核条件 | 3.10 评估 |
| 浏览器直采摄像头 | 局域网 HTTP 非安全上下文 | 不计划（原生 App 已解决） |
| 远程嘉宾媒体链路（M10） | 媒体未启用，当前只到房间/权限 | 后端/TLS 方案确定后再评估 |
| 手机通知/剪贴板上屏（M11） | 现实现仅 ADB 读一次，未上屏 | 原生 App 分享入口，后续 |
| WHIP 低延迟 | 需实测 Opus→OBS 与包体 | 3.9.x |
| WHEP 监看、mDNS、短码、断点续传 | 非核心，避免半成品 | 3.9.x / 3.10 |
| AI 能力扩展 | 本版聚焦手机链路 | 后续 |

> 这些能力**只存在于本文档与后续计划**，不出现在功能中心、手机页、首页、帮助、发布说明的「已支持」列表里。

---

## 8. UI 洁净规则（硬性）

### 8.1 六条规则

1. **不展示未交付能力**：功能中心、导航、手机页、首页、帮助、发布说明里不得出现「规划中 / 实验性 / 开发中 / 敬请期待 / 未做好 / 先放着」。
2. **每个可见入口必须可完成**：按钮点击后要么完成任务，要么给出可操作的错误与下一步；不得 404、不得空页面、不得「仅展示」。
3. **能力位决定可见性**：App 与服务端用 capabilities 协商；不支持的入口不生成。发布前用脚本遍历所有可见控件，断言每个控件都有真实行为。
4. **状态标签只描述事实**：只允许「已连接/未连接/运行中/已安装」这类客观状态；不允许「实验性/规划中」这类开发阶段标签。
5. **新功能必须登记**：按 docs/FEATURE_MODULES.md 在 FeatureCatalog 登记模块/能力，路由必须存在、可点达；未登记不发布。
6. **内部文档不进产品**：不得在 UI 出现内部任务号（如 X1031Y3）、开发指引链接、批次号、内部代号。

### 8.2 现有违规项处置表

| # | 位置 | 处置 | 负责人 | 验收 |
|---|---|---|---|---|
| 1 | feature.status.planned/experimental/local + feature.hub.statusNote | 删除 UI 渲染与文案键；能力逐项验收 | UI | grep UI 可达文案 0 命中 |
| 2 | M04「手机麦克风」（planned） | 合并为「手机画面+声音」随摄像头交付；不单独宣传 | App/UI | 功能中心无 M04 独立能力 |
| 3 | M10 远程嘉宾（媒体未启用） | 隐藏区块、下架能力 | UI | 多机位 Tab 无嘉宾控件 |
| 4 | M11 通知/剪贴板上屏（未上屏） | 隐藏区块、下架能力 | UI | 手机页无通知区块 |
| 5 | 浏览器直采说明 | 整段删除 | UI | grep「浏览器直采/实验性」=0 |
| 6 | 18 项非 stable 能力 | 逐项实测：能用但表述不准→改成准确表述；不能用→下架 | 产品/QA | 每项有验收记录 |
| 7 | 6 位短码（无消费入口） | 不展示；后续做完整流程再加 | PC | 手机页无短码文本 |
| 8 | 死文案 mobile.multicam.pending 等 | 删除键值；加未引用键检查 | UI | 检查通过 |
| 9 | 服务层硬编码中文 | 改走 Strings.T | 桌面 | 英文界面无中文 |

### 8.3 验收方法

~~~powershell
# 1) UI 可达文案不含未完成措辞（中英）
Select-String -Path OBS_Helper.Wpf/Localization/StringTable*.cs, OBS_Helper.Wpf/Views/*.xaml -Pattern '规划中|实验性|开发中|敬请期待|未做好|先放在|批次|X1031Y3|coming soon|planned|experimental'

# 2) 功能中心能力可达（FeatureCatalogTests 已有，扩展为 chip 点击测试）
dotnet test OBS_Helper.Wpf.Tests --filter FeatureCatalogTests

# 3) 文档数字一致
python scripts/check_docs.py --strict-all

# 4) 截图回归（现有 OBS_SHOT=1 流程，覆盖 25 路由 × 2 皮肤）
~~~

- 截图自检必须包含手机接入中心、摄像头页、功能中心三页；人工对照「首屏是否只出现可执行内容」。
- 手机 App 端同样执行：遍历所有可见控件，断言每个控件都有真实行为；无网络时显示可操作错误而不是空页。

---

## 9. 里程碑与排期

### 9.1 假设

- 1 名全职开发（WPF + Android 都能写）+ 0.5 名测试/验收；设计由开发兼顾。
- 外部依赖只有 mediamtx（已固定版本）与 GitHub；不依赖 App Store 审核。
- 当前开发机未安装 Android SDK；Android 构建放 GitHub Actions（或在开发机安装 Android Studio/SDK 后本地构建），首次 CI 跑通是 M2 的退出条件之一。
- 时间按 12 周排；若只有 1 人，按里程碑顺延，不压缩验收。

### 9.2 里程碑

| 阶段 | 周 | 产出 | 退出条件 |
|---|---|---|---|
| M0 技术验证 | W1–W2 | SRT/RTMP/WHIP 延迟、CPU/温度、断线恢复数据表；TLS pinning 原型；协议 v1 草案冻结 | 三条链路至少 SRT/RTMP 通过；延迟/码率/降档参数定稿；风险清单确认 |
| M1 PC 协议与安全底座 | W2–W4 | /api/v1 端点、WS v1、TLS + pinning、设备身份/refresh、能力协商、集成测试 | 旧网页 v0 不回归；新协议单测/集成测试全绿；抓包无明文 token |
| M2 Android App MVP | W3–W8 | 配对/摄像头/遥控/监看/提词/Tally/诊断；前台服务；断线重连；中英 | 配对→出画 ≤10s；断线恢复 ≤5s；30 分钟稳定 |
| M3 PC 接入中心与媒体修复 | W4–W8 | 新页面、3 步向导、设备/状态、M1–M6 修复、上传 2.0 | 全屏/停止/状态验收；无残留进程；4 路多机位 |
| M4 UI 洁净与功能中心 | W7–W9 | 状态标签清理、chip 可点击、手机页删旧内容、文案/无障碍 | §8.3 四条检查全过；截图对照通过 |
| M5 联调、发布工程与文档 | W9–W11 | 真机矩阵、CI/签名/APK、README/发布说明/版本号、增量包 | 全量测试/自检/双 TFM 构建通过；发布清单签收 |
| M6 候选版与发布 | W12 | RC → 修复 → 正式 Release | 发布门槛 §10.5 全部满足 |

### 9.3 依赖关系

- M1 的协议冻结是 M2 的前置；M2 可在 M1 完成 80% 时并行做 UI。
- M4 的 UI 洁净可与 M2 并行，但「删除旧摄像头内容」必须在 M3 新页面可用后执行，避免用户无路可走。
- M5 的 APK 签名与 CI 必须在 M2 中期就开始（不要留到最后一周）。

### 9.4 估算汇总

| 工作包 | 人日 |
|---|---|
| Android App v1（含联调） | 20.0 |
| PC 协议/安全/接入中心 | 12.0 |
| 摄像头链路与 OBS 修复（M1–M10） | 16.5 |
| 桌面可靠性（O1–O8） | 9.5 |
| UI/文案/无障碍 | 10.0 |
| 工程/发布/测试/文档 | 13.5 |
| 缓冲（10%） | 6.5 |
| **合计** | **88.0** |

> 88 人日按 1 人约 17～18 周、按 1.5 人约 11～12 周。若范围必须压到 12 周内，优先砍 §7.2 可选项与 O7/O8、U5、E5，**不砍** F1/F2/F3/F4/F5 与安全项。发布前以实际范围重估一次。

---

## 10. 测试与验收

### 10.1 自动化

- 单元：协议编解码、令牌生命周期、设备身份、能力协商、摄像头会话状态机、二维码载荷、TLS pin 解析、错误码映射。
- 集成：本地回环 HTTPS 服务 + 测试证书，覆盖 pair → hello → camera session → WS command → revoke；过期 token 401、错误 pin 拒绝、并发上限 429/4029、坏 JSON 回 error 帧。
- 回归：现有 1912 项必须全绿；新增 ≥60 项；OBS_SELFTEST=1 37 项（含新增手机页路由）；Win7 兼容包也跑自检。
- 静态：UI 文案扫描（§8.3）、未引用文案键、硬编码 CJK、check_docs.py --strict-all。

### 10.2 真机矩阵

| 维度 | 覆盖 |
|---|---|
| Android 版本 | 8 / 10 / 12 / 14 / 16（至少 3 档） |
| 厂商 | Pixel/AOSP、小米、华为/荣耀、三星（至少 3 家） |
| 网络 | 同一 Wi-Fi 2.4G/5G、Wi-Fi 6、AP 隔离开启/关闭、手机热点、Wi-Fi↔5G 切换 |
| PC | Windows 10 / 11；双网卡/VPN；防火墙开/关 |
| 场景 | 首次配对、重复扫码、令牌过期、撤销设备、停/启链路、杀 sidecar、杀 App、锁屏 10 分钟 |
| 机型性能 | 中端机 1080p30 30 分钟；低端机 720p30 30 分钟 |

### 10.3 性能与稳定性目标

- 配对到出画 ≤10 秒；断线恢复 ≤5 秒；30 分钟无断流、无 OOM。
- SRT 端到端 300～900ms（以 M0 实测为准），OBS 内音画偏差 ≤80ms。
- 手机 CPU/温度/耗电按 §4.7；超限自动降档并提示。
- PC 端：手机在线时 CPU 增量 ≤3%；内存增量 ≤50MB。

### 10.4 安全验收

- App 控制面只走 HTTPS/WSS；错误证书被拒绝；二维码指纹不匹配时明确报错。
- 令牌：15 分钟过期、refresh 轮换、撤销立即生效、重放被幂等拒绝。
- 媒体：SRT 口令（若 mediamtx 1.21.3 支持，M0 核对键名）或至少仅私网 + 随机 key + 停止即踢；RTMP 回退同 key 策略。
- 仅私网来源；无公网监听；无 UPnP；防火墙规则可查。
- App 权限最小化；诊断信息不含 token/密钥/完整路径。
- 第三方许可：RootEncoder Apache-2.0、libsrt MPL-2.0、CameraX Apache-2.0；App「关于」页与 PC THIRD_PARTY_NOTICES.md 同步。

### 10.5 发布门槛（全部满足才发）

- [ ] F1–F5 全部验收；F6–F9 若未完成则对应 UI 不出现，且发布说明不写。
- [ ] §8.3 四条检查全过；截图人工复核无未完成内容。
- [ ] 全量单测 + 自检 + Win7 自检通过；双 TFM 构建无新增警告。
- [ ] 真机矩阵通过；性能/安全验收通过。
- [ ] 版本号三处一致（csproj / iss / README）；发布说明与资产清单一致。
- [ ] APK 有 SHA-256 与签名指纹；PC 安装包/便携包/增量包可安装可升级。
- [ ] 回退方案演练：APK 回滚一版、PC 回滚一版、协议 426 提示可读。

---

## 11. 发布与分发

### 11.1 版本与资产

- PC：3.9.0；安装包/便携包/Win7 包/增量包/知识库资产沿用现有命名。
- App：OBS_Helper_Mobile_3.9.0.apk（arm64-v8a）；可选 armeabi-v7a 分包。
- 资产清单新增：APK、APK SHA-256、签名证书指纹、App 开源许可清单。
- 发布说明写清「PC 3.9.0 ↔ App 3.9.0 ↔ 协议 v1」矩阵与最低兼容版本。

### 11.2 APK 构建与签名

- GitHub Actions 新增 Android job：JDK 17/21、Android SDK、Gradle；versionCode 由版本号推导。
- Keystore 走 CI secret；本地构建脚本与 CI 使用同一 Gradle 配置；产物输出 SHA-256。
- App 内「检查更新」首版只跳转 Release 页（不做静默安装）；PC 页面显示 APK 下载二维码与哈希前 8 位。

### 11.3 兼容矩阵

| PC | 协议 | App | 结果 |
|---|---|---|---|
| 3.7.3 | v0 | 无 App | 网页可用 |
| 3.9.0 | v1 | 3.9.0 | 全部功能 |
| 3.9.x | v1 | 3.9.0 | 兼容（新能力位忽略） |
| 3.9.0 | v1 | 低于 3.9.0 | 426，提示升级 App |
| 3.9.0 | v1 | 更高协议 | 按 min/max 判定，必要时提示升级 PC |

### 11.4 发布步骤（摘要）

~~~powershell
# 1) 验证
dotnet test OBS_Helper.Wpf.Tests -c Debug
dotnet build OBS_Helper.slnx -c Release
python scripts/check_docs.py --strict-all

# 2) 出包（PC）
.\build.ps1

# 3) 出包（Android，CI 或本地 Gradle）
#    gradlew :app:assembleRelease，签名 + SHA-256

# 4) 提交/打 tag/发布
git tag V3.9.0
gh release create V3.9.0 --notes-file RELEASE_NOTES_v3.9.0.md <PC 资产> <APK 资产> <SHA256SUMS.txt>
~~~

### 11.5 回退方案

- App 出问题：GitHub Release 保留上一版 APK，PC 页面提供「下载上一版」；协议 min 版本不提高，旧 App 继续可用。
- PC 出问题：沿用增量更新回退/完整安装包覆盖；新增「更新失败」提示与回滚。
- 协议不兼容：426 + 明确升级提示，不静默失败。

---

## 12. 风险与应对

| 风险 | 概率/影响 | 应对 |
|---|---|---|
| SRT 加密/延迟参数与 mediamtx 1.21.3 实际行为不符 | 中/中 | M0 实机核对配置键与行为；不把未验证数字写进文案 |
| TLS 自签 + pinning 在 Android 厂商 ROM 上异常 | 中/高 | M0 先做原型；失败则退回「仅私网 HTTP + 更短令牌 + 明确告知」，并把 App 发版推迟而不是带病发布 |
| App 相机/编码在低端机发热/掉帧 | 中/中 | 自动降档、温度提示、720p 默认；M0 数据定档 |
| 第三方库许可/包体 | 低/中 | RootEncoder Apache-2.0、libsrt MPL-2.0 合规；不开 WHIP 控制包体 |
| UI 洁净清理误删正常空态 | 中/低 | 按 §8.2 白名单区分「正常空态/待补项」；截图人工复核 |
| 旧网页端回归 | 低/高 | v0 接口冻结 + 集成测试；网页端只做兼容修复 |
| 单人排期不足 | 高/高 | 按 §9.4 裁剪可选项，不砍核心与安全；宁可晚发不塞占位 |
| App 分发被安全软件拦截 | 中/中 | 提供 SHA-256/签名指纹；文档说明来源；后续上 Play/F-Droid |
| 手机断网/AP 隔离导致无法连接 | 中/高 | 错误提示与自查步骤；PC 显示网卡/IP；文档给「同一 Wi-Fi、关闭 AP 隔离」指引（产品内不写未完成内容） |

---

## 13. 交付清单

- 源码：OBS_Helper.Mobile/（Android 工程）、OBS_Helper.Wpf/（PC 改造）、测试工程。
- 文档：本文、[V3.9.0_MOBILE_APP_TECH.md](V3.9.0_MOBILE_APP_TECH.md)、[V3.9.0_CODE_AUDIT.md](V3.9.0_CODE_AUDIT.md)、RELEASE_NOTES_v3.9.0.md、README 中英更新、docs/FEATURE_MODULES.md 模块清单更新。
- 构建：PC 双 TFM 安装包/便携包/增量包；Android APK + SHA-256 + 签名指纹。
- 合规：THIRD_PARTY_NOTICES.md、docs/OPEN_SOURCE_ATTRIBUTION.md 增补 Kotlin/CameraX/RootEncoder/libsrt。
- 验收记录：docs/V3.9.0_IMPLEMENTATION_STATUS.md（实测数据、截图、真机矩阵、发布签收）。

---

## 附录 A：本规划引用的关键源码位置

| 主题 | 文件 |
|---|---|
| 手机服务端 | OBS_Helper.Wpf/Services/Mobile/MobileLinkServer.cs |
| 配对/令牌/命令 | OBS_Helper.Wpf/Services/Mobile/MobileCore.cs |
| 摄像头/媒体服务 | OBS_Helper.Wpf/Services/Mobile/MobileServices.cs |
| 摄像头纯逻辑 | OBS_Helper.Wpf/Services/Mobile/PhoneCameraCore.cs |
| 鉴权服务 | OBS_Helper.Wpf/Services/Mobile/PhoneCameraAuthServer.cs |
| 手机页 | OBS_Helper.Wpf/Views/MobileLinkPage.xaml(.cs) |
| 功能中心 | OBS_Helper.Wpf/Views/FeatureHubPage.xaml(.cs)、Services/Shell/FeatureCatalog.cs |
| 局域网策略 | OBS_Helper.Wpf/Services/Security/LanPolicy.cs |
| OBS 连接 | OBS_Helper.Wpf/Services/Obs/ObsConnectionService.cs |
| 更新 | OBS_Helper.Wpf/Services/Update/UpdaterBootstrap.cs |

## 附录 B：相关文档

- [功能模块登记规则](FEATURE_MODULES.md)
- [架构文档](ARCHITECTURE.md)
- [代码清单](CODEBASE.md)
- [V3.7.1 手机摄像头发布说明](../RELEASE_NOTES_v3.7.1.md)
- [V3.7.3 发布说明](../RELEASE_NOTES_v3.7.3.md)
- [手机当摄像头：排障与一键媒体服务](x1031_v350/05_PHONE_CAMERA.md)
