# 06 · 空间音频边界与开源参考库

> 来源：`archive/audio-notes/空间音频立体感拆解与边界.md`、`f0lock动态EQ拆参备忘.md`、`QQ车机版音效资源包深挖备忘.md` 第七节、`db/resources/catalog.json`。许可证口径以各仓库 LICENSE 为准；不可商用/传染性许可证只读设计。

## 1. 空间音频（立体感）由什么构成

华为高清空间音频是「内容源 + 车机 OS + HUAWEI Sound 音响」端到端配的，不是 App 单边能做完：

| 层 | 作用 | 手段 |
|---|---|---|
| 声像定位 | 把声源摆到前后左右/头顶，产生方位感 | HRTF + ITD 到达时间差 + ILD 声级差 |
| 房间渲染 | 反射/散射/干涉造包围感 | RIR 房间脉冲响应 + 混响（早反射/晚反射/扩散） |
| 音源格式 | 对象元数据音源/虚拟上混 | Audio Vivid 对象声像 + 元数据渲染 |

**与 v307 频响调音是两条独立链**：EQ/PEQ 改「某频段响不响」，空间渲染改「声音在哪、多宽、多围」，互不替代。不要为了增强立体感去动 EQ 增益。

### 1.1 华为音乐 AISAR（libaisar.so + libmusic_aisar.so）

- 上车实锤（2026-12-12）：`libaisar.so` 576KB 空间主体 + `libmusic_aisar.so` 10KB JNI 薄桥（导出 `Java_com_huawei_music_aisar_MusicAisar_{init,apply,release,reset}`）+ `libsidechaincompress.so`。
- strings：未引用 `android.media.AudioEffect` / `Spatializer` / `AudioTrack` / `AudioFlinger`；命名空间 `android` 下是华为自研 `McrHandle / McrApiHandle / MetaData` → **App 进程内 native 本地渲染，不走系统 AudioEffect/Spatializer**；dumpsys audio 看不到节点。
- libaisar 模块（MCR 多声道渲染器）：上/下混矩阵 5.1/5.1.2/5.1.4/7.1/7.1.2/7.1.4 及 DownMix 到立体声/3.1.2；R3d 对象定位（XYZ/球坐标/方位角/仰角，轨迹 MoveLine/MoveLoop）；ObjTrack/BedTrack + AVS3/Audio Vivid metadata；ReverbModule；Xover；MBDRC（Histen）；DRC；LHPF；EQ SOS；Delay；InnerLmt/Lmt。
- UI：只有「高清空间音频」开关（Audio Vivid）+ 极致立体声三档音质；无独立 EQ/环绕/混响/低音滑杆——内部自动跑。
- 用户实测：华为音乐开高清空间音频，部分歌会带动座椅/头枕震动喇叭；QQ 全景/全景音效一开天空声道响。

### 1.2 QQ 车机版（SuperSound3）里的对象渲染

- `libSuperSound3.so` 内嵌 **Google Resonance Audio（VR Audio）**：SoundObjectSource / StereoSource / AmbisonicSource；`SetSourcePosition/Rotation`、`SetHeadPosition/Rotation`、`SetReverbProperties`、`SetReflectionProperties`、`EnableRoomEffects`、`SetSoundObjectSpread`、`SetSourceDistanceModel`；HRTF `CreateHRTF/CreateCarHRTF`；方位角/俯仰；混响实例按布局 Car512/712/714/916；参数键 `reverb_gain/brightness/decay/damping_freq/reflection_gain/earlymix/dry_gain/dry_wet_balance/predelay/roomsize/rt60`；声场增强 Ambience/ReflectionsNode。
- 四态渲染决策：`NONE=-1 / SYSTEM=0 / TENCENT=1 / UWA=2`；`TPAudioSpatializerDetector` 只探系统 `android.media.Spatializer` 可用性并回调 native，档位由 native 选；本机 Android 12 无 Spatializer/HRTF 段 → 倾向 TENCENT/UWA 自渲染。Manifest 另有索尼 360RA `jp.co.sony.threesixtyra.system.HrtfProvider` / `OBTAIN_HRTF` / `SiaServerAccess`——哪档走索尼 HRTF 待进程内探针证。

### 1.3 车舱硬边界（预期放对）

1. 喇叭物理摆位是不规则 25 喇叭，是空间感上限；软件声像只能分配，换不了物理条件。
2. 各喇叭延时/增益/房间补偿是实车逐位标定活（如 QQ 每座 4096 点 FIR 是逐座标定，没有舱内测量硬写 FIR 等于编系数）。
3. 车舱 RT60 已 0.15–0.21s → 不叠长混响，行车禁用 Ambience/长 IR。
4. 已判死：假 7.1.4 对象渲染；≥6.3kHz 抬高频补空气感（放噪声）；M/S 宽度默认开；LR Haas 偏移；FIR 相位逆（2049 taps=21.3ms 延迟不值）。
5. 原厂 Meridian/NXP 层（纯臻原声/奢享剧院/尊享悦耳/沉浸影院/自定义 + Horizon 沉浸度/中心位置）在签名墙后，第三方不可读写；差分基线要切「纯臻原声」、Horizon 中档、中心 0。

### 1.4 自研空间层落地口径（云屿 458 后）

- 配置 `assets/avtr_spatial.json` 可调，不编 IR 进包；`CockpitRenderer` 做侧信号发送。
- 只保留：M/S 宽度（S ≤ +3dB，width ≤1.4125）、频变宽度（中频更宽、高频收敛）、高度层（2–6kHz −16dB 到顶置）、侧信号低频回中置（120–300Hz）、下混矩阵。
- 去掉早期反射抽头与晚混响尾（RT60 已够，双重混响发浑发闷）。
- 不做：对象定位、HRTF 插值、逐座位 FIR、假 7.1.4。

