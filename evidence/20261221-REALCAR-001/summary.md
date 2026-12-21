# 实车测试回执 · 2026-12-21 · R3258H241597 · 0.2.1（versionCode 3 / build c35a42f）

**一句话**：0.2.1 在真车机（阿维塔 06，Android 12 / API 31，无 root，user 12）上 HDB 直装并跑完可做项——**PASS 20 / FAIL 1 / BLOCKED 22 / NOT_RUN 60（共 103）**；**发布闸门 = BLOCKED**（16ch 引擎未合入、原厂 SDK 未集成、声学/人工/长稳未做）。核心链路「3DA 12ch 建轨 → 引擎自检 3/3 通过 → 音乐经 3DA 出声 → 切后台不丢」已跑通；但冷启和自检后 **~1.8–3 s 必现一条 `AudioTrack -1003` 并把轨道摘掉**，且**播放页少了路由胶囊**。

| 字段 | 值 |
|---|---|
| Run ID | `20261221-REALCAR-001` |
| 车机 | R3258H241597（ICHU3200E16-ADV / HWICHU3200E16），Android 12 / API 31，user 12 |
| 包 | `com.xiaota.aurora06` 0.2.1，versionCode 3，userId 10268，安装 09:24:36 |
| APK | 13988918 B，sha256 `e0c14b80e669648c2daba83d983fb402833362031c38976ce1bfbf16ff5879d8`，v2-only 签名 |
| 源码 | main `ceb0d58b9f5800acb66b80d93b1d9f309fe9beab`；build commit `c35a42f`（feat/login-0.2.1，远端所有 heads 均无此提交，只能记负责人单边提供值） |
| 证据 | `manifest.sha256`（逐文件 sha256）、`attachments.tsv`（≥100 KB 登记）、`metrics.json`（机读） |

---

## 1. 完成度总览

| 类别 | 数量 | 说明 |
|---|---:|---|
| PASS | 20 | RC-002/003/005/006、101/102/107、201/207、311、506/510/512、609、706、904/905/908、951/953 |
| FAIL | 1 | RC-106（播放页顶部无路由胶囊，ISSUE-05） |
| BLOCKED | 22 | RC-001/004、202/203/204、312、502/503/515、801–812（12 条）、952 |
| NOT_RUN | 60 | 未做项全部逐条列出，见 §4 |
| **合计** | **103** | |

**发布闸门：BLOCKED。** 理由：① RC-40x 原厂 HYBRID 未实现（`factorySdkAvailable=false`，dex 中 `huawei/audiocontrol/EqualizerManager` 0 命中）；② RC-30x 16ch 引擎未合入（调音页 16ch 摘要自述「只读占位」「驻车可编辑（待合入）」）；③ 声学/人工项 RC-801–812 缺校准麦与 HUM-01…08；④ 30 min 长稳与中断矩阵未排窗口；⑤ 已有 1 条 FAIL + 3 条待解问题（ISSUE-01/02/03）。

---

## 2. 关键实测结论（按模块）

### RC-00 准入与安装
- **RC-002 独占环境 PASS**：停掉 overlay 与华为音乐后窗口只剩原厂 CarModelActivity/RemoteScreenActivity、焦点栈空。噪声：`com.avatr.ivi.pet` 每 5 s 播 `piid:991`（停不掉）；**`com.avatar06.overlay` 被 force-stop 后 09:43 自动复活抢焦点**（`mFocusedApp` 变回 overlay，两次 tap 落空 → 以后操作前必须先查焦点）。
- **RC-003 原厂快照 PASS**：3 次只读快照去地址后逐行一致；解析出 `eq_mode=CUSTOMIZE`、basic 18 键、adv 9 键、10 个 EQ 预设（`getExciterMode` 原厂即 NoSuchMethodException）。
- **RC-004 能力 BLOCKED**：logcat 8M、stayon=true OK；**`/system/bin` 无 `screenrecord`**（录屏改 screencap 序列）；`/proc/asound` 不可读；校准麦未验证。
- **RC-005 安装与冷启 PASS**：HDB 直装 user12；冷启 **1687 / 1414 / 1368 ms**，全 `Status ok`，0 崩溃；清数据后冷启 1686 ms（RC-905）。
- **RC-001 锁定 BLOCKED**：APK sha256 与下载页一致；但 build commit `c35a42f` 远端 GitHub 不存在（main=ceb0d58，无该分支/tag/release）。
- 插曲：09:43–09:44 车机自动进了华为 Petal Maps 导航并与 0.2.1 分屏，已点「退出导航」退出。

