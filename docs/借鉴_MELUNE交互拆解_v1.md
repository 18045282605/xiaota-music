# MELUNE 交互与听感借鉴 · AURORA-06 需求拆解 v1.0

> 版本：v1.0（2026-12-20）· 归属：项目负责人（需求拆分 / 验收）
> 参考对象：弥音 MELUNE（GPL-3.0），官网 <https://melune.eu.cc>，仓库 <https://github.com/xhd2005/puretone>
> 输入边界：**仅使用官网公开文案、公开版本说明与用户提供的演示描述**；未 clone、未阅读源码、未下载/解包 APK、未使用其素材、字体、图标、模板。
> 适用：AURORA-06 车机音乐播放器，Kotlin 2.0.21 + Compose + Media3，2560×1440 横屏，Android 12 / API 31，无 root。
> 关联：`docs/roadmap.md`、`docs/引擎契约_v1.md`、`docs/裁决_20261220.md`、`db/index.json`。

---

## 0. 结论先行

### 0.1 借鉴的边界

值得借鉴的是**信息层级、交互节奏与氛围表达**；不值得借鉴的是**实现代码、素材资产与插件热更新架构**。本文所有条目按三条线判断：

| 判断 | 含义 | 处理方式 |
|---|---|---|
| **保留** | 交互意图与技术路线在车机上成立 | 只做安全区、字号、性能档位适配 |
| **改造** | 意图成立，但触发方式、布局、性能或版权边界必须重做 | 保留体验目标，重写实现 |
| **不适用** | 车机没有对应载体，或收益不抵安全/合规/维护成本 | 不进入 M2/M3，必要时单独立项 |

统计：**保留 3 项、改造 9 项、不适用 6 项**（共 18 项）。

### 0.2 一句话判断

> **把 MELUNE 的“舞台感”拆成车机可承受的“信息层级 + 可降级动效”，而不是把它的播放器壳搬过来。**

三个先做：

1. **双主题 + 可关闭玻璃档位**（默认 OLED 暗色，行车关玻璃）。
2. **横屏双栏播放页 + 左侧窄栏**（2560×1440 的天然优势）。
3. **单 Canvas 歌词骨架**（驻车逐字、行车逐行，时钟以播放位置为准）。

三个不做：

1. **不做 melune-ext/v1 插件热更新/插件商店**。
2. **不做锁屏、桌面小组件、悬浮歌词**。
3. **不做纯减法 EQ 哲学，也不新增第二套 UI 侧 EQ/DSP**。

### 0.3 与当前仓库的关系

按仓库现状（2026-12-20 main `ee007cb`）：M1a 完成、M1b-2ch 已落地（`:engine` 76 单测），3DA 12ch 直出与 M1c 真车验收未做；`:app/:core/:ui/:feature` 已建并进 main（`:core` 6 单测），`gradle :app:assembleDebug` 可构建 debug APK，但尚未做实车验收。因此本文把“不打断 M1 壳与引擎合流”定义为：

- **不碰** `src/engine/**`、`docs/引擎契约_v1.md`、`src/settings.gradle.kts` 的 `include(":engine")`；
- M1b/M1c 的验收项不因本文增加；
- UI 壳在 **M2.2 起做预研、M3 正式化**，本文只给 M2 的**支线排期与准入条件**。

> 若团队口头说的“M1 壳”指 UI 壳，按团队定义并行即可；本文不改变 M1b/M1c 的引擎验收范围，也不把 UI 预研结果混入引擎验收。

---

## 1. 依据与口径

### 1.1 抓取记录

| 编号 | 来源 | 抓取/核对日期 | 用途 |
|---|---|---|---|
| S1 | 官网首页 <https://melune.eu.cc> | 2026-12-20 | 功能文案、版本、交互描述 |
| S2 | 官网下载锚点 <https://melune.eu.cc/#download> | 2026-12-20 | 版本号、发布时间、APK 体积 |
| S3 | 公开仓库入口 <https://github.com/xhd2005/puretone> | 仅记录链接，未打开源码 | 许可证标识、公开入口 |
| S4 | 插件 registry 入口 <https://github.com/xhd2005/melune-plugins> | 仅记录链接，未打开 | 明确不碰的插件架构 |
| S5 | 插件规范入口 <https://github.com/xhd2005/puretone/blob/main/docs/PLUGIN_SPEC.md> | 仅记录链接，未打开 | 明确不碰的插件架构 |
| S6 | Releases 入口 <https://github.com/xhd2005/puretone/releases> | 仅记录链接，未打开 | 版本核对备查 |

> **版本说明**：用户给出的参考对象是 **v2.5**；官网在 2026-12-20 抓取时显示 **v2.7.3（2026-12-03 发布，7.2 MB）**。本文按“公开功能清单”拆解，不依赖某一版本的私有行为；若 v2.5 与 v2.7.3 在交互上存在差异，以本文的车机判断为准，不以版本追平为目标。

### 1.2 只学什么、不学什么

| 学 | 不学 |
|---|---|
| 播放页“封面 + 歌词”双焦点的层级 | 其 Composable/Java/Kotlin 实现、类名、资源 ID |
| 黑胶/封面墙/海报的**出现时机**与**退场方式** | 其黑胶纹理、唱片标签、海报模板、图标、字体 |
| 日/夜双主题的**明度关系**与玻璃的**克制用法** | 其玻璃贴图、渐变参数、模糊半径动画 |
| 逐字歌词的**节奏**与“当前行只重绘”的思路 | 其歌词渲染代码、SDF/图集实现、字体文件 |
| 离线缓存、即时曲库的**产品行为** | 其缓存实现、数据库 schema、下载器 |
| 模块化的**产品分层思路** | melune-ext/v1 插件热更新、远程 registry、签名校验架构 |

