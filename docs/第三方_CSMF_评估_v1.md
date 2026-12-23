# 第三方 APK 静态评估 · 车声梦工厂 CSMF v0.30.47（Android）

> 版本：v1.0（2026-12-23）· 归属：项目负责人（需求拆分 / 验收）
> 评估对象：<https://yanganwu.github.io/csmf-update/csmf.apk>（`com.csmf.soundlab`，车声梦工厂，v0.30.47 / versionCode 69）
> 基线：仓库 `18045282605/xiaota-music` 当前 `main`（`4f3631d`，`trae/agent-7d203ad6cbb9ad5b` 同点）
> 边界：**只做静态评估**。未安装到平板/车机、未运行 APK、未并入主线、未 push、未改 `db/`、未绕过签名/授权/试用风控；APK 仅解包在 `/tmp/csmf-eval/`，未入库。
> 关联：`docs/roadmap.md`（M4 调音工作台）、`db/todo/PND-AUDIO-067/068/070/071/035`、`db/unverified/CON-DSP-002`、`db/todo/PND-AUDIO-054`。

---

## 0. 结论先行

| 问题 | 结论 |
|---|---|
| 这是什么应用 | **车声梦工厂（CSMF，Car Sound Lab）**：车载声场测绘与调音参考工具（4–64 路逐喇叭扫频、频响/脉冲/瀑布/相位、延时/极性/PEQ/分频建议、DSP 预设对照、监听/内录 A/B、PNG/CSV/JSON 报告）。**不是音乐播放器，也不是外部音源**。 |
| 是否开源 / 许可证 | **闭源 / 来源不明**。作者 `yanganwu` 名下只有 `csmf-update`（更新分发）、`csmf-website`（宣传站/手册）、`1` 三个仓库；**无源码仓库、无 LICENSE/COPYING、无 Release**。未发现 GPL/AGPL 证据，但也**没有任何 MIT/Apache/BSD 等授权**，默认保留全部版权。 |
| 能否搬代码 | **不能搬代码**。JS/DEX/HTML/算法/预设解析器/图标/文案/手册全部不可复制、不可改写后引入主线；APK 内 `assets/app.js`、`dsp.js` 还是**明文未混淆**，误拷风险高。 |
| 能否参考行为或协议 | **只能参考公开行为/产品流程**：车机离线 WAV 测试轨、逐通道扫频与弱信号判废、校准 CSV、延时/极性/PEQ/分频建议、预设对照、报告与 A/B。所谓“协议”只有它对第三方 DSP 预设（`.acme` / A6812）的**逆向只读解析**，非官方协议，不可依赖、不可移植。 |
| 能否当外部音源 | **不能**。全包没有流媒体、音乐库、播放队列、MediaSession 或任何第三方音乐源接口；只有测量用扫频/粉噪/正弦发声与麦克风录音。 |
| 接入建议 | **不并入主线、不做依赖/音源/协议/代码复用**。仅作为公开行为参考（优先级低于已有 CarTune 参考 `CON-DSP-002`）；平板侧可作为**独立安装的外部测量工具候选**（合法购买、自担闭源与联网风险），不进车机发布包、不随 AURORA-06 分发。 |
| 风险等级 | **代码/素材复用：禁止（高风险）**；作为独立工具共存：**中高风险**（闭源、远端脚本自动更新、设备标识上报、高权限、竖屏 WebView 且无 Service）。 |

**一句话**：CSMF 是一个闭源付费的手机/PC 声学测量工具，和 AURORA-06 的音乐播放/3DA 12ch/原厂 SDK 链路没有交集；它的价值只在“调音工作台的公开交互与测量流程参考”，**不能搬代码**，也不能当音源或协议接入。

---

## 1. 评估对象与静态取证

### 1.1 下载与一致性

| 项 | 实测值 |
|---|---|
| 来源 URL | `https://yanganwu.github.io/csmf-update/csmf.apk` |
| 仓库原始文件 | `https://raw.githubusercontent.com/yanganwu/csmf-update/main/csmf.apk`（与 Pages 同 sha256） |
| 字节数 | **296,164 B** |
| sha256 | `8c8b6be32ffc5e6c018a51e815f63bd315a72db6716a226405aeb04097de86c4` |
| ZIP 解包后总大小 / 条目数 | 641,089 B / 17 个文件（无 `lib/`、无 native 库、含 3 个 v1 签名文件） |
| 包内时间戳 | 主体 2026-12-21 07:02–07:08（assets/Manifest/SF）；`classes.dex` 2026-12-06；图标/资源 2026-12-08 |
| 更新渠道最新版本 | `version.js`：`0.30.47`，日期 `2026-12-21`（与包内 `APP_VER`、Manifest 一致） |

