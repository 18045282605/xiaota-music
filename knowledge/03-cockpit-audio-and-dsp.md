# 03 · 座舱音频与 DSP 调音硬知识（阿维塔 06）

> 来源：`archive/audio-notes/阿维塔06座舱音频全量总结报告.md`（2026-12-19，11 章 49KB）、`archive/cloudisle-docs/座舱音频口径.md`、`archive/cloudisle-docs/座舱音频探测总报告与后续方向.md`、`archive/cloudisle-docs/原厂音效与DSP直连-行动方案.md`，以及 `db/` 中 VEH-AUDIO / CON-AUDIO / MEA / PND 条目。
> 规则：每条数字都有来源；实测未闭环的标「待验」。

## 1. 整车音频架构（6 层）

| 层 | 节点 | 第三方 App 能做什么 |
|---|---|---|
| 0 应用 | QQ/网易云/云屿 ExoPlayer 输出 PCM | 仅自己 App 内 DSP |
| 1 通道 | AudioTrack / AudioFlinger / AudioZoneId（主音区 0，语音助手 −1） | 仅自己的会话 |
| 2 混音 | AudioFlinger 混音；17 路 HAL 总线，`bus0_media` 与 `bus1_navigation` 物理分离 | 只读/不可改 |
| 3 音效/总线 | 原厂 NXP Equalizer / Virtualizer / BassBoost、`AudioControlService`、`amp_controller.so`（参数→CAN） | 系统 AudioEffect session0 是 no-op；**HMS AudioControl SDK 反射可写** |
| 4 功放/DSP | 25 扬声器 7.1.4、24 独立声道、2016W；Meridian/NXP DSP；`amp_controller.so`、`libautomotive_dsp_ctl.so` | SDK 可写开放参数；底层设备节点不可达 |
| 5 直出 | 3DA 输出 `bus10_3da_out`（dev id 29，type 21） | App 可路由并写 3DA16 12ch 数据包 |

关键设备事实：

- `STREAM_MUSIC` 最大 **15 档**，UI 0–100 必须自映射。
- HAL 3DA 打开日志：`out_create_pcm ... address bus10_3da_out, channels 24, format 3, rate 48000, period size 960, count 2`。
- 原厂功放链 `odm/etc/audio/audiohal_alg_store.xml` → `alg_chain_bus10_3da_out_amp`：`mcr module`（`/vendor/lib64/libautomotive_ics.so`，`get_module_mcr`）输入 6–16ch PCM16/48k/period 1024 → 输出 12ch PCM32 → `audio_feature_extract`（12ch 32bit）。
- 3DA 属性：`audiocontrol.3da.supported=1`、`audiocontrol.speaker.layout=7.1.4`、`audiocontrol.3da.channel=16`。
- 普通 2.0 路径：App 2.0 → AudioFlinger → 原厂上混/声场/功放 DSP → 25 喇叭；可干预点只有原厂开放参数（全局）+ 自己 App 内 DSP。
- 3DA 路径：App AudioTrack(3DA16 12ch) → AudioFlinger DirectOutput → HAL 3DA 预处理 → MCR 渲染 → amp。成功后才有真正离散 12ch/7.1.4 控制。

## 2. 声学总库（调音必须遵守）

### 2.1 车舱模态与目标曲线

- 一阶模态（声速 343 m/s）：车长 1.90 m → **90.3 Hz**；车宽 1.45 m → **118.3 Hz**；车高 1.15 m → **149.1 Hz**；Schroeder 分界约 **480 Hz**。
- 不压 90/118/149 会轰头；能量占比 90 最大、149 最小。
- 10 段目标/车舱基准（flat 格）：`60:+1.80 / 90.3:+1.37 / 118.3:+1.07 / 149.1:+0.71 / 230:0 / 480:0 / 910:+0.12 / 2000:0 / 3600:−0.39 / 14000:+0.22` dB。
- 反直觉点：3.6k 静态最佳是微收；14k 只微调、随速权重锁 0；低频靠 60Hz 低架，不靠抬 90/118/149。

