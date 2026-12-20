# 交付包 03 · 给原厂系统集成工程师的详细经验

> 适用：AURORA-06 原厂系统集成线——与 HMS AudioControl SDK、3DA 总线、音频焦点/中断、系统生命周期、安装更新通道打交道的人。
> 基准：云屿 496 / `knowledge/03-cockpit-audio-and-dsp.md`、`knowledge/05-qq-car-injection-card.md`、`knowledge/07-methodology-and-pitfalls.md`、`db/`。
> 核心判断：**只做第三方 App 合法能力面内的事；写原厂参数必须“先快照、可恢复、单一所有者”；不碰 root/系统签名/HAL 固件/白名单绕过。**

## 1. 设备与环境基线

| 项 | 车机 | 平板 |
|---|---|---|
| 设备 | 阿维塔 06，`R3258H241597` 等 | `0701205041A00540` |
| 系统 | Android 12 / API 31 | Android，无原厂音频组件 |
| 活跃用户 | **12**（所有 `pm/am/settings` 必须 `--user 12`） | 同查 |
| root | 无，Enforcing，`ro.debuggable=0`，adb root/su/remount 不可用 | — |
| 原厂 SDK | `com.huawei.hmsauto.audiocontrol` 在 boot classpath，可反射 | **没有**，必须自动降级 2ch 不崩 |
| 3DA 设备 | `bus10_3da_out`，dev id 29 为当次开机枚举 | **没有**，自检明确失败并回退 2ch |
| 装包 | `adb install` 被 `installpolicy=4` 拦，只走 `DirectInstallHdb5 <apk> 12` | adb 正常 |
| 音频硬件 | 25 扬声器 7.1.4，24 独立声道，2016 W；17 路 HAL 总线，`bus0_media` 与 `bus1_navigation` 物理分离 | 无 |

- 打包/升级口径：versionCode 每改必升，`versionName = 1.9.8-own.<code>` 只适用于云屿旧壳，新 App 按自己版本线；装完必须 `aapt2 dump badging` 核版本/包名，不信文件名（历史事故：文件名 7.7.0 实际内容 7.6.5）。包传 CDN 后留 URL+sha256；本地 APK、设备/手机临时包用完删（偏好），直装器 `/data/local/tmp/directinstallhdb.dex` 绝不删。
- 同 keystore 覆盖装保留登录态；换签名前先 `pm uninstall --user 12`。
- 保留云屿 **496** 作回退版一直到 M6 切换完成；旧壳冻结不再加功能。

## 2. 原厂 SDK：能写什么、不能写什么

### 2.1 入口

- `com.huawei.hmsauto.audiocontrol.AudioControlManagerAdvanced.getInstance()` / `AudioControlManagerBasic.getInstance()`。
- 23 个可反射 Manager：`EqualizerManager`、`SoundFieldManager`、`SoundEffectManager`、`SoundEffectMasterManager`、`MediaAudioFeatureManager`、`SoundSweetSpotManager`、`ExciterManager`、`SurroundSpatialAudioManager` 等。
- 9 段字段顺序：`BASS0, SUPERBASS, BASS, BASSMID, MID, MIDTRE, TREBLE, SUPERTREBLE, TREBLE0` → 对应 62/125/250/500/1k/2k/4k/8k/16k Hz，范围 −7..+7，1 档 = 1 dB（硬件精度上限 1 dB）。

### 2.2 已实测可写（probe16a/16b + 462 真车，测后已还原）