### 1.3 合规红线（本文的前置条件）

- 不复制任何 GPL-3.0 代码、片段、注释、标识符命名体系。
- 不引入 ffmpeg-kit（GPLv3）或任何 GPL/AGPL 依赖。
- 不使用其截图、封面、演示音乐、字体、图标、海报模板、品牌名/Logo。
- 不做“像素级复刻”；本文只描述交互意图，具体视觉由 AURORA-06 自有 token 重新设计。
- 新增任何第三方库（含图片加载、取色、模糊）先走依赖白名单与许可证审查。

---

## 2. 可借鉴交互点清单与车机适配判断

> 说明：下表“公开依据”只引用官网公开文案或用户提供的演示描述；**“单 Canvas 歌词”“减法 EQ”在官网没有逐字对应的实现描述，按演示/用户描述记为推断项**，落地时以自研实现为准。

| ID | 借鉴点 | 判断 | 优先级 / 阶段 | 车机适配要点与理由 | 公开依据 |
|---|---|---|---|---|---|
| UX-MEL-01 | 90° 横屏黑胶（Vinyl Studio） | **改造** | P2 / M2.3 原型，M3 正式 | 车机固定横屏，“旋转手机 90°”触发无意义。保留黑胶作为**驻车舞台模式**；行车只显示静态封面。去掉连续 33⅓ 旋转；方图做圆形裁切兜底；不使用其唱片纹理/标签。 | S1：“tap rotate on Now Playing to unfold Vinyl, 3D Cover Flow, and Cover Studio.” |
| UX-MEL-02 | 3D Cover Flow 封面墙 | **改造** | P2 / M2.3 原型 | 驻车可做全 3D；行车降为 2.5D/2D 横滑卡片。同屏 ≤7 张，`LazyRow` + `graphicsLayer`，只读封面缓存；不使用其卡片阴影/素材。 | S1：“3D Cover Flow”；“Dual-Pane Stage”。 |
| UX-MEL-03 | 浅色液态玻璃 / OLED 双主题 | **改造** | P0 / M2.2 | 双主题保留；**默认 OLED 暗色**，浅色仅白天/驻车；玻璃做“关 / 常规 / 清透”档位，**行车默认关**。API 31 无 AGSL 折射，用 `RenderEffect` 预模糊静态层；不做 blur 半径动画；对比度 ≥10:1；不用纯黑。 | S1：“Day & Night Glass”；“OLED Dark”；“Pastel Glass”。 |
| UX-MEL-04 | 120Hz 横滑切歌 | **改造** | P1 / M2.2 | 车机刷新率未实测，**不承诺 120Hz**；60fps 稳定优先。横滑限定封面区域，避开系统边缘手势；阈值约 25% 宽或 800 px/s；触觉反馈；**行车禁用滑动切歌**，保留方向盘/实体按钮。弹簧参数可调，不作为验收硬指标。 | S1：“120Hz Spring Swipe”；“fluid spring gestures”。 |
| UX-MEL-05 | 单 Canvas 歌词 | **保留** | P0 / M2.2 线级，M2.3 逐字 | 单 Canvas + `TextMeasurer` + 行布局缓存；只绘当前行 ±2 行；驻车逐字，行车逐行；绘制期零分配；时钟来自 Media3 position / 引擎已写帧数，不用 UI 时钟。 | 用户演示描述；S1：“120Hz Syllable Sweep”。 |
| UX-MEL-06 | 歌词海报导出 | **改造** | P2 / M2.3 原型 | **驻车限定**。导出到 MediaStore 或 USB（SAF）；1080×1440 / 1080×1920；先做 2 套自有模板；系统字体或 OFL 字体；歌词只取短摘录；用户主动、个人使用；不自动上传；不使用其 5 套模板/字体/图标。 | S1：“5 Curated 1080P Posters”；“Poster Studio / Cover Studio”。 |
| UX-MEL-07 | 32-bit float / 减法 EQ | **改造** | P1 / M2.1（精度）+ M4（完整 EQ） | float32 内部精度保留（引擎契约已定）；**不采用“纯减法”作为产品哲学**（车舱目标曲线需要 60 Hz +1.8 dB 等提升）。不新增 UI 侧 DSP/AudioEffect；快捷 EQ 必须映射为 `TuningPreset` 并经 `GuardReport`；M2 只做预设切换/只读，完整 EQ 归 M4；避免与原厂 9 段双重 EQ。 | S1：“10-band EQ”；“anti-clipping”；“32-bit precision”；“减法”来自演示/用户描述。 |
| UX-MEL-08 | 离线缓存 | **改造** | P1 / M2.1 | 车机以本地/USB 为主；只缓存**元数据、封面、歌词**；**不缓存流媒体音频**（版权与裁决边界）；容量档位、LRU、可清理；预解析下一首；缓存状态可见；不阻塞播放。 | S1：“2 GB Smart Offline Cache”；“Five tunable cache tiers”。 |
| UX-MEL-09 | 锁屏 + 小组件 + 5 键控制 | **不适用** | — | 车机无传统锁屏/桌面小组件宿主。**只保留 MediaSession + MediaStyle 通知 + 方向盘媒体键**（这是 M2 播放核心项，不是 MELUNE 借鉴项）；不做锁屏、Widget、5 键锁屏布局。 | S1：“5-button lock-screen controls”；“5-Button Media & 4×2 Widget”。 |
| UX-MEL-10 | 四色封面极光 | **改造** | P2 / M2.3 原型 | 保留“封面取色”的氛围，但改为**静态 2 色渐变**；驻车可缓慢动画，行车静态；预计算；保证文字对比度；不使用其极光贴图/动画曲线。 | S1：“Quad-Color Cover Aurora”；“Real-time cover-matched illumination”。 |
| UX-MEL-11 | 悬浮歌词 | **不适用** | — | 车机无 overlay/多窗口权限，且驾驶安全不允许；歌词只在 App 内展示；不做跨应用悬浮。 | S1：“native floating desktop lyrics … stay synced even across apps.” |
| UX-MEL-12 | 平板双栏 + Liquid Glass 侧栏 | **保留** | P0 / M2.2 | 2560×1440 横屏天然适合双栏；左窄栏 + 底部迷你播放条；内容区 42/58（封面/歌词）；严格避让状态栏 `y=0..128` 与底部导航 `y=1312..1440`；热区 ≥80 px、主控制 ≥96 px；侧栏玻璃可关。 | S1：“Dual-Pane Stage”；“persistent Liquid Glass sidebar”；“Sidebar & Split Control”。 |
| UX-MEL-13 | 120Hz 逐字扫光 | **改造** | P1 / M2.3 原型 | 驻车逐字；行车逐行；只重绘当前行；行车关闭 glow/blur；大字号、高对比、CJK 正确断行；无节拍数据不做伪节拍动画。 | S1：“120Hz Syllable Sweep”；“Silky word-by-word highlight”。 |
| UX-MEL-14 | 模块化插件 / 热更新（melune-ext/v1） | **不适用（不碰）** | P0 合规 / M2.0 | 动态加载、远程 registry、签名校验、插件商店带来安全、合规与维护风险；产品不需要。用**编译期 feature flag / 静态模块**替代；不引入其插件架构。 | S1：“MODULAR EXTENSIONS”；“Official Registry Synced · 9 Extensions”；“Live Independent Updates”；S4/S5。 |
| UX-MEL-15 | 听歌识曲悬浮球 | **不适用** | — | 需要麦克风权限、悬浮窗与持续监听，驾驶场景隐私/安全成本高；车机没有对应产品需求；不做。 | S1：“Song Recognition … Edge-Docked Orb … Zero Idle Mic”。 |
| UX-MEL-16 | 即时曲库 / 自动恢复 | **保留** | P1 / M2.1 | Room + Paging + 预载队列；冷启动恢复上次曲目、位置、队列；主线程不查库；用实测冷启动/首帧数据验收；不使用其代码。 | S1：“Instant Library · Auto Recovery”；“Thousand-track playlists open instantaneously…”。 |
| UX-MEL-17 | 54 耳机品牌空间声学 | **不适用** | — | 车机是固定 25 喇叭 7.1.4，不是耳机；空间声学走 `:engine` 的 12 通道校准/PEQ/延时/分频，不做耳机 HRTF 或第三方 profile。 | S1：“spatial acoustics for 54 headphone brands”。 |
| UX-MEL-18 | 手机形态适配（竖屏锁 / 通用安装包 / 50 年证书） | **不适用** | — | 车机固定横屏、单一设备；安装走已验证 HDB 通道；签名/证书策略按项目发布规范；不做手机竖屏锁、通用安装包、50 年承诺。 | S1：“Phone Anti-Flip”；“One Universal Installer”；“50-Year Cert”。 |