### 1.2 方法与环境

- 本沙箱**无 `java` / `aapt` / `aapt2` / `apkanalyzer` / `apksigner`**；使用 Python `pyaxmlparser` 解析二进制 Manifest，`openssl` 校验 v1 CMS 签名与证书，Python + `cryptography` 独立校验 v2/v3 签名块与内容摘要，`androguard` 列出 DEX 类/方法并抽看关键方法字节码，手工检索 `assets/app.js` / `dsp.js` / `index.html`。
- GitHub 公开页以网页/Atom/raw 抓取（未登录 API 返回 403）；仅访问公开内容。
- 限制：**未安装、未运行、未动态抓包、未在平板/车机验证**；未做完整 JS 逐行审计与全量 DEX 反编译；v2/v3 已做签名与内容摘要校验，但未用 Google `apksigner` 交叉复核。

### 1.3 包内结构（关键文件）

| 路径 | 大小 (B) | sha256 | 说明 |
|---|---:|---|---|
| `AndroidManifest.xml` | 3,356 | `8d10928a…f993652` | 二进制 Manifest |
| `classes.dex` | 41,800 | `6f831c34fb6e3512e5f87d3733fda17a85c8254194ad7f2707af880641459918` | 仅 `MainActivity` / `NativeAudio` / `HostBridge` 及少量内部类 |
| `assets/index.html` | 34,484 | `5175d8814afc8f02387fd9687220f888e7ecd0fb204671fc0c1072126cf5dd41` | 单页 UI（内联样式，无 CSP meta） |
| `assets/app.js` | 441,793 | `d1246287e08e23381d01bc921941167264c0a7f2143f2e09ea649fde58660dfa` | 明文应用层：工程/测量/曲线/建议/监听/内录/报告/VIP/更新 |
| `assets/dsp.js` | 22,364 | `c5675af9a0c663b90e3fb91f6b3277b8d8d9f6135cf22dc98e46fa193ac499fb` | 明文测量内核：FFT、对数扫频、反滤波、IR、频响/相位/群延时/瀑布、建议 |
| `resources.arsc` | 1,732 | `e4473aaf…dd1937` | 仅应用名/主题/图标引用 |
| `META-INF/CSMF.SF` / `.RSA` / `MANIFEST.MF` | 1,555 / 1,352 / 1,428 | 见 §9 | v1 签名（SF 标注 `X-Android-APK-Signed: 2, 3`） |
| 8 个 `res/mipmap-*/ic_launcher*.png` | 5,128–20,501 | 见包内 | 启动图标 |
| `lib/`（native 库） | — | — | **不存在** |

> 架构事实：Java 层只是 WebView 壳 + `AndroidHost` JS 桥 + `NativeAudio` 录音/发声线程；业务 UI、DSP 分析和授权逻辑都在明文字 JS 里。这解释了为何 APK 只有 296 KB，也意味着**一旦决定不外泄，必须杜绝从包内拷贝 JS 片段**。

---

## 2. 包信息与签名

### 2.1 包标识

| 项 | 值 |
|---|---|
| 包名 | `com.csmf.soundlab` |
| 应用名 | 车声梦工厂 |
| versionName / versionCode | `0.30.47` / `69` |
| minSdk / targetSdk / compileSdk | **24 / 34 / 35** |
| application 属性 | **未设置 `debuggable`**（默认 false）、`allowBackup=false`、`hardwareAccelerated=true`；未显式声明 `usesCleartextTraffic`（target 34 默认禁明文） |
| 入口组件 | 仅 `com.csmf.soundlab.MainActivity`（`exported=true`，LAUNCHER；`screenOrientation=1` **竖屏锁定**；`configChanges=0x1fa0`；`windowSoftInputMode=0x10`） |
| Service / Receiver / Provider | **无** |
| native 库 | **无**（无 `lib/*.so`，未发现 3DA / 原厂 SDK / ffmpeg 等 native 痕迹） |

包层面可运行于 Android 12 / API 31（minSdk 24 ≤ 31），但 `uses-feature android.hardware.microphone required="true"` 可能构成车机/平板安装门（见 §3），且竖屏锁定不适合 2560×1440 车机横屏。

