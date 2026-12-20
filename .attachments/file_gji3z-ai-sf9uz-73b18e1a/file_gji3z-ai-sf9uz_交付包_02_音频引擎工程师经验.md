# 交付包 02 · 给音频引擎工程师的详细经验

> 适用：AURORA-06 声学引擎线（`:engine` 库、实时 DSP、3DA 打包与路由、原厂反射封装、自检/诊断）。
> 基准：云屿 496 / `docs/裁决_20261220.md` / `docs/引擎契约_v1.md` / `knowledge/03-cockpit-audio-and-dsp.md`。
> 核心判断：云屿 496 的 Kotlin 实时链已经真车跑过，**先迁它并把 API 冻结，C++ 只是 M1c 后按 CPU 实测决定的替换项**。

## 1. 基线、范围与契约

- 迁云屿 **496**，不是裁决里写的 484；先给 496 源码打快照/tag，再 diff 484→496，把 495/496 的 AutoEQ 入口与 `eq_auto_on` / `eq_auto_name` 持久化一起带过来。
- 迁移顺序（裁决 §9）：3DA 协议/打包器 → 路由状态机 → 调音守卫/快照 → 原厂反射封装 → 12 路 DSP 链。
- 契约优先：改 `AudioEngine` / `TuningPreset` / `EngineStatus` / `MeterSnapshot` / `GuardReport` / `SelfTestReport` 字段前先改 `docs/引擎契约_v1.md`，提交信息标 `contract`；`TuningPreset` 带 `schemaVersion=1`，JSON 往返必须有单测。
- 单向依赖：`app/core/ui/feature → engine`；`:engine` 不依赖任何上层模块；纯核心放 JVM 可测子包，Android 桥接（AudioTrack/sink/反射）放到 `..android`。

## 2. 实时 DSP 的写法（易踩的工程细节）

1. **音频线程零分配、无锁、无日志**：参数通过不可变快照 + 原子引用/无锁交换；逐样本路径不 `new`、不装箱、不做 `String` 拼接。诊断计数用长整型原子累加。
2. **平滑与旁路**：切档/改段 10–130 ms 平滑（云屿切档 130 ms），切预设/暂停/静音清滤波状态；`amount=0`、全直通必须**逐位等价**旁路，作为单测断言。
3. **链顺序固定**：`preamp → 10 段 RBJ → 空间层 → 双段动态（LR4 180 Hz）→ 5 ms 前瞻限幅 → 软限幅`；双段动态参数见交付包 01；不要在已有动态时再叠第二套压缩。
4. **采样率**：44.1/48/96/192 kHz 都可能进链，内部 float32；重采样质量、延迟与旁路透明性要测；仅 44.1/48 用 BS.1770 官方系数，其它采样率要显式标注/重采样到 48k 再计。
5. **左右联动**：双段动态取两声道峰包络，避免拉偏声像；限幅器同样联动。
6. **边界安全**：NaN/Inf 输入、超大增益、参数越界、单帧/空缓冲、极端反压都要有防护与测试；默认不削波，限幅阈值 −0.5 dBFS cell、前级自动余量。
7. **性能取舍**：Kotlin 基线先跑通、跑稳、测真车 CPU/帧时间；是否上 C++（NDK+JNI）等 M1c 数据决定，换实现保持同一 API 与同一测试向量。

## 3. 3DA16 打包器与金标准（协议层已验证，出声待验）

- AudioTrack 配置：Encoding **1001**（3DA_16BIT；1002=3DA24、1003=3DA32、1004=3DAFLT）、SampleRate **48000**、ChannelMask **0x000B58FC**（12ch, 7.1.4）、PreferredDevice 需选中 `bus10_3da_out`、FrameSize **24 B**（12ch×16bit）、minBuffer **46176 B**。
- 合法 3DA16 包（总 1853 帧 = **44,472 B**）：

| 帧范围 | 内容 | 偏移 |
|---|---|---|
| frame 0 | 首 dword `0xFFFFAF3D` | 0x0000 |
| frame 1 | 首 dword `N*24 = 19824`（`70 4D 00 00`） | 0x0018 |
| frame 2..827（826 帧） | 19824 B metadata | 0x0030 |
| frame 828 | 首 dword `0x400`（1024） | 0x4DA0 |
| frame 829..1852（1024 帧） | 12ch PCM16 payload 24576 B | 0x4DB8 |

