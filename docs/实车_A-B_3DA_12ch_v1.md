# 实车 A/B 与 probe18 准备 v1（3DA 12ch / 44,472 B）

> 日期：2026-12-22 · 归属：声学引擎线 · 状态：**准备/待执行（未实测）**
> 目标车：`R3258H241597`（阿维塔 06 车机 `ICHU3200E16-ADV`，Android 12 / API 31，user 12，无 root）
> 适用版本：AURORA-06 **0.2.8**（`versionName=0.2.8` / `versionCode=10`，基线 main `fcadff3`；实际装车包以出包 commit / sha256 为准）
> 边界：本文只定义实车 A/B、麦克风测量与 probe18 的准备口径；**不改代码、不改契约、不调 EQ 参数、不做听感判定**。原厂 SDK 反射、快照与恢复由原厂系统集成工程师负责；12 路→25 喇叭 `physical/delay_ms/polarity` 未闭环前不填写猜测值。
> 相关条目：`PND-AUDIO-037`（盲听 A/B）、`PND-AUDIO-035`（校准麦基线）、`PND-AUDIO-052`（M1c 实车待验）、`PND-AUDIO-053`（16ch 实车待验）、`PND-AUDIO-001`（150 包）、`PND-AUDIO-002`（12ch 回采）、`PND-AUDIO-008`（长播/切换）、`PND-AUDIO-057`（中断，owner 豁免）、`PND-AUDIO-042`（mask 日志）、`CON-AUDIO-001/006/007/012/013/019/030/031/032/033`。

## 0. 当前基线与本次要回答的问题

**已确认（历史证据，不重复验证）**

- 3DA 12ch 直出链路本身能打开：HAL DIRECT 线程 12ch/48k/`3DA_16BIT`，曾有 66 包 / 122,298 帧（≈2.55 s）/ `underruns=0` 旁证（`CON-AUDIO-001`）。
- 看门狗误判（未 playing 也计时 6 s → `-101`）在云屿 485 修复并实车通过：只在 `playing` 计时 + 显式切路由清 `failedThisBoot`（`CON-AUDIO-006`）。
- 蓝牙通话态 `MODE_IN_CALL` 下 AudioPolicy 拒绝 3DA direct（`direct output can not be supported when in call`，status `-38`）；487 口径为通话中瞬态回退 2ch、不锁 `failedThisBoot`，挂断 `onRouteReallowed` 重载（`CON-AUDIO-007`）。
- 原厂后级：HYBRID / FACTORY_IN_CHAIN；仅 `surround=1` 激活用户 9 段 EQ，`s2/s3/s5/s7` 屏蔽用户 EQ；默认 `s2` 仍为候选（`CON-AUDIO-004/022/023`）。
- 新引擎 `:engine` 的 3DA/12ch/DSP/16ch 内核只有 JVM 单测；真车出声、150 包、合法包样本 sha、12ch 采集通路均**未验收**。0.2.8 针对 `-1003`/dead track 增加了首包预填、空闲保活、自检失败重建重试一次（`REALCAR-001`），同样**未上真车**。

**本次要回答**

1. 0.2.8 在 `R3258H241597` 上 probe18 全链路是否成立：路由 address、44,472 B 包计数、`-1003`/dead track、volume 1.0f / mask / ENC、冷启 5 次、回退（通话/导航按条件项/豁免口径记录）。
2. 同一台车、同一曲目、同一音量、同一座位下，**原厂 2ch / 我们 3DA flat / 我们 2ch 回退**三态差异如何；3DA 是否绕过原厂 DSP / 限幅 / 保护。
3. 用驾驶 / 副驾 / 后排三测点的麦克风数据与盲听表留下可复核证据；在证据不足时不宣称“音质提升”。

---

## 1. 三态 A/B 口径

| 代号 | 条件 | 输出/路由 | 引擎 DSP | 原厂后级关系（待实测确认） | 用途 |
|---|---|---|---|---|---|
| **A** | 原厂 2ch | 原厂播放器 / 系统 2ch 媒体通路，原厂 DSP 保持测试前快照（默认闭合现场原值） | 不使用本引擎 DSP | 走原厂 2ch 后级（DSP/限幅/保护） | 原厂基线、盲听参照 |
| **B** | 我们 3DA flat | 本 App `open(THREE_DA_12CH)` / `RoutingMode.THREE_DA`，`bus10_3da_out` 直出 12ch 3DA16，44,472 B 包 | **flat**：全通道 `gainDb=0`、`delayMs=0`、`polarity=+1`、PEQ 空、`upmix=off`、无 AutoEQ、无 AUX/氛围；保留安全主 limiter（阈值 −1 dBFS）；`AudioTrack.volume=1.0f`，用户音量走引擎末级 | **待验证是否绕过**原厂 2ch DSP/限幅/保护 | 新引擎 3DA 直出主对象 |
| **C** | 我们 2ch 回退 | 本 App `RoutingMode.STEREO_2CH`（或 3DA 失败后的 2ch 回退），48 kHz / PCM16 / STEREO，`AudioTrack.volume=1.0f` | 与 B 同一 flat 预设与音量（引擎末级数字衰减） | 正常 2ch 媒体通路，**待验证是否仍走原厂后级** | 回退质量、隔离“引擎 2ch vs 引擎 3DA”差异 |

> **解读约束**：若 C 与原厂 2ch 同样经过原厂后级，而 B 绕过原厂后级，则 B 与 A/C 的差异同时包含“引擎 DSP/输出路径”与“原厂后级被绕过”两个因素，**不得直接归因为“新引擎音质更好”**。必须先做 §5.4 的 3DA 绕原厂 DSP/限幅/保护验证，再解释盲听结果。

### 1.1 统一变量（三态必须一致）