### 2.2 签名与证书

| 项 | 值 |
|---|---|
| 方案 | **v1 + v2 + v3**（APK Signing Block 含 `0x7109871a`、`0xf05368c0` 与 verity padding `0x42726577`；无 v3.1/v4） |
| v1 校验 | `openssl cms -verify` 通过；`MANIFEST.MF` 全部条目 SHA-256 摘要逐一核对一致 |
| v2 / v3 校验 | 算法 `0x0103`（RSA PKCS#1 v1.5 + SHA-256）；v2/v3 签名值验证通过，APK 内容摘要（`7289dd96…3373a27`）一致；v3 `minSdk=24`、`maxSdk=2147483647` |
| 证书主体 / 颁发者 | `C=CN, ST=Zhejiang, L=Ningbo, O=CSMF, OU=SoundLab, CN=CSMF`（自签，subject=issuer） |
| 是否 debug 证书 | **否**。不是 `CN=Android Debug`；是自定义自签证书（O=CSMF） |
| 证书序列号 | `A3:8A:C0:70:FC:F8:D2:8E` |
| 有效期 | notBefore `2026-11-23 16:33:25 UTC`；notAfter `2054-04-10 16:33:25 UTC`（约 27.4 年，长有效期） |
| 密钥 | RSA-2048，`sha256WithRSAEncryption`；1 个签名者 |
| 证书 SHA-256 | `FB:7D:23:16:E0:BD:D3:0B:81:29:B4:24:F9:10:C2:CD:42:FA:E0:C6:68:72:00:ED:65:0C:87:09:EE:94:1A:8B` |
| 证书 SHA-1 | `47:08:93:29:24:05:0C:E7:26:77:B7:25:E6:2F:F2:9C:FF:4A:AA:CC` |
| 公钥 SHA-256 | `0bbb696cb5ec41a6f66a54f01de264b2760ab7a920b805a80b6fc7eed5303fe2` |
| 附注 | DEX 内 R8/D8 元数据为 `"compilation-mode":"debug"`（构建模式痕迹），但 Manifest 不可调试、证书也不是 Android debug 证书；按“非 debug 签名、debug 构建模式”记录。 |

---

## 3. 权限、组件与行为面

### 3.1 权限（Manifest 全量）

| 权限 | 级别/用途观察 | 风险/备注 |
|---|---|---|
| `android.permission.INTERNET` | 更新检查、VIP/试用云端核验 | 必需；全部 URL 为 HTTPS |
| `android.permission.RECORD_AUDIO` | 声学测量、实时监听、内录；启动 `MainActivity.onCreate` 即请求 | **危险权限**；`uses-feature microphone required=true` |
| `android.permission.VIBRATE` | 交互反馈 | 普通 |
| `android.permission.WRITE_EXTERNAL_STORAGE`（`maxSdkVersion=28`） | Android 9 及以下写 `Download/车声梦工厂` | API 29+ 走 MediaStore，31 上不授予 |
| `android.permission.REQUEST_INSTALL_PACKAGES` | 安装更新包 | **特殊权限**；但本版 `HostBridge` 未发现 `installApk` 方法（见 §3.3），属过度声明/残留 |
| `<uses-feature android.hardware.microphone required="true">` | 安装期硬件过滤 | **车机若未声明麦克风 feature 会装不上**；平板一般满足 |

### 3.2 组件与运行形态

- 单 `Activity`（`MainActivity`）+ 单 `WebView`；`NativeAudio` 继承/包装 `View`，用 `Thread` 做录音/发声，**无 Service、无 MediaSession、无通知、无后台播放**。
- `NativeAudio` 方法面（DEX 类/方法）：`startSession/runSession`、`startTone/runTone`、`startNoise/runNoise`、`startMonitor/runMonitor`、`startCapture/runCapture`、`pickInput/pickOutput`、`isUsbInput`、`lockAwayFromCarMic`、`onlyBluetoothOut`、`describeOut`、`genSweep`、`saveCapWav` 等；使用 `AudioRecord` / `AudioTrack` / `AudioDeviceInfo`。
- 输出路由识别：`carunit`（车机互联）、`usb`、`aux`、`a2dp`、`speaker`，并在结果上标风险（蓝牙有损、车机内部处理仅供参考、手机扬声器仅自检）；录音侧明确“锁 MIC 源，屏蔽车机蓝牙麦/AEC”。
- **无 3DA 12ch、无 16ch 母线、无原厂 SDK、无 DSP 读写**：全包未见相关类名/字符串/native 库；官方文案亦明确“只测声场，不读取、不写入任何 DSP”。