### RC-10 3DA 路由
- **RC-101/102 PASS**：每次冷启 `Avtr3DA: AudioTrack built minBuf=46176 bufBytes=266832 requestMask=0xB58FC actualMask=0xB58FC halMaskKnown=0x0002D63F enc=1001 sr=48000 ch=12 dev=29:bus10_3da_out routed=29:bus10_3da_out`；播放时 AudioFlinger 3DA DIRECT 线程 `AudioOut_43D`：format `0x3d000001`（3DA_16BIT）/ 48000 / 12ch / mask `0x2d63f` / HAL buf **44472 B**。偏差：`factorySdkAvailable=false`（见 ISSUE-03）。
- **RC-107 PASS**：`setVolume: 1.0` / `setVolumeLR : 1.000000` 恒 1.0，主音量走 AudioPolicy。
- **RC-106 FAIL**：资料库/音源/调音/设置 4 页胶囊「12CH · 48K · 3DA」与 `status().route` 一致；**播放页顶部只有 歌词/队列 75 与 驻车/行车/关，没有路由胶囊**（`screenshots/crop_play_top.png`）。
- RC-103/104/105/108 未跑（无写失败注入/无切路由入口）。

### RC-20 自检与诊断
- **RC-201 PASS（3/3）**：调音页「引擎自检」→ UI「自检：通过 · route=THREE_DA_12CH: 12ch 3DA16 output ready (ENC=1001, 48000, 12ch, packet=44472B)」，每次 **~3.05–3.1 s**（Skipped 185/183/186 frames，与 150 包×44472B≈3.0 s 吻合）。
- **但首次进调音页时是「自检：未通过」**（冷启后首测，ISSUE-02）——停 overlay 并拉回前台后 3/3 通过，疑与 ISSUE-01 同源。
- **RC-207 PASS**：诊断 JSON 完整：`apiVersion 3 / route THREE_DA_12CH / routingMode AUTO / engineMode HYBRID / sampleRate 48000 / packetsWritten 0 / underruns 0 / shortWrites 0 / lufs -120.0 / truePeakDb -120.0 / factorySdkAvailable false / activePresetId cabin-balanced / lastError null`。
- RC-202/203/204 BLOCKED（无包回采、无 12 路扫描原始数据、无校准麦）；RC-205/206/208 未跑。

### RC-30 16ch
- **RC-311 PASS**：全窗口只见 12ch 3DA 包，无 16ch 52704 B 实验包/线程。
- 16ch 摘要页原文：「16ch 内部母线 · 只读摘要」「**16ch 引擎未合入 · 只读占位**」「驻车可编辑（待合入）：16ch 引擎尚未合入本包」「主输出始终 12ch 3DA · 16ch 仅内部研究母线」；B0–B11/O0–O3 全占位 → **RC-301–310/313/314/315 共 13 条 NOT_RUN**；RC-312 BLOCKED（已实测 STREAM_MUSIC 口径 0..39，UI 0–100 映射/130 ms 未测）。

### RC-40 原厂 HYBRID
- **全部 12 条 NOT_RUN**：0.2.1 未集成原厂 SDK —— 静态 dex 0 命中；运行期 `factorySdkAvailable=false`、UI「原厂 SDK：不可用（平板/无 HMS 车控）」。而本机 `audioprobe2` 能读到 117 项原厂 getter，说明不是车机限制而是**探测/集成缺失**（ISSUE-03，P1）。

### RC-50 音乐与调音 UI
- **RC-506/510/512 PASS**：播放页元素齐全（曲名/歌手/音源/音质档位/已换源/切源保进度/兜底提示/音效·调音链 开/预设/进度/歌词·队列 75）。上一首 →《不将就》咪咕 极高 320k「已换源」进度 00:07→00:09→00:26/05:13，`dumpsys audio piid:2207 state:started deviceId:29`；下一首 →《慢冷 (Live)》网易云未登录 **「该音源没有可用播放地址，建议换源（NO_STREAM）」**，哔哩哔哩兜底失败「兜底搜索无匹配(候选6首) (403ms/749ms)」。
- 按 Home 切后台：piid 2207 仍 started；回前台进度 00:26/05:13 连续、无双声（RC-512/609）。
- **RC-502/503 BLOCKED**：只实测了 1 首咪咕 + 1 首 NO_STREAM；其余 5 源与每源 ≥2 首、3 场景×2 未测（未登录，HUM-04）。RC-515 BLOCKED（无会员）。其余未跑。