## 2. 开源参考库（播放器 / 音频 / 渲染）

### 2.1 播放器底座与音源（已评估）

| 项目 | 许可 | 结论 |
|---|---|---|
| **云屿 CloudIsle Music** | MIT（代码；接口社区逆向） | **选定底座**：原生 Android、ExoPlayer float PCM 插入点、扫码直连、四项全过 |
| QueMusic | Apache-2.0 | 音频骨架可看（FFmpeg→无锁环→QAudioSink 回调→AudioDsp），Qt6/QML 工具链重、Android 官方未推出 → 淘汰 |
| RhineDroid / Rhine 增强版 | — | Qt6/QML/C++ 仅桌面/iOS，音源有授权锁/塞壬版权 → 淘汰 |
| RMD4A | — | arm64 Qt + MediaPlayer，无 PCM 插入点 → 淘汰 |
| YesPlayMusic | GPL-3.0 | Flutter，无 Android 端；传染许可 → 淘汰 |
| yaym | — | 音源必须出网；壳无本地插入点 → 淘汰 |
| LingMusic | 无源码/无明确许可 | 3 分支 26 tag 无源码、.NET Mono、无 float 通路 → 淘汰 |
| QsMusic | MIT | 可复用参考；Qt/QML 音乐播放器，曲库/播放架构 |
| QsmCore | Apache-2.0（沿用 QsMusic 部分保留 MIT NOTICE） | 可复用：MusicProvider / MediaId / 错误枚举 |
| Olbyine 1.5.0 | AGPL-3.0 | 只学设计，不链接 |
| AM++ / AM++ 免 Root 嵌入版 | AGPL-3.0 | 只学设计 |
| Salamander Music（蝾螈播放器） | GPL-3.0 | 只学设计（SuperDeep PIPELINE.md 渲染流程） |
| Castle/其它 | GPL-3.0 | 只学设计 |

### 2.2 空间/渲染/DSP 参考

| 项目 | 许可 | 可借鉴 | 不能用 |
|---|---|---|---|
| **Google Resonance Audio**（VR Audio） | Apache-2.0 | 对象声源/房间参数语义、CarHRTF 概念、混响参数键；QQ 也内嵌它 | 不直接搬进闭源分发（许可允许 Apache，但 native 集成成本高；云屿已选轻量自研） |
| libspatialaudio | LGPL | 曾评估为空间渲染首选，但 NDK 线已摘除，不链接 | — |
| OpenAL Soft | LGPL | 声源/听者模型参考 | — |
| **f0lock**（sout233/f0lock，v0.3.3） | **GPL-3.0-or-later** | 只读算法：动态段 Range 最大压幅封顶、带通 SVF 取单段功率、Q Follow、未激活段 wet 归 0、TPT SVF | 不搬源码、不链接；pitch 追踪（Ψ/MPM/pYIN、MIDI、Q Follow）与车机音乐无关 |
| 华为 AISAR / SuperSound3 / 蝰蛇 ViPER / 网易 neaudio | 闭源加固 | 只借参数分层与调音思路 | 不逆向搬运算法/系数/预设/商标 |
| Android Spatializer API | 系统 | 已做 direct/多声道输出测试与评估 | 本机 Android 12 未暴露 Spatializer 头/HRTF；不依赖 |

### 2.3 f0lock 动态段细节（可借鉴重写）

- `DynamicControl`：threshold(dBFS) / range(dB) / attack_ms / release_ms / enabled。
- 功率检测：跟踪频点上带通 SVF 滤出该段，平方平均 5ms 泄漏积分。
- 压制：`target = −(10·log10(power) − threshold) × 0.75`（固定 4:1），钳到 Range 下限（如 −6dB 最多压 6dB，不压穿）。
- 包络：attack/release 两套时间常数按 `target > gain` 选快攻或慢放，逐样本平滑。
- 段内滤波：Peak/LS/HS/HP/LP/Notch；Q Follow `Q = baseQ × (f0/220)^Follow`；HP/LP 6–96dB/oct 级联 Butterworth Q；系数平滑 `approach()` 跨类型保留积分器状态。
- 侧链与音源门：未检测到 voiced 时 wet 归 0、滤波器状态复位。
- 我们现状：双段动态 LR4 180Hz，低 2.5:1/高 1.6:1 软膝、attack/release 分档、限幅前瞻 5ms；**GR 无显式上限**→ 可加「最大衰减 −6dB 可配」；定点压 910Hz 咬字/3.6k 齿音可后续用带通取功率；RBJ 工作正常不换 SVF；预置旁路/静音时清状态。

## 3. 候选渲染路线为什么被否

- 自建 2ch 假 7.1.4 / 假对象渲染：没有真实对象/多声道输出时等于叠混响，已被列为死路。
- NDK 交叉编译 libspatialaudio/OpenAL：工期与依赖重，且原厂已有上混；摘除 NDK 线。
- FFmpeg 软解 Q003 12ch：GPLv3 边界 + 6s 起播 + 内容只是 5.1+冗余，收益低；490 下线 Q003。
- 最终路线：**做好 2ch/5.1/6ch 的干净前级与 EQ/动态/空间轻处理，接 3DA 直出（已通协议层），把多声道上混交给原厂 MCR/功放**；自研只在 App 内做「上混友好」的宽度/频变/高度提示，不冒充对象渲染。