### 3.3 WebView 与 `AndroidHost` 桥

`MainActivity.onCreate` 实测配置：

- `setJavaScriptEnabled(true)`、`setDomStorageEnabled(true)`、`setDatabaseEnabled(true)`、`setAllowFileAccess(false)`、`setMediaPlaybackRequiresUserGesture(false)`、`setCacheMode(2)`。
- `addJavascriptInterface(HostBridge, "AndroidHost")`；加载 `https://appassets.local/index.html`，`shouldInterceptRequest` 从 `assets/` 返回 HTML/JS/CSS，并暴露 `/__rec`、`/__cap`、`/__caplive` 原始 PCM 字节流。
- `HostBridge` 方法：`deviceId`、`httpPost`、`httpPostAsync`、`netTake`、`prefGet`、`prefSet`、`saveBase64`、`saveText`、`saveCapWav`、`startNative`、`nativeStatus`、`nativeAbort`、`startCapture/startCaptureDev`、`startMonitor/startMonitorDev`、`startTone/startNoise`、`toneStatus`、`monitorRead`、`inputList`、`callPhone`、`exit`。
- **关键观察**：
  1. `httpPost(url, body)` 对 URL **无白名单**，可向任意 URL 发 JSON POST（8 s 超时），返回 `{ok,status,body}` 或 `{ok:false,err}`。
  2. `deviceId()` = `SHA-256( SERIAL + "|" + android_id + "|" + MODEL + "|" + BRAND + "|com.csmf.soundlab")` 取前 8 字节转 16 位大写十六进制（Android 10+ `SERIAL` 通常不可读，仍有 `android_id` + 机型/品牌）。
  3. `writeFile`：API 29+ 写 `MediaStore.Downloads` 的 `Download/车声梦工厂`；旧系统写公共下载目录。
  4. JS 里更新逻辑调用 `AndroidHost.installApk(...)` 与 `AndroidHost.openUrl(...)`，但 **本版 DEX 的 `HostBridge` 中不存在这两个方法**（`classes.dex` 也搜不到 `installApk`/`openUrl` 字符串）。按静态代码推断：应用内更新下载会走 catch 提示“安装包写入失败，请手动下载”，随后回退为浏览器/下载器下载（`openScheme` 仅允许 http/https 外部浏览器打开）；未运行验证。
  5. `assets/index.html` **未设置 CSP**；`app.js` 在启动 4.5 s 后把 `https://yanganwu.github.io/csmf-update/version.js` 作为 `<script>` 注入页面上下文执行。若该 GitHub Pages/仓库被篡改，远端 JS 可调用 `AndroidHost` 桥（含无白名单 `httpPost`、读取设备标识、写下载目录、读录音等）。这是本包最需要关注的供应链风险。

---

## 4. URL / 域名与更新、授权、音源字符串

### 4.1 全量外联 URL / 域名（JS + DEX + 官网）

| 位置 | 值 | 用途 |
|---|---|---|
| `app.js` | `https://appassets.local/index.html`（及 `/__rec`、`/__cap`、`/__caplive`） | WebView 本地虚拟源，拦截后读 APK assets/PCM，不是真实外网 |
| `app.js` | `https://yanganwu.github.io/csmf-update/version.js` | 更新清单（动态 `<script>` 加载，含版本/更新说明/`apk` URL） |
| `app.js` | `https://yanganwu.github.io/csmf-update/csmf.apk` | 更新包下载；官网“下载安卓版”同链接 |
| `app.js` | `https://cloud1-d2g8m4cb31ffb70d4.service.tcloudbase.com/csmfVerify` | 试用/授权云端核验（腾讯云开发 CloudBase） |
| 官网/手册 | `csmf-website.csmf.workers.dev` | 官方宣传站（Cloudflare Workers）；另链 `csmf-setup.exe` |
| 界面文案 | 客服电话 `19185301556` | 购买/解绑/客服 |

未发现其他外网域名、统计 SDK、广告 SDK、推送 SDK、WebSocket 或明文 HTTP 请求（`openScheme` 允许打开 http/https 外链，但 app 内业务 URL 均为 https）。

### 4.2 更新与授权链路（静态观察，未触发风控绕过）