### 2.1 判断说明（补充）

- **“保留”不等于“原样照搬”**：UX-MEL-05/12/16 保留的是架构与信息层级，视觉与参数全部用 AURORA-06 自有 token 重做。
- **“改造”的核心是降级路径**：所有改造项都必须有“行车档”和“驻车档”两套参数；默认从安全档启动，驻车需明确确认后才进入高开销模式。
- **“不适用”不等于“永远不做”**：UX-MEL-09/11/14/15/17/18 在 M2/M3 不进入范围；如未来产品确需，单独立项、单独评审，不从 MELUNE 复制实现。

---

## 3. 独立实现方案要点

### 3.1 模块与组件划分

依赖方向保持仓库约定：`app / core / feature / ui → engine`，`engine` 不依赖上层。

```
src/
├─ ui/
│  ├─ design/        AuroraTokens、AuroraTheme、GlassSurface、MotionSpec
│  └─ components/    CoverArt、ProgressBar、MiniPlayerBar、SourceBadge、RoutePill
├─ feature/player/
│  ├─ NowPlayingScreen        横屏双栏播放页
│  ├─ CoverStage              STATIC / PARALLAX_2_5D / VINYL
│  ├─ CoverFlowRail           驻车 3D / 行车 2.5D
│  ├─ LyricStage              单 Canvas 歌词
│  └─ PosterStudio            驻车海报导出
├─ core/
│  ├─ lyrics/                 LyricDoc、LRC/TTML 解析、LyricClock、歌词仓库
│  └─ player/                 PlayerController、Queue、SourceRegistry、MediaSessionBridge
└─ app/                       PlaybackService、导航、FeatureFlags、DrivingStateProvider
```