### 2.2 频段网格与 Q

- 原厂 9 段：`62 / 125 / 250 / 500 / 1k / 2k / 4k / 8k / 16k`，±7dB，1 档=1dB（实测线性对称，硬件精度上限 1dB）。
- 云屿 10 段：`60 / 90.3 / 118.3 / 149.1 / 230 / 480 / 910 / 2000 / 3600 / 14000` Hz；Q=1.414；60Hz 与 14k 为 shelf，中段 peaking。
- 不存在「9 段倍频程 Q 网格」；ISO 网格只有 5/10/15/20/31 段（Q 1 / 1.414 / 2.148 / 2.828 / 4.333）。Q 残差实测：0.7→4.00dB、1.0→1.19、1.4→0.78、1.8→0.80 → Q1.4 最优。
- 5 段 UI（60/230/910/3600/14000，±6dB，步进 0.5）只是手指友好下限；10 段在车机 UI 每段约 60px，已否决直接全上推子。

### 2.3 滤波器、分频、矩阵、宽度

- `BUTTERWORTH_Q = √0.5 = 0.7071067811865476`；LR24 = 同一节 biquad 复制两遍，两节必须完全相同。
- 分频点 clamp 60–200Hz，默认 120Hz；拓扑切换用 10ms raised-cosine `0.5−0.5cos(πp)`。
- RBJ peaking：`A=10^(dB/40)`，`α=sin(ω0)/(2Q)`。
- 矩阵/宽度：
  - `SUB = 0.5(L+R)`（等幅，**不是** 0.707）。
  - ❌ 绝不抄 `SL=0.78L−0.48R`：同相内容只剩 0.30（−10.46dB），侧声道掉 10dB，声音只剩中间。
  - 宽度走 M/S：`S=(L−R)/2`，硬上限 S ≤ +3dB → width ≤ **1.4125**。
  - 卫星通道一级 7.5kHz 单 biquad 低通；2→5.1 参考 `L'=0.75L−0.25R`、中置 `0.75·mono`、环绕 `0.5(L'−0.8R')`、LFE Q=0.5（拐点 84.9Hz@44.1k / 92.4Hz@48k）。
- 车舱 RT60 已 **0.15–0.21s**：不叠长混响；行车禁用 Ambience/IRC 长 IR。

### 2.4 动态与限幅

- 云屿链：前级 → 10 段滤波 → 空间层 → 双段动态（LR4 180Hz）→ 5ms 前瞻限幅 → 软限幅兜底。
- 双段动态：低频 thr −10dBFS / 2:1 / knee 6dB / attack 12ms / release 150ms；高频 thr −10dBFS / 1.5:1 / knee 4dB / attack 5ms / release 100ms；两声道联动取峰，不拉偏声像；logcat `AvtrEQ` 打 `mbcL/mbcH/lim`。
- 限幅：5ms 延迟线 + 1ms attack / 60ms release，阈值 cell −0.5dBFS；厂商参考非对称限幅 +6/−15dB。
- 早期教训：v271 低频段 −22dBFS/2.5:1 把 +6dB 低架压回 −9.8dB（补偿被吃）；订正为「只压峰值不压常态」。
- f0lock 借鉴（未强制上线）：给双段动态加「最大衰减 dB 封顶」（Range，如 −6dB）防止整段压穿；定点压 910Hz 咬字/3.6k 齿音可用带通 SVF 取功率。

### 2.5 响度监视

- BS.1770-4：积分块 400ms、步长 100ms、K 加权（+4dB@1681.97 Q0.7072 → 高通 38.13 Q0.5003），绝对门 −70 LUFS + 相对门 −10 LUFS；仅 44.1/48k 用官方系数。
- A/B 必须电平匹配（±12dB 封顶）+ ΔLUFS 同屏 + True Peak（成品留 −0.5dBTP）。
- 只调 EQ 也会改响度：峰值对齐后低架 +6dB@80Hz 反而轻 1.83 LUFS；sample peak 可能比真峰低 3.11dB。

