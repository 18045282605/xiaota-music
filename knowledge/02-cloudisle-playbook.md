# 02 · 云屿音乐（CloudIsle）落地总账

> 口径：截至 **2026-12-20**，工作区源码版本 `versionCode 496 / 1.9.8-own.496`；495/496 已从 CDN 装平板实测，496 的 AutoEQ 持久化已验证「开启→重启仍在→关闭恢复」。本文只讲工程事实与读法；原始架构/验收文档在 `archive/cloudisle-docs/`。

## 1. 选型：为什么是云屿

上游 `cigarettedaydream/cloudisle-music`（MIT，Kotlin + Compose Material3 + Media3 1.7.0）。四项硬判据全过：

| 判据 | 云屿 | 淘汰对照 |
|---|---|---|
| 能上 Android 车机 | 原生 APK，minSdk 26 / target 35，横屏做过 | QueMusic 要 Qt 工具链；YesPlayMusic Flutter 且 GPL；LingMusic 无源码/无 float 通路 |
| 有应用层 PCM 插入点 | ExoPlayer → `DefaultRenderersFactory.buildAudioSink()` → `AudioSink` → `AudioProcessor` 吃 float PCM | RMD4A 只有 MediaPlayer；yaym 音源必须出网；Rhine 增强版版权四重锁 |
| 许可可自用 | MIT（只覆盖代码，不含内容/接口） | GPL/AGPL 只学设计不链接 |
| 音源自带 | 扫码登录后 App 内解析直链 | — |

## 2. 当前架构（496）

包名 `com.cloudisle.music`；compileSdk 35 / minSdk 26 / targetSdk 35；Kotlin 约 2.7 万行 + H5 `assets/home/index.html`（约 229KB）、`home.js`（约 246KB）。界面主战场在 H5，Compose 屏仅做容器/系统能力桥。

```text
cloudisle/app/src/main/java/com/cloudisle/music/
├── CloudIsleApp.kt / MainActivity.kt / ArchiveActivity.kt / AppViewModel.kt
├── data/       QqApi, NcmApi, KgApi, QqQrLogin, QqDeviceContext,
│               SourceCatalog, AppSettings, SessionStore, Models
├── playback/   PlayerController, PlaybackService, NcmDataSourceFactory, MediaCache
├── audio/      AvtrTuning, AvtrDspEngine, AvtrDspSink, AvtrRenderersFactory,
│               Avtr3daAudioSink, ThreeDaProtocol/ThreeDaPacketizer, SurroundDownmix,
│               CockpitDspEngine, CockpitRenderer, SpeakerLayout, OriginalSound,
│               CarTuneEngine, AiTune, AutoEq, EqProfile, ProfileStore,
│               VocalRider, LoudnessMeter, AudioRouteController, Biquad
└── ui/         screens(NowPlaying/HomeShelf/Login/Main/Sheets/EqSheet/Playlist/Search/…)
```

AndroidManifest：`INTERNET / RECORD_AUDIO / ACCESS_NETWORK_STATE / WAKE_LOCK / POST_NOTIFICATIONS / FOREGROUND_SERVICE(_MEDIA_PLAYBACK) / READ_MEDIA_AUDIO / MODIFY_AUDIO_SETTINGS`；`PlaybackService` 为 `MediaSessionService`；FileProvider `com.cloudisle.music.covers`。

### 2.1 音频出口

- `AvtrRenderersFactory` 替换 `buildAudioSink()`，开 `enableFloatOutput=true`，把自研 `AudioProcessorChain` 挂在 Media3 出口（保 float 位深，DSP 链下沉在 sink 包装层）。
- 播放链：`preamp → 10 段 RBJ → 空间层 → 双段动态（LR4 180Hz）→ 5ms 前瞻限幅 → 软限幅`；另挂 AutoEQ 最多 12 段任意 biquad、VocalRider、LoudnessMeter（BS.1770-4）。
- 3DA 直出：`Avtr3daAudioSink` / `ThreeDaPacketizer`（AudioTrack ENC=1001、12ch、7.1.4、magic `0xFFFFAF3D`、826 帧 metadata + 1024 帧 payload）；路由此处只到 MCR metadata 层，真车出声待 `probe18`，默认仍 2ch/3DA 路由按可用性回退。
- 原厂通道：`OriginalSound.kt` 反射 HMS AudioControl SDK（9 段 EQ、四套声场、balance/fader 等），H5 桥暴露 `osState / osSurround / osEqPreset / osEqBand / osTuning / osRestore`。