| 接口 | 结果 / 证据 |
|---|---|
| `setSurroundMode(2/3/5/7)` | ✅ true，读回一致；HAL `CDC_SoundEffectSET`（0x40000045）；2→纯臻原声(CAN2)、3→奢享剧院(3)、5→尊享悦耳(4)、7→沉浸影院(5)；写 1 及 0/4/6/8/9 最终落 1（原车基线） |
| `EqualizerManager.setEqualizerMode` 10 种 | ✅ 全 true；HAL `tonecontrol.mode/value` |
| `setEqualizerMode(CUSTOMIZE, EqualizerType, −7..7)` | ✅ 462 真车单段写回 success；参数 → `EFFECT_EQ1..9` → CAN `CDC_CustomTrebleEQ1..9SET` 0x40000071–79 |
| `SoundFieldManager.setSoundFieldMode(balance,fader)` | ✅ balance=3 读回 3，restore 0 |
| `setSpecifiedSoundFieldMode(4/3)` | ✅ 语义待标定 |
| `MediaAudioFeatureManager.setOutputSpeakersVolumeLevel(2→1)` | ✅ `spk.outvolume.mode` |
| `setMediaAudioFeatureMode(0/1)` | ✅ `audio.feature.mode` |
| `setHeadrestMode(1/0)` / `setSoundSimulationMode(9/10)` / `setMusicFollowMode(1/0)` | ✅ `headrest.mode` / `car.sound.simulation` |
| `SoundSweetSpotManager.setAdaptiveEnable` | ✅ true；`setEffectiveSpot(1)` false |
| `Basic.setLoudnessMode(0/1)` / `setVolumeAdaptiveEnable` / `setSoundSimulationVolume(17/16)` / `setSoundPrivacyShieldMode` | ✅ |
| `Basic.setSmartVolumeMode(1)` | ✅ true；写 0 false |
| `SoundEffectMasterManager.setSwitchStatus` | 返回 true 但 profile 为空 → 视为无效 |
| `ExciterManager.setExciterEnable(0,1)` / `setExciterIntensity(0,50)` | ❌ false；基线 intensity=3 |
| `AppSoundEffectManager.setAppEffectParam` | 调用返回 true，**效果待验**，默认关 |

- 原车基线（务必记住）：`surroundMode=1`；CUSTOMIZE 真基线 `[2,1,2,4,1,4,6,5,3]`（462 记录；`[−1,1,2,−1,0,1,2,1,0]` 是 464 应用后的曲线，别当原厂基线）。
- 仍待实写、默认门控关闭：`setCustomizeEqualizer`、`setEqualizerMode` 4 参重载、`resetEqualizerMode`、`Basic.setSoundSpatialEffectMode`、`SurroundSpatialAudioManager.setSpatialAudio`、`setOutputSpeakersVolumeLevel` 有效范围、`setSpecifiedSoundFieldMode` 语义、`IAudioControlService` 侧若干方法、`setAppEffectParam` 实际声学效果。horizon 只有 adb shell `app_process` 能盲写，且普通 App 写不进 `audiocontrol.horizon.*`（0x40000065/66/67）。
- 第三方音效白名单（`amp_controller.so`）：`com.tencent.qqmusiccar`、`com.netease.cloudmusic.hwcar`；云屿不在白名单但走 HMS SDK 不受其限。**不要尝试伪造签名/绕白名单**，已判死且合规不允许。
- 原厂 9 段预设实测：CLASSIC 全 0；POPULAR `[3,2,1,−1,−1,0,1,2,3]`；JAZZ `[−1,−1,0,2,2,1,−2,−4,−5]`；HUMAN `[−5,−3,−1,0,0,0,−1,−2,−2]`；ROCK `[6,5,4,−3,−2,0,2,3,4]`；TRADITIONAL `[1,1,2,−1,−2,−3,−3,−3,−4]`；BEATS/SOFT/ELECTRONIC 读到全 0（待复核）。

### 2.3 已判死的路（别回去试）

- `AudioEffect`（Equalizer/Virtualizer/BassBoost）挂 session 0：API 返回 SUCCESS，声音不变（静默 no-op）。
- `AudioSystem.setParameters` / `AudioManager.setParameters` 返回无效；`CustomParameterManager` 抛异常；raw `IAudioControlService.getCustomParameter` RemoteException。
- 原车 Settings Activity 被 `HW_SIGNATURE_OR_SYSTEM` 拦；`IVehicleAudio.send` shell 直连 SELinux denied；app 读 `/proc/asound`、`/dev`、`/sys/class` EACCES；`libautomotive_dsp_ctl.so` 只有字符串。
- `SoundEffectMasterManager` profile 写 `/cust`（erofs ro）不行；HwCfgFilePolicy 写 `/cust` 不行；白名单签名绕过不做；root/su/ro.debuggable 全不可用；部分方法 `AbstractMethodError`（如 `getSurroundSpatialAudioSwitch`）。