| 组件 | 职责 | 关键约束 |
|---|---|---|
| `NowPlayingScreen` | 左封面 42% / 右歌词 58%，底部通栏运输控制 + 路由胶囊 | 避让状态栏与底部导航；转场 ≤350 ms；封面展开用共享容器 |
| `CoverStage` | 封面静态、2.5D 视差、黑胶三种模式 | 黑胶仅驻车；行车静态；方图圆形裁切兜底；无唱片纹理素材 |
| `CoverFlowRail` | 曲库/专辑横滑封面墙 | `LazyRow` + snap；同屏 ≤7；`graphicsLayer` 读滚动状态，不逐帧重组 |
| `LyricStage` | 单 Canvas 歌词舞台 | 行布局缓存；当前行 ±2；驻车逐字/行车逐行；绘制期零分配 |
| `AuroraBackground` | 封面取色背景 | 静态 2 色；驻车缓慢动画；行车静态；对比度校验 |
| `PosterStudio` | 驻车海报生成 | 离屏固定尺寸渲染；后台编码；MediaStore/SAF；自有模板 |
| `GlassSurface` | 玻璃档位容器 | 关/常规/清透；不提供模糊半径动画；行车默认关 |
| `DrivingStateProvider` | 行车/驻车状态 | 有车速/P 挡信号则用；无信号时**保守按行车处理**，允许手动确认驻车 |
| `RoutePill` | 输出路由状态 | 唯一来源 `EngineStatus.route`；`STEREO FALLBACK` 明确提示 |
| `FeatureFlags` | 驻车增强开关 | 编译期默认关闭；可按构建/设置开启；不引入动态插件 |

### 3.2 性能约束（车机，不以平板代替）

| 场景 | 目标 | 手段与边界 |
|---|---|---|
| 画布 / 安全区 | 2560×1440，密度 2.6625；内容区 `y=128..983`（855 px ≈ 321 dp） | 12 列栅格；左右 32 vp；gutter 16 vp；不侵入底部导航 `y=1312..1440` |
| 驻车动画 | **60fps 稳定优先**；面板支持高刷时再争取 120Hz | 帧预算 16.6 ms / 8.3 ms；只动画当前行/当前卡片；不做全屏嵌套模糊 |
| 行车动画 | 30/60fps 稳定；无模糊、无 3D 歌词、无呼吸光 | 动画幅度 ≤5°、角速度 ≤60°/s；转场期间锁输入；滑动切歌禁用 |
| 页面转场 | ≤350 ms | 从当前姿态续走、可打断；不播放不可打断动画 |
| 歌词 | 当前行只重绘；离屏行静态 | `TextMeasurer` 缓存；`clipRect` 扫光；不在 draw 中分配对象 |
| 封面墙 | 同屏 ≤7；滚动无持续 jank | 预解码/采样；`LazyRow` 稳定 key；`graphicsLayer` lambda 读取状态 |
| 玻璃 | 只模糊静态背景层 | 背景先降采样再模糊；`RenderEffect`（API 31）；不逐帧改半径；行车关闭 |
| 启动 | 首页/播放页首帧 ≤350 ms | Baseline Profile；预热带首帧封面；Media3 预热；不在主线程查库 |
| 内存 | 不持有全屏大 bitmap 多份 | 封面按目标尺寸采样；模糊层单独缓存；离屏海报生成后释放 |
| 验收 | 实车 R3258H241597 上测 | Macrobenchmark + Perfetto + FrameMetrics + 截图回归；30 分钟连续播放 underrun=0；不以平板数据替代真车 |

> **120Hz 口径**：官网的 120Hz 是参考对象的卖点，不是 AURORA-06 的验收硬指标。车机面板刷新率、GPU 余量、SoC 降频曲线均未实测；M2.2 先按 60fps 做稳，M2.3 再根据 `Display.refreshRate` 实测决定是否开启高刷路径。

### 3.3 与 Media3、`:engine` 契约的对接点

| 能力/信号 | 来源 | UI 用法 | 边界 |
|---|---|---|---|
| 播放实例 | Media3 `ExoPlayer` 单实例 | 全局复用，切源不重建 | 遵循 M2 统一音源验收 |
| 引擎 sink | `EngineRenderersFactory(context, fallbackResync)` | 交给 `ExoPlayer.Builder` | M1b 交付；UI 不直接碰 `AudioTrack` |
| 路由状态 | `AudioEngine.status().route` | 顶栏胶囊 `12CH · 48K · 7.1.4` / `STEREO FALLBACK` | **UI 不自己推断路由** |
| 回退原因 | `EngineStatus.fallbackReason` | 顶部提示条/诊断页 | 不自动反复重试 3DA |
| 回退重同步 | `onFallbackResync(positionUs)` | `player.seekTo(positionUs/1000)` | 回调在播放线程，UI 不做重活 |
| 音量 | `AudioEngine.setMasterVolume(0..1)` | 音量滑杆；系统媒体流映射 | `AudioTrack.volume` 恒 1.0f；不在 UI 做数字增益 |
| EQ / 预设 | `AudioEngine.applyPreset(TuningPreset)` → `GuardReport` | 预设切换、快捷 EQ、守卫提示 | **不新增 UI 侧 EQ/DSP**；不改契约字段 |
| 计量 | `AudioEngine.meter()` | 诊断页/调音页 | 限频读取（如 10 Hz），不逐帧 |
| 自检 | `AudioEngine.selfTest()` | 驻车诊断 | 后台协程；行车不调用 |
| 播放位置 | `Player.currentPosition` / 引擎已写帧数 | 歌词时钟、进度 | UI 只做平滑预测与回正 |
| 媒体会话 | `MediaSession` + `MediaSessionService` | 方向盘媒体键、通知、音频焦点 | 车机通知样式由系统决定，不自绘锁屏 |
| 行车状态 | `DrivingStateProvider` | 动效/功能降级 | 无信号时保守按行车；手动驻车确认 |
| 原厂 EQ | 原厂 SDK / `EngineMode` | 只读展示或预设切换 | 默认 pin `surround=2`；切 `s1` 须写平 9 段；避免双重 EQ（`CON-AUDIO-023`、`PND-AUDIO-014`） |