### 2.2 当前资产参数（496 实读）

`assets/avtr_tuning.json`：

- 频段 `bands_hz = [60, 90.3, 118.3, 149.1, 230, 480, 910, 2000, 3600, 14000]`，`q = 1.4142`（60Hz 低架 / 14k 高架，中段 peaking）。
- `flat`：全 0 直通；`cabin`（默认车舱基准）：`[1.8, 1.37, 1.07, 0.71, 0, 0, 0.12, 0, -0.39, 0.22]`，前级 `-0.9 dB`，限幅 `-1.0 dBFS`，width 1.0。
- 注释：458 起 `flat` 真平直；`cabin` 由 `AvtrTuning.SCENES` 提供。

`assets/avtr_spatial.json`（458 起 RT60 0.15–0.21s 不再叠早反射/晚混响，全部 `taps=[] / early_mix=0 / reverb_mix=0`；只保留 M/S 宽度、频变宽度、高度层、侧低频回中置）：

| mode | 名称 | 关键参数 |
|---|---|---|
| 0 | 关 | width 1.0 |
| 1 | 厅堂 | width 1.1，rear −14，side −12 |
| 2 | 环绕 | width 1.25，rear −8，side −7 |
| 3 | 穹顶声场 | width 1.2，200–4000Hz mid 1.28，hf −1.5dB，center +1.0dB，高度层 2–6k −16dB，rear −12，side −10 |
| 4 | 臻享沉浸 | width 1.08，300–2000Hz mid 1.12，hf −0.5dB，center +0.5dB，无高度层 |

下混 `downmix`：center 0.707 / back 0.55 / back_ms 8 / side 0.5 / side_ms 3 / cross 0.15 / lfe 0.35 / lfe_hz 100 / damp 7000 / trim 0.72。

`assets/avtr_speaker_layout.json`（489 口径）：**延时全部归零**（旧中心耳位延时已停用，待受控复测）；`provisional=true`；低音管理 120Hz LR24；上声道（TFL/TFR/TBL/TBR）hpf 200Hz；12 通道 FL/FR/FC/LFE/BL/BR/SL/SR/TFL/TFR/TBL/TBR。

### 2.3 当前音源目录（SourceCatalog，491 起口径 → 496 仍同）

- 音源：`NE=ne` 网易云、`QQ=qq` QQ 音乐、`KG=kg` 酷狗；`Edition` 手机版 / 车机版只决定**默认档**，不裁剪面板全档。
- 网易 10 档（rank 11→2）：`vivid` 臻音全景声(7.1.4, SVIP) / `dolby` 杜比全景声 / `jymaster` 超清母带(192k/24bit) / `sky` 沉浸环绕声(5.1) / `jyeffect` 高清臻音 / `hires` / `lossless` SQ / `exhigh` 320k / `higher` 192k / `standard` 128k。面板槽：`jymaster / vivid / sky / dolby / lossless`。
- QQ 4 档（只保留）：`Q001` 全景声 5.1（**唯一面板槽**，最高，实为 6ch FLAC 44.1k/16bit）；`F000` SQ / `M800` HQ 320k / `M500` 128k 只作 Q001 无资源或非会员兜底，不进面板。**Q000 / Q003 / Q005 / 杜比 / DTS:X / A000 全部下线**（490 裁定，实测见 `04-sources-and-qq-tiers.md`）。
- 酷狗 5 档：`super` 超品臻音 / `res` 臻音 / `sq` 无损 / `hq` 320k / `128`；面板槽 `super / sq`。
- 默认档：网易手机版 `jymaster`、车机版 `lossless`；QQ `Q001`；酷狗 `sq`。
- 非会员面板只显示免费档（由 `topTiers(source, isVip)` 过滤），取流侧再逐级下探兜底。
- 音源 URI：`cloudisle://track/{source}/{id}`，id 区间：网易正数；QQ `-900_000_000_000` 起递减；酷狗 `-800_000_000_000` 起递减；两段旧格式兼容。

