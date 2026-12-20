# 交付包 04 · 给新方案制作线（UI / 播放核心）的详细经验

> 适用：AURORA-06 的 UI / 播放核心线（Compose 壳、曲库/队列、统一 Provider、歌词、调音工作台界面）。
> 基准：云屿 496 / `docs/AURORA-06_总体方案_v1.0.md` / `docs/裁决_20261220.md` / `docs/引擎契约_v1.md` / `knowledge/02-cloudisle-playbook.md`、`04-sources-and-qq-tiers.md`。
> 一句话：**云屿 496 是你现成的“行为基准 + 现成模块库”；借行为、借规则、借坑，别借旧壳架构。**

## 1. 先拿到能跑的东西

- 云屿 496 测试包：`https://aka.doubaocdn.com/s/PnOdAoz3Zy`，sha256 `01e0278c…c7037e03`；包名 `com.cloudisle.music`，versionCode 496 / `1.9.8-own.496`，minSdk 26 / target 35；平板 `0701205041A00540` 已装，车机用 DirectInstallHdb5 可装。
- 远端知识库 `github.com/18045282605/xiaota-music`：`knowledge/02-cloudisle-playbook.md`（架构+307→496 版本线）、`03`（DSP）、`04`（三音源与档位）、`05/06/07`。
- 先装 APK 实际点一遍：音源切换、音质面板、播放页/歌词、调音页、设置/账号/歌单，把“哪些行为值得保留”列成清单，再进 Compose 实现。

## 2. 云屿 496 的形态与你该借的模块

云屿 496：Kotlin 约 2.7 万行 + H5 `assets/home/index.html`（约 229 KB）、`home.js`（约 246 KB）；Compose 只做容器/系统桥，界面主战场在 H5。`PlaybackService` 是 `MediaSessionService`；`AvtrRenderersFactory.buildAudioSink()` 开 `enableFloatOutput=true` 把自研 DSP 链下沉在 sink 包装层。

可直接参考/迁入（MIT 上游可保留声明）：
- `data/SourceCatalog.kt`、`QqApi.kt`、`NcmApi.kt`、`KgApi.kt`、`QqQrLogin.kt`、`QqDeviceContext.kt`、`SessionStore.kt`、`AppSettings.kt`、`Models.kt`：三音源、档位、登录、URI、缓存键。
- `playback/PlayerController.kt`、`PlaybackService.kt`、`NcmDataSourceFactory.kt`、`MediaCache.kt`：Media3 单实例、`ResolvingDataSource` 换链、预缓存。
- `audio/AutoEq.kt`、`VocalRider.kt`、`CarTuneEngine.kt`、`AiTune.kt`、`EqProfile.kt`、`ProfileStore.kt`：调音工作台 UI 要暴露的概念与持久化键。
- `assets/avtr_tuning.json`、`avtr_spatial.json`、`avtr_speaker_layout.json`：预设/场景口径（由引擎侧接管，不在 UI 里硬编码第二份）。

不建议沿用：H5/WebView 界面壳（Compose 原生重写）、`OriginalSound.kt` 里由 UI 直调原厂接口的做法（新方案由引擎/集成单一所有者写入）、云屿整体单模块结构。

## 3. 统一 Provider / 音源规则（照抄这些行为）

- 音源代号：网易 `ne`、QQ `qq`、酷狗 `kg`；设置里每家独立开关，至少保留一家。三家搜索并行、各自 `runCatching`，结果按 网易→QQ→酷狗 顺序拼接，谁挂不影响别家。
- URI 统一 `cloudisle://track/{source}/{id}` 可继续沿用或换自有 scheme，但按 source 分派；ID 区间：网易正数；QQ `−900_000_000_000` 起递减；酷狗 `−800_000_000_000` 起递减。**负数 id 不能单独判 QQ**（493 修过的 bug），标签要跟 `activeSource`。
- 登录态/歌单/书签按 source 分键存储；账号页按当前音源只亮对应登录面板；QQ 扫码要补 `p_skey`（352/353），QR 对齐毫秒时间戳 + UUID（489）。
- 档位（496 口径，新方案照此建表）：
  - 网易 10 档：`vivid` 臻音全景声 7.1.4 / `dolby` 杜比全景声 / `jymaster` 超清母带 192k/24bit / `sky` 沉浸环绕声 5.1 / `jyeffect` 高清臻音 / `hires` / `lossless` SQ / `exhigh` 320k / `higher` 192k / `standard` 128k。面板槽：母带 / 臻音全景声 / 沉浸环绕 / 杜比 / SQ。
  - QQ：只留 **Q001 臻品全景声 5.1**（真 5.1 FLAC，6ch/44.1k/16bit，面板唯一档，默认）；`F000` SQ / `M800` HQ 320k / `M500` 128k 只做静默兜底不进面板。Q000（2ch 双耳）、Q003（12ch 但假 7.1.4）、Q005/DTS/杜比/A000 全下线。
  - 酷狗 5 档：`super` 超品臻音 / `res` 臻音 / `sq` 无损 / `hq` 320k / `128`；面板槽 `super / sq`。
  - 默认档：网易手机版 `jymaster`、车机版 `lossless`；QQ `Q001`；酷狗 `sq`。非会员面板只显示免费档（`topTiers(source, isVip)`），取流侧再逐级下探兜底；网易非会员夹到 320k；车机版 `clampNeCar` 把 jymaster/sky 夹到 hires。