**EQ 的产品边界**：

- MELUNE 的“10-band / 32-bit”只借“精度与抗削波”的表达，不借其频点/推子/界面。
- AURORA-06 的 EQ 是 12 通道 PEQ，走 `TuningPreset`；快捷 EQ 只能是它的一个“视图”，不能成为第二套音频链路。
- M2 只做预设切换与只读曲线；完整 12 通道 EQ、A/B、测量在 M4 Tuning Studio。
- 任何 boost 都要经 `CurveGuard` 与主 limiter；不做“纯减法”承诺，也不做“小音量也饱满”的过度承诺。

### 3.4 歌词渲染技术路径

1. **数据层**：`LyricRepository` 按“本地内置 → 本地文件 → 在线源 → 手动导入”优先级取词；统一产出 `LyricDoc`（行、字、时间、角色、翻译、音译、语言）。
2. **解析层**：LRC 支持行/字时间；TTML 支持对唱、翻译、背景人声；时间戳毫秒、单调校验；缺字时间时退化为行级。
3. **时钟层**：`LyricClock` 以 `Player.currentPosition` / 引擎已写帧数为基准；UI 只做短窗口预测与回正；seek/pause/切歌立即重置；偏移按曲目持久化。
4. **布局层**：`TextMeasurer` 按宽度/字号/字重缓存 `TextLayoutResult`；CJK 正确断行；当前行 ±2 行参与布局，其余不测量；翻译副行单独样式。
5. **绘制层**：单个 `Canvas`；`drawText` 绘制已布局行；当前行用 `clipRect` 做扫光；非当前行静态；驻车可加渐变边缘，**行车禁用 blur/glow**。
6. **交互层**：上下拖动可浏览，松手后回到当前行；点击行可 seek；偏移菜单 ±毫秒；无歌词时显示封面/占位，不伪造歌词。
7. **降级层**：行车只做行级高亮；`DrivingStateProvider` 切换时立即停掉逐字动画与发光；帧率不足时优先保滚动跟手。
8. **验收**：解析单测、时间轴金标、截图回归、实车歌词偏差主观阈值（以可感知为准）、长时间播放无持续 jank。

### 3.5 海报导出技术路径

1. **触发**：仅驻车；用户点击“生成海报”；默认不自动生成、不自动分享。
2. **模板**：先做 2 套自有模板（例如“Aurora Dark”“Pastel Glass”），使用 AURORA-06 token；不复制 MELUNE 的 5 套模板、字体、图标、排版。
3. **尺寸**：1080×1440（车机/平板分享）与 1080×1920（手机分享）二选一；后续可加 1440×1440 方图。
4. **渲染**：独立离屏 Composable/`GraphicsLayer` 或 `Picture` 固定尺寸绘制，不截当前屏幕（避免把 UI 控件带进去）；生成 `ImageBitmap` 后在后台线程编码 PNG/JPEG。
5. **落盘**：API 31 用 `MediaStore.Images` 插入，无需 `WRITE_EXTERNAL_STORAGE`；USB 导出走 SAF `ACTION_CREATE_DOCUMENT`。
6. **字体**：系统字体或明确 OFL/Apache 许可的字体；字体文件入 `THIRD_PARTY_NOTICES`；不使用 MELUNE 字体。
7. **版权**：封面来自音源，导出是用户主动的个人使用行为；歌词只取短摘录；界面注明“请勿用于商业传播”；不内置自动上传/分享到第三方。
8. **验收**：不同封面比例、超长标题、CJK/英文混排、无封面、无歌词、内存峰值、生成失败提示。

### 3.6 双主题与玻璃

- **默认 OLED 暗色**：这里“OLED 暗色”是主题命名，不假设车机面板一定是 OLED；若为 LCD，深色主题仍用于降低夜间眩光。使用方案 §6.3 的 `#06090D / #0D131B / #141C26` 等 token，不用纯黑 `#000000`；保证深底正文 ≥10:1。
- **浅色 Pastel Glass**：仅白天/驻车；降低大面积高亮，文字用深炭墨色；避免日光下反光导致可读性下降。
- **玻璃档位**：`OFF / REGULAR / CLEAR`；行车默认 `OFF`；驻车可开 `REGULAR`；`CLEAR` 只在高性能模式/驻车。
- **API 31 实现**：`RenderEffect.createBlurEffect` 作用于**静态背景层**；背景先降采样再模糊；不做 blur 半径动画；不嵌套模糊；性能不达标直接关玻璃。
- **切换策略**：跟随系统深色模式或手动；**行车中不自动切主题**，避免明暗突变；驻车可手动切换。
- **验收**：日光/夜间截图对比、对比度检查、玻璃开关前后帧率、行车无模糊。