### 2.6 随速补偿与音量等响（458 订正）

- 随速 3 档、不插值：关 / 60km/h 整体 +3dB / 100km/h 整体 +6dB。
- 随速权重：`[1.0, 0.6, 0.6, 0.6, 1.0, 0.80, 0.62, 0.50, 0.35, 0.0]`；≥6.3kHz 锁 0（不补高频噪声）；模态段额外 ×0.6 防过 7dB。
- 音量等响 0–15 档（15=0；9/1 档锚点线性插值）：
  - 9 档：60 +5.5 / 90 +4.5 / 118 +3.8 / 149 +3.2 / 230 +2.5 / 480 +1.2 / 910 +0.4 / 2k 0 / 3.6k −0.5 / 14k 0
  - 1 档：60 +6.0 / 90 +5.9 / 118 +5.8 / 149 +5.7 / 230 +5.5 / 480 +3.5 / 910 +1.5 / 2k +0.5 / 3.6k −0.5 / 14k 0
  - ±6dB 只能补约 1/3 效果，UI 不承诺「小音量也饱满」。
- 合成：随速层与音量层同频段 **取 max 不相加**；前级只按「用户曲线+随速」算，不含音量层；切档 130ms 参数平滑。

### 2.7 曲线守卫与 AutoEQ

- 三道守卫，顺序不可换：
  1. `cap_curve`：曲线峰 ≤ 8.0 dB（只收正）；
  2. `cap_side`：非模态段负偏差 ≤ 2.5 dB（软线 1.2）；
  3. `cap_modal`：80–170Hz 合成 ≤ 7.0 dB（rel 口径，保护点 ±0.35oct；abs 会误杀高速补偿）。
- AutoEQ 三档策略：精确（10 段 Q1.414、1/24oct、限幅 −6/+3）/ 自然（10 段 Q1.0、1/3oct、−3/+1.5）/ 网格（5 段 Q1、−6/+3）。参数上限：Max Boost +12、Max Cut −24（1:2）、Max Q 3.0、最多 20 滤段、目标先过 HP 62Hz 36dB/oct。
- 求解器必须主动集（越界钉边界冻结再解），正则 λ=0.3 不能省；抬谷上限 +3、削峰 −6（2:1），深谷 >6dB 只提示不补；曲线域要单独回缩（单段 ≤6dB 经钟形叠加可到 +10.85dB@175Hz）。
- 评分只用 `err = 目标 − 实测`，不基于绝对曲线；补偿层不纳入贴合度；`amount=0` 必须逐位等价「不改」。
- AutoEQ 默认挂的「车舱基准」占位：65Hz 低架 +2、90/118/149 −2/−2/−1.5 @Q4、480 −0.8、2.8k +1.2、9k 高架 −1.5，preamp −1.5。

### 2.8 车内实测方法

- 频响/模式差分：驻车、关窗关空调、U 盘 WAV、固定音量 60%、手机摘壳放主驾头枕位；先标准 3 次均；**只看差分不看绝对值**（手机麦 >5k 个体差 ±5dB；20–100Hz 位置敏感 2–3dB）；车机自测麦 >10kHz 截止。
- 延迟/相位：600–6000Hz ESS（0.25s，幅度 0.5，10ms Hann，k=9.2103），GCC-PHAT β ≤0.25（β=1 会造鬼峰），门限 550–6200Hz / 0–1200ms / SNR≥10dB / 回看 15ms / 首峰比 0.55；亚采样抛物线 ±0.5 sample；三声取中值 + MAD 剔离群 + 输出置信度；必须走原厂播放链路。
- 响度/相位校准前先旁路 DSP。
- 实车麦实测坑（2026-12-20）：笔记本内置麦收不到 1k 校准音 / 摆位是左后主驾后侧，右测更大可能混入原厂 DSP 或摆位误差；需用外接麦或手机录，按「同响度盲听」复核。