- **同车**：`R3258H241597`，同一时段、同一车机系统版本与温度状态；驻车 P 挡、电子手刹，关闭车窗/天窗、空调与座椅通风加热，安静环境。
- **同源/同曲**：优先使用本地无损文件（48 kHz / 24-bit WAV 或 FLAC，放在车机本地），避免在线源码率/网络/风控变化；A 用原厂播放器播同一本地文件；若原厂不能播本地文件，退回同一在线曲目同档位并记录源/解码差异。曲目至少覆盖：人声流行、低频电子/鼓、古典/大动态、现场/声场、女声/高频细节。
- **同片段**：每首选取 20–30 s 片段（记录起止时间、歌词/乐器位置）；三态用同一片段。
- **同音量**：系统媒体音量固定并记录；本 App 引擎 `masterVolume` 固定并记录；**以听音位实测响度对齐**：三态 `LUFS-I`（BS.1770-4）差 ≤1 LU，且真峰值 ≤−1 dBFS；超过 1 LU 时先调整再进盲听，不得直接 A/B（契约 §7.6-3）。
- **同座位**：盲听者坐同一座位（主驾 / 副驾 / 后排至少覆盖三轮中的同一座位；换座位须换一轮并记录）；麦克风固定在同一支架/位置，不随条件移动。
- **同状态**：每次切换前确认路由/模式/预设；原厂快照无漂移（测试前后读回一致）；无其他音频/探针占用。

---

## 2. 前置条件

### 2.1 版本、签名与安装

| 项 | 要求 / 记录 |
|---|---|
| APK | `AURORA06-0.2.8-<commit>.apk`；记录路径（外部）、字节数、sha256；与发布表逐字核对 |
| 包内版本 | `com.xiaota.aurora06`，`versionName=0.2.8` / `versionCode=10`；设置页版本串含 commit |
| 构建提交 | main 基线 `fcadff3` 或实际出包 commit；记录 git sha |
| 签名 | 以 `apksigner verify --verbose --print-certs` 实测证书 subject、证书 SHA-256、v1/v2/v3 方案；历史包为 `CN=Android Debug` 调试证书、仅 v2 签名，**不得假设 0.2.8 相同**。同证书可覆盖安装；不同证书须先卸载（会清应用数据：先备份账号/Cookie/原厂快照与测试文件） |
| 安装 | 车机 `user 12`：HDB 直装或 `adb install -r --user 12`；安装后 `pm path` / `dumpsys package` 复核版本与签名 |
| 车机版本 | `R3258H241597` / `ICHU3200E16-ADV` / Android 12 (API 31) / 系统 `5.2.0.223(SP19C00E100R1P100)`；记录 `getprop ro.build.display.id`、`ro.build.version.sdk`、`am get-current-user` |
| 车机音频状态 | `dumpsys telecom` 无通话；`dumpsys audio` 非 `MODE_IN_CALL`；`dumpsys media.audio_flinger` 无其它 12ch DIRECT/Spatial 占用；记录 `getprop audiocontrol.3da.supported`（口径未验证，仅记录） |
| 环境 | HDB 开启；驻车安全；独占时间窗：暂停/确认无 `com.probe.p22` 等探针抢屏或 force-stop；PC 端 `adb logcat -v time > file` 流式落盘（车机主缓冲约 20 s） |

### 2.2 平板 gate（上车前门禁）

- **0.2.8 平板复测必须 PASS 才放行上车**（平板 `0701205041A00540`，无原厂 SDK、无 `bus10_3da_out`，全程应 `STEREO FALLBACK`）。
- 复测内容：0.2.8 四项修复（OBS-B 换源后进度条 seek 用旧时长；OBS-C 咪咕列表时长 `--:--`；OBS-D QQ authorize 302/gzip 与首启不误弹扫码；OBS-F ENDED→下一首长窗口观察）+ 既有 P0-6 / TAB-10 / RC-106 回归 + 安装/2ch 降级/七源抽测；TAB-09 按 0.2.6 口径由负责人判定（非 owner 豁免）。
- 平板未 PASS 或 APK sha256/版本不一致 → 不上车。

### 2.3 原厂快照与恢复（原厂集成线负责，测试前留底）

- 测试前先读当前原厂 9 段 EQ / surround / loudness / smartVolume / headrest 等开关，保存快照（含读回值与时间戳）。
- **不得覆盖旧值**：12-20 实车快照为 `eq=[1,-1,-1,1,1,1,0,0,0]`、`surround=2`；496 参考口径为 `[2,1,2,4,1,4,6,5,3]`、`surround=1`（`CON-AUDIO-035` 未决冲突）。只读当前值、原样恢复。
- 测试结束 / 异常退出后恢复原厂快照并读回确认；若 `com.huawei.hmsauto.audiocontrol` 不存在 → 相关项记 `N/A`，不得假装执行。

### 2.4 器材与证据

- **必做**：PC 端流式 logcat、`dumpsys media.audio_flinger`、`dumpsys audio`、`dumpsys telecom`、截图/录屏；本地无损测试文件与清单（格式/采样率/位深/sha256）；测试目录与文件命名。
- **条件项**：校准全向测量麦 + 声卡 + 校准文件（`.cal/.txt/.frd`）+ 固定支架 + 声级校准器（SPL）——有则按 §5 全频执行；无则记 `N/A`，用内置/外置麦仅做相对测量并标注 >8 kHz 不可信（`PND-AUDIO-023/035`）。
- **证据四件套**：原始文件路径 + 字节数 + sha256 + 原始 logcat/截图/测量 JSON；大文件（WAV/录屏/长 logcat）放外部归档，仓库只留摘要与 sha256（`PND-AUDIO-061`）。

---

## 3. 执行顺序与失败熔断

