# 全局 AudioEffect PoC 报告 v1

> 目标：验证**普通 APK**（仅 `MODIFY_AUDIO_SETTINGS`，不 root、不改系统）能否用全局 `AudioEffect` / `Equalizer` 处理**其他音乐 App** 的音频。
> 范围：只做 PoC。**不合并、不改主线、不改 `src/engine`、不改引擎契约、不动 `src/app`**。
> 日期：2026-12-22 · 分支：`poc/global-effect-poc`（基线 main `fcadff3`，未合并）· 目标设备：平板 `0701205041A00540`

---

## 1. 结论（先看）

1. **PoC 已完成并构建出可安装 APK**；但**平板实机测试尚未执行**（本构建环境无平板连接、`adb devices` 为空），因此本报告**不宣称「普通 APK 已能全局处理其他 App 音频」**，最终结论以第 6 节 T0–T7 实测回填为准。
2. **已有证据预判（仅作参考，不替代本轮实测）**：阿维塔 06 车机 `R3258H241597` 历史实测中，`AudioEffect`（Equalizer / Virtualizer / BassBoost）挂 session 0 **API 返回 SUCCESS 但声音不变（静默 no-op）**，见 [VEH-AUDIO-002](file:///workspace/xiaota-music-0q9vke3d/db/vehicle/VEH-AUDIO-002-oem-sdk-rw-deadends.md)、[CON-AUDIO-034](file:///workspace/xiaota-music-0q9vke3d/db/unverified/CON-AUDIO-034-oem-sdk-capability-supplement.md)、[03-cockpit-audio-and-dsp.md](file:///workspace/xiaota-music-0q9vke3d/knowledge/03-cockpit-audio-and-dsp.md)。**平板是独立设备**，本轮用同一套可审计的 PoC 在平板上取原始证据（听感 + `dumpsys`），避免只凭「API 返回 0」误判生效。
3. **判定口径（实测后按此回填结论）**：

| 实测现象（T3–T5，任一音乐 App 播放中） | 判定 | 后续动作 |
|---|---|---|
| 人耳 / 外部测量可复现变化，且 `dumpsys media.audio_flinger` 的目标输出/会话链上出现对应 Equalizer 且 `enabled` | **该设备/该 App 全局 AudioEffect 可用**（限该 ROM 与 App 版本） | 扩展多 App、蓝牙/有线、offload 档位、切歌换 session、延迟/音质与保活验证后再评估是否值得立项 |
| `setEnabled` / `setBandLevel` 返回 SUCCESS、读回正常，但听感与测量无变化（或 dumpsys 看不到对应 chain） | **静默 no-op**（与车机历史结论一致） | 关闭「普通 APK 全局 AudioEffect」路线；产品继续走自有 App 内 DSP + 原厂 SDK（仅车机） |
| session 0 失败/无效，但扫描或手动输入某个 session 可挂载且生效 | **仅 per-session 注入，不是全局** | 记录 session 来源与生命周期（切歌/换 App 是否变化），评估保活、合规与稳定性后再决定是否继续 |
| 音乐 App 的 track 在 offload / direct 线程，effect chain 不在该线程 | **offload / 直出绕过** | 全局 EQ 无法覆盖该播放路径；记录档位/App 差异 |
| 连对照组（本 App 自己的 AudioTrack session）也无变化 | PoC 或设备 EQ 栈问题，先排查对照组 | 换耳机/调音量/确认系统音效设置后重测 T2，不要把「对照组也无效」误记为全局结论 |

---

## 2. 背景与边界

### 2.1 需求原文要点

- 单独分支/目录建最小 Android app（`tools/global-effect-poc`，独立 Gradle 工程，不动 `src/app`），申请 `MODIFY_AUDIO_SETTINGS`；
- 用 `AudioEffect` / `Equalizer` 尝试挂 session 0 或可用的全局输出 session；提供开/关、增益/频段、状态/错误显示；
- 构建 APK + 安装与测试步骤；平板 `0701205041A00540` 上播网易云 / QQ / 酷狗做 A/B；`dumpsys media.audio_flinger` 看 effect chain；确认 offload/直出是否绕过；记录延迟、CPU、崩溃、无效果时的异常；
- 若 session 0 不可用，记录异常并尝试 `AudioEffect.queryEffects()` / 其他 session；不 root、不改系统；
- 环境：Kotlin 2.0.21 / JDK 17 / AGP 8.7.3 / Gradle 8.9 / compileSdk 35 / minSdk 26；仓库无 gradlew，用系统 gradle；
- 只交付 PoC APK + 报告（结论、限制、下一步），不合并。

### 2.2 本次实际改动范围

只新增 `tools/global-effect-poc/**`，未修改 `src/**`、`db/**`、`docs/**`、`tools/README.md`，未引入任何外部库（仅 Android Framework + Kotlin stdlib），未引入 ffmpeg-kit / GPL / AGPL 代码。

### 2.3 历史结论引用

| 来源 | 与本次 PoC 的关系 |
|---|---|
| [VEH-AUDIO-002](file:///workspace/xiaota-music-0q9vke3d/db/vehicle/VEH-AUDIO-002-oem-sdk-rw-deadends.md) | 车机死路清单含「AudioEffect 挂 session 0」；本轮在平板重新取证 |
| [CON-AUDIO-034](file:///workspace/xiaota-music-0q9vke3d/db/unverified/CON-AUDIO-034-oem-sdk-capability-supplement.md) | 明确记录车机上「API 返回 SUCCESS 但声音不变，静默 no-op」——PoC 因此把「API 成功 / 读回」与「实际出声」分开显示、分开记录 |
| [knowledge/03](file:///workspace/xiaota-music-0q9vke3d/knowledge/03-cockpit-audio-and-dsp.md) §3.5 | 车机 `AudioEffect session0` 已判死；另提到第三方音效白名单（`com.tencent.qqmusiccar`、`com.netease.cloudmusic.hwcar`），可作为平板结果异常时的排查线索 |
| [安装与抓日志说明_v1.md](file:///workspace/xiaota-music-0q9vke3d/docs/安装与抓日志说明_v1.md) | 平板手动装包、logcat / crash / dumpsys 命令与证据命名沿用该口径 |

---

## 3. PoC 设计

### 3.1 工程结构

```text
tools/global-effect-poc/          ← 独立 Gradle 工程（settings.gradle.kts 自带，不接入 src/）
├── settings.gradle.kts
├── build.gradle.kts              ← AGP 8.7.3 / Kotlin 2.0.21
├── gradle.properties
├── app/
│   ├── build.gradle.kts          ← applicationId com.xiaota.globaleffectpoc，minSdk 26 / target 35
│   └── src/main/
│       ├── AndroidManifest.xml   ← 仅 MODIFY_AUDIO_SETTINGS
│       ├── res/layout/activity_main.xml
│       ├── res/values/strings.xml
│       └── java/com/xiaota/globaleffectpoc/
│           ├── MainActivity.kt   ← UI、日志、CPU 采样、操作编排
│           ├── EffectEngine.kt   ← Equalizer 挂载 / 开关 / 频段 / 预设 / 探测 / queryEffects
│           └── TonePlayer.kt     ← 自带测试音 AudioTrack（对照组）
├── README.md                     ← 构建与界面速查
├── REPORT.md                     ← 本报告
└── dist/global-effect-poc-debug.apk  ← 交付 APK（.gitignore 忽略 *.apk / dist/，不入库）
```

### 3.2 需求 → 实现对照

| 需求 | PoC 实现 |
|---|---|
| 申请 `MODIFY_AUDIO_SETTINGS` | Manifest 声明（普通权限，安装即授予）；界面顶部实时显示「已授予/未授予」，未授予时请求一次并记录结果 |
| 挂 session 0 | 「尝试挂载 session 0」按钮 → `Equalizer(0, 0)`，记录构造结果 / 异常类名与 message / 耗时 / `effectId` / `hasControl` / `enabled` / 频段数 / 范围 / 预设数 |
| 尝试其他 session | ① 目标 session 输入框可挂任意 session；② 扫描范围（默认 1..64）逐个 `Equalizer(0, sid)`，成功即记录并释放；③ `AudioManager.generateAudioSessionId()` 生成未使用 session 并探测能否创建；④ `AudioEffect.queryEffects()` 列出系统支持的 effect 描述（模板/引擎，**不是实例或链路**） |
| 开/关 | `Switch` → 对**所有已挂载实例**调用 `setEnabled`，显示返回码（`SUCCESS` / `ERROR_BAD_VALUE` / `ERROR_DEAD_OBJECT` 等）与 `getEnabled()` 读回、`hasControl()`；若返回 SUCCESS 但读回与请求不一致，日志标「⚠ 疑似静默 no-op / 失去控制」 |
| 增益/频段 | 动态生成每频段滑杆（步进 100 mB = 1 dB，范围取 `bandLevelRange`）；松手调用 `setBandLevel` 并读回 `getBandLevel`，读回不一致标 ⚠；另有「全平 0 dB / 全部最低 / 全部最高」一键对比按钮和系统预设应用（`usePreset`） |
| 状态/错误显示 | 顶部状态栏（session / effectId / enabled / hasControl / bands）+ 频段区状态 + 底部日志（时间戳，自动落盘 + 可复制 + 可清空） |
| 对照组（防误判） | 内置测试音：`AudioTrack` 48 kHz 立体声 PCM16，200 Hz + 1 kHz + 6 kHz 低电平叠加；可把 Equalizer 挂到本 App 测试音 session 并同步当前增益，用来验证「设备 EQ 本身有效、PoC 代码有效」。全局挂不上时也能用对照组单独调滑杆 |
| 延迟 / CPU | UI 显示挂载耗时、`setEnabled` 耗时、`setBandLevel` 最近/平均/最大耗时（n 次）；`/proc/self/stat` 2 s 采样本进程 CPU（单核 100% 口径）；audioserver CPU 需按第 6 节用 adb 看 |
| 崩溃 / 异常记录 | 所有 `Equalizer` / `AudioEffect` / `AudioTrack` 调用 try/catch `Throwable`，异常类名 + message + 耗时写日志；日志同步写入 `Android/data/com.xiaota.globaleffectpoc/files/logs/poc_log.txt` 便于 `adb pull`；崩溃由 adb `-b crash` 兜底 |
| 不 root / 不改系统 | 仅使用公开 Android SDK API（compileSdk 35 的 `android.jar` 校验；无反射、无 hidden API、无 root、无系统设置写入） |

### 3.3 探测与判读设计

- **session 0**：`Equalizer(priority=0, audioSession=0)`。构造失败 → 记录异常；构造成功 → 只说明 API 层可创建，**是否真正作用于目标输出必须看听感 + `dumpsys`**。
- **扫描 1..N**：每个 session 构造后立即 `release()`（不调用 `setEnabled`，不改系统）。判读提示已写入界面：
  - 若范围内**全部成功** → 说明该 ROM 的 `createEffect` 不校验 session 是否存在，成功列表不能直接当「活跃 session」；
  - 若**仅部分成功** → 成功项更可能是正在播放的 session（再用 `dumpsys` 与听感确认）。
- **generateAudioSessionId()**：未播放音频的新 session；若也能成功创建，进一步说明仅「能建 effect」不等于「有音频经过」。
- **queryEffects()**：返回系统 effect 描述列表（name/type/uuid/implementor/connectMode），用于确认设备支持哪些 effect 引擎、是否被 OEM 裁剪；不代表当前有挂载实例。
- **静默 no-op 识别**：`setEnabled` 返回码 / `getEnabled` 读回 / `hasControl` / `setBandLevel` 读回 / `dumpsys` chain / 听感，五个维度分开显示，不合并成「成功」。
- **线程模型**：所有 `AudioEffect` 操作在单线程 `poc-effect-op` 串行执行，结果以 snapshot 回传 UI；主线程不做 native effect 调用，避免扫描 64 个 session 时 ANR。
- **生命周期**：`onPause/onStop` 不释放 effect（便于切到音乐 App 后保持生效）；`onDestroy` 释放并关闭 worker。**未做前台服务保活**，见第 8 节限制。

---

## 4. 构建与 APK 校验

### 4.1 构建环境与命令

```bash
export JAVA_HOME=<JDK 17 路径>          # 本次：/home/trae/tools/jdk-17.0.21.1+2
export ANDROID_HOME=<Android SDK 路径>   # 本次：/home/trae/tools/android-sdk（platforms/android-35，build-tools 35.0.0）
export PATH=$JAVA_HOME/bin:<gradle-8.9>/bin:$PATH
cd tools/global-effect-poc
gradle :app:assembleDebug --no-daemon
```

版本：Kotlin 2.0.21 / JDK 17.0.21.1 / AGP 8.7.3 / Gradle 8.9 / compileSdk 35 / minSdk 26 / targetSdk 35。
依赖：仅 Kotlin stdlib（无 AndroidX / Compose / 第三方库 / native 库）。

### 4.2 APK 信息（已校验）

| 项 | 值 |
|---|---|
| 文件 | `tools/global-effect-poc/dist/global-effect-poc-debug.apk` |
| 大小 | 927,415 字节 |
| sha256 | `7bfb4feac7ee26040e9e317a859f77ffaf3f3829bdf1e28be76421b8a28b96e8` |
| 包名 | `com.xiaota.globaleffectpoc` |
| versionName / versionCode | `0.1.0-poc` / `1` |
| minSdk / targetSdk / compileSdk | 26 / 35 / 35 |
| 权限 | 仅 `android.permission.MODIFY_AUDIO_SETTINGS` |
| 启动 Activity | `com.xiaota.globaleffectpoc.MainActivity` |
| 签名 | debug 签名，APK Signature Scheme v2 通过（无 v1/v3）；证书 SHA-256 `717ceba4d0205f132ddd758f74a05c87e4238fef219f5a311e6bbaabfd7a50e1` |
| native 库 | 无（仅 dex + 资源） |

> Debug 签名仅供 PoC 侧载，不可发布；与 `com.xiaota.aurora06` 包名不冲突，可独立安装/卸载。

---

## 5. 安装步骤（平板 `0701205041A00540`）

### 5.1 手动安装（不依赖 adb）

1. 把 `global-effect-poc-debug.apk` 复制到平板（U 盘 OTG / 文件管理器 / MTP 传到 `Download/`）。
2. 平板 `设置 → 安全/隐私 → 安装未知应用`，允许文件管理器或浏览器安装未知应用。
3. 文件管理器点按 APK 安装（首次需确认「继续安装」）。
4. 打开 **GlobalEffect PoC**；确认顶部显示 `MODIFY_AUDIO_SETTINGS: 已授予`。
5. 可选：`设置 → 应用 → GlobalEffect PoC` 核对版本 `0.1.0-poc`；测试结束可直接卸载，不影响小塔音乐/云屿。

### 5.2 可选：adb 安装与核对

```bash
adb install -r tools/global-effect-poc/dist/global-effect-poc-debug.apk
adb shell dumpsys package com.xiaota.globaleffectpoc | grep -iE "versionName|versionCode|MODIFY_AUDIO_SETTINGS"
adb shell am start -n com.xiaota.globaleffectpoc/.MainActivity
```

> 测试前建议按仓库 [安装与抓日志说明_v1.md](file:///workspace/xiaota-music-0q9vke3d/docs/安装与抓日志说明_v1.md) §2 打开开发者选项、调大日志缓冲区、保持屏幕常亮。测试包可留档：`adb shell pm path com.xiaota.globaleffectpoc`。

---

## 6. 测试步骤（T0–T7）

> 全程固定条件：媒体音量固定（建议 50%）、关闭系统/原厂音效与音乐 App 内音效（如网易云「鲸云音效」、QQ 音乐「臻品音效/音效」、酷狗「蝰蛇音效」）、固定同一首歌与同一音质档位；如需客观声学证据，可在平板外接测量麦/录音设备做开/关对照（`screenrecord` 不收录内部音频，不能作为听感证据）。
> 每次测试前清空日志与抓基线：

```bash
adb logcat -c; adb logcat -c -b crash; adb logcat -c -b events
adb shell dumpsys media.audio_flinger > 00_baseline_dumpsys-audio_flinger.txt
adb shell dumpsys media.audio_policy  > 00_baseline_dumpsys-audio_policy.txt
```

### T0 安装 / 权限 / queryEffects

1. 安装并启动 PoC，截图顶部信息（设备型号、Android 版本、权限）。
2. 点「查询系统支持的 effects（AudioEffect.queryEffects）」。
3. 记录：返回条数、Equalizer 模板是否存在、各 descriptor 的 `name/type/uuid/implementor/connectMode`（见日志）；截图 + 复制日志。
4. 预期：权限已授予；日志出现 `[QUERY]` 行。若 `queryEffects` 异常或返回 0 条，记录异常类名/message 并继续。

### T1 session 0 挂载与 API 结果

1. 点「尝试挂载 session 0（Equalizer）」。
2. 记录（`[ATTACH]` 日志 + `tv_attach_result`）：
   - 成功/失败、耗时（ms）；
   - 失败时异常类名 + message（如 `RuntimeException: init failed`、`IllegalArgumentException`、`SecurityException`）；
   - 成功时 `effectId`、`bands`、`range`（mB）、`presets` 数、`hasControl`、`enabled`。
3. 点「读取状态」核对回读。
4. 点开关「启用效果」→ 记录 `setEnabled` 返回码、`getEnabled()` 读回、`hasControl()`、耗时；再关一次。
5. 截图 + 复制日志（或 `adb pull /sdcard/Android/data/com.xiaota.globaleffectpoc/files/logs/poc_log.txt`）。

### T2 对照组（本 App 测试音）——先证明 PoC 与设备 EQ 有效

1. 暂停网易云/QQ/酷狗，确保环境安静；如 T1 已挂载全局，先点「释放全局」（对照组独立验证更干净）。
2. 点「播放测试音」→ 应听到持续的 200 Hz + 1 kHz + 6 kHz 低电平多频音；记下日志中的 `AudioTrack session=N`。
3. 点「挂载并同步对照组」→ 记录是否成功、bands、range、耗时；默认以「平直 + 启用」挂载（若全局仍挂载，则同步全局当前增益与开关）。
4. 把开关打开（如未启用），点「全部最高」→ 听感应明显变响/变刺（可能削波属预期）；点「全部最低」→ 明显变闷变小；点「全平 0 dB」恢复。拖动单个频段滑杆（如 B1）也应可辨。
5. 记录：听感变化（明显/轻微/无）、`setBandLevel` 延迟（最近/平均/最大）、点「采样 CPU 2s」结果、是否有崩溃/异常。
6. 停止测试音（自动释放对照组）。
7. **判读**：对照组无变化时先排查（换耳机/提高音量/确认 `hasControl=true`、`enabled=true`、读回与滑杆一致），不要直接进入 T3 下全局结论。

### T3 网易云音乐（包名以平板实际为准，通常为 `com.netease.cloudmusic`）

1. 启动 PoC；如已有旧挂载先点「释放全局」；点「尝试挂载 session 0」，在确认启用前保持关闭/全平作为基线。
2. **不要从最近任务划掉 PoC**，切到网易云播放固定曲目（关闭 App 内音效/鲸云音效），保持播放。
3. 用 PC adb 抓「播放中」基线（同时记下播放时间点）：

```bash
adb shell dumpsys media.audio_flinger > T3_netease_playing_dumpsys-audio_flinger.txt
adb shell dumpsys media.audio_flinger | grep -inE "effect|session|offload|direct|compress|track" > T3_netease_playing_audioflinger-key.txt
adb shell dumpsys media.audio_policy | grep -inE "offload|direct|effect" > T3_netease_audio_policy-key.txt
adb logcat -d -v threadtime | grep -iE "AudioFlinger|AudioEffect|Equalizer|audioserver|globaleffectpoc|AudioTrack" > T3_netease_logcat-key.txt
```

4. 回到 PoC（音乐继续播），切换开关 + 点「全部最高」/「全部最低」/「全平」，每步至少听 10 s，记录听感是否变化；再抓一次 `dumpsys`：

```bash
adb shell dumpsys media.audio_flinger > T3_netease_effect-on_dumpsys-audio_flinger.txt
adb shell dumpsys media.audio_flinger | grep -inE "effect|session|offload|direct|compress" > T3_netease_effect-on_audioflinger-key.txt
```

5. 若 session 0 挂载失败或 API 成功但无声：
   - 点「扫描可挂载 session」（1..64），记录成功列表与失败原因统计；
   - 在 `dumpsys` 输出里找网易云 track 的 session / 所在 output thread，把该 session 填进输入框「挂载此 session」，重复 A/B；
   - 点「generateSessionId」观察对未使用 session 是否能创建（区分「不校验 session」与「仅活跃 session 可挂」）；
   - 将无效果时的全部异常（类名/message/返回码/读回）记录到结果表。
6. 记录延迟与 CPU（PoC 的 `tv_perf` + adb）：

```bash
adb shell "top -b -n 1 | grep -iE 'audioserver|mediaserver|globaleffectpoc|netease'"
adb shell dumpsys cpuinfo | grep -iE "audioserver|netease|globaleffectpoc"
```

7. 截图（PoC 状态/日志 + 网易云播放页）+ 复制日志 + 拉日志文件：

```bash
adb pull /sdcard/Android/data/com.xiaota.globaleffectpoc/files/logs/poc_log.txt T3_netease_poc_log.txt
adb logcat -d -b crash -v threadtime > T3_netease_crashlog.txt
```

### T4 QQ 音乐（包名以平板实际为准，如 `com.tencent.qqmusic` / `com.tencent.qqmusiccar`）

重复 T3 步骤，证据前缀 `T4_qqmusic_*`；重点记录：
- 播放中 `dumpsys` 的 output thread 是 Mixer / Offload / Direct 哪一种，effect chain 是否出现在该线程/会话；
- 关闭 QQ 音乐内「臻品音效/全景声/音效」前后是否不同；
- 切歌/暂停再播后 effect 是否仍在（session 是否变化）。

### T5 酷狗音乐（包名以平板实际为准，如 `com.kugou.android`）

重复 T3 步骤，证据前缀 `T5_kugou_*`；特别记录酷狗是否走 offload/直出、是否使用独占/低延迟播放路径。

### T6 多 App 切换 / 后台保活

1. PoC 保持已挂载且 enabled，依次切换网易云 → QQ → 酷狗播放，各听 10 s，记录每个 App 是否有变化、每次 `dumpsys` 中 effect chain 是否仍在。
2. 熄屏 30 s / 打开其他 App 压后台后返回，检查 PoC 进程是否仍在（`adb shell pidof com.xiaota.globaleffectpoc`）以及 effect 是否仍 enabled。
3. 若切后台后被系统回收：记录 `am_proc_died` / `events` 日志与现象（effect 随进程释放），作为「未做前台服务保活」的实测证据。

### T7 稳定性与异常

1. 连续挂载/释放 20 次（可在日志中核对，无崩溃、无 ANR）；`adb logcat -d -b events | grep -E "am_anr|am_crash"` 为空。
2. 输入不存在的 session（如 `999999`）挂载 → 记录异常；未挂载状态点开关/整段设置 → 应提示并忽略，不崩。
3. 测试结束：释放全局 + 停止测试音 + 退出 PoC；确认 `dumpsys media.audio_flinger` 不再残留 `globaleffectpoc` 的 effect（进程退出应自动释放）。
4. 抓崩溃与退出原因：

```bash
adb logcat -d -b crash -v threadtime > T7_crashlog.txt
adb shell dumpsys activity exit-info com.xiaota.globaleffectpoc > T7_exit-info.txt
```

### 证据命名与归档（建议）

```text
T3_netease_playing_dumpsys-audio_flinger.txt
T3_netease_effect-on_audioflinger-key.txt
T3_netease_poc_log.txt
T3_netease_crashlog.txt
T3_netease_shot-01_poc-on.png
T3_netease_shot-02_playing.png
```

大文件/录屏不入库，按仓库证据规范外部归档 + sha256；结论回填 `db/` 时附摘要 + 原始产物位置。

---

## 7. 结果记录表（实测回填模板）

| 用例 | App / 包名 | 曲目 / 档位 / 音量 | 挂载目标 (session) | 构造结果 / 异常 | setEnabled 返回 / 读回 / hasControl | setBandLevel 读回 | dumpsys effect chain / 线程类型 | 听感变化 | 测量变化 | 延迟 / CPU | 崩溃 / 异常 | 判定 | 证据 |
|---|---|---|---|---|---|---|---|---|---|---|---|---|---|
| T1 | —（session 0） | — | 0 | | | | | — | — | | | | |
| T2 | PoC 测试音 | 200+1k+6k | 自身 AudioTrack | | | | | | | | | | |
| T3 | 网易云 | | 0 / 扫描 / 手动 | | | | | | | | | | |
| T4 | QQ 音乐 | | | | | | | | | | | | |
| T5 | 酷狗音乐 | | | | | | | | | | | | |
| T6 | 三 App 切换 / 后台 | | | | | | | | | | | | |
| T7 | 稳定性 | — | — | | | | — | — | — | | | | |

### `dumpsys` 判读要点

- 在 `dumpsys media.audio_flinger` 中找 **Output thread** 段：普通混音为 Mixer 线程（或 primary output），压缩/直出会看到 `offload` / `direct` / `compress` 相关线程或 flag；
- 找 **Effect** 段：记录 effect 的 `name`（如 `Equalizer`）、id、`session`、`enabled`、所在 thread/chain；把「挂载前 / 挂载后 / 开启后」三份输出对比；
- 找活动 **Track** 段：记录音乐 App 的 track session 与所在 thread；如果 track 在 offload/direct 线程而 Equalizer 挂在别的线程/会话，即判定「被绕过」；
- `dumpsys media.audio_policy` 可辅助确认设备是否声明 offload/direct 能力；`adb shell dumpsys audio` 可辅助看播放配置与焦点。

---

## 8. 限制

1. **未在平板实机执行**：本构建环境无设备连接（`adb devices` 无设备），所以本报告给出的是 PoC + 判定流程 + 历史证据预判，不是实测结论；结论必须由 T0–T7 回填。
2. **设备/ROM 相关**：`AudioEffect` 全局会话语义、`audio_policy`、effect 白名单都可能被 OEM 定制（车机历史已知有第三方音效白名单）；平板结果不能直接外推到车机 `R3258H241597` 或其他 ROM。
3. **API 成功 ≠ 生效**：`Equalizer` 构造成功、`setEnabled` 返回 `SUCCESS`、`setBandLevel` 读回一致，都可能是静默 no-op；必须结合听感/测量/`dumpsys`。
4. **扫描是启发式**：若系统不校验 session 存在，扫描会把任意 session 都报「可创建」；不保证对应 `dumpsys` 中的活跃 track。
5. **未做前台服务保活**：切到其他 App 后 PoC 进程处于后台，可能被系统回收（回收即释放 effect）；未做熄屏/长稳测试。
6. **测量与延迟口径有限**：`tv_perf` 只测 API 调用（挂载 / `setEnabled` / `setBandLevel`）耗时，不是音频处理链路延迟；App 只能读自身 `/proc/self/stat` 的 CPU，`audioserver` CPU 需 adb；未内置外部声学测量，听感为主、`dumpsys` 为客观旁证。
7. **单路径、单实例**：未覆盖蓝牙/有线输出、导航/通话打断、多音乐 App 同时播放、媒体焦点切换；未使用反射/hidden API，未尝试 root 或修改系统/音频策略。
8. **Debug 包**：debug 签名，不可发布；仅用于侧载验证。

---

## 9. 下一步

1. **平板实测并回填**：按第 5–7 节完成 T0–T7，至少覆盖网易云 / QQ / 酷狗；产出 `dumpsys`、logcat、崩溃与截图证据。
2. **按第 1 节决策树收口**：
   - **正面（全局生效）**：扩展蓝牙/有线、offload/直出档位、切歌换 session、后台保活（前台服务 `mediaPlayback` + 常驻通知）、长稳与音质/延迟评估；再决定是否单独立项。注意避免与车机原厂 9 段 EQ 双层叠加。
   - **静默 no-op / 失败（大概率，与车机历史一致）**：关闭「普通 APK 全局 AudioEffect」路线，产品继续走自有 App 内 DSP（`:engine` 2ch/3DA）+ 原厂 SDK 开放接口（仅车机）；在 `db/` 新增/更新对应结论并同步 `db/index.json`（带本轮原始证据）。
   - **仅 per-session 生效**：作为「特定会话注入」单独评估，不称为全局音效。
3. **仓库收口**：本分支 `poc/global-effect-poc` 保留 PoC 源码与本报告；是否合入（例如只合报告到 `docs/`、同 `db/` 新增实测条目）由项目负责人按实测结果决定。APK 在 `tools/global-effect-poc/dist/`（已 gitignore），如需长期留档请按证据规范外部归档并记 sha256。