### RC-60/70/90 稳定性
- **RC-706 PASS**：被测包 0 FATAL / 0 ANR；crash 缓冲唯一条是 `com.huawei.ivcs.dvr:RecordService` FinalizerWatchdog（系统件）。
- **RC-904 PASS**：STREAM_MUSIC 0..39：设 0/39/15 读回一致，无崩溃。
- **RC-905 PASS**：`pm clear` → 冷启 1686 ms，资料库回到「在线搜索/本地音乐 / 未选择曲目」初始态。
- **RC-908 PASS**：终态原厂快照与初始快照（去对象地址）**245 行逐行一致**，原厂未被改；临时快照已删。
- 601–608/610、701–705、901/902/903/906/907 未跑（焦点/蓝牙通话/语音/导航/休眠/长稳/弱网等，需 HUM 或时间窗口）。

### RC-80 声学、RC-95 收尾
- RC-801–812 全 BLOCKED（无校准麦/声卡/人工）。
- RC-951 PASS（manifest + attachments 已落盘）；RC-952 BLOCKED（`tools/qa/16ch-bus/check_gate.py` 不在本机 sparse checkout，未运行）；RC-953 PASS（本回执）。

---

## 3. FAIL 清单（1 条）

| ID | 判据 | 实测 | 级别 |
|---|---|---|---|
| RC-106 | 五页胶囊与 `status().route` 一致 | 4/5 页一致（资料库/音源/调音/设置 = 12CH · 48K · 3DA）；**播放页无路由胶囊**（仅 歌词/队列 75/驻车/行车/关） | P2（UI） |

## 4. BLOCKED（22）与 NOT_RUN（60）及复测条件

| ID | 状态 | 原因 / 复测条件 |
|---|---|---|
| RC-001 | BLOCKED | build commit `c35a42f` 远端不存在 → 负责人把该提交推到远端分支/tag 后可复测 |
| RC-004 | BLOCKED | 无 screenrecord、校准麦未验 → 有校准麦后补 |
| RC-202/203/204 | BLOCKED | 无 HAL 回采/无 12 路扫描原始数据/无校准麦 → 接声卡或引擎落盘回采 |
| RC-312 | BLOCKED | 已验 STREAM_MUSIC 0..39；UI 0–100 映射/130 ms 需校准麦+人耳 |
| RC-502/503/515 | BLOCKED | 未登录无会员（HUM-04）→ 扫码登录后补 |
| RC-801–812 | BLOCKED | 无校准麦/USB 声卡/手机录音/人工听感（HUM-01/02/03） |
| RC-952 | BLOCKED | `check_gate.py` 不在本机 → 云主机 sparse-checkout 加 `tools` 后跑；16ch 证据本就不齐 |
| RC-103/104/105/108 | NOT_RUN | 无写失败注入与切换路由入口 |
| RC-205/206/208 | NOT_RUN | 无 2ch 降级触发；30 min 长稳未排；上混开关未测 |
| RC-301–310/313/314/315 | NOT_RUN | 16ch 引擎未合入（只读占位） |
| RC-401–412 | NOT_RUN | 原厂 SDK 未集成 |
| RC-501/504/505/507/508/509/511/513/514 | NOT_RUN | 现场未做搜索/本地音乐/诊断/歌词队列操作/EQ 拖拽/超限注入/16ch 编辑/窗口变化/登录态 |
| RC-601–608/610 | NOT_RUN | 焦点注入、蓝牙通话、语音、导航播报、休眠（HUM-05/06/07）、自启未实现 |
| RC-701–705 | NOT_RUN | 长稳与压力需另排窗口 |
| RC-901/902/903/906/907 | NOT_RUN | 弱网、权限、账号风控、非 48k 输入（HUM-08）、平板 |

## 5. 调试与代码改动

- **无代码改动**：未动 main，未建分支；只做只读取证与 adb 侧验证探针（`audioprobe2.dex` 只读 getter；`directinstallhdb.dex` 直装）。
- 车机侧：`com.avatar06.overlay`、`com.huawei.music.auto` 被 force-stop（未卸载）；被测包已 force-stop + pm clear；原厂状态经 RC-908 确认无改动。

## 6. 证据索引

- `manifest.sha256`：全部证据文件 sha256（sha256sum 兼容）；`attachments.tsv`：≥100 KB 文件 34 个（APK 13.99 MB、各 logcat 1–1.9 MB、截屏等）。
- 关键原文：`logs/RC-005_coldstart1_pidlog.txt`（建轨+setVolume）、`logs/RC-005_coldstart1_audio_exc.txt`（-1003 原始行）、`logs/RC-201_selftest_r6_logcat.txt` / `run2` / `run3`（3 次自检通过）、`logs/RC-506_playing_audioflinger.txt`（3DA DIRECT 线程）、`snippets/ui_*.xml`（5 页 + 自检 + 清数据 UI dump）、`oem/initial_snapshot.json` / `oem/final_snapshot_raw.txt`（原厂前/后）、`screenshots/*.png`（冷启 3 张、5 页、自检 3 张、播放切歌、切后台、清数据）。
- 机读：`metrics.json`（schema `realcar.v1`，103 条含 status/repeat/measured/artifacts/notes）。