| 阶段 | 内容 | 退出条件 | 失败处理 |
|---|---|---|---|
| **S0 准入** | 版本/签名/车机状态、独占窗口、原厂快照留底、日志与器材就绪 | 全部核对通过 | 任一不符 → 不开测；记录原因 |
| **S1 probe18 必做** | §4.1–§4.5、§4.8 的必做项（路由/参数/包计数/冷启 5 次/回退/12ch 存在性） | 必做项全 PASS；能出声且路由稳定 | 任一 fatal FAIL → 停止后续声学/盲听；保留 logcat/audio_flinger 证据回引擎线 |
| **S2 probe18 条件项** | §4.6 通话、§4.7 导航（owner 豁免/条件项）；安全驻车且人工配合时做 | 有记录即退出；未做记 `NOT_RUN/豁免` | 不阻断 0.2.8 最小集；不得判为 PASS |
| **S3 绕原厂验证** | §5.4：3DA 是否绕原厂 DSP/限幅/保护 | 得到“绕过/未绕过/部分/不可判定”及证据 | 无法判定 → 盲听只作探索性，不作结论；先恢复原厂快照 |
| **S4 三点位测量** | §5.1–§5.3：驾驶/副驾/后排，A/B/C 三态 | 每点每态 ≥2 次有效重复；响应/脉冲/相位/失真/声压齐全（无校准麦则标注限制） | 削波、位置移动、重复性差 → 作废重测 |
| **S5 盲听 A/B** | §6：三态盲听表、评分项、统计 | 响度差 ≤1 LU、随机化与记录完整、≥3 轮 | 未达统计或条件不齐 → 结论写“未证明提升/探索性” |
| **S6 收尾** | 恢复原厂快照并读回；导出证据与 sha256；出报告与回填 db | 车机无残留测试态；报告归档 | 快照恢复失败 → 立即记录并联系原厂集成线，列入问题单 |

> **熔断原则**：S1 未通过不进入 S3–S5；测试中听到爆音/破音/明显底噪异常，先停播、保存 logcat 与录音，不继续盲听打分。

---

## 4. probe18 测试卡（实车）

> 目标：验证新引擎 3DA 12ch 在 `R3258H241597` 的真实建轨/打包/输出/回退。状态列当前均为“待执行”。所有命令在 PC 端执行，logcat 建议先 `adb logcat -c` 后流式抓 `adb logcat -v time > P18_xxx_logcat.txt`。

### 4.1 P18-01 路由 address 与设备命中（必做）

**步骤**
1. 冷启 App，抓 `adb shell dumpsys audio | grep -iE "bus10_3da_out|3da"` 与 App logcat（`Avtr3DA` / `AvtrRoute` / `Xiaota3DA`）。
2. 核对设备按 `AudioDeviceInfo.address` 含 `bus10_3da_out` 命中，**不是写死 dev id=29**；若当次 `dev=<其它数字>:bus10_3da_out` 仍算通过，只记录实际 id。
3. 核对 `setPreferredDevice` 后输出路由到同一 address；抓 `dumpsys media.audio_flinger` 中 DIRECT 输出线程。

**通过标准**
- 设备地址命中 `bus10_3da_out`；logcat 出现建轨行（字段以代码实际输出为准，参考）：`Avtr3DA: AudioTrack built ... requestMask=0xB58FC ... halMaskKnown=0x0002D63F enc=1001 sr=48000 ch=12 dev=<id>:bus10_3da_out routed=<id>:bus10_3da_out`。
- `dumpsys media.audio_flinger` 存在 `DIRECT` 线程：48000 Hz、12 ch、AUDIO_FORMAT_3DA_16BIT（`0x3d000001`）、`Total writes >0`、`underruns=0`。

**证据**：`P18-01_audioflinger.txt`、`P18-01_logcat.txt`、设备地址截图/文本。
**失败判据**：未找到 `bus10_3da_out`；建轨失败/回落 2ch；DIRECT 线程不存在或不是 12ch/48k/3DA16；`routed` 不是 3DA 设备。

### 4.2 P18-02 44,472 B 包计数与 150 包自检（必做）

**结构基线（不改协议）**
- 单包：**1853 帧 × 24 B = 44,472 B**；metadata `826` 帧（19,824 B）+ payload `1024` 帧（24,576 B）+ 头 3 帧；magic `0xFFFFAF3D`；`totalChans=12`。
- AudioFlinger `Frames written` 按包计为 `包数 × 1853`（历史 66 包 = 122,298 帧）；按 payload 计为 `包数 × 1024` 帧。150 包 ≈ 3.1–3.2 s（实际以 `durationMs` 为准）。

**步骤**
1. 3DA 路由下调用/触发 `selfTest()`（驻车），记录 `SelfTestReport`：`passed`、`route`、`packetsWritten`、`underrunCount`、`durationMs`、`details`、`degraded/degradedReason`。
2. 同时抓 logcat 与 `dumpsys media.audio_flinger`，记录 `Total writes` / `Frames written` / `underruns` 前后差值；核对 `packetsWritten` 与 `Frames written / 1853`、字节数 `包数 × 44,472` 一致。
3. 若有合规采集/导出通路：保存 ≥1 个合法 44,472 B 包样本，校验 magic、metadata 大小、payload 1024、`totalChans=12`、头 19,896 B，并记录 sha256（`verify_packets.py inspect` 口径）。**无采集通路则标 `BLOCKED` 并写明缺口，不得伪造样本或把 JVM 包当实车包**。
4. 注意 0.2.8 自检首测失败会重建 3DA 轨重试一次；记录 `details` 中是否有 `rebuilt 3DA track and retried once` 及首测失败原因。