## 3. 版本线（关键节点）

> 早期 307–321 细节见 `archive/audio-notes/云屿三音源改造说明_20261213.md`；完整 459–496 细节在 `archive/audio-notes/阿维塔06座舱音频全量总结报告.md` 与 cloudisle 源码注释。

| 版本 | 主线内容 |
|---|---|
| 307 | **三音源改造**：新增 `SourceCatalog`、`KgApi`、三音源开关、搜索三家并行、按源分档、URI 带 source（当时 21 档）；酷狗取流被 SSA 30020 风控挡住 |
| 308–321 | 界面全部搬到 H5；撤销车机版收窄档（全档都给）；设置/音质/账号页重排；自研音效场景「原声/穹顶/臻享沉浸」；DSP 自检 WAV 通路（`SELFTEST` action 绕开 ncm:// 校验）；`applyScene` 先 `aiYield` 修场景被 AI 改回 |
| 352–353 | QQ 扫码登录补 `p_skey`（QR 登录缺 p_skey 导致取流失败） |
| 359–400 | 大量 UI/交互修复：Cover Flow 轮播、书架滚动、切音质即时重载（清缓存+reload）、切音源跨源匹配重播、每日 30 首按源分流、档案架强化、修「滋啦爆音」/音质标签跟实际档位、播放页/歌词/调音/歌单按钮修整、左上角入口与歌词返回来源 |
| 406–439 | 全屏封面播放页（横屏）、搬 AMLL 歌词引擎、Raven Ambient 视觉、音效页整合精简 + 车调助手（424）、三段式全屏歌词封面 + UI 重置 + 音质修复 |
| 458 | **调音口径大修**：`flat` 真平直；`cabin` 目标曲线定为 10 段 [1.8…0.22]，空间层去掉早反射/晚混响（车舱 RT60 已够）只留 M/S 宽度/高度/侧低频回中置；随速 3 档权重订正、等响 0–15 档、双段动态与 5ms 限幅 |
| 459–464 | 原厂音效深挖 + SDK 直连：probe 系列探测，462 真车写通 9 段 CUSTOMIZE/四声场/balance-headrest 等；463/464 四套自算预设（均衡/人声/低频/环绕），环绕挂 s7 + 9 段补坑 `[-1,1,2,-1,0,1,2,1,0]`；云端包 464 sha256 `638f3c31…64c7a` |
| 477 | Q003 12ch 软解实验：下载 3.4s + ffmpeg 转码 2.5s ≈ 6s 起播；引入 GPLv3 ffmpeg-kit；后续判定收益低并清理 |
| 483–484 | 音效页改版（旧 EQ 面板被 CSS 隐藏，导致人声平衡/AutoEQ 入口消失）；484 实车大测试 + Phase B（动态/MBC/宏参数/守卫/快照/诊断/原厂快照/通话自动恢复 3DA） |
| 486 | Phase B 补齐：动态、MBC、宏参数、守卫、快照、诊断、原厂快照、通话自动恢复 3DA |
| 487 | QQ 非会员优先免费曲 + 试听曲自动跳下一首 |
| 489 | 按五态实测重算 `OriginalSound`；SpeakerLayout 延时归零；QQ QR 对齐毫秒时间戳 + UUID；QQ 失败默认不自动换网易云（设置开关） |
| 490–491 | QQ 音质大扫除，只留 Q001；网易面板槽重构为「母带/臻音全景声/沉浸环绕/杜比/SQ」；QQ 成败不再强切源 |
| 493 | 修 `KgApi.rankSongs` 主线程阻塞；只在真切源时拉书架防抖；修旧 220ms 节流吞 `isPlaying=false` 帧；失败 toast 回灌 H5；KG 负数 id 不按 `id<0` 判 QQ，标签跟 `activeSource`；H5 停止假进度弹原因 |
| 495 | 音效页恢复入口：新增「人声与校准」卡片 `#os-rider-btn` 人声平衡、`#os-autoeq-btn` AutoEQ；`paintExtras()` 刷新副标题；点击走 `rider-more` / `eqAutoEq` / `eqAutoEqOn` |
| 496 | `HomeShelfScreen.kt` 启动时按 `cloudisle.audio` 的 `eq_auto_on` / `eq_auto_name` 恢复 AutoEQ；实测开启→重启仍在→关闭恢复未挂载；CDN `https://aka.doubaocdn.com/s/PnOdAoz3Zy`，sha256 `01e0278c…c7037e03` |