### 2.9 宏参数取舍

| 宏 | 结论 |
|---|---|
| Bass Boost / HyperBass | 可用：低频提升 + 谐波生成（小喇叭补 60Hz 二次谐波） |
| Surround | 仅 mid/side，S ≤ +3dB；绝不 0.78L−0.48R |
| Clarity | 2.5–5k 静态 ≤ +3dB，动态交给随速，不两套同动 |
| Ambience | 车舱已有 0.15–0.21s RT60，禁长混响/行车禁用 |
| Dynamic Boost | 与随速压缩串联会泵动，只能一套动态生效 |
| Fidelity | 只对蓝牙源开，本地无损别开 |
| Presets | 整组参数快照、导入导出、绑音源 |

## 3. 原厂音频系统与可写参数

### 3.1 amp_adapter.xml 映射

| 参数 | CAN 信号 | 说明 |
|---|---|---|
| `audiocontrol.surround.mode` | `CDC_SoundEffectSET` 0x40000045 | 四套声场 CAN 2/3/4/5 |
| `audiocontrol.ent.tonecontrol.mode` | `EFFECT_SNDEQ` | EQ 预设/自定义 |
| `audiocontrol.ent.tonecontrol.value` 9 段 | `EFFECT_EQ1..9` → `CDC_CustomTrebleEQ1..9SET` 0x40000071–79 | 自定义 9 段 −7..+7 |
| `audiocontrol.horizon.immer` | `CDC_HoriznImmerSet` 0x40000065（offset 1） | 普通 App 写不进 |
| `audiocontrol.horizon.center` | `CDC_HoriznCenterSet` 0x40000066 | 同上 |
| 地平线模式 | `CDC_HoriznModSet` 0x40000067 | — |

- 第三方音效白名单（`amp_controller.so`）：`com.tencent.qqmusiccar`、`com.netease.cloudmusic.hwcar`；键 `audiocontrol.thirdappeffect.enable`、`UploadAudioEffectModeData`、`SetSpatialEffectMode`。云屿不在白名单但目前走 HMS AudioControl SDK 不受其限。
- 四声场：`setSurroundMode 2→纯臻原声(CAN2) / 3→奢享剧院(3) / 5→尊享悦耳(4) / 7→沉浸影院(5)`；写 1 及 0/4/6/8/9 最终落 1（原车基线）。

### 3.2 SDK 入口（普通 App 反射可调，类在 boot classpath）

- `com.huawei.hmsauto.audiocontrol.AudioControlManagerAdvanced.getInstance()` / `AudioControlManagerBasic.getInstance()`。
- 23 个可反射 Manager：`EqualizerManager`、`SoundFieldManager`、`SoundEffectManager`、`SoundEffectMasterManager`、`MediaAudioFeatureManager`、`SoundSweetSpotManager`、`ExciterManager`、`SurroundSpatialAudioManager` 等。
- 9 段字段顺序 `BASS0, SUPERBASS, BASS, BASSMID, MID, MIDTRE, TREBLE, SUPERTREBLE, TREBLE0`（62→16k），范围 −7..+7。

### 3.3 已实测可写矩阵（probe16a/16b + 462 真车，测后还原）