- HAL 校验（`Is3daDataParamValid`）：传给 HAL 的块要补齐到 **49,152 B**（2048 帧）；首 dword `0xFFFFAF3D`；frame1 = N×24；frame N+2 = `0x400`；校验通过后只取前 1853 帧，HAL `*size=24576`。写失败先查尺寸/magic/frame1/frame828 四处。
- AudioFlinger 扫描：`DirectOutputThread::threadLoop_mix` 按 24 B 边界找首 16-bit `0xAF3D`；**AudioTrack `volume` 必须 1.0f**，<1.0 可能缩放采样破坏 magic。
- 不确定项（必须做成可配置/可探测，不许写死）：N=826 是否在所有情况固定；连续写入时尾部 195 帧（49152−44472）处理；metadata 里的对象/位置数组（`0x1dcc` 起 float，stride 0x9c/0x138）与 `hasStatic/hasDynamic/numPacks` 语义；`numGroundSpk: 12, numTopSpk: 0` 的位置数组全零现状。
- MCR metadata 已对上的偏移：0x0/0x2 hasStatic/hasDynamic；0x814 numPacks=1；0x820 起 stride 0x2a4，entry u16[+0]=1/u16[+2]=0x3f；entry+0x21a→0xa3a totalChans=12；0x406e outObjNum=0。`SetBedLayoutFromMetadata` 合法 totalChans ∈ {1,2,4,6,8,10,12,24}（12→layout 0xA）。
- 数据布局：12 通道 FL/FR/FC/LFE/BL/BR/SL/SR/TFL/TFR/TBL/TBR；打包器在 `ThreeDaProtocol` / `ThreeDaPacketizer` 已有 44,472 B 金标准、TPDF、尾包、反压单测——先保持再扩展。

## 4. 路由状态机与降级（别在这里翻车）

- **设备选择按 `AudioDeviceInfo.address` 含 `bus10_3da_out`**，绝不能写死 dev id 29（当次开机枚举值）；可用性先看 `audiocontrol.3da.supported=1` 等属性，但属性不是唯一判据，仍要实际打开验证。
- 状态机：探测 → 打开 3DA → 正常写入（记录包数/underrun）→ 失败/异常/看门狗超时 → **本次开机锁 2ch** 并回调上层 → 平板无原厂 SDK/无 3DA 时自动走 2ch 不崩。
- 看门狗：6 s 判定要防误杀（历史已修误判，还有 MEA-20261220-01 记录）；写失败不要无限重试，不要每次写都打日志刷屏。
- 通话恢复：486 的“通话态自动恢复 3DA”逻辑必须带到新 App，并补回归用例（挂断后路由、音量、参数回到中断前）。
- 2ch 路径：`EngineRenderersFactory` 接 Media3 `DefaultAudioSink`（float 输出），通过包装 sink/AudioProcessor 把引擎插在 PCM 出口；平板可验 2ch fallback、sink 反压单测、ExoPlayer 接入。
- 多声道输入：**引擎只接 ≤8ch PCM**（与 `Avtr3daAudioSink` 一致）；12ch Vorbis 系统解码会变 1ch 静音、12ch WAV 有问题——别为了“直出 12ch 源”把入口扩成 12ch。6ch 5.1 FLAC（Q001）是当前唯一值得用的多声道源。

## 5. 原厂反射封装（引擎侧）

- 反射全部收在独立类（`OriginalSound` 同族），类/方法缺失时静默 no-op；启动时探测能力并存快照；任何写入前先快照原值（落盘带脏标记），退出/崩溃/被抢占后能恢复。
- 原厂状态所有权唯一：**写入与还原归引擎/集成一处**，调音师只给目标值，UI 不直写原厂，避免重复调或残留。
- 可写面与基线、死路清单见交付包 03；引擎侧只用已验证方法，未验的（`setAppEffectParam` 等）默认关。应用自研调音前按 463 规则 `resetToPure`，做 A/B 必须确认原厂态；叠加模式以 `HYBRID / FACTORY_IN_CHAIN` 为准。
- 别碰死路：`AudioEffect session0`、`AudioSystem.setParameters`、`AudioManager.setParameters`、horizon、`/cust`、`/dev`/`/proc/asound`、root/su；写了也是静默无效。

## 6. 测试与性能门（M1a 已有基础继续扩）

已有：`EngineSpec`/`AudioEngine`/`TuningPreset`/`EngineStatus`/`MeterSnapshot`/`GuardReport`/`SelfTestReport`；`ThreeDaProtocol`/`ThreeDaPacketizer`；`Biquad`（PK/LS/HS/HP/LP）+ `Lr24Crossover`；`ChannelProcessor`；`LoudnessMeter`；`CurveGuard`；`CompensationWeights`。31 个单测全绿。