**通过标准**
- `selfTest().passed=true`；连续 150 包；`underruns=0`；`shortWrites=0`；无写失败；`packetsWritten=150`（或按实际实现记录并说明）；`durationMs` 与 150 包量级一致；`route=THREE_DA_12CH`。
- 包长 44,472 B；AudioFlinger 的 writes/frames 与包计数核对一致；若采集合法包样本，样本结构与 sha256 记录完整。
- 历史基线只有 66 包/122,298 帧/2.55 s/`underruns=0`，**不构成 150 包验收**。

**证据**：`P18-02_selftest.json/txt`、`P18-02_logcat.txt`、`P18-02_audioflinger_before_after.txt`；合法包样本（如有）+ sha256。
**失败判据**：包大小不是 44,472 B；`underruns>0`/短写/写失败；未达 150 包；`passed=false`；AudioFlinger 帧数/写入计数与包数明显不符；首测失败依赖重建才过但重建原因未记录（记观察并复核）。

### 4.3 P18-03 volume 1.0f / mask / ENC（必做）

| 参数 | 期望值 | 取证 | 失败判据 |
|---|---|---|---|
| `AudioTrack.volume` | **恒 1.0f**，不得用 AudioTrack 缩放；用户音量只走引擎末级 `setMasterVolume`（130 ms 平滑） | logcat/诊断；`dumpsys media.audio_flinger` 轨道 volume；调音量前后对比 | AudioTrack 自身被设为 <1.0 或随用户音量变化 |
| 编码 ENC | **1001**（`AUDIO_FORMAT_3DA_16BIT`） | 建轨日志 `enc=1001`；AudioFlinger format `0x3d000001` | 不是 1001 / 不是 3DA format |
| 采样率 | **48000 Hz** | 建轨日志 `sr=48000`；AudioFlinger 48000 | 非 48k |
| 通道与包长 | **12ch / 44,472 B**；12 路顺序 `FL FR FC LFE BL BR SL SR TFL TFR TBL TBR` | 建轨日志 `ch=12`；DIRECT 线程 12ch；包计数 | 非 12ch；包长非 44,472 B |
| Java request mask | **`0x000B58FC`**（日志可显示 `0xB58FC`） | logcat `requestMask=`；代码常量 | 入参不是 `0x000B58FC` |
| 实际/HAL mask | Java `actualMask` 记录；HAL 实际可能回报 **`0x0002D63F`**（**12 bit，不是 11 bit**，对应 12 路，属正常） | logcat `actualMask=` 与 `halMaskKnown=0x0002D63F`；`dumpsys media.audio_flinger` 的 mask 行 | 实际 mask 不是 12 bit / 与 12 路不符；或未打印实际 mask（`PND-AUDIO-042`） |
| buffer | 记录 `minBuf` 与 `bufBytes=max(minBuf, 6×44,472=266,832)`；核对 `buf=11118f` 历史口径 | 建轨日志 `minBuf=... bufBytes=...` | buffer 异常导致立即写失败/严重 underrun |

**证据**：`P18-03_track-params.txt`（建轨日志 + AudioFlinger 片段）；调一次音量后的复核片段。
**失败判据**：上表任一项不符；HAL 正常回报 `0x0002D63F` 被误判成错误（记录口径即可，不改协议）。

### 4.4 P18-04 `-1003` / dead track 与冷启 5 次（必做）

**背景**
- 冷启建轨后若 AudioTrack 已 play 但无数据，AudioFlinger 约 1.8–3 s 会按 buffer timeout 摘轨，出现 `onAudioException -1003` / `dead IAudioTrack`（`REALCAR-001 ISSUE-02`）。
- 0.2.8 实现（待实车验证）：建轨后同步预填 ≥2 个合法 44,472 B 静音包；播放中应用无写入 >40 ms 时保活线程每 10 ms 写静音包（每 tick 最多 2 包）；自检首测失败重建 3DA 轨并重试一次，重建失败只记 `lastError`、不锁 `failedThisBoot`。

**步骤（5 次冷启）**
1. 每次：`adb shell am force-stop com.xiaota.aurora06` → 清 logcat（`adb logcat -c`）→ 启动 App → 播放一首本地文件 → 观察 ≥10 s → 抓完整 logcat 与 `dumpsys media.audio_flinger`。
2. 记录每次：启动到建轨时间、到首帧出声时间、等待首播期间（建议第 5 次冷启后**延迟 ≥5 s 再起播/自检**，覆盖空轨摘除窗口）、路由、`packetsWritten`、`underruns`、是否出现 `-1003`/`-101`/`dead IAudioTrack`/`onAudioException`、是否触发自检重建、最终是否稳定出声。
3. 复验：每次 grep `-E "1003|dead IAudioTrack|onAudioException|-101|WriteException|Avtr3DA|AudioTrack"`；确认无旧日志混入。
4. 若发生 `-1003` 后自动恢复，也**如实判 FAIL 并保留首测失败 + 重建重试证据**（自动恢复不等于没有发生摘轨）。

**通过标准**
- 5/5 次冷启均无 `-1003`、无 `dead IAudioTrack`、无 `-101`；路由稳定 3DA；selftest（如调用）`passed=true` 且无需依赖“首测失败重建”作为常态。若某次发生首测失败重建后 passed，单独标观察并交引擎线复核。

**证据**：`P18-04_coldboot_r1..r5_logcat.txt`、`P18-04_coldboot_r1..r5_audioflinger.txt`、冷启记录表。
**失败判据**：任一次出现 `-1003` / `dead IAudioTrack` / `onAudioException -1003` → **P0 FAIL**；任一次回落 2ch 且非预期；或第 5 次延迟起播仍被摘轨。

### 4.5 P18-05 3DA ↔ 2ch 回退与手动切换（必做）