## 7. 原厂恢复确认（RC-908）

终态快照（force-stop 后）与 `oem/initial_snapshot_r1.txt` 去掉 `@hex` 对象地址归一化后 **245 行逐行相同** → 原厂 EQ/声场/空间音效/等响/EQ 预设均未变（本包未调用原厂写接口）。`pm clear` 后应用数据已清。`/data/local/tmp/RC-908_snapshot.*` 已删；`aurora06-0.2.1.apk` 与探针 dex 保留在 `/data/local/tmp`。

---

## 8. 修复建议 / 原因分析 / 后续指导（基于项目经验）

**① ISSUE-01（P1）：冷启/自检后 ~1.8–3 s 的 `-1003` + 轨道摘除——先查“首帧没人写”**
- 现象是 `built` 后轨道从未被写满就触发 `AudioTrack_Buffer_Timeout`，AudioFlinger 按 buffer timeout 把轨道 remove，Java 侧 `restoreTrack_l dead IAudioTrack`。最典型的原因是：轨道建好但**首帧/前几包没有在 HAL 首个 callback 之前写入**（比如首包要等某个异步回调/预渲染/overlay 停用，或者自检循环在 UI 线程上阻塞 3 s 才写）；其次是 `minBuf=46176`（≈1853 帧 = 2×1024−195? 按 48k/12ch 计算 1853 帧×12×2 B≈44472 B 一包）给的第一缓冲偏小，冷启调度抖动就超时。
- 建议：建轨后**同步预填至少 2 个包（2×44472 B）**再进入正常循环；或者把自检的 150 包写入挪到独立线程并在建轨后立刻开始写；首测失败不要只显示「未通过」——先 `recreate track` 再重试一次，并把 `onAudioException` 的 exceptionId/sessionId 打到 UI 诊断里（现在 `lastError=null` 看不到）。
- 验证：冷启 5 次，日志中不得再出现 `-1003/AudioTrack_Buffer_Timeout/AT::remove`，且调音页首测直接通过。

**② ISSUE-02（P2）：首测未通过 = ISSUE-01 的 UI 面孔**
- 若修掉 ① 后首测仍偶发「未通过」，需在自检前 `sleep` 等首 callback 或用播放键触发一次建轨再做 150 包；把「自检未通过」从橙色静态文案改为带原因（如「轨道已重建，请再测」）。

**③ ISSUE-03（P1）：`factorySdkAvailable=false` 的文案与实现**
- 车机实际是华为座舱（`audioprobe2` 可读 117 项 getter），文案写「不可用（平板/无 HMS 车控）」是探测逻辑把真车误判成平板。要么把原厂 SDK 接入（HYBRID 模式本就声明了就要用），要么至少在诊断里区分「设备无 SDK」与「本包未集成」——现在 `factorySdkAvailable=false` 会让人以为车机不支持。RC-402–412 没实现前，HYBRID 只是标签。

**④ ISSUE-05（P2）：播放页胶囊**
- 五页共享同一顶部栏组件最省事；若播放页刻意隐藏，请在 checklist/设计文档写清楚，否则按 RC-106 判 FAIL 不用改判据。

**⑤ 测试环境与下次现场建议**
- 把 overlay 自复活、pet 每 5 s `piid:991` 作为固定前置：每次操作前 `dumpsys window | grep mFocusedApp` + `am force-stop --user 12 com.avatar06.overlay`；不然 tap 会落空浪费往返。
- 下次带：校准麦/USB 声卡（RC-8xx/204/312 一次可清 15 条）、已登录的会员账号（RC-502/503/515、703/704）、U 盘（RC-906/902）、蓝牙手机（RC-602/610）、平板（RC-907）和一个 ≥40 min 的驻车窗口（RC-206/701–705/310）。
- 0.2.1 的 `c35a42f` 记得推远端（或改成发 tag），否则每次 RC-001 都只能单边记录。

---

## 9. 结论与下一步

- **准入**：0.2.1 可装、可冷启（~1.4–1.7 s）、3DA 12ch 路由正确、自检 3/3 通过、音乐经 3DA 出声且后台保持、清数据可恢复、原厂零残留。作为**开发自测版**可用。
- **发布**：**不建议**（闸门 BLOCKED：16ch 未合入、原厂 SDK 未集成、声学/长稳/中断未做；另有 ISSUE-01/02/05 待修）。
- **下一步**：修 ISSUE-01 → 复测冷启 5 次 + 自检首测；补播放页胶囊；把 `c35a42f` 推远端；然后排一次带校准麦、会员账号、40 min 窗口的完整复测（清单见 §4）。