### 3.7 离线缓存与曲库恢复

- **缓存范围**：曲目元数据、封面、歌词、播放历史、队列；**不缓存流媒体音频**。
- **本地优先**：USB/本地曲库是车机主要离线来源；流媒体只做在线播放与元数据缓存。
- **容量策略**：提供档位与手动清理；LRU；缓存上限可配置；缓存状态在设置页可见。
- **预解析**：下一首提前解析 URL/元数据；快速切歌取消过期请求；失败 2 s 回退备用源（沿用 M2 播放核心验收）。
- **恢复**：冷启动恢复上次曲目、位置、队列、播放模式、歌词偏移；Room 查询放 IO 线程；首帧不阻塞。
- **合规**：不实现绕过付费/DRM 的下载器；不把流媒体音频落盘；第三方源遵守平台授权。

### 3.8 横滑切歌与黑胶/封面墙的动效边界

- **横滑切歌**：只绑定封面区域；阈值约 25% 宽或 800 px/s；松手弹簧（可参考 520/42，但以实测手感为准）；触觉反馈；避开左右边缘系统手势；**行车禁用**。
- **黑胶**：驻车模式；`graphicsLayer.rotationZ` 连续旋转；页面不可见/暂停时停转；行车静态封面。
- **封面墙**：驻车全 3D（`rotationY` + `cameraDistance` + snap）；行车 2.5D/2D；只读 `LazyListState`，不在 draw 中写状态。
- **极光背景**：静态 2 色；驻车缓慢位移；行车静态；取色在后台完成；对比度不足时回退到主题底色。
- **统一原则**：所有动效可打断；转场从当前姿态续走；不做不可打断的全屏动画；行车优先安全与可读。

---

## 4. 明确不碰清单

| 类别 | 不碰内容 | 原因 | 替代/边界 |
|---|---|---|---|
| GPL 代码 | 不 clone、不阅读、不复制、不改写其源码；不把其代码片段贴进 issue/文档/PR | GPL-3.0 传染性；闭源主体合规风险 | 只按公开文案重写；实现评审时检查命名/结构/资源是否“像抄” |
| 插件架构 | melune-ext/v1、插件热更新、远程 registry、插件商店、动态 dex/APK 加载、签名校验架构 | 安全、合规、维护成本高；产品不需要 | 编译期 feature flag + 静态模块；设置页只做开关 |
| 素材资产 | 封面、演示音乐、字体、图标、海报模板、截图、品牌名/Logo、UI 贴图 | 版权/商标；二传二改风险 | 自有 token、系统/OFL 字体、自有模板；素材来源登记 |
| 依赖 | ffmpeg-kit（GPLv3）、任何 GPL/AGPL 库、来路不明的“参考实现” | 许可证与供应链风险 | 仅 Apache-2.0/MIT；新增依赖先审 LICENSE 与传递依赖 |
| 车机不适用功能 | 悬浮歌词、锁屏、桌面小组件、听歌识曲悬浮球、54 耳机 profile、stem 分离（人声/伴奏）、手机竖屏锁、通用安装包、50 年证书 | 无载体/无权限/驾驶安全/无产品收益 | 不进入 M2/M3；如未来需要单独立项 |
| 复刻行为 | 像素级复刻、抄布局数字、抄动画曲线、抄文案、抄品牌语气 | 设计抄袭与商标风险 | 只学“意图”，所有视觉/文案/参数重新设计并评审 |
| 逆向工程 | 下载 APK 解包、反编译、抓包分析其私有接口、提取资源 | 合规与法律风险 | 只用官网公开页面与演示描述 |

**流程约束**：

- PR 模板增加“是否接触 GPL/AGPL 源码/素材”勾选；CI 做许可证扫描。
- `THIRD_PARTY_NOTICES.md` 登记所有新增库、字体、图标来源与许可证。
- 建议由引擎线在 `db/resources/catalog.json` 登记 `RES-009 弥音 MELUNE`：`license=GPL-3.0`、`copy_policy=study_only`、`priority=P1`，`use_for` 只写交互/听感拆解；本文不直接改 `db/**`，避免与引擎线写权冲突。

---

## 5. 排期建议：放在 M2 的哪一段

### 5.1 先对齐路线图

`docs/roadmap.md` 的定义是：**M2 = 播放核心与统一音源，M3 = 新 UI 壳与歌词**。因此不建议把黑胶、封面墙、海报导出塞进 M2 主路径——它们不是 M2 的验收项，硬塞会拖慢“三音源统一、切源不重建、失败 2 s 回退、MediaSession”这些硬指标。

本文的建议是：**M2 只承接播放核心验收所需的体验底座（路由胶囊、迷你播放条、歌词时钟/骨架）与低风险视觉底座（双栏、主题、玻璃档位）；驻车视觉增强放在 M2 尾部做原型、M3 正式化。**

### 5.2 M2 分段