**步骤**
1. 播放中切 `RoutingMode.STEREO_2CH` → 触发 reconfigure/reload 当前曲（`routeSet` 只写偏好，sink 只在 `configure()` 选路，必须 reload）→ 确认 2ch 出声、`status().route=STEREO_2CH`、UI 胶囊 `STEREO FALLBACK`、`fallbackReason` 是否有值及文案合理；听/录切换瞬间有无爆音。
2. 再显式切回 `RoutingMode.THREE_DA`（或 `AUTO`）→ reload → 确认 `failedThisBoot` 被清、3DA 重建成功、恢复 3DA 出声与胶囊 `12CH · 48K · 3DA`。
3. 若具备写失败注入/故障注入条件：触发运行期 3DA 写失败或 6 s 看门狗（仅 `playing` 计时）→ 确认自动切 2ch、`status().route=STEREO_2CH`、`fallbackReason` 非空；依次触发 `onRouteChanged(status)` 与 `onFallbackResync(positionUs)`；`seekTo(positionUs/1000)` 回到失败位置继续播、无爆音；本次进程锁 2ch，AUTO 不再重试 3DA，直到显式切路由或重启。
4. 检查诊断 JSON：`route/routingMode/engineMode/packetsWritten/underruns/shortWrites/fallbackReason/lastError` 与 logcat 一致。

**通过标准**
- 手动切 2ch/3DA 生效（reconfigure/reload 后）；显式切路由清 `failedThisBoot`；回退后 `fallbackReason` 非空、2ch 自检 `passed=true, degraded=true`（2ch 是合法降级路由）；回调与 seek 位置正确；全程无爆音/崩溃。

**证据**：`P18-05_route-switch_logcat.txt`、`P18-05_route-switch_audioflinger.txt`、`P18-05_diagnostics.json`、切换录屏/截图。
**失败判据**：切 2ch/3DA 不生效或必须杀进程；回退锁死且显式切路由不清锁；无 `fallbackReason`；回退后 seek 错位；切换爆音/崩溃。

### 4.6 P18-06 通话（条件项，owner 豁免）

> **口径**：通话/中断矩阵按 owner 2026-12-21 决定为「owner 豁免 / 不要求」，本轮**不计入 0.2.8 NO-GO**；但在安全驻车且有第二部手机配合时按下列步骤记录（`PND-AUDIO-057` / `CON-AUDIO-007`），未做记 `NOT_RUN / 豁免`。

**步骤**
1. 蓝牙配对测试手机；播放中拨打/接听，保持 10–20 s 后挂断，重复 ≥3 次（来电/去电/挂断）。
2. 记录 `dumpsys telecom`（HFP Call ACTIVE）、`dumpsys audio`（`MODE_IN_CALL`）、AudioPolicy 日志（`direct output can not be supported when in call` / status `-38`）。
3. 观察：通话中是否瞬态回退 2ch、`failedThisBoot` 是否保持未锁、挂断后是否 `onRouteReallowed` 重新配置并恢复 3DA；是否出现 `-1003`/崩溃/爆音。

**期望（参考历史 486/487，非新引擎已验证结论）**：通话中 3DA 被拒 → 瞬态 2ch 且不锁；挂断后重载当前曲可回 3DA；不自动续播（按焦点语义）。
**失败判据（若执行）**：通话中崩溃/爆音；误锁 `failedThisBoot`；挂断后无法恢复或需要重启；记录未完成（未做不判 FAIL，记豁免）。

### 4.7 P18-07 导航播报（条件项，owner 豁免）

> 同上，属中断矩阵，owner 豁免/不要求，不计 NO-GO；有人工条件时记录。

**步骤**
1. 播放中触发导航播报/TTS（或驻车设置一段导航提示；注意 `bus0_media` 与 `bus1_navigation` 物理分离口径为 `VEH-AUDIO-006` 未验证）。
2. 记录播报前/中/后：3DA 路由、`dumpsys audio`、`dumpsys media.audio_flinger`、是否被暂停/duck/混音、播报结束是否恢复、有无爆音。

**期望（待验证）**：导航在独立 bus 混音、不经本 App DSP；3DA 路由不丢或可恢复；无爆音/崩溃。
**失败判据（若执行）**：3DA 被永久打断/锁 2ch；爆音/崩溃；记录未完成不判 FAIL，记豁免。

### 4.8 P18-08 12ch 出声与逐路存在性（必做）

**步骤**
1. 用测试音（`440+c×80 Hz`，c=0..11）或 p22 scan 口径逐通道输出 12 路，外采/近场确认每路可辨；记录每路频率/顺序与包长 44,472 B。
2. 仅作**存在性**与顺序验证；25 喇叭物理映射、延时/相位、完整 12ch 回采为条件项（`PND-AUDIO-002/004/031`），不得用单麦存在性代替。

**通过标准**：12/12 路独立可辨；顺序 ≡ `FL FR FC LFE BL BR SL SR TFL TFR TBL TBR`；包长 44,472 B；无爆音/underun。
**失败判据**：任一路无声/错位；包长不符；underun 激增。

### 4.9 probe18 汇总与闸门

| 编号 | 项 | 类型 | 结果（待填） | 证据 |
|---|---|---|---|---|
| P18-01 | 路由 address / DIRECT 线程 | 必做 | | |
| P18-02 | 44,472 B 包计数 / 150 包自检 / 合法包样本 | 必做（样本有通路时） | | |
| P18-03 | volume 1.0f / mask / ENC / buffer | 必做 | | |
| P18-04 | `-1003`/dead track / 冷启 5 次 | 必做 | | |
| P18-05 | 回退 / 手动切路由 / 诊断 | 必做 | | |
| P18-06 | 通话 | 条件项（owner 豁免） | | |
| P18-07 | 导航 | 条件项（owner 豁免） | | |
| P18-08 | 12ch 出声 / 逐路存在性 | 必做 | | |