| 接口 | 结果 | 证据 |
|---|---|---|
| `setSurroundMode(2/3/5/7)` | ✅ true，读回一致 | HAL `CDC_SoundEffectSET` |
| `EqualizerManager.setEqualizerMode` 10 种 | ✅ 全 true | HAL `tonecontrol.mode/value` |
| `setEqualizerMode(CUSTOMIZE, EqualizerType, −7..7)` | ✅ 462 真车 | 单段写回 success |
| `SoundFieldManager.setSoundFieldMode(balance,fader)` | ✅ | balance=3 读回 3，restore 0 |
| `setSpecifiedSoundFieldMode(4/3)` | ✅ | 语义待标定 |
| `MediaAudioFeatureManager.setOutputSpeakersVolumeLevel(2→1)` | ✅ | `spk.outvolume.mode` |
| `setMediaAudioFeatureMode(0/1)` | ✅ | `audio.feature.mode` |
| `setHeadrestMode(1/0)` / `setSoundSimulationMode(9/10)` / `setMusicFollowMode(1/0)` | ✅ | `headrest.mode` / `car.sound.simulation` |
| `SoundSweetSpotManager.setAdaptiveEnable` | ✅ true | `setEffectiveSpot(1)` false |
| `Basic.setLoudnessMode(0/1)` / `setVolumeAdaptiveEnable` / `setSoundSimulationVolume(17/16)` / `setSoundPrivacyShieldMode` | ✅ | — |
| `Basic.setSmartVolumeMode(1)` | ✅ true；写 0 false | — |
| `SoundEffectMasterManager.setSwitchStatus` | true 但 profile 为空 | 视为无效 |
| `ExciterManager.setExciterEnable(0,1)` / `setExciterIntensity(0,50)` | ❌ false | 基线 intensity=3 |
| `AppSoundEffectManager.setAppEffectParam` | 调用返回 true，效果待验 | — |

基线：`surroundMode=1`；原车 CUSTOMIZE 真基线 `[2,1,2,4,1,4,6,5,3]`（462 记录；probe16 读回的 `[−1,1,2,−1,0,1,2,1,0]` 是 464 应用后的曲线，别当原厂基线）。

### 3.4 原厂 9 段 EQ 预设全集（62/125/250/500/1k/2k/4k/8k/16k）

| 模式 | 62 | 125 | 250 | 500 | 1k | 2k | 4k | 8k | 16k |
|---|---|---|---|---|---|---|---|---|---|
| CUSTOMIZE（用户槽） | 可写 | | | | | | | | |
| CLASSIC | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 |
| POPULAR | 3 | 2 | 1 | −1 | −1 | 0 | 1 | 2 | 3 |
| JAZZ | −1 | −1 | 0 | 2 | 2 | 1 | −2 | −4 | −5 |
| HUMAN | −5 | −3 | −1 | 0 | 0 | 0 | −1 | −2 | −2 |
| ROCK | 6 | 5 | 4 | −3 | −2 | 0 | 2 | 3 | 4 |
| TRADITIONAL | 1 | 1 | 2 | −1 | −2 | −3 | −3 | −3 | −4 |
| BEATS / SOFT / ELECTRONIC | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0（未初始化或映射不同，待复核） |

### 3.5 仍待实写 / 已判死

- 仍待实写：`setCustomizeEqualizer`、`setEqualizerMode` 4 参重载、`resetEqualizerMode`、`Basic.setSoundSpatialEffectMode`、`SurroundSpatialAudioManager.setSpatialAudio`、`setOutputSpeakersVolumeLevel` 有效范围、`setSpecifiedSoundFieldMode` 语义、`IAudioControlService` 侧若干方法、`setAppEffectParam` 实际声学效果；horizon 仍只有 adb shell `app_process` 能盲写。
- **已判死**（勿重复耗时间）：
  - `AudioSystem.setParameters` / `AudioManager.setParameters` 返回 "0"/无效；`CustomParameterManager` 抛异常；raw `IAudioControlService.getCustomParameter` RemoteException；写 horizon key false。
  - `AudioEffect`（Equalizer/Virtualizer/BassBoost）挂 session 0：API 返回 SUCCESS 但声音不变（静默 no-op）。
  - 原车 Settings Activity 被 `HW_SIGNATURE_OR_SYSTEM` 拦。
  - `SoundEffectMasterManager` profile 写 `/cust` erofs ro 缺文件；HwCfgFilePolicy 写 `/cust` 不行。
  - `IVehicleAudio.send(MsgPackage)` shell 直连 SELinux denied。
  - app 读 `/proc/asound`、`/dev`、`/sys/class` EACCES；无可写设备节点；`libautomotive_dsp_ctl.so` 只有字符串。
  - 白名单签名绕过不做；root/su/ro.debuggable 全不可用。
  - `getSurroundSpatialAudioSwitch` 等部分方法 AbstractMethodError。