| 阶段 | 内容 | 准入条件 | 出口验收 | 是否碰引擎 |
|---|---|---|---|---|
| **M2.0 需求/设计冻结** | 本文评审；交互规格；token/组件契约；性能基线方案；许可证登记 | 无；现在即可做 | 评审通过；无 GPL/AGPL；M1b/M1c 范围不变 | 否，只读契约 |
| **M2.1 播放核心与统一音源** | 单 ExoPlayer、统一队列、Provider、MediaSession、`PlaybackState`、`LyricDoc`、元数据缓存 | M1b `EngineRenderersFactory` 可用；M2 主路径启动 | roadmap M2 验收：切源不重建、切源保进度、失败 2 s 回退、媒体键可用 | 否，只调用契约 |
| **M2.2 低风险视觉壳（预研）** | 双栏播放页、OLED/浅色 token、玻璃档位（默认关）、2.5D 封面横滑、行级歌词、路由胶囊、迷你播放条 | M2.1 主路径稳定；`EngineStatus` 字段可读 | 2560×1440 安全区无溢出；驻车 60fps；行车降级生效；截图回归 | 否 |
| **M2.3 驻车增强（原型）** | 黑胶、全 3D 封面墙、极光背景、逐字歌词、海报导出 | M2.2 通过；真车性能基线完成 | 驻车功能可用；导出成功；无 GPL 素材；可一键关闭 | 否 |
| **M2.4 验收与收口** | 性能、行车降级、许可证、真车回归；决定哪些进 M3 | M2.2/M2.3 原型完成 | Go/No-Go：无阻塞项才进 M3 正式化 | 否 |

### 5.3 与 M1 合流的保护措施

1. **文件边界**：只写 `src/app|core|ui|feature/**`、`docs/` 非引擎文档；不写 `src/engine/**`、`docs/引擎*.md`、`db/**`。
2. **契约冻结**：`docs/引擎契约_v1.md` 不改；需要新字段/回调时，先提契约变更请求，由引擎线评审，不在 UI 分支里“先改再说”。
3. **M1b 未就绪时**：M2.1 可用 `FakeEngine` 验证播放核心/UI 契约，但 3DA、路由回退、真车项必须等 M1b；不把 FakeEngine 结果当验收。
4. **构建隔离**：`src/settings.gradle.kts` 只新增 UI 自己的 `include`，不动 `include(":engine")`；每次合入前跑 `:engine:testDebugUnitTest` 保持全绿。
5. **Feature flag**：黑胶/3D/极光/海报/逐字全部默认关闭；开关关闭时行为与 M2.1 基线一致，可随时回滚。
6. **小步合入**：M2.0 文档 → M2.1 播放核心 → M2.2 视觉底座 → M2.3 驻车原型；不做“大爆炸式”UI 分支长期漂移。
7. **真车窗口**：M2.3/M2.4 的驻车功能需要真车安静时段；与 `PND-AUDIO-017` 的车机独占时间窗协调，不抢引擎线验收。

### 5.4 Go / No-Go 门槛

| 门槛 | 通过条件 | 不通过的处理 |
|---|---|---|
| G0 合规 | 无 GPL/AGPL 代码/素材/依赖；资源登记完成 | 停止合入，清理来源 |
| G1 播放核心 | M2 验收全过；单 ExoPlayer；切源不重建；2 s 回退 | 视觉项全部让路，先修播放核心 |
| G2 视觉底座 | 安全区无溢出；转场 ≤350 ms；驻车 60fps；行车无模糊 | 关闭玻璃/动效，保留明度分层 |
| G3 驻车增强 | 黑胶/封面墙/海报可用；可一键关闭；无素材侵权 | 降级为 M3 实验项，不阻塞发布 |
| G4 真车 | 30 分钟播放 underrun=0；UI 无持续 jank；热稳定 | 不以平板数据替代，延期真车项 |

### 5.5 待确认问题（不阻塞 M2.0）

1. 车机屏幕实际刷新率与 GPU 余量（60Hz / 120Hz？）——需实车 `Display.refreshRate` + Perfetto。
2. 车速/P 挡信号是否对普通 App 可用；不可用时的手动“驻车模式”交互。
3. 车机 Launcher 是否支持桌面小组件——默认按“不支持”处理。
4. 车机系统媒体通知的按钮数量/样式——以系统为准，不自绘锁屏。
5. 海报导出字体与封面版权口径——需法务/产品确认“个人使用”提示。
6. 快捷 EQ 是否进入 M2——建议不进入，M2 只做预设切换；完整 EQ 归 M4。

---

## 6. 验收清单（本文相关部分）

### 6.1 交互与视觉

- [ ] 2560×1440 安全区内无溢出；状态栏/底部导航不被侵入。
- [ ] 播放页横屏双栏；封面 42% / 歌词 58%；底部运输控制热区 ≥96 px。
- [ ] OLED 暗色为默认；浅色仅驻车/白天；玻璃档位可关；行车默认无模糊。
- [ ] 黑胶仅驻车；行车静态封面；无唱片纹理/标签素材。
- [ ] 封面墙驻车 3D、行车 2.5D/2D；同屏 ≤7；滚动无明显 jank。
- [ ] 横滑切歌只在封面区生效；行车禁用；不抢系统边缘手势。
- [ ] 歌词驻车逐字、行车逐行；当前行只重绘；无歌词不伪造。
- [ ] 海报导出仅驻车；1080P；自有模板；无 MELUNE 素材/字体。
- [ ] 极光背景静态取色；行车静态；对比度达标。

### 6.2 性能