**闸门**：P18-01/02/03/04/05/08 任一 FAIL → **probe18 FAIL**，停止后续声学与盲听；P18-06/07 未做或异常只记录，不阻断 0.2.8 最小集。

---

## 5. 麦克风测量（驾驶 / 副驾 / 后排）

### 5.1 测点与摆位

| 测点 | 位置 | 摆位要求 | 重复 |
|---|---|---|---|
| **M1 主驾** | 主驾耳位 | 座椅调到固定档位并记录（靠背/坐垫/头枕）；麦头位于头枕前方中心、人耳高度（记录离地/离坐垫实测 cm），0° 朝车头；离头枕/座椅 5–10 cm 避免贴面反射 | 每态 ≥2 次（建议 3 次） |
| **M2 副驾** | 副驾耳位 | 副驾座椅同姿态固定，摆位/高度/朝向与 M1 一致，记录 cm | 每态 ≥2 次（建议 3 次） |
| **M3 后排** | 后排中央（优先）或后排左/右耳位 | 后排座椅固定；麦头同高度、0° 朝前；若做左右耳分别记录；优先后排中央便于三态一致 | 每态 ≥2 次（建议 3 次） |

- 三态切换时**麦克风与支架完全不动**；每次测点拍照记录（含卷尺/参考物）。换测点按 M1→M2→M3 固定顺序。
- 记录：车型/VIN 后段脱敏、日期时间、座位档位、麦型号/序列号/校准文件 sha256、声卡增益、采样率/位深、车内温度、门窗/空调状态、执行人。

### 5.2 采集信号与设置

- **录音链**：48 kHz / 24-bit（或与校准文件一致）；关闭降噪/AGC/蓝牙麦；输入增益调到参考信号峰值约 −12～−6 dBFS 不削波；记录增益设置。校准全向麦 + 校准文件用于全频（20 Hz–20 kHz）；内置麦仅 20–8000 Hz 可信（>10 kHz 不可信，`PND-AUDIO-023`）。
- **信号序列（每态每点）**：
  1. 30 s 本底噪声（全静音，空调/风扇关）；
  2. 1 kHz −20 dBFS 立体声参考音（LUFS/SPL 校准，同时记录引擎 `lufsI/truePeakDb`）；
  3. ESS 对数扫频 20 Hz–20 kHz（或 20 Hz–16 kHz，标注范围），2–5 s，≥2 次重复（用于 IR/频响/相位/失真）；
  4. 粉噪 30 s（频响/声压/一致性交叉核对）；
  5. 失真测试音：50/100 Hz、1 kHz、8 kHz 单音（如 1 kHz −6 dBFS）；
  6. 动态/限幅测试：−6/0 dBFS 阶跃或 +6 dB 过载片段（检查限幅/压缩/削波）。
- 三态 A/B/C 各完整跑一遍相同序列；任何一次削波（0 dBFS 顶）或明显环境干扰（开关门/说话/风）该次作废重测。

### 5.3 指标与记录表

| 指标 | 定义/处理 | 记录/判据 |
|---|---|---|
| **频响** | 去卷积/FFT，20 Hz–20 kHz 1/3 oct（保留原始曲线/1/12 oct）；分别记录各测点各态 | 曲线与 A 的差值（dB）；20–8000 Hz 重复性 ≤0.5 dB；>8 kHz 仅校准麦有效；无校准麦标注不可信 |
| **脉冲响应** | ESS 去卷积得 IR，保存原始 IR（WAV/CSV）；读峰值位置、早期反射（10–40 ms 窗口）、EDC/RT60（如可算） | IR 文件 + 峰值/反射时间/RT60；三态对比；位置移动或 SNR 不足作废 |
| **相位** | 由 IR/传递函数得 wrapped/unwrapped phase、群延时、极性（脉冲首峰符号） | 相位曲线/群延时；检查 120 Hz 以下与全频一致性；极性不一致需定位（不猜） |
| **失真** | THD / THD+N（50/100 Hz、1 kHz、8 kHz 及扫频）；同时记录削波/限幅迹象 | 数值/曲线；与 A 对比；异常升高或削波即记录并复核 |
| **声压/响度** | 有 SPL 校准器 → dBSPL（dBA 注明）；同时记录 BS.1770-4 `LUFS-I`、真峰值 `dBTP`、本底噪声 | 每点每态 `LUFS-I / TP / dBSPL(或 dBFS 相对值) / 本底`；A/B/C 响度差 ≤1 LU |
| **通道/映射** | 仅记录存在性与顺序；physical/delay_ms/polarity 未闭环前保持 TBD | 引用 P18-08；不得填猜测值 |

### 5.4 记录 3DA 是否绕原厂 DSP / 限幅 / 保护

> 背景：3DA 为 `bus10_3da_out` DIRECT 12ch 直出，**预期**绕开原厂 2ch 后级 DSP/限幅/保护；但这是待验证假设，不是已证结论。原厂 EQ 结论只到 20–8000 Hz（`CON-AUDIO-023`）。

**测试 T1：原厂用户 EQ 注入（`surround=1` 才激活用户 9 段 EQ）**
1. 读原厂快照并留底；将原厂切到 `s1`，9 段写平并读回；再对代表频段（如 125 Hz、1 kHz）写 ±3 dB，读回确认。
2. 在同一测点 M1、同一音量下，分别测 B（3DA flat）与 C（我们 2ch 回退）、A（原厂 2ch）的频响；对比加 EQ 前后的目标频段变化。
3. 判定：
   - B 的目标频段变化 <0.5 dB（在重复性内），而 C/A 出现 ≥1 dB 预期方向变化 → **3DA 绕原厂用户 EQ**；
   - B 出现 ≥1 dB 预期方向变化 → **未绕过（在链）**；
   - 0.5–1 dB → 部分/不可判定，增大写入或换频段复测。