## 4. 功能清单（496）

- 音源：网易云（weapi/eapi 扫码）、QQ（web musicu.fcg/vkey，QR 登录）、酷狗（搜索通、取流受限/SAA 风控）；三家登录态/歌单/书签分源存储。
- 搜索三家并行（谁挂不影响别家），结果按 网易→QQ→酷狗 拼接；关掉的音源不参与。
- 播放：Media3 ExoPlayer + `ResolvingDataSource` 换链；整曲/预缓存（封面+歌词）；播放队列/后台/通知栏/蓝牙控制。
- 音质面板：按源分槽（H5 `.qsheet` 浮动卡片）；切档即时预检 + reload + toast + 回落提示（橙色回落条）。
- 调音：自研 AVTR DSP（10 段/EQ 预设/空间 5 档/AutoEQ 三策略/人声骑手/曲线守卫/LUFS/限幅）；原厂通道（9 段 EQ、四套声场、balance/fader 等）；车调助手 31 段 RTA。
- 界面：H5 主导（书架 Cover Flow、全屏封面/三段式歌词、AMLL 逐字歌词、Raven 视觉、档案架、设置/账号/音效/歌单）。
- 诊断：`logcat -s AvtrEQ` 看 `mbcL/mbcH/lim/lufs`；DSP 自检 `am startservice -n com.cloudisle.music/.playback.PlaybackService -a com.cloudisle.music.SELFTEST`。

## 5. 已知坑与约束（云屿侧）

- **双层 EQ**：云屿 10 段 + 原厂 CUSTOMIZE V 形（基线 `[2,1,2,4,1,4,6,5,3]`）会叠成闷罐/轰头；463 起应用云屿调音时自动 `resetToPure` 把 App 侧归零，只留功放 9 段。做 A/B 必须确认原厂处于什么态。
- `STREAM_MUSIC` 只有 15 档，UI 0–100 需映射；3DA AudioTrack 音量缩放可能破坏 magic（保持 1.0 或在 HAL 后级调音量）。
- QQ 平板出口 IP 104009 invalidq 等风控：同一账号/接口在真车与平板结果不同，**测试要以车机或换网为准**。
- FFmpeg GPLv3 边界：为 Q003 软解引入的 ffmpeg-kit 已判收益低；不要把 GPL 代码链接进 MIT/闭源引擎。
- 真车待验收清单（484 版）见 `archive/cloudisle-docs/真车待验收清单.md`；后续 485–496 项以 `db/measured/` 与源码注释为准。
- 编译/装机：Windows 宝宝机 Gradle 走物理路径 `E:\车机工程\carwork\caroverview` + `--no-daemon`；车机 `adb install` 被拦，只用 `CLASSPATH=/data/local/tmp/directinstallhdb.dex app_process /system/bin DirectInstallHdb5 <apk> 12`；所有 `pm/am/settings` 带 `--user 12`；换签名先 `pm uninstall --user 12`，同 keystore 覆盖装保留登录态；装完删本地与设备 APK（偏好）。
