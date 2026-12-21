# 平板复验报告 · AURORA06 0.2.6（80c8d6b）

- 设备：小米平板 `0701205041A00540`（Android 17 / API 37，3200×2136 横屏；无原厂 SDK、无 `bus10_3da_out`，全程 `STEREO FALLBACK`）
- 依据：《平板复测卡 · 0.2.6（上车前门禁，平板 P0 全部通过才放行上车）》（2026-12-21）
- 被测包：`AURORA06-0.2.6-80c8d6b.apk`（用户附件 `C:\Users\hjklu\Downloads\AURORA06-0.2.6-80c8d6b.apk`）
- 执行日期：2026-12-21 13:5x ~ 14:3x
- 证据目录：`C:\Users\hjklu\carwork\_aurora_qa_026\evidence\`（下文按文件名引用）
- 代码对照：GitHub `18045282605/xiaota-music` @ `80c8d6b`（`src/core/.../player/AuroraPlayer.kt`、`src/app/.../screens/NowPlayingScreen.kt`、`src/core/.../source/SourceKit.kt`，本地副本在 `..\src_ref\`）
- 历史对照：0.2.4 平板验收报告 `平板验收报告_AURORA06-0.2.4_be525a1.md`（NO-GO，PND-AUDIO-063）

> 时钟说明：平板系统时钟比主机慢约 1.8 s。下文音频事件时间（`dumpsys audio`）一律为**设备时钟**；设备端脚本打的 `tap-play` 也是设备时钟，可直接对比。

---

## 0. 被测对象校验

| 字段 | 值 |
|---|---|
| APK 文件 | `AURORA06-0.2.6-80c8d6b.apk` |
| sha256 | `99f4bbd063729797a36fc197d4ff7595755e5b7c5863c130c729a1a44106a6b1` |
| 字节数 | 14,136,648 B |
| 包名 / 版本 | `com.xiaota.aurora06` · versionName `0.2.6` / versionCode `8`（`dumpsys package` 实读） |
| minSdk / targetSdk | 26 / 35 |
| 应用名 | 小塔音乐 |
| 签名 | `CN=Android Debug`，证书 SHA-256 `717ceba4d0205f132ddd758f74a05c87e4238fef219f5a311e6bbaabfd7a50e1`（与 0.2.4 同证书，可直接覆盖安装） |
| native 库 | 仅 4 个 `lib/androidx.graphics.path.so`（arm64/armv7/x86/x86_64）；无 3DA / Avtr / audiosdk / ohos 原厂 native |
| commit 对应 | 包内无 commit 串；**设置页 UI 显示「小塔音乐 0.2.6（8）· commit 80c8d6b」**；GitHub 仓库该 sha 存在（0.2.6 的 commit 在 origin 可查，0.2.4 时 be525a1 查不到） |
| 安装 | `adb uninstall` 旧 0.2.4 → `adb install -r` 0.2.6 → MIUI「USB 安装提示」弹窗（`com.miui.securitycenter/...AdbInstallActivity`）点「继续安装」(1412,1316) → `Success`。之后每次重装都会再弹（已确认绕法） |

**路由前提**：全程 `STEREO FALLBACK` / `2ch 降级`，降级原因恒为
`3DA output unavailable: no output device with address containing bus10_3da_out or AudioTrack(ENC=1001, 48000, 12ch) open failed`。
测试全程**从未**出现 `12CH · 48K · 3DA`。

---

## 1. 结果总表

| 用例 | 结论 | 摘要 | 主要证据 |
|---|---|---|---|
| 🔴 阻塞 1 · P0-6 ENDED 自动切下一首 | **主项 PASS / 子判据 FAIL → 按卡判 FAIL** | 三场景自动切歌全过（酷狗 03:48→#25 换源网易云 06:09；本地 3 首循环；咪咕队尾 0.51 s 回队首）。**但「ENDED 态按播放键=重播当前曲 0 起」不满足**：ENDED 后 68 ms 按播放键被吞，仍自动切下一首（源码：`advanceAfterEnded→resolveAndPlay` 置 `resolving=true`，`togglePlayPause` 首行直接 return，REPLAY 分支不可达） | t06_*.xml · TAB-06_s1_next-track.png · t06_queue_panel.png · audio_events_026.txt · P0-6_s1_reevidence.txt · OBS-A2_reevidence.txt |
| 🔴 阻塞 2 · TAB-10 diagnosticsJson 含 fallbackReason | **PASS** | 14 字段齐全，新增 `fallbackReason`（127 字符）指向 `3DA output unavailable…`；无敏感信息 | TAB-RC106_diagnostics.json · rc106_p5.xml |
| 🔴 阻塞 3 · RC-106 五页顶栏路由胶囊 | **PASS** | 播放/资料库/音源/调音/设置 五页顶栏全部 `STEREO FALLBACK`；播放页顶栏也有（[2124,205][2440,250]）；无 12CH·48K·3DA | TAB-RC106_page1-player.png … page5-settings.png |
| 🟡 阻塞 4 · TAB-09 QQ 扫码登录 | **BLOCKED** | 原生二维码弹窗正常出码；诊断 `ptqrshow` HTTP 200 → 每 2 s `ptqrlogin` HTTP 200 `errcode=66`（等待扫码），无 104009；WebView 兜底页可打开。无 QQ 账号可扫 → 登录后行为/登出过期无法验证 | TAB-09_qq-login.png · TAB-09_qq-login-diag.png · TAB-09_qq-webview-fallback.png · t09_diag2.xml |
| 🟠 回归 1 · 安装 / 启动 / 2ch 降级 | **PASS** | 卸载旧包→装 0.2.6；顶栏 STEREO FALLBACK；左栏 2ch 降级 + 3DA 原因非空；Home 3 s 回前台内容一致；logcat 36,334 行 FATAL=0 / ANR=0 | REG-INSTALL_route-capsule.png · REG-INSTALL_after-bg-return.png · REG-INSTALL_logcat.txt |
| 🟠 回归 2 · 七源抽测 | **PASS（附观察）** | 七源各出声、来源胶囊+音质标签跟随（6 源 标准 128k；哔哩哔哩 标准 64k 直出；本地文件直出）。观察：哔哩哔哩一条装饰性长标题视频主源 NO_STREAM → 6 源并发兜底全败 → 显式报错「建议换源（NO_STREAM）」（非静默、非卡死） | REG2_netease/qq/kugou/kuwo/migu/bilibili/local.png · ui_reg2_*.xml · OBS-NO_STREAM_bilibili*.png |

**放行结论（建议）：按复测卡字面 → NO-GO**（阻塞 1 触发「或 ENDED 按播放键不重播」失败判据）。
其余：TAB-10 PASS、RC-106 PASS、TAB-09 BLOCKED（负责人判定）、回归 1 PASS、回归 2 PASS。
若负责人认定「0.2.6 把 ENDED 改成自动切歌后，原「ENDED 按播放键=重播」子句随之作废（属设计变更而非缺陷）」→ 平板波可判 **PASS，放行车机测试**。详见第 4、5 节。

---

## 2. 逐条记录

### 阻塞 1 · P0-6 / TAB-06 ENDED 自动切下一首 — 主项 PASS，子判据 FAIL

**场景 1（在线 酷狗 03:48 海阔天空·怀念经典金曲，队列 121，#24）— PASS**
- 点播后 00:04/03:48，`酷狗` `标准 128k`，「主源 酷狗 命中 标准 128k」。
- seek 到 96%（进度条 x=1240）→ 14:00:44.265/44.357 seek → **14:00:52.815 paused（ENDED）→ 14:00:56.093 piid:9511 started（+3.28 s）**，自动切到 #25 酷狗《海阔天空 (Live)》→ 换源 `网易云 标准 128k`「海阔天空 (Live) / Beyond」06:09；note「千千音乐 兜底失败: 兜底搜索无匹配(候选6首) (317ms)」；队列面板 #25 标「播放中」。
- 复跑（14:32）：14:32:10.085 started(9895) → 14:32:14.854/14.910 seek → **14:32:23.502 paused / 23.513 stopped（ENDED）→ 14:32:25.730 started(9903)（+2.23 s）** → 界面 00:01/06:09「海阔天空 (Live) - Beyond」，稳定复现。
- 证据：`t06_play0.xml` · `t06_state2.xml` · `t06_queue.xml/2/3` · `TAB-06_s1_next-track.png` · `t06_queue_panel.png` · `t06_queue_scroll.png` · `P0-6_s1_reevidence.txt` · `ui_s1r_play.xml` · `ui_s1r_after.xml`

**场景 2（本地专辑组 3 首：晨光 00:10 → 晚霞 00:10 → 夜色 00:08）— PASS**
- 点「晨光测试曲」起播，队列 3 → 14:06:28 已 00:02/00:10「晚霞」→ 14:06:36 00:00/00:08「夜色」→ 14:06:44 回到「晨光」… 循环播放，不 stuck。
- 证据：`t06_local_p0.xml` · `ui_t06_local_e1.xml … e12.xml`

**场景 3（队列尾 咪咕 03:59，队列 4 首）— PASS**
- 收藏 4 首队列 [酷狗 03:48 / 酷我 Amani 04:03 / 酷我 喜欢你 00:28 / 咪咕 海阔天空 03:59]，从收藏第 4 条「播放」起播 → 队列 4 咪咕在尾。
- seek 到 03:52 → **14:10:57.995 paused → 14:10:58.505 piid:9751 started（+0.51 s）循环回 #1 酷狗 03:48** → 14:11:04 已 00:02/03:48。
- 证据：`t06_s3_play.xml` · `ui_t06_s3_p2.xml` · `ui_t06_s3_seek3.xml` · `ui_t06_s3_e1.xml` · `audio_events_026.txt`

**子判据「每场景 ENDED 态按播放键 = 重播当前曲 0 起」— FAIL（实测 + 源码）**
- 实测①（14:13）：ENDED 14:13:48.072（paused）→ 按播放键 (829,2028) → 14:13:51.288 piid:9791 started，起播的是下一首 #25（换源网易云 06:09），不是重播 #24；期间无手动 pause 事件。
- 实测②（设备端脚本，14:33，干净复测）：14:33:10.224 paused / 10.235 stopped（ENDED）→ 脚本 `tap-play 14:33:10.293`（**ENDED 后 68 ms**）→ `tap-done 10.387` → **14:33:13.933 piid:9927 started（+3.71 s）**；界面 00:01/06:09「海阔天空 (Live) - Beyond」= #25 下一首，**没有重播 #24**。
- 源码（`AuroraPlayer.kt` @80c8d6b）：
  - L34-39 `playPauseAction()`：`STATE_ENDED → REPLAY`（本意是 ENDED 按播放=重播）；
  - L494-500 `onPlaybackStateChanged(STATE_ENDED)` → `advanceAfterEnded()`；
  - L319-329 `advanceAfterEnded()` → `resolveAndPlay(queue[nextIndex])` → L343-351 置 `resolving = true, track = null`；
  - L167-169 `togglePlayPause()` 首行：`if (current.resolving || current.track == null) return` → **ENDED 后的整个换源/解析窗口（实测 0.42 ~ 3.71 s）按播放键被直接吞掉**；
  - 解析完成后 `prepareMedia(autoPlay=true)` 直接起播下一首 0 起 → `STATE_ENDED` 永远到不了「可点击」的 REPLAY 分支 → **REPLAY 是死分支**。
- 结论：0.2.6 的「自动切下一首」与「ENDED 按播放键=重播」在实现上互斥；复测卡的子判据在当前实现下不可能通过。按复测卡失败判据「或 ENDED 按播放键不重播」→ **阻塞 1 记 FAIL**。

**过程记录（非判据）**：14:22 有一次受控尝试时 ENDED→下一首用了 **18.6 s**（14:22:23.659 → 14:22:42.285，当时取证在轮询 dumpsys），按下播放键时下一首已起播 4.5 s，按成了「暂停」。该次 18.6 s 未归因（设备负载/网络），其余 4 次窗口为 0.42 / 0.51 / 2.23 / 3.28 / 3.71 s。

---

### 阻塞 2 · TAB-10 diagnosticsJson 含 fallbackReason — PASS

设置 → 引擎诊断（diagnosticsJson）原文（`TAB-RC106_diagnostics.json`，抽自 `rc106_p5.xml` 设置页满屏 dump）：

```json
{"apiVersion":3,"route":"STEREO_2CH","routingMode":"AUTO","engineMode":"HYBRID","sampleRate":48000,"packetsWritten":0,"underruns":0,"shortWrites":0,"lufs":-120.0,"truePeakDb":-120.0,"factorySdkAvailable":false,"activePresetId":"flat","lastError":null,"fallbackReason":"3DA output unavailable: no output device with address containing bus10_3da_out or AudioTrack(ENC=1001, 48000, 12ch) open failed"}
```

- 新增字段 `fallbackReason` 非空，指向 `3DA output unavailable…`（与顶栏/左栏降级原因一致）；其余字段完整（14 个 key）。
- 无敏感信息（无 cookie/token/账号）。
- 设置页文本头：「版本：0.2.6（8）· commit 80c8d6b 当前路由：STEREO FALLBACK（STEREO_2CH）· 模式 AUTO … 自检：未自检 · 未写满/短写：0/0」。

### 阻塞 3 · RC-106 五页顶栏路由胶囊 — PASS

| 页 | 顶栏胶囊 | 证据 |
|---|---|---|
| 播放页 | `STEREO FALLBACK` [2124,205][2440,250]（**0.2.4 缺失，已补**） | TAB-RC106_page1-player.png |
| 资料库 | `STEREO FALLBACK` | TAB-RC106_page2-library.png |
| 音源 | `STEREO FALLBACK` | TAB-RC106_page3-sources.png |
| 调音 | `STEREO FALLBACK`（页头另有「调音工作台 • STEREO FALLBACK」） | TAB-RC106_page4-tuning.png |
| 设置 | `STEREO FALLBACK` [2115,111][2431,156] | TAB-RC106_page5-settings.png |

五页均无 `12CH · 48K · 3DA`。

### 阻塞 4 · TAB-09 QQ 扫码登录 — BLOCKED（需 QA 人工扫码）

- 设置 → 音源账号 → QQ 音乐「扫码登录」(1350,640) → 原生弹窗正常出二维码「等待扫码…」。
- 展开诊断原文（`t09_diag2.xml`）：
  - `14:14:15 [qr-show] GET xui.ptlogin2.qq.com/ssl/ptqrshow → HTTP 200 303ms cookies=[qrsig=***]`
  - 之后每 2 s：`[qr-poll] GET xui.ptlogin2.qq.com/ssl/ptqrlogin → HTTP 200 errcode=66 59~91ms cookies=[qrsig=***]`（errcode=66 = 等待扫码，**不是 104009**）
- 网页扫码兜底弹窗正常打开 QQ「快捷登录」页（显示「二维码失效 请点击刷新」/密码登录，与 0.2.4 相同）。
- **无 QQ 账号可扫** → 「登录后 QQ VIP 曲不再 LOGIN_REQUIRED」「登出/过期错误显式」两项无法验证 → BLOCKED。
- 证据：`TAB-09_qq-login.png` · `TAB-09_qq-login-diag.png` · `TAB-09_qq-webview-fallback.png` · `t09_open1.xml` · `t09_diag2.xml` · `t09_web2.xml`

### 回归 1 · 安装 / 启动 / 2ch 降级 — PASS

- 卸载 0.2.4 → 装 0.2.6（sha256 本地比对一致）→ 首次启动落地页为「设置」页，顶栏胶囊 `STEREO FALLBACK`（[2115,111][2431,156]）。
- 播放页：顶栏 `STEREO FALLBACK`；左栏 `2ch 降级 / degraded · STEREO FALLBACK / 降级原因：3DA output unavailable: no output device with address containing bus10_3da_out or AudioTrack(ENC=1001, 48000, 12ch) open failed`。
- 后台：Home 3 s → `monkey` 回前台，内容一致（无白屏、无重启、胶囊与原因保持）。
- logcat：`REG-INSTALL_logcat.txt` 36,334 行，`FATAL EXCEPTION`/`ANR in`/`beginning of crash` 命中 0；应用 pid 10402。
- 证据：`REG-INSTALL_route-capsule.png`（= `TAB-RC106_page1-player.png` 副本）· `REG-INSTALL_after-bg-return.png` · `REG-INSTALL_logcat.txt` · `logcat_boot.txt`

### 回归 2 · 七源抽测（每源 1 首）— PASS（附观察）

| 源 | 曲目（时长） | 来源胶囊 | 音质标签 | 实测 | 证据 |
|---|---|---|---|---|---|
| 网易云 | 海阔天空（华纳超极品音色系列）03:59 | 网易云 | 标准 128k | 00:02 起播；「主源 网易云 命中 standard」 | REG2_netease.png · ui_reg2_netease.xml |
| QQ 音乐 | 海阔天空 (1993劲歌金曲季选现场) 03:24 | QQ 音乐 | 标准 128k | 00:02/03:24；「主源 QQ 音乐 命中 标准 128k」 | REG2_qq.png · ui_reg2_qq.xml |
| 酷狗 | 海阔天空 03:48 BEYOND | 酷狗 | 标准 128k | 00:03/03:48；「主源 酷狗 命中 标准 128k」 | REG2_kugou.png · ui_reg2_kugou.xml |
| 酷我 | Amani (1993马来西亚演唱会) 04:03 | 酷我 | 标准 128k | 00:02/04:03；「主源 酷我 命中 标准 128k」 | REG2_kuwo.png · ui_reg2_kuwo.xml |
| 咪咕 | 海阔天空（华纳我爱经典系列）03:59 | 咪咕 | 标准 128k | 00:02/03:59；「主源 咪咕 命中 标准 128k」 | REG2_migu.png · ui_reg2_migu.xml |
| 哔哩哔哩 | ②【Hi-Res无损音质】《海阔天空》- BEYOND（VV音乐局）05:27 | 哔哩哔哩 | 标准 64k | 00:05/05:26；「主源 哔哩哔哩 命中 标准 64k」 | REG2_bilibili.png · ui_reg2_bili4.xml |
| 本地 | 晨光测试曲（content://media/external/audio/media/2116） | 本地 + 本地文件 | 本地文件直出 | 起播 00:02，队列 3 | REG2_local.png · reg2_local.xml |

补充：
- 本地首次扫描弹 MIUI 权限窗（拒绝/始终允许）→ 点「始终允许」(1787,1209) → 扫出 5 首（晨光/晚霞/夜色/微风/星辰）。
- **哔哩哔哩 ①【罕见完整版】BEYOND《海阔天空》1993 劲歌金曲 黄家驹神级现场（thebards）03:49 → 失败，可复现 2 次**：
  - 点击后先显「解析中… / 换源中…」（约 1.2 s 截图）→ 约 2~4 s 后显式报错 **「该音源没有可用播放地址，建议换源（NO_STREAM）」**，进度 00:00 / `--:--`，无 started 事件（不出声）。
  - 源码解释：`SourceKit.play(allowFallback=true)` 主源失败后 **6 个在线源并发**各 2 s 预算做「搜索→同曲匹配(≥0.72)→取流」；本条标题带「【罕见完整版】/《》/全角标点」+ 歌手名 `thebards`，兜底 query 变脏 → 6 源均「兜底搜索无匹配」→ 全败，抛主源 `NO_STREAM` → UI 显式提示（非静默、非卡死；`切源保进度` 按钮在）。
  - 证据：`ui_reg2_bili2.xml`、`ui_reg2_bili6.xml`、`ui_obs_nostream.xml`、`OBS-NO_STREAM_bilibili.png`（换源中）、`OBS-NO_STREAM_bilibili_error.png`（报错态）
- 判定：七源**源本身**均出声、胶囊与音质标签一致；「失败源 2s 内跨源兜底显式已换源」这一条在这条长标题视频上是「兜底跑了但 6 源全无匹配 → 显式报错」，不算静默/不算卡死，故 REG-2 记 PASS（附观察），但见第 5 节修复建议（兜底 query 清洗）。

---

## 3. 新发现与观察项（不属复测卡门禁，但需 UI 线看）

| 编号 | 现象 | 复现 | 证据 |
|---|---|---|---|
| **OBS-A** | ENDED 后按播放键不重播（被 resolving 守卫吞掉，仍自动切下一首）——即阻塞 1 子判据 FAIL 的直接原因 | 2/2 次（14:13、14:33） | 见上；`OBS-A2_reevidence.txt` |
| **OBS-B** | **换源后曲目的进度条点击 seek 用「上一首的时长」映射**：当前曲 06:09（369 s），点 x=1240 落 03:39（应为 ~05:48），点 x=932 落 02:20（应为 ~03:52）→ 拟合用 228 s（= 上一首酷狗 03:48）。06:09 曲目上复测 2 次一致（14:13 一次：x=1240→03:41 / x=932→02:23 / x=1100→03:05；14:26 一次：x=1240→03:39 / x=932→02:20）；而 03:59 咪咕曲映射正常（239 s）。另：x≥1270 可能落进「下一首」按钮热区（曾把曲目直接切走） | 可复现 | `ui_obsB_before.xml`(00:04/06:09) · `ui_obsB_tap1240.xml`(03:39/06:09) · `ui_obsB_tap932.xml`(02:20/06:09) · `OBS-B_seek-map.png` |
| **OBS-C** | 咪咕曲目在搜索结果列表 / 收藏列表**不显示时长文本**（其他源都显示 `mm:ss`）；可能是咪咕 Track 无 duration，UI 渲染为空而非 `--:--` | 稳定 | `t06_search1.xml`、`reg2_bili_find.xml`（咪咕段） |
| **OBS-D** | 全新安装首次启动后不久（13:57:0x）**屏幕自己弹出「QQ 音乐 · 扫码登录」弹窗**，且显示「登录失败：网络失败（authorize）：EOFException」、「展开诊断（8 条）」；fresh `shared_prefs` 只有 `aurora_source_kit.xml`（仅 `kg.mid`，值不录），无其它状态可解释触发源；点 (1450,1475) 可关。logcat 无应用日志（应用层无 `android.util.Log`） | 首次启动 | `ui_cur_now.xml`、`cur_now.png`、`logcat_boot.txt` |
| **OBS-E** | 哔哩哔哩 标准 64k 直出 note 只写「命中 标准 64k」，0.2.4 的「音质回落：请求「标准 128k」，实际「标准 64k」」提示语没了（标签与实际一致，不算「不符」） | — | `ui_reg2_bili4.xml` |
| **OBS-F** | 一次 ENDED→下一首起播耗时 18.6 s（其余 0.42~3.71 s），当时取证在轮询 dumpsys；未归因 | 1 次 | `audio_events_026.txt`（14:22:23.659→14:22:42.285） |

---

## 4. 放行结论

复测卡闸门：「全部通过 → 平板波 PASS → 放行车机测试；P0-6 / TAB-10 / RC-106 任一 FAIL → NO-GO；TAB-09 BLOCKED 由负责人判定；回归 FAIL 则 UI 线 24h 内出修复包。」

| 闸门项 | 结论 |
|---|---|
| 阻塞 1 · P0-6 | **主项 PASS；子判据「ENDED 按播放键=重播」FAIL → 按卡字面命中失败判据 → FAIL** |
| 阻塞 2 · TAB-10 | **PASS**（fallbackReason 已补，字段齐全） |
| 阻塞 3 · RC-106 | **PASS**（五页顶栏胶囊齐全，含播放页） |
| 阻塞 4 · TAB-09 | **BLOCKED**（无 QQ 凭据，负责人判定） |
| 回归 1 | **PASS** |
| 回归 2 | **PASS（附观察：哔哩哔哩长标题条 NO_STREAM 全源兜底失败 → 显式报错）** |

**因此：按复测卡字面判 → 平板波 NO-GO（阻塞 1 未完全闭环），UI 线出修复包。**
0.2.4 的三处阻塞里，TAB-10、RC-106 已确认修复；P0-6 的主问题（ENDED 不切歌）已修复；剩下的只是「ENDED 按播放键=重播」这一子句——它在 0.2.6 的自动切歌实现下没有成立条件（见第 5 节）。
**建议负责人裁决**：
- 若认定「自动切歌取代 ENDED 静止态」是 0.2.6 的有意设计变更（0.2.4 卡片的遗留子句）→ 平板波可判 **PASS，放行车机测试**；此时请把复测卡该子句改掉（或下一版卡片删除）。
- 若坚持保留该语义 → 阻塞 1 记 FAIL → NO-GO，等 UI 线小修包（改动很小，见 5.1）。

附带建议：OBS-B（进度条 seek 用旧时长）是用户可感知的交互 bug（换源后拖进度条落点偏差大），建议无论放行与否都在下个包修掉（一行 key 的改动，见 5.2）。

---

## 5. 原因分析与修复建议（源码级）

> 以下基于 GitHub `18045282605/xiaota-music` @ `80c8d6b` 的源码对照；改动建议供 UI 线参考。

### 5.1 阻塞 1 子判据（ENDED 按播放=重播）为什么 FAIL ——「自动切歌」与「重播」互斥

- `AuroraPlayer.onPlaybackStateChanged(STATE_ENDED)` → 同帧调用 `advanceAfterEnded()` → `resolveAndPlay(next)`：`resolving = true`、`track = null`，随后换源/解析（实测 0.42 ~ 3.71 s）。
- `togglePlayPause()` 第一行 `if (current.resolving || current.track == null) return` → 这段时间按播放键**什么也不做**（OBS-A②：ENDED 后 68 ms 按下，被吞，3.71 s 后下一首照常起播）。
- 即使是 0.51 s 的队尾循环（场景 3）窗口，也同样被 resolving 挡住。`playPauseAction()` 里 `STATE_ENDED → REPLAY` 的映射**永远执行不到**（到 STATE_ENDED 时 track 已被清空、resolving=true）。

**建议修法（二选一，改动都小）**：
1. 保留「重播」语义（推荐，能过复测卡字面）：`advanceAfterEnded()` 先记住被播完的曲目（如 `private var lastEnded: Track?`），`togglePlayPause()` 在 `resolving && lastEnded != null` 时改为 `resolveJob?.cancel(); resolveAndPlay(lastEnded, startPositionMs = 0)`（或直接 `_state.copy(...)` 回填并 `exo.seekTo(0)+play()`）；解析成功开始播下一首时清空 `lastEnded`。同时把 `resolving` 中播放键的图标语义标成「重播」。
2. 或改判据：复测卡删去「ENDED 按播放键=重播」，改为「ENDED 后无静止态，自动切下一首；切歌窗口内按播放键不改变队列走向」。

另：18.6 s 的那次窗口建议 UI 线顺手核对 `SourceKit.play()` 的 2 s 预算在弱网/高负载下是否会被串行放大（本次未能归因）。

### 5.2 OBS-B：换源后进度条 seek 用旧时长（228 s = 上一首 03:48）

- `NowPlayingScreen.kt` L551-553：`onSeekFraction = { tapped -> if (duration > 0L) onSeek((duration * tapped).toLong()) }`，`duration = state.durationMs`。
- L585-590：`Modifier.pointerInput(Unit) { detectTapGestures { offset -> … onSeekFraction((offset.x / width)…) } }` —— **`pointerInput` 的 key 是 `Unit`**，块里闭包持有的 `onSeekFraction`/`duration` 是块首次启动时那份；曲目换源后 `duration` 从 228 s 变 369 s，UI 文本（同一 `duration` 变量，每次重组读新值）显示的是 06:09，但手势块仍是旧的 228 s → 落点 = 228 × 比例（实测拟合 t≈0.253 s/px × (x-367)，上限 228 s，完全吻合）。
- **修法**：`pointerInput(duration)`（把 duration 作 key，或用 `rememberUpdatedState(onSeekFraction)` 在块内读最新值）；顺手把 `ProgressTrack` 的 `height(24.dp)` 热区/`下一首` 按钮间距复核一下（x≥1270 会误触下一首）。

### 5.3 回归 2 观察：哔哩哔哩长标题条 NO_STREAM → 6 源兜底全败

- `SourceKit.play()` 兜底 query = `title + artists.first`；本条 title 是「【罕见完整版】BEYOND《海阔天空》1993 劲歌金曲 黄家驹神级现场」、artist `thebards` → 6 个在线源 `search` 返回的候选与 `TrackMatcher.score` 均 < 0.72 → 全部「兜底搜索无匹配」→ 抛主源 NO_STREAM。
- **建议**：兜底 query 做一次清洗（去【】/（）/《》/emoji/「完整版/现场/Live/无损/Hi-Res」等词，取去掉装饰后的主标题 + 主歌手），或 6 源无匹配时用「清洗后的短 query」再搜一轮；另外当前报错态只能看到「建议换源」，可以在 note 里带上「6 源兜底均无匹配」的摘要，便于用户理解。

### 5.4 其它小项

- **OBS-D（首次启动自动弹 QQ 扫码 + EOFException）**：建议查 App 启动时是否误触发了 QQ 扫码/authorize 流程（新装无任何账号态也会弹）；启动不该弹模态登录窗，EOF 应静默或只在设置页显示。
- **OBS-C（咪咕无时长）**：`durationMs<=0` 时建议显示 `--:--`，不要让列表行缺一块。