## 4. 3DA 7.1.4 直出协议（已通到 MCR metadata 层）

### 4.1 AudioTrack 配置

```text
Encoding:  1001 (3DA_16BIT)   // 1002=3DA24,1003=3DA32,1004=3DAFLT
SampleRate: 48000
ChannelMask: 0x000B58FC (12ch, 7.1.4)
PreferredDevice: dev id 29 / "bus10_3da_out"
FrameSize: 24 bytes (12ch × 16bit)
minBuffer: 46176 bytes
```

### 4.2 AudioFlinger 扫描

`DirectOutputThread::threadLoop_mix`（`libaudioflinger.so` 约 0x11f4d8–0x11fc4c）对 0x3d000001..4 的 track 按 frameSize=24B 边界读每帧首 16-bit LE 比较 `0xAF3D`；找不到整块丢，找到在 offset k>0 丢前 k 帧并停止后续扫描。Volume<1.0 可能缩放采样破坏 magic（c4 setVolume 0.1 找不到，1.0 通过）。

### 4.3 HAL `Is3daDataParamValid`（audio.primary.vendor_automotive.so VA 0x40648）

1. `*size` 必须等于运行时 49152B（2048 帧×24），否则 `buffer is invalid` 返回 −2。
2. buffer 首 dword 必须 `0xFFFFAF3D`，否则 `audio 3da magic invalid`。
3. `[ctx+0x28]` = metadata 帧数 N（运行时 826）；frame 1 首 dword 必须 = `N*24` = 19824。
4. frame `(N+2)`（=828）首 dword 必须 = `0x400`（1024）。
5. 拷贝 frame 2 起 19824B 到 MCR metadata buffer；再 `memcpy(buffer, buffer+(N+3)*frameSize, 1024*frameSize)`；`*size=24576`。

### 4.4 合法 3DA16 数据包布局

| 帧范围（24B/帧） | 内容 | 偏移 |
|---|---|---|
| frame 0 | 首 dword `0xFFFFAF3D`（小端 `3D AF FF FF`） | 0x0000 |
| frame 1 | 首 dword `N*24 = 19824`（`70 4D 00 00`） | 0x0018 |
| frame 2..827（826 帧） | 19824B metadata | 0x0030 |
| frame 828 | 首 dword `0x400`（1024） | 0x4DA0 |
| frame 829..1852（1024 帧） | 12ch PCM16 payload 24576B | 0x4DB8 |

总长 1853 帧 = 44472B；AudioFlinger 每 HAL write 给 49152B，HAL 只取前 1853 帧结构。

### 4.5 MCR metadata（`libautomotive_ics.so`，McrSetMetaData 0x2b7bd0）

| 偏移 | 类型 | 含义 | c5 值 |
|---|---|---|---|
| 0x0 / 0x2 | int16 | hasStatic / hasDynamic | 0 / 0 |
| 0x814 | int16 | numPacks | 1 |
| 0x820 起 stride 0x2a4 | pack entries | u16[+0]==1、u16[+2]==0x3f | entry0 匹配 |
| entry+0x21a → 0xa3a | int16 | totalChans | 12 |
| 0x406e | int16 | outObjNum | 0 |

- `SetBedLayoutFromMetadata` 合法 totalChans ∈ {1,2,4,6,8,10,12,24}；12 → layout code 0xA（7.1.4/14 系），其它值 `Unknown bed layout format` −13。
- c5 日志 `numGroundSpk: 12, numTopSpk: 0`（位置数组全零导致全落 ground）；对象/位置数组（0x1dcc 起 float，stride 0x9c/0x138）与 `hasStatic/hasDynamic/numPacks` 语义待续。
- 状态：c5 已无 `Audio3dPreProcSolve` / `magic invalid` / `alg process not match`。**未确认**：真喇叭是否出声、声压/声道映射、MCR 输出有效、N 是否固定 826、连续写入尾部 195 帧处理。下一步 `probe18`：各通道单音/扫频 → 外采确认 12ch→25 喇叭映射；metadata 最小集；buffer 节奏；再把 `AvtrDspEngine` 输出改 12ch 3DA 直出（先 bed 直通再上混/对象渲染）。