- **更新**：安装后 4.5 s 自动拉 `version.js`；比较 `apkVer` 与 `APP_VER=0.30.47`；有新版则弹窗，可下载或复制链接。`version.js` 当前最新即 0.30.47（2026-12-21），与 APK 一致。`csmf-update` 仓库无 Release，`csmf.apk` 直接放 `main` 由 GitHub Pages 分发。
- **试用**：30 分钟；本地保存 `trial_end` + 见过最大时间戳，防回拨时钟；启动时向 `csmfVerify` 上报 `{"reg_code":"TRIAL-CSMF","device_id":…}` 取云端试用剩余，卸载重装不刷新试用。
- **授权**：永久买断 ¥99（月卡通道代码存在但 `VIP_MONTH_ON=false` 关闭）；“一机一码”，无账号注册，激活时上报 `{"reg_code":<注册码>,"device_id":…}`；另有 `LOOKUP-CSMF` 按设备找回绑定；已激活本地缓存并按周期复核；更换设备需客服解绑。
- **隐私观察**：`device_id` 由设备标识哈希构成并发送至 CloudBase；未在 APK/官网发现独立隐私政策或数据处理说明；客服电话/公众号/粉丝群为购买渠道。**本评估未尝试绕过试用/授权，也不提供任何绕过方法。**

### 4.3 “音源相关字符串”专项核查

**结论：CSMF 没有任何音乐音源/流媒体/播放器能力，不能当外部音源。**

- 全网/全 JS/全 DEX 未检索到网易云、QQ 音乐、酷狗、酷我、咪咕、哔哩哔哩、Spotify 等音源名、API 域名或播放地址；也没有播放队列、歌单、MediaSession、ExoPlayer/MediaPlayer、在线搜索/解析。
- `app.js` 中“音乐”仅 2 处，均在实时监听提示/注释（“边说话、边放音乐都行”）；“音源”仅 1 处，指“**录音源固定 MIC**（不带 AEC/降噪/AGC）”，不是音乐来源。
- 实际音频相关字符串/能力：
  - 测量声：对数扫频（默认 20–20000 Hz、2 s、-12 dBFS、间隔 1 s，可选 1/2/3/5 s）、正弦/白噪/粉噪、8 s 扫频轨 / 30 s 粉噪轨（供“车机离线”模式导出 WAV）。
  - 采集/内录：`AudioRecord`/`AudioTrack`、`CSMF-Audio`、`csmf-measure`/`csmf-tone`/`csmf-noise`/`csmf-monitor`/`csmf-capture`、PCM/WAV、48 kHz、`USB`/`A2DP`/`AUX`/`speaker`/`carunit`。
  - 数据格式：WAV 导入/导出、校准 CSV（频率, 偏差 dB）、报告 PNG / CSV / JSON（工程备份）、DSP 预设只读对照（`.acme`、A6812、CSV/TSV/TXT/JSON）。

---

## 5. 应用定位与 GitHub 来源核查

### 5.1 官方公开定位（宣传站 / 手册 / 包内文案）

- 名称：车声梦工厂（CSMF · Car Sound Lab）；定位：**车载声场测绘与调音参考工具**。
- 收费：30 分钟完整试用；永久买断 **¥99**，一机一码、不绑账号；覆盖安装保留数据与授权；Android 7.0+ / Windows 10/11。
- 能力主张：4–64 路工程配置（逻辑通道），逐喇叭扫频测量；频响、脉冲、瀑布、相位四张图；相对延时、极性、PEQ、分频 -6 dB 建议；DSP 预设对照（`.acme` / A6812 / CSV 等）；实时监听、内录 A/B；PNG 报告 + CSV/JSON。
- 明确边界：**只测不写**，不连接/读取/写入任何 DSP，参数由用户手抄进原厂软件；内置麦仅参考级，正式调音需外接校准麦（UMIK-1/UMM-6 等）并导校准文件；**手机只送一路立体声**，测单喇叭需其他通道静音/拔线或使用“车机离线”（车机放 WAV、手机只录）；“测量结果是调音参考，不是仪器证书”。

### 5.2 GitHub / Pages / 更新渠道