- 兜底链：QQ `Q001 → F000 → M800 → M500` 静默下探；非会员优先免费曲并自动跳过试听曲（487）；网易 `fallbackChain` 排除 spatial 档（壳内只能出 2ch），spatial 档 UI 标注“壳内输出 2ch”；QQ 失败默认**不自动换网易云**（489 变成设置开关）。
- 切档体验：点选 → 预检新链接 → 清缓存 reload → toast；无资源显示橙色回落条「已选 X 本曲无资源，实际播放 Y」；点当前实际档只提示不重载；**音质标签必须跟实际命中档**，不能恒显母带/所选档（历史 bug #52/#56）。
- 播放器状态：只维护一个 ExoPlayer 实例；切源要跨源匹配同一曲目并保留进度重播；队列/每日 30 首按源分流；书架只在真切源时防抖拉取（493）；别用 220 ms 节流吞掉 `isPlaying=false` 帧；失败 toast 回灌 H5 的问题在原生 Compose 里用统一事件流避免。

## 4. 云屿界面功能清单（Compose 版 parity checklist）

云屿 496 已有、用户会拿来比较的功能：
- 书架：Cover Flow 轮播、滚动、档案架（RhineDroid 风格）；播放页：横屏全屏封面、三段式全屏歌词封面、AMLL 逐字歌词、Raven Ambient 视觉。
- 音质面板：按源分槽的浮动卡片 `.qsheet`；橙色回落条；实际档位标签。
- 账号页：三列音源卡、分源登录态；设置页：音源开关、QQ 失败行为开关等；歌单界面分音源；搜索页。
- 调音/音效页：自研调音（10 段/预设/空间 5 档/AutoEQ/人声骑手/车调助手 31 段 RTA）+ 原厂通道入口；**495 补回的「人声与校准」卡片（`#os-rider-btn` 人声平衡、`#os-autoeq-btn` AutoEQ）与 496 的 AutoEQ 开机恢复必须在新 UI 有对等入口**。
- 诊断：`logcat -s AvtrEQ` 看 `mbcL/mbcH/lim/lufs`；DSP 自检 `am startservice -n com.cloudisle.music/.playback.PlaybackService -a com.cloudisle.music.SELFTEST`（旧壳命令，新方案按契约的 selfTest）。

UI/视觉经验（来自座舱知识库，跟车型/项目一致）：
- 四级明度定层级 `#06090d / #0d131b / #141c26 / #1b2531`；1px 白 12% 内高光定边界；圆角 24/16/12 + 胶囊；禁彩色描边、四层卡并列、渐变遮罩、逐浮层调圆角、blur 半径动画；驻车/行车两套开销，玻璃档位可关；行车降级（不在行车态开放深度调音/3D 沉浸歌词/复杂模糊）。
- 交互：刷新率是数据属性（直改/短补间/慢补间/事件即推/预测不跳）；变化藏在运动 35–45% 处；降级三级（可用/降级可用且标注/不可用且不打扰）；读不到显示 `--` 不显示 0；减法优先；每个重负载有开关。
- 分辨率 2560×1440，安全区/热区按 `avartr06-ui-spec` 口径；横屏双栏歌词；转场目标 ≤350 ms（裁决/roadmap 验收）。

## 5. 与引擎/集成的接口边界（先看契约再写）