## 5. 云屿 App 侧 DSP 现状（489/496 口径）

- 代码：`audio/AvtrTuning.kt`、`AvtrDspEngine.kt`、`AvtrDspSink.kt`、`OriginalSound.kt`、`CockpitDspEngine.kt`、`CockpitRenderer.kt`、`VocalRider.kt`、`AutoEq.kt`、`CarTuneEngine.kt`、`AiTune.kt`、`LoudnessMeter.kt`、`Biquad.kt`、`AudioRouteController.kt`、`SurroundDownmix.kt`、3DA 两文件；H5 `assets/home/{index.html,home.js}`。
- 458 默认 `cabin`；463/464 四套自算（62→16k 原厂 9 段口径）：均衡 s1 `[2,−1,0,1,0,1,0,1,0]`；人声 s3 `[0,−1,−1,1,1,2,0,−1,0]`；低频 s5 `[3,−1,0,0,0,0,0,0,0]`；环绕 s7 `[2,−1,0,0,0,1,0,0,0]`。464 人声/低频改挂中性 s1；环绕 s7 + 9 段补坑 `[−1,1,2,−1,0,1,2,1,0]`。464 包 hash `638f3c3162a39ae27e7ffd89c72a96dcdc3531ba97db573f129cdc2806e64c7a`，58,490,097B。
- 空间层 458 后：`taps=[] / early_mix=0 / reverb_mix=0`；M/S 宽度上限 1.4125、侧低频 120Hz 单声道化；4 个 mode（厅堂/环绕/穹顶/臻享）+ mode0 关，具体值见 `02-cloudisle-playbook.md`。
- 489 `retune`：按五态实测重算 `OriginalSound`（s7 9 段全 0、s1 500Hz 收 0）；`SpeakerLayout` 延时全部归零（旧中心耳位延时撤回，待受控复测）。
- 其它：AI 自动切（400ms 低/中/高能量+sample peak，三块同判才切，冷却 10 块，手推即让位）；VocalRider 人声平衡；CarTune 车调助手 31 段 RTA；AutoEQ 12 段（目录 `Android/data/com.cloudisle.music/files/autoeq/*.txt`，首次默认挂车舱基准）；LUFS/TP 监视；曲线峰≤8dB、模态天花板 7dB、前级自动余量、参数平滑。
- 3DA 输出：`Avtr3daAudioSink` / `ThreeDaPacketizer` 已具备 1853 帧打包与路由能力（见 4 节）；真车是否真出声仍待验；通话态有自动恢复 3DA（486）与看门狗误判修复（MEA-20261220-01）。

## 6. 全局调音软件（产品路线）要点

- 可行：全局/按 App 参数只能到原厂 SDK 开放面（9 段 EQ、四声场、balance/fader、headrest、loudness、smart volume、sound sim 等）；真正的宽自由度调音只在**自己壳内的 PCM 出口**（云屿路线）。
- 不能：改原厂 DSP 内部寄存器/高度声道分频/延时/Horizon；绕 Meridian 签名墙；用 `AudioEffect session0` 改全局；为非白名单 App 注入音效。
- 产品形态结论：不另做一个「外挂全局调音软件」去改所有 App（权限边界不给），而是把云屿做成自研播放底座（三音源 + 自研 DSP + 原厂 SDK 通道 + 3DA），需要「任何音乐都能调」时再评估原厂开放面或 root/外挂硬件路线。
- 原厂可写矩阵、死路与 9 段预设全在 `archive/cloudisle-docs/原厂音效与DSP直连-行动方案.md`、`座舱音频口径.md` 第 13–14 节。