## 3. 原厂状态管理：快照、恢复、单一所有者

1. **先快照再写**：首次写任何原厂参数前读回并落盘保存（值 + 时间 + 版本 + 脏标记），不知道原值就不要写。
2. **恢复时机**：App 退出/切后台失焦/用户切到 QQ、网易、原厂音乐/休眠前/异常崩溃后下次启动。启动时若发现脏标记，先无条件恢复快照再进入正常流程。
3. **恢复目标**：`surroundMode=1` + 原车 CUSTOMIZE `[2,1,2,4,1,4,6,5,3]` + balance/fader 等回基线；若不确定原值，宁可恢复为已记录基线。
4. **单一所有者**：原厂写入/还原只由引擎或集成中的一个模块负责；调音师给目标值，UI 不直接调原厂接口；否则会出现“云屿 10 段 + 原厂 V 形”双层 EQ 叠成闷罐、以及退出后原厂没还原的问题（463 起云屿用 `resetToPure` 规避，新方案要从架构上根治）。
5. **叠加模式**：按最新拍板 `HYBRID / FACTORY_IN_CHAIN`（b0–b7 约 1:1 生效），仅在本 App 自己播放会话内启用。切到别家 App 播放时立即还原原厂态。
6. **线程/时序**：反射写操作放单一线程串行队列，别在音频线程/主线程做；每次写后读回校验并在日志记录 `before → after`；写失败不崩溃、不无限重试。

## 4. 3DA 总线与音频路由

- 属性：`audiocontrol.3da.supported=1`、`audiocontrol.speaker.layout=7.1.4`、`audiocontrol.3da.channel=16`；HAL 打开日志 `out_create_pcm ... address bus10_3da_out, channels 24, format 3, rate 48000, period size 960, count 2`。
- 原厂功放链：`odm/etc/audio/audiohal_alg_store.xml` → `alg_chain_bus10_3da_out_amp`：`mcr module`（`/vendor/lib64/libautomotive_ics.so`, `get_module_mcr`）输入 6–16ch PCM16/48k/period 1024 → 输出 12ch PCM32 → `audio_feature_extract`（12ch 32bit）。
- 选设备：按 `AudioDeviceInfo.address` 含 `bus10_3da_out`，**不写死 dev id 29**。AudioTrack `volume` 必须 1.0f，用户音量走引擎末级数字衰减。
- **3DA 单占用策略**：只在本 App 的 MediaSession 处于活跃播放且前台/有声时打开 3DA；暂停、失焦、被其他空间音频 App（QQ 车机版全景声、华为音乐高清空间音频）抢占时释放总线并降级 2ch。是否存在真抢占要实车验证，不能只靠猜——把它写进验收项。
- 失败/看门狗：写包失败、格式校验失败、6 s 看门狗超时 → 本次开机锁 2ch 并回调上层，避免无限重试；486 的通话自动恢复 3DA 与看门狗误判修复必须带过来。
- 平板/无 3DA：`selfTest` 明确失败原因（缺 `bus10_3da_out`、缺 SDK 类），UI 显示 `STEREO FALLBACK`，不崩不弹半残按钮。

## 5. 音频焦点、中断与混音

- `bus0_media` 与 `bus1_navigation` 物理分离：导航播报不经过我们的 DSP，别试图“统一处理”；语音助手音区是 −1，主音区 0，`AudioZoneId` 别写错。
- 要处理的焦点/中断：来电/蓝牙通话、语音助手唤醒、导航 TTS、其他 App 抢占媒体焦点（QQ/网易/原厂音乐）、USB/蓝牙切换、系统关机/休眠。每种都要有“中断后恢复路由、音量、原厂快照、DSP 参数”的用例。
- 音频焦点类型要正确申请（长时媒体播放、transient 焦点用于短时抢占），失焦/duck 时按策略降低或暂停，不跟别家抢焦点硬顶。
- 音量：`STREAM_MUSIC` 只有 **15 档**，UI 0–100 做确定性映射并写进契约；避免多处折算。切音量/切档做 130 ms 平滑；3DA 下不要靠 AudioTrack 音量缩放。
- 原厂也有 Loudness / SmartVolume / 音量自适应：**自动音量/等响只能一家管**，与调音线的随速/等响策略二选一或明确分工，避免双重补偿。原厂 25 喇叭有自己上混/声场，2ch 路径下不要把我们的“空间层”和原厂声场叠满。

