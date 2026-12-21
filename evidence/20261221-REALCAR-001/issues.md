# 问题单 · 0.2.1 实车准入 · R3258H241597 · 2026-12-21

| ID | 级别 | 关联 RC | 标题 | 状态 |
|---|---|---|---|---|
| ISSUE-01 | P1 | RC-101 / RC-201 / RC-506 / RC-905 | 冷启与自检后 ~1.8–3 s 必现 `onAudioException -1003` + `errorCallbackFromNative -2103445641/-73/-33` → AudioFlinger `AT::remove` | 开放（3 次冷启 + 3 次自检 + 清数据后 100% 复现；播放重建轨道后可出声） |
| ISSUE-02 | P2 | RC-201 / RC-510 | 首次进入调音页显示「自检：未通过」；overlay 停掉后重测 3/3 通过 | 开放（疑与 ISSUE-01 同源：冷启首测时轨道刚被 AT::remove） |
| ISSUE-03 | P1 | RC-401 / RC-101 / RC-207 | 本包未集成原厂 SDK：`factorySdkAvailable=false`「原厂 SDK：不可用（平板/无 HMS 车控）」；16ch 引擎未合入（只读占位） | 开放（能力缺口，非崩溃；RC-40x 全部未实现、RC-30x 无可测对象） |
| ISSUE-04 | P2（非缺陷） | RC-502 / RC-503 | 未登录网易云播放《慢冷(Live)》返回 `NO_STREAM`，提示「该音源没有可用播放地址，建议换源」；哔哩哔哩兜底失败 | 记录（行为符合预期，不是缺陷；顺带记录兜底 403/749 ms 两条耗时） |
| ISSUE-05 | P2 | RC-106 | 播放页顶部缺路由胶囊（其余 4 页有「12CH · 48K · 3DA」） | 开放（UI 责任线，FAIL 判据） |
| ISSUE-06 | P3（测试环境） | RC-002 | `com.avatar06.overlay` 被 force-stop 后自动复活并抢焦点；`com.avatr.ivi.pet` 每 5 s 播 `piid:991` | 环境噪声记录（非被测包缺陷；影响点击，需先停再点） |

---

## ISSUE-01 · 3DA AudioTrack 冷启/自检后 `-1003` Buffer Timeout 导致轨道被摘除（P1）

**现象（日志原文摘录）**
```
Avtr3DA : AudioTrack built minBuf=46176 bufBytes=266832 requestMask=0xB58FC actualMask=0xB58FC halMaskKnown=0x0002D63F enc=1001 sr=48000 ch=12 dev=29:bus10_3da_out routed=29:bus10_3da_out
AudioTrack: restoreTrack_l(  103): dead IAudioTrack. Create a new one if possible
AudioSystem: onAudioException exceptionId -1003 sessionId 2185
AudioTrack_Buffer_Timeout errorCallbackFromNative error = -2103445641
AudioFlinger: AT::remove ...
```
**时序**：`AudioTrack built` 后约 1.8–3 s 出现；冷启 3/3（session 2185 / 2201 / 2217）、pm clear 后冷启（2577）、引擎自检 3/3 后均出现。
**影响**：冷启瞬间建立的 3DA 轨道被 AudioFlinger 摘除（Java 侧 `restoreTrack_l dead IAudioTrack`）；在用户点播放前若自检/播放重新 `createTrack` 则恢复（实测播放中 `piid:2207 state:started`、AudioFlinger 3DA 线程 48000/12ch 正常写帧、underruns 0）。猜测：首帧未及时写入或 HAL 首个 callback 超时触发 buffer timeout。
**建议**：见 summary.md 第 8 节（修复建议/原因分析/后续指导）。

## ISSUE-02 · 首次进入调音页「自检：未通过」，重试 3/3 通过（P2）

- 首次（09:42 前后，冷启后首次打开调音页）UI 显示橙色「自检：未通过」，诊断 JSON 同步为 `"自检：未通过 · 未写满/短写 0/0"`。
- 停掉 overlay、把 App 拉回前台后点「引擎自检」3 次：全部「自检：通过 · route=THREE_DA_12CH: 12ch 3DA16 output ready (ENC=1001, 48000, 12ch, packet=44472B)」（每次 ~3.05–3.1 s，Skipped 183–186 frames）。
- 若 ISSUE-01 是根因，则「冷启首测」落在轨道被摘除的窗口内；建议自检前确保轨道重建或首测自带重试/明确显示“首测失败：轨道已重建，请再测”。

## ISSUE-03 · 原厂 SDK 未集成 + 16ch 引擎未合入（P1，能力缺口）

- 静态：0.2.1 dex 中 `huawei|audiocontrol|EqualizerManager` 命中 0。
- 运行期：`diagnosticsJson.factorySdkAvailable = false`，UI「原厂 SDK：不可用（平板/无 HMS 车控）」——但车机实际 `audioprobe2` 可读写原厂 getter 117 项（RC-003/RC-908 已证），说明这不是设备限制而是探测/集成缺失。
- 16ch 摘要页明确：「16ch 引擎未合入 · 只读占位」「驻车可编辑（待合入）」「主输出始终 12ch 3DA · 16ch 仅内部研究母线」。
- 影响：RC-40x（12 条）全部 NOT_RUN、RC-30x 除 RC-311 外全部 NOT_RUN、RC-314/511 不可测。

## ISSUE-04 · 未登录源 NO_STREAM 与兜底失败（P2，记录项，非缺陷）

- 下一首 → 网易云《慢冷 (Live)》：UI 提示「该音源没有可用播放地址，建议换源（NO_STREAM）」，`00:00/--:--`，暂无歌词（音源未返回 LRC）。
- 哔哩哔哩 兜底失败：「兜底搜索无匹配(候选6首) (403ms)」「(749ms)」。
- 上一首 → 咪咕《不将就》极高 320k「已换源」「切源保进度」，进度 00:07→00:09→00:26/05:13，音频 deviceId 29。

## ISSUE-05 · 播放页缺路由胶囊（P2，RC-106 FAIL）

- 资料库/音源/调音/设置 4 页顶部均有「12CH · 48K · 3DA」胶囊，与 `status().route=THREE_DA_12CH` 一致。
- 播放页顶部（`snippets/RC-106_play.ui.xml` / `screenshots/crop_play_top.png`）仅「歌词」「队列 75」与「驻车/行车/关」开关，无路由胶囊。5 页一致性不满足。

## ISSUE-06 · 测试环境噪声（P3，非被测包）

- `com.avatar06.overlay`（SR-Overlay-Proto）force-stop 后于 09:43 左右被系统再次拉起，`mFocusedApp` 变为 overlay，导致两次 `input tap` 落空；再次 force-stop 后正常。
- `com.avatr.ivi.pet` 每 5 s 播 `piid:991`（force-stop 后自动复活）。
- 华为 Petal Maps 期间自动进入导航并与 0.2.1 分屏，已通过 UI「退出导航」退出。

## 遗留车机状态

- `com.xiaota.aurora06`：已 force-stop，数据已 `pm clear`，仍安装。
- `/data/local/tmp`：保留 `aurora06-0.2.1.apk`、`directinstallhdb.dex`、`audioprobe.dex`、`audioprobe2.dex`；`RC-908_snapshot.txt/.err` 已删。
- `com.avatar06.overlay`：已 force-stop（恢复命令见 runbook）。