- [ ] 驻车 60fps 稳定；高刷面板再评估 120Hz，不作为硬指标。
- [ ] 行车 30/60fps 稳定；无模糊/3D/呼吸；动画幅度与角速度受限。
- [ ] 页面转场 ≤350 ms；可打断、不跳变。
- [ ] 30 分钟连续播放 underrun=0；UI 无持续 jank；热稳定。
- [ ] 冷启动恢复上次曲目/位置/队列；首帧 ≤350 ms。

### 6.3 合规

- [ ] 无 GPL/AGPL 代码、素材、字体、图标、依赖。
- [ ] `THIRD_PARTY_NOTICES` 完整；新增库固定版本并审 LICENSE。
- [ ] 未使用 MELUNE 品牌/Logo/截图/演示音乐；未做像素级复刻。
- [ ] 未引入 melune-ext/v1 插件热更新/远程 registry/动态加载。
- [ ] `db/resources/catalog.json` 已登记 MELUNE 为 `study_only`（建议由引擎线执行）。

---

## 附录 A：官网公开文案摘录（2026-12-20 抓取）

> 以下为官网首页公开文案的原文摘录，仅用于需求判断与来源标注；页面显示版本 **v2.7.3（2026-12-03，7.2 MB）**。

| 主题 | 原文摘录 | 本文用途 |
|---|---|---|
| 许可证 | “Fully transparent under GPL-3.0—every layer open to inspect.” | 合规红线；只学不抄 |
| 双主题 | “Deep obsidian at night, airy pastel glass by day—zero ads forever.” | UX-MEL-03 |
| 动态极光 | “Quad-Color Cover Aurora & 120Hz Spring Swipe”；“Real-time cover-matched illumination paired with fluid spring gestures and flicker-free sheets, day and night.” | UX-MEL-04/10 |
| 横屏舞台 | “Steady Portrait Daily. Tap Into Fullscreen Landscape.”；“tap rotate on Now Playing to unfold Vinyl, 3D Cover Flow, and Cover Studio.” | UX-MEL-01/02 |
| 平板双栏 | “Dual-Pane Stage”；“persistent Liquid Glass sidebar”；“Sidebar & Split Control” | UX-MEL-12 |
| 歌词 | “120Hz Syllable Sweep, Floating Lyrics & 1080P Posters”；“Silky word-by-word highlight inside the player plus native floating desktop lyrics (Liquid Glass / Minimal) that stay synced even across apps.” | UX-MEL-05/11/13 |
| 海报 | “5 Curated 1080P Posters”；“Poster Studio / Cover Studio” | UX-MEL-06 |
| 音频工作台 | “Unified stem sound modes, anti-clipping 10-band EQ, spatial acoustics for 54 headphone brands, and light-mode Pastel Glass.”；“Switch effortlessly between … 10-band EQ … in 32-bit precision.” | UX-MEL-07/17 |
| 离线缓存 | “2 GB Smart Offline Cache”；“Five tunable cache tiers let recently played lossless tracks play smoothly offline or in flight.” | UX-MEL-08 |
| 系统集成 | “Flicker-free sheets … 5-button lock-screen controls”；“5-Button Media & 4×2 Widget” | UX-MEL-09 |
| 插件 | “MODULAR EXTENSIONS”；“Official Registry Synced · 9 Extensions”；“Live Independent Updates … disable anytime cleanly.” | UX-MEL-14（不碰） |
| 听歌识曲 | “Song Recognition … Edge-Docked Orb · Zero Idle Mic · Tap to Match” | UX-MEL-15（不适用） |
| 曲库恢复 | “Instant Library · Auto Recovery”；“Thousand-track playlists open instantaneously with pre-loaded queues and seamless reconnect.” | UX-MEL-16 |
| 手机形态 | “Phone Anti-Flip”；“One Universal Installer”；“50-Year Cert” | UX-MEL-18（不适用） |

**抓取方法**：仅请求官网公开页面并阅读渲染后的文字；未执行登录、未下载 APK、未访问仓库源码、未解包资源。

---

## 附录 B：与现有契约/知识库的引用关系

| 本文结论 | 依据 |
|---|---|
| 引擎内部 float32、48 kHz、12ch 3DA16、`TuningPreset`/`GuardReport` | `docs/引擎契约_v1.md` §3、§4、§7 |
| Media3 单实例、切源保进度、失败 2 s 回退 | `docs/roadmap.md` M2 |
| 2560×1440 安全区、字号、热区、动效时长 | `docs/AURORA-06_总体方案_v1.0.md` §6 |
| 行车态降级、玻璃档位、歌词渲染 | `docs/AURORA-06_总体方案_v1.0.md` §6.3/§6.6/§6.7 |
| 原厂 9 段 EQ 仅在 `surround=1` 生效；默认 pin `s2` | `db/verified/CON-AUDIO-023-eq-active-only-s1.md`、`db/verified/CON-AUDIO-004-factory-dsp-hybrid.md`、`db/todo/PND-AUDIO-014-hybrid-engine-pin-restore.md` |
| 不引入 ffmpeg-kit | `docs/裁决_20261220.md` 修订 2 |
| 仓库写权与两线边界 | `docs/裁决_20261220.md` §三 |

---

**版本记录**

| 版本 | 日期 | 说明 |
|---|---|---|
| v1.0 | 2026-12-20 | 首版：公开文案拆解、18 项交互判断、独立实现要点、不碰清单、M2 支线排期 |