4. 测试后恢复原厂快照并读回。

**测试 T2：原厂声场/开关状态**
- 在 B 播放时切换原厂 `surround`（如 `s1↔s2`，必要时 `s5/s7`），记录同测点频响变化；已知 s1/s3/s5/s7 在 2ch 路径有 5 dB 级染色指纹（`CON-AUDIO-017`），若 B 无对应变化 → 支持绕过声场；若 B 跟随变化 → 原厂声场在链。
- 可选：写 loudness/smartVolume/volumeAdaptive/headrest 0↔1（已知 2ch 稳态差 ≤0.3 dB，`CON-AUDIO-018`）；C/A 作方法对照。

**测试 T3：限幅/保护/音量**
- 同一输入序列在三态下做电平阶跃/+6 dB 过载与瞬态，记录麦克风测得的输出峰值、压缩/限幅拐点、THD、真峰值；同时看引擎 `limiter`/`truePeakDb` 与 `dumpsys`。
- 改变系统媒体音量（如两档）记录 B 与 C 输出声压变化：确认 3DA 是否受系统媒体音量/原厂音量保护影响；**`AudioTrack.volume` 恒 1.0f 不变**，用户音量走引擎末级。
- 判定：B 无原厂限幅/保护迹象且只在引擎 limiter（−1 dBFS）处受控 → **绕原厂限幅/保护**；B 出现与 2ch 同阈值压缩/保护 → **在链/部分**；无法区分 → **不可判定**并记录原因。

**记录表（实测后填）**

| 项目 | B 3DA flat | C 我们 2ch 回退 | A 原厂 2ch | 结论（绕过/未绕过/部分/不可判定） | 证据 |
|---|---|---|---|---|---|
| 原厂 9 段用户 EQ（s1 ±3 dB） | | | | | |
| 原厂 surround（s1↔s2 等） | | | | | |
| loudness/smartVolume/volumeAdaptive/headrest | | | | | |
| 原厂限幅/保护/压缩 | | | | | |
| 系统媒体音量/原厂音量控制 | | | | | |

> 结论只写“实测观察到什么”；不根据代码或猜测填“绕过”。若 B 的输出在 20–8k 与 A/C 显著不同，必须在盲听结论中标注“含原厂后级差异混杂”。

### 5.5 测量有效性/失败判据

- 麦克风削波（峰值顶到 0 dBFS）、本底噪声过高/环境干扰、测试中位置移动、未记录校准文件/增益 → 该次数据作废重测。
- 20–8000 Hz 重复性 >0.5 dB 且无合理解释 → 重测；>8 kHz 无校准麦却下结论 → 无效。
- 未恢复原厂快照/读回不一致 → 后续数据无效并立即恢复。
- 三态响度差 >1 LU 直接做盲听 → 盲听数据无效。

---

## 6. 盲听 A/B 设计（盲听表与评分项）

### 6.1 盲法流程

1. **材料**：至少 5 段，覆盖人声流行、低频电子/鼓、古典/大动态、现场/声场、女声/高频细节；每段 20–30 s、同一片段；记录曲名/版本/文件格式/采样率/解码路径/sha256。
2. **对齐**：三态先按 §1.1 统一音量并在听音位测 `LUFS-I`/`TP`，保证 A/B/C 两两 ≤1 LU；记录实际值与调整过程。
3. **随机化**：由不参与听音的第三人/脚本把 A/B/C 映射为 `X/Y/Z` 或每轮 `X/Y` 随机对（记录随机种子/封存映射表）；听者不知道映射，执行人也不在听者面前揭盲；同一听者各轮顺序重新随机。
4. **播放**：每对按 `X→Y` 与 `Y→X` 各播一次（中间静音 2 s），同座位、同音量；每次只播同一片段；切换无爆音/卡顿；若出现缓冲/网络中断，该次作废重测。
5. **作答**：听者先答偏好（X/Y/无差别）、置信度、是否正确识别（如做 ABX），再逐项 1–5 分；记录原话。全部完成后统一揭盲并登记。
6. **规模**：每名听者至少 3 轮（每轮覆盖不同片段/座位可分别记录）；建议 ≥3 名听者。**只有 1 名听者或不足 3 轮 → 只可记探索性意见，不得对外宣称提升。**

### 6.2 盲听表

**场次信息**

| 字段 | 填写 |
|---|---|
| 日期/时间 / 执行人 / 记录人 | |
| 听者 ID / 听音经验（无/业余/专业） / 是否车主 | |
| 座位（主驾/副驾/后排） / 座椅档位 | |
| 系统媒体音量 / 引擎音量 / 三态实测 LUFS-I / TP | |
| 曲目/版本/格式/片段起止 / 文件 sha256 | |
| 随机化方式 / 种子 / 映射封存位置 | |
| 原厂快照状态（测试前读回） / 是否已确认 | |

**逐轮偏好与评分表（每轮 1 行；揭盲后回填实际条件）**

| 轮次 | 听者 | 座位 | 片段 | 呈现对（X/Y） | 实际映射（揭盲填） | 偏好（X/Y/无差别） | 置信度 1–5 | 是否听到爆音/底噪/异常 | 频响平衡 | 低频干净度/量感 | 人声清晰度 | 高频细节/顺滑 | 声场宽度/结像 | 失真/毛刺 | 响度一致性 | 耐听度 | 总评分 1–5 | 原话/备注 |
|---|---|---|---|---|---|---|---|---|---|---|---|---|---|---|---|---|---|---|
| R1 | | | | | A= ; B= ; C= | | | | | | | | | | | | | |
| R2 | | | | |  | | | | | | | | | | | | | |
| R3 | | | | |  | | | | | | | | | | | | | |