| 仓库 | 内容 | 许可证 | 结论 |
|---|---|---|---|
| `yanganwu/csmf-update` | 88 次提交，分支仅 `main`；根目录 `README.md`（仅 `# csmf-update`）、`csmf.apk`、`csmf-setup.exe`、`index.html`、`version.js`；GitHub Releases 为空；Pages 发布更新站 | **无 LICENSE（404）** | 纯更新分发仓库，**无源码** |
| `yanganwu/csmf-website` | 官方宣传单页 `index.html`、`manual.html`（16 页手册）、`README.md`、`wrangler.toml`、`media/`（演示视频/PDF） | **无 LICENSE / COPYING（404）** | 宣传站，**无源码** |
| `yanganwu/1` | 空仓库（无公开文件，README 404） | 无 | 非源码 |
| 账号 `yanganwu` | 显示名“神秘人”；仅上述 3 个公开仓库；无源码仓库；提交记录集中在 2026-12 的 0.30.4x 发版 | — | 个人/化名维护，无公开公司主体或法律实体可核 |

**判定：闭源 / 来源不明。** 签名证书自签 `O=CSMF`，公开渠道只有 GitHub 化名账号与客服电话；没有源码仓库、没有许可证、没有第三方开源声明；不能确认其代码来源、第三方组件许可或长期维护主体。

---

## 6. 按 AURORA-06 项目边界的裁决

| 用途 | 裁决 | 依据 |
|---|---|---|
| 可复用代码（MIT/Apache/BSD 等） | **无，0 项** | 无任何开源许可；默认版权保留；JS 明文但不可拷 |
| 复制/改写 JS、DEX、算法实现 | **不可用 · 不能搬代码** | 闭源商业软件；`app.js`/`dsp.js` 明文更易误用；算法实现表达仍受版权保护 |
| 复制图标/UI/文案/手册/报告模板 | **不可用** | 素材与文案版权/商标风险 |
| 移植 `.acme` / A6812 预设解析 | **不可用** | 对第三方 DSP 私有格式的逆向解析，既无授权也非官方协议；且超出 `PND-AUDIO-071` 导出边界 |
| 参考公开行为/产品流程 | **可以（仅 clean-room 重写）** | 仅参考公开文档/界面观察到的流程与字段概念；实现须按公开标准/论文与项目契约重写 |
| 当外部音源 / 内容源 | **不可用（不是音源）** | 无任何音乐源、流媒体、播放队列、MediaSession |
| 当运行时协议/插件/数据对接 | **不可用** | 不读写 DSP，无外部 API/协议；仅手工导出 CSV/JSON/PNG/WAV |
| 当车机主应用/随包分发 | **不可用** | 闭源付费、竖屏锁定、`microphone required`、WebView、无 3DA/原厂能力、自动更新外联 |
| 作为平板独立共存应用 | **可选（有条件）** | 独立包名 `com.csmf.soundlab`、无共享 UID；需合法购买、独立安装、不随 AURORA-06 分发 |
| 作为 AURORA-06 调音工作台的参考 | **有限参考，优先级低** | 已有更完整的 CarTune 参考 `CON-DSP-002`；CSMF 只补充少量产品化细节 |

### 6.1 可参考的公开行为（不涉代码）

1. **车机离线测试轨**：导出 8 s 扫频 / 30 s 粉噪 WAV 给车机播放，手机只录并自动分段——与 `PND-AUDIO-067/068` 的测量闭环思路一致，但需按我们的 48 kHz 单源、链路延时扣除、房间/座位基线重新设计。
2. **测量有效性门禁的产品化表达**：弱信号通道显示“—”而非假延时、超过 50 ms 的异常延时判废、重复测量取平均、输出链路类型与精度风险标注（A2DP 有损/车机互联仅供参考/手机扬声器仅自检）、信号质量分——可对照 `PND-AUDIO-067/068` 检查我们是否把“provisional/invalid”表达清楚；**具体阈值不照抄**。
3. **校准 CSV 与 provenance**：`频率, 偏差 dB` 校准文件 + 来源记录；与 `PND-AUDIO-067` 的 `.cal/.txt/.frd` + sha256/provenance 方向一致。
4. **建议页定位**：明确“给参考起点/方向，不替代听感与复测”，延时/极性/PEQ/分频逐项列出并可复制/导出——与 `PND-AUDIO-070` 向导和守卫提示可互相校验措辞。
5. **DSP 预设对照（只读）**：预设相对延时 vs 实测相对延时，逐通道差值；我们只应保留 `TuningPreset` JSON / 3DA16 主线，**不引入 `.acme`/A6812 等第三方私有格式**（`PND-AUDIO-071`）。
6. **A/B 内录与报告**：调前/调后同位置同音量对比、PNG 长图 + CSV 留档——可参考其信息结构，但视觉/模板/文案全部自研（横屏 2560×1440、非海报化）。