- 用 `docs/引擎契约_v1.md` 的 `AudioEngine` / `TuningPreset` / `EngineStatus` / `MeterSnapshot` / `GuardReport` / `SelfTestReport`；引擎交付前用 `FakeEngine` 搭界面，不要等引擎。
- 顶栏胶囊状态直接用 `EngineStatus`：`12CH · 48K · 7.1.4` 或 `STEREO FALLBACK`；诊断页读 `MeterSnapshot` / `GuardReport` / `SelfTestReport`，不要私自定义字段；要加字段先改契约并标 `contract`。
- 引擎只接 ≤8ch PCM、负责实时 DSP/3DA/原厂反射写入；**UI 不要直接调 `OriginalSound` 原厂接口**，预设修改走引擎的 `TuningPreset`。
- 播放核心用 AndroidX Media3/ExoPlayer 单实例 + 自定义 AudioSink/factory 接引擎（M1b 提供 `EngineRenderersFactory`）；UI 不关心底层是 2ch 还是 3DA，只订阅状态。

## 6. 播放核心的坑（云屿花了很多版本修的，别重踩）

- QQ 平板/出口 IP 104009 invalidq 是风控；切质失败必须回滚到当前实际档，不能显示“已切成功”；真车/换网复测为准。
- 切音质要清缓存 + reload 当前曲，旧缓存链会让标签和实际不一致；转码/整曲缓存按歌曲清理、LRU。
- 切音源卡死重播：修过“播放中切换源卡死重播”；新实现切源匹配同曲目并保留进度，不要重建 ExoPlayer。
- 签到/推荐/每日 30 首按源分流；书架拉取仅真切源防抖；主线程别做 `KgApi.rankSongs` 这类阻塞操作（493）。
- QQ 登录态与出口 IP 绑定，桌面端/平板失败不代表车机失败；不要把旧结论写死成永久失败。
- 酷狗只有搜索通，取流 SSA 30020 风控；界面可以给“暂不可播”的明确失败路径（`KgStreamBlocked`），不要白屏/假进度。
- 音频焦点/媒体键/通知栏：走 MediaSession；别跟系统其他音乐 App 抢焦点；换 App 播放时由引擎/集成负责还原原厂音效。
- 原厂卡片（carmediaui）需要系统签名白名单，做不了也不要做；别承诺“原车卡片显示小塔音乐”。

## 7. 许可与合规边界

- 可合入并保留声明：Media3/ExoPlayer（Apache-2.0）、QsMusic / QsmCore（MIT，合入前复核 LICENSE 与依赖）、云屿上游 MIT 代码（保留版权声明）。
- 只学设计不链接：Olbyine、AM++（AGPL-3.0）、Salamander/SuperDeep 等 GPL-3.0 项目。
- 新主体**不引入** ffmpeg-kit（GPLv3）；不内置破解 DRM、不绕会员权益；不把 cookie/token/keystore/手机号写进仓库或日志。
- 不做 root、副屏投屏、车控协议、原车签名服务；不碰 `carmediaui` 白名单。

## 8. 建议的开工顺序与验收

1. Provider 层（SourceCatalog + 三音源 API + 统一 TrackId/队列/搜索）→ 用 FakeEngine + Media3 单实例把播放/切源/切档/缓存跑通。
2. Compose 壳：书架/播放页/歌词/账号/设置/音质面板/歌单/搜索 → 对照云屿 APK 做 parity；Then 调音工作台 UI（读 `TuningPreset`，12 通道条/总览/自动调音/A-B/测量/预设导入导出按 roadmap M4）。
3. 每阶段验收：2560×1440 安全区无溢出、≤350 ms 转场、横屏双栏歌词、行车降级、玻璃档位可关；演示要带截图和证据四件套（路径+字节数+SHA256+原始日志/截图）。
4. 测试用例至少覆盖：切档实际命中档标签一致与回落条；切源保进度；QQ 104009 回滚；AutoEQ 开启→重启仍在→关闭恢复；人声平衡/AutoEQ 入口可见可点；失败 toast 不丢；书架不抖不白闪；歌词/封面页布局。
5. 协作约定：`app/core/ui/feature → engine` 单向依赖；同文件单写者；共享文件（README、roadmap、docs/README、settings.gradle.kts）只改自己段落，改前 pull；提交 `type(scope): 说明`，契约变更标 `contract`；不提交 APK/构建产物/密钥。

## 9. 对方最值得先问自己的问题

- 我是在“复刻 H5 页面”还是在“做原生车机播放器”？前者会继承旧壳的技术债。
- 音质标签、回落提示、切源行为是否和云屿 496 一样可信？
- 我有没有在 UI 里偷偷再实现一套 DSP 参数/原厂写入？没有就对了。
- 调音入口（人声平衡、AutoEQ）和 496 的持久化行为有没有对等实现？
- 每个“看起来好了”的功能，有没有可复现的日志/截图/数据？