要补齐：
1. 44,472 B 包逐字节金标准（含 TPDF 噪声范围/尾包/反压）；49,152 B HAL 块边界测试；N 可变时的 packer 行为。
2. Biquad 对照 Python <1e-4 dB；LR24 两节完全相同；BS.1770-4 1 kHz −20 dBFS 立体声 −20.0±0.1 LUFS；True Peak 对照；`amount=0` 逐位直通。
3. 三道守卫顺序与边界（cap_curve/cap_side/cap_modal，rel 口径）；`TuningPreset` JSON 往返；`schemaVersion` 迁移。
4. 健壮性：NaN/Inf、削波、静音、空块、超长连续写、并发改参数（音频线程读快照无锁）、长时间运行无分配增长。
5. 台架长稳：连续处理 ≥30 分钟 underrun=0；记录 CPU/内存；真车 M1c 再决定 C++。
6. 自检 `selfTest`：包里必须有明确失败原因（缺设备、magic 失败、尺寸不对、原厂类缺失），诊断导出 JSON 喂顶栏胶囊（`12CH · 48K · 7.1.4` / `STEREO FALLBACK`）和诊断页。

## 7. 交付、构建与协作纪律

- 语言/版本：Kotlin 2.0.21 + Compose（上层）；Media3 1.7.0；Gradle 8.9 / AGP 8.7.3 / JDK 17；compileSdk 35 / minSdk 26；源码根 `src/`；`:engine` 是 Android library。
- 构建：宝宝机编译走物理路径 + `--no-daemon`（`caroverview/sdk` 挂载点问题同源）；每版 versionCode 必升、`aapt2 dump badging` 核版本不信文件名；APK 传 CDN 留 URL + sha256，装完删本地与设备临时包。
- 车机装包唯一通道：`CLASSPATH=/data/local/tmp/directinstallhdb.dex app_process /system/bin DirectInstallHdb5 <apk> 12`；所有 `pm/am/settings` 带 `--user 12`；直装器 dex 别删。
- 许可：新主体默认**不引** `ffmpeg-kit`（GPLv3）；QsMusic/QsmCore（MIT）合入前复核 LICENSE 与依赖并保留声明；AGPL/GPL 只学设计不链接；不在仓库放 cookie/token/keystore/手机号。
- 协作：同一文件单写者；`README.md`、`docs/roadmap.md`、`docs/README.md`、`settings.gradle.kts` 只改自己段落，改前 pull；契约变更先文档后代码；验收证据四件套（路径+字节数+SHA256+原始日志/截图）。

## 8. 分阶段行动清单（给引擎工程师的直接指令）

**M1b（Android 桥接，平板可验）**
- [ ] 从云屿 496 迁 `Avtr3daAudioSink` / `RoutingAudioSink` / `DefaultAudioSink` 包装 / `EngineRenderersFactory`；
- [ ] 迁 `CockpitDspEngine` 的完整 12 路链路（重采样、渲染/上混、布局/低音管理、限幅、10 ms 热切换平滑）；
- [ ] 迁 `OriginalSound` 反射封装、快照/恢复、自检、诊断 JSON；
- [ ] 平板验证：2ch fallback 可播、反压单测、缺 3DA 时自检明确失败、ExoPlayer 能接。

**M1c（真车验收）**
- [ ] 按 `docs/引擎_真车验收清单_v1.md` 逐项过：150 包自检、12ch 回采（probe18 先确认 12ch→25 喇叭映射）、30 分钟 underrun=0、失败回退、原厂叠加（HYBRID/FACTORY_IN_CHAIN）；
- [ ] 记录真车 CPU/帧时间，决定是否起 C++ 替换；
- [ ] 全程不改契约语义；如果实测逼出契约变更，先改 `docs/引擎契约_v1.md` 并标 `contract`。

## 9. 已经判死的路（引擎侧别再花时间）

- 假 7.1.4 对象渲染、HRTF 插值、逐座 FIR、长混响/早反射 taps。
- 为 Q003 做 12ch Vorbis 软解、引 ffmpeg-kit、以 12ch WAV 进引擎。
- `AudioEffect session0`、`AudioSystem.setParameters`、horizon、`/cust`、`/dev`、`/proc/asound`、root/su。
- 把 `dev id 29` 写死；AudioTrack 音量 !=1.0；写失败自动重试。
- 写死 SpeakerLayout 延时（当前全部归零、provisional）；在 probe18 前做逐通道相位/延时精调。