### 6.2 与现有待办的对应

- `PND-AUDIO-067`（测量门禁 + 48k 单源 + 校准 provenance）：CSMF 的公开做法可作产品化对照，不新增代码来源。
- `PND-AUDIO-068`（延时/极性/相位闭环）：扫频→IR→相位/群延时→首峰极性思路与行业通用方法一致；必须 clean-room 依公开标准/论文实现并扣 3DA/原厂链路延时。
- `PND-AUDIO-070`（调音台视图与向导）：可参考“建工程→测量→曲线→建议→复测→报告”的向导节奏；不复刻其竖屏移动端 UI。
- `PND-AUDIO-071`（导出互操作边界）：明确**不**引入 CSMF 的 `.acme`/A6812 解析与 JSON 工程格式；主线仍只出 `TuningPreset` JSON + 3DA16 校验。
- `PND-AUDIO-054`（集成职责边界）：CSMF 本身“不读写 DSP”与我们的单写者边界不冲突，但它不能替代原厂 SDK pin/restore 或 3DA 验证。
- `CON-DSP-002`（CarTune 参考）：CarTune 已提供更完整的测量/校准/护栏/架构参考；CSMF 的新增信息量有限，**不建议单独立项**。

---

## 7. 接入建议

1. **主线（引擎线 / UI 线 / DSP 线 / 原厂集成 / QA）**：**不引入、不依赖、不复制、不随包分发**；不把 CSMF 的 JS/DEX/图标/文案/预设解析器写入仓库（包括“参考后改写”）。
2. **文档与知识库**：本报告仅作外部评估记录；若要登记外部工具，应由有写权的人另行记入 `db/resources/`（本次按要求未改 `db/`）。
3. **测量调音线**：如确需独立交叉验证，可在**平板**上合法购买并独立安装 CSMF，用外接校准麦 + 车机离线模式做旁证；不得用它替代现有校准麦基线（`PND-AUDIO-035`）或实车验收，且它只能测单路/立体声链路，**不能验证 3DA 12ch 直出、16ch 母线、原厂 SDK 叠加**。
4. **车机发布**：不安装、不预置、不引导用户安装到阿维塔 06 车机；其竖屏、`microphone required`、`REQUEST_INSTALL_PACKAGES`、自动更新外联均不符合车机发布基线。
5. **跟进**：不建议为 CSMF 单开开发任务；若未来调音工作台需要“测量向导/门禁/报告”细节，以 `PND-AUDIO-067/068/070` 与 `CON-DSP-002` 为主输入，CSMF 仅作为公开行为旁证。

---

## 8. 风险与验证缺口

### 8.1 风险清单

| 风险 | 说明 | 处置 |
|---|---|---|
| 许可/版权（高） | 闭源商业软件，无 LICENSE；JS 明文，复制成本低、侵权风险高 | **不能搬代码**；评审时检查命名/结构/字符串/资源是否“像抄” |
| 供应链/更新（高） | 启动后远端加载 `version.js` 并在 WebView 执行；无 CSP；`AndroidHost` 桥暴露无白名单 `httpPost`、设备标识、写下载目录、录音；更新包来自同一 GitHub 账号/Pages | 不作为依赖；不随包分发；若独立使用，关闭自动更新/限制联网需用户自担且不得绕过授权 |
| 隐私/联网（中高） | 启动即请求 `RECORD_AUDIO`；设备标识哈希（android_id+机型/品牌，旧系统含 SERIAL）发往腾讯云 CloudBase；未发现隐私政策 | 不在项目设备上常态使用；不采集/转存其设备码；不绕过授权 |
| 权限/安装（中） | `REQUEST_INSTALL_PACKAGES` 过度声明；`microphone required=true` 可能导致车机装不上；竖屏锁定 | 不进车机；平板使用前核对权限与安装来源 |
| 兼容/性能（中） | WebView 依赖车机系统 WebView 版本；无 Service、无后台；无 native；未在 API 31 车机/平板实跑 | 不作为运行时组件；需实机验证才可评估可用性 |
| 测量口径（中） | 内置麦仅参考级；单路立体声；需手动 solo/拔线；20–60 Hz 弱；非仪器证书；无 3DA/12ch/原厂 SDK | 只作辅助旁证；AURORA-06 验收仍以校准麦 + 引擎自检/回采为准 |
| 第三方格式（中） | `.acme`/A6812 为逆向的第三方 DSP 预设格式，非官方协议 | 不移植、不依赖；导出保持 `TuningPreset` / 3DA16 边界 |
| 商业授权（低中） | ¥99 一机一码；换机需解绑；覆盖安装保授权 | 如采购走正规渠道；不共享注册码、不绕过试用 |