## 6. 启动、常驻、后台与系统界面

- 开机自启只走公开可用路径（前台服务 + MediaSession / 系统允许的组件），Android 12 后台启动 Activity 有限制，别依赖隐式广播拉起界面；休眠唤醒后重新探测 3DA 设备、SDK 类状态与音频焦点（枚举值可能变）。
- `PlaybackService` 为 `MediaSessionService`（云屿做法可借鉴）；通知栏/蓝牙/方向盘媒体键都通过 MediaSession 提供。
- 原车卡片/桌面的 `carmediaui` 是签名白名单墙（连官方 QQ 改包都被判 fake）；白名单受 protection Provider 保护，非 root 无法绕；**不归集成线解决，也不要去试**。MediaSession 元数据给到系统即可。
- 日志：给每个子系统打独立 tag（`AvtrRoute`/`AvtrOem`/`AvtrAudioFocus`/`AvtrEq`），每次切换打一行结构化状态：路由、设备 address、快照 id、焦点、音量映射；`logcat -s <tag>` 精准抓，不刷屏；`logcat -c` 清 main 缓冲会报 failed，别依赖。
- 崩溃/异常恢复：进程被杀、断电、升级覆盖安装后，首启先检查原厂快照脏标记并恢复；保留云屿 496 作为用户可回退方案直到 M6。

## 7. 测试矩阵（建议直接做进真车验收清单）

| 场景 | 检查点 |
|---|---|
| 冷启动 / ACC 断电重上 / 休眠唤醒 | 3DA 重新探测成功、原厂快照完整、路由/音量恢复 |
| 音量 0→100 全扫 | 15 档映射正确、无跳变/爆音、3DA volume 保持 1.0f |
| 三音源来回切 + 切音质 | 焦点正常、路由不丢、原厂态不被破坏 |
| App ↔ QQ/网易/原厂音乐互相切前台 | 失焦立即还原原厂快照、3DA 释放；切回恢复 |
| 来电 / 蓝牙通话 | 暂停/降级、挂断后自动恢复 3DA 与参数（486 逻辑） |
| 语音助手 / 导航播报 | 不写到错误音区、导航混音不经过自研 DSP、播报后恢复 |
| 30 分钟连续 3DA 播放 | underrun=0、看门狗不误杀、CPU/内存稳定 |
| 强制杀进程 / 崩溃 | 下次启动脏标记恢复原厂基线 |
| 平板无 SDK/无 3DA | 自动降级 2ch、selfTest 明确失败、不崩 |
| 覆盖安装（同 keystore）/ 卸载重装 | 登录态保留/清除符合预期；直装器 dex 仍在 |

## 8. 交付前检查清单

1. 能力探测是否覆盖全部使用到的原厂方法？不可用时是否 no-op 不崩？
2. 每次写原厂前有快照吗？脏标记、崩溃恢复、退出还原都有吗？
3. 原厂状态所有权是否唯一？调音师/UI 有没有绕过你直接写？
4. 3DA 设备是否按 address 选？AudioTrack 音量是否 1.0f？失败是否锁 2ch？
5. 中断恢复用例（来电/语音/导航/切 App/休眠）是否全部实测过？
6. 日志是否结构化、可 grep？交付是否带四件套（路径+字节数+SHA256+原始日志/截图）？
7. 有没有碰任何已判死的路（root、AudioEffect session0、AudioSystem.setParameters、horizon、/cust、白名单绕过）？碰了就在评审前自己删掉。