**ABX / 偏好汇总表**

| 统计项 | 数值 |
|---|---|
| 总试听次数 / 有效次数 | |
| ABX 正确次数 / 正确率 | |
| 偏好 A / 偏好 B / 偏好 C / 无差别 次数 | |
| 逐听者是否一致（重复性） | |
| 统计检验（二项检验/sign test，p 值，注明样本量） | |
| 结论（可辨差异 / 偏好 / 未证明提升 / 探索性） | |

### 6.3 评分项定义（1–5 分）

| 评分项 | 关注点 | 1 分 | 3 分 | 5 分 |
|---|---|---|---|---|
| 频响平衡 | 三频是否均衡、有无明显凹陷/突起、人声是否被埋 | 明显失衡/刺耳或闷糊 | 中性、可接受 | 平衡自然、各频段协调 |
| 低频干净度与量感 | 下潜、弹性、速度、是否轰鸣/浑浊/拖尾 | 浑浊/拖尾/无下潜 | 一般 | 干净、有弹性、量感合适 |
| 人声清晰度与自然度 | 中频结像、齿音、厚度、是否发虚 | 发虚/鼻音/齿音重 | 一般 | 清晰自然、位置稳定 |
| 高频细节与顺滑度 | 细节、空气感、毛刺、刺耳 | 毛刺/发尖/暗淡 | 一般 | 细节足且顺滑 |
| 声场宽度与结像 | 左右宽度、前后层次、声像稳定、包围感 | 挤/偏/定位乱 | 一般 | 宽广、结像清晰 |
| 失真/毛刺/底噪 | 破音、爆音、底噪、开关切换声 | 明显失真/底噪 | 轻微 | 干净无失真 |
| 响度一致性 | 与其它态切换时响度是否突变、动态是否被压 | 明显音量跳变 | 基本一致 | 切换自然、动态合理 |
| 长时间耐听度 | 连续听 10–15 min 是否疲劳/刺耳/胸闷 | 很快疲劳 | 可听一段时间 | 长时间舒适 |
| 总体偏好 | 是否愿选它作为当前基线 | 明显不要 | 无差别/可接受 | 明显偏好 |

- **评分口径**：1=明显差/不可接受，2=较差，3=中性/无差别，4=较好，5=明显好；盲听时只描述听感，不告知条件名。
- **结论门**：未达到预设重复性/显著性或样本量不足时，报告写“未证明提升/探索性”，不得写“音质质的提升”；不得用仪器曲线替代人耳盲听结论，也不得用盲听替代客观测量（两者并列报告）。
- 记录异常：任何爆音、泵动、音量跳变、底噪、切歌/切路由杂音均写入备注并附时间戳/logcat。

---

## 7. 证据归档与结果汇报模板

### 7.1 目录与命名（建议）

```text
evidence/<YYYYMMDD>-REALCAR-AB-01/
├─ apk/                 # 外部：APK 文件 + sha256（不入库）
├─ logs/                # P18-01..08 logcat / dumpsys / telecom
├─ screenshots/         # 路由胶囊、诊断、自检、版本页
├─ audio/               # 盲听/测量原始 WAV、IR（大文件外部归档）
├─ measurement/         # 频响/脉冲/相位/失真/声压 CSV/JSON + 校准文件 sha
├─ blind/               # 盲听表、随机映射封存、评分统计
├─ summary.md           # 结论、缺口、失败项
├─ metrics.json         # run_id/device/commit/apk_sha256/tests/artifacts
└─ manifest.sha256      # 全部文件字节数 + sha256 清单
```

### 7.2 结果摘要（实测后填）

| 项 | 结果 | 证据 | 备注 |
|---|---|---|---|
| APK 版本/commit/sha256/签名 | | | |
| 平板 gate 0.2.8 | | | |
| P18-01..05/08 必做 | | | |
| P18-06/07 条件项（通话/导航） | | | owner 豁免/不计 NO-GO |
| 3DA 是否绕原厂 DSP/限幅/保护 | | | 引用 §5.4 表 |
| M1/M2/M3 测量有效性 | | | 校准麦/内置麦限制 |
| 盲听结果与统计 | | | 是否达到结论门 |
| 原厂快照恢复读回 | | | |

### 7.3 测试后回填（不在本次文档改动内）

- 按结论性质更新 `PND-AUDIO-001/002/008/035/037/052/053/057` 与 `docs/引擎_真车验收清单_v1.md`；实测结论需带原始产物路径 + 字节数 + sha256（`PND-AUDIO-061`），并同步 `db/index.json`；未证实的只放 `unverified/not_tested`，不得升级为 `verified`。

---

## 8. 明确不做 / 不得宣称

- 本文件不修改任何代码、契约、DSP 参数或原厂参数；不执行原厂反射/快照写入（由原厂集成负责）。
- 不在未实测前宣称“3DA 绕过原厂 DSP/限幅/保护”、不宣称“音质提升”或“优于原厂”；`PND-AUDIO-037` 的结论门未过前只能写“未证明”。
- 不填写 12 路→25 喇叭的 `physical/delay_ms/polarity` 猜测值；不使用 provisional 延时表当调音值。
- 不把 JVM/离线单测、平板结果、云屿 484 的历史旁证当作 0.2.8 真车结论；不把存在性扫描当作完整 12ch 回采。
- 不把 30 分钟长稳与中断矩阵（含通话/导航）计入 0.2.8 NO-GO（owner 2026-12-21 豁免）；但做了就如实记录，未做记 `NOT_RUN/豁免`。