### 8.2 验证缺口（本报告未覆盖）

1. **未安装/未运行**：未在平板或车机验证启动、权限弹窗、WebView 兼容、录音/发声路由、竖屏显示、更新与授权弹窗。
2. **未动态抓包**：URL、请求体、更新与授权行为来自静态 JS/DEX 阅读；未验证实际网络请求、TLS、服务器响应与是否存在其他隐藏请求。
3. **未全量审计**：`app.js` 441 KB 仅做关键词/结构/关键函数检查；DEX 仅列类/方法并抽看关键方法字节码，未逐行反编译全部 `NativeAudio` 算法与路由细节。
4. **未用 Google 官方工具复核**：沙箱无 `aapt2`/`apkanalyzer`/`apksigner`；已用 `pyaxmlparser` + `openssl` + 自写 v2/v3 校验，但未与 `apksigner verify` 输出逐项对照。
5. **未做法律/主体核查**：仅确认 GitHub 无源码、无 LICENSE；无法排除私有源码或未公开授权；未核验“CSMF”法律主体、商标与隐私合规。
6. **未验证 AURORA-06 联动**：未测试用 AURORA-06 播放 8 s 扫频 WAV 经 3DA 12ch/2ch 输出、CSMF 手机录音的可行性；未验证车机 `android.hardware.microphone` feature 与系统 WebView 版本。
7. **版本时效**：结论仅对应 2026-12-23 拉取的 v0.30.47（sha256 见 §1）；后续版本可能改变桥接方法、权限与更新行为。

---

## 9. 证据与复现记录（APK 不入库）

- 下载/解包目录：`/tmp/csmf-eval/`（APK、解包文件、证书 PEM；**未写入仓库**）。
- 关键哈希：
  - APK：296,164 B · `8c8b6be32ffc5e6c018a51e815f63bd315a72db6716a226405aeb04097de86c4`
  - `assets/app.js`：`d1246287e08e23381d01bc921941167264c0a7f2143f2e09ea649fde58660dfa`
  - `assets/dsp.js`：`c5675af9a0c663b90e3fb91f6b3277b8d8d9f6135cf22dc98e46fa193ac499fb`
  - `assets/index.html`：`5175d8814afc8f02387fd9687220f888e7ecd0fb204671fc0c1072126cf5dd41`
  - `classes.dex`：`6f831c34fb6e3512e5f87d3733fda17a85c8254194ad7f2707af880641459918`
- 证书：subject/issuer `C=CN, ST=Zhejiang, L=Ningbo, O=CSMF, OU=SoundLab, CN=CSMF`；序列号 `A38AC070FCF8D28E`；SHA-256 `FB:7D:23:16:E0:BD:D3:0B:81:29:B4:24:F9:10:C2:CD:42:FA:E0:C6:68:72:00:ED:65:0C:87:09:EE:94:1A:8B`。
- 签名自检：v1 `openssl cms -verify` = `CMS Verification successful`；v2/v3 `sig_ok=True`、`digest_ok=True`、`cert==pub=True`。
- 复现命令要点：`curl -fsSL -o csmf.apk <URL>` → `sha256sum`；`unzip -l`；`pyaxmlparser.APK` 读 Manifest；`openssl pkcs7/x509/cms` 读证书与 v1；Python 解析 APK Signing Block + `cryptography` 验 v2/v3；`androguard` 读 DEX 类/方法/字节码；JS 用正则检索 URL/桥接/授权/更新/音源关键词。**全程未安装、未运行 APK，未修改 APK，未绕过签名/授权/风控。**

---

## 10. 版本记录

| 版本 | 日期 | 说明 |
|---|---|---|
| v1.0 | 2026-12-23 | 首版：v0.30.47 静态评估；包信息/签名/权限/组件/域名与更新授权链路、GitHub 来源核查（闭源无源码无许可证）、AURORA-06 边界裁决（不能搬代码，仅行为参考/可选外部工具）、风险与验证缺口 |
