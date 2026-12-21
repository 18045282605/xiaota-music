---
id: PND-AUDIO-064
title: P0-6 / TAB-06 ENDED 不自动切下一首 — 三次复现（在线/本地/咪咕），平板 0.2.4 阻塞项
type: pending
status: todo
confidence: high
date: 2026-12-21
updated: 2026-12-21
vehicle: none
tags: [audio, playback, ended, autoplay, tablet, qa, regression, todo]
source: docs/平板验收报告_0.2.4_be525a1.md
evidence:
  - docs/平板验收报告_0.2.4_be525a1.md §TAB-06（sha256 ca418296ccd66c94f83f8fda334b24c8b6259909318228e18187dfce6793c024 · 27671 B）
  - C:\Users\hjklu\carwork\_aurora_qa_024\evidence\TAB-06_ended-replay.png
  - C:\Users\hjklu\carwork\_aurora_qa_024\evidence\TAB-06_local-ended.png
  - C:\Users\hjklu\carwork\_aurora_qa_024\evidence\TAB-06_ended-replay-migu.png
  - C:\Users\hjklu\carwork\_aurora_qa_024\evidence\TAB-06_seek-resume.mp4
related: [PND-AUDIO-063]
owner: UI 线 / 播放器层
---

# P0-6 / TAB-06 ENDED 不自动切下一首

## 现象（0.2.4 / be525a1，平板验收）

ENDED 后停在末尾 paused，不自动切下一首；ENDED 态按播放键 = 重播当前曲 0 起。三次复现：

1. **在线 酷狗**（海阔天空 03:48，搜索队列 121，下一首明确存在）：到 `03:48 / 03:48` 后停在暂停态（▶），轮询 10s+ 不变，dumpsys audio 记 `paused` 而非 idle。
2. **本地**（晨光测试曲 00:10，队列 3：晨光→晚霞→夜色）：`13:00:10.690 started` → `13:00:20.834 paused`，8s 后仍停在 `晨光测试曲 00:09~00:10 / 00:10`。
3. **咪咕**（海阔天空 03:59，队列 4 尾部）：`13:12:56.216 paused`，停在 `03:59 / 03:59`。

## 通过的项（同 TAB-06 其余用例）

seek/暂停/恢复/进度实时刷新全部正常。问题仅集中在 ENDED 自动切下一首。

## 可能原因（按 0.1.0 `AuroraPlayer` 结构推断）

- `onPlaybackStateChanged(STATE_ENDED)` 里没有调 `seekToNextMediaItem()/play()`。
- 或 `togglePlayPause()` 的 ENDED 分支（重播当前曲）先把 `playWhenReady` 置回并在 `STATE_ENDED` 不触发 advance。
- 也可能 0.2.4 新加的队列逻辑（搜索 121 全量、歌单清空队列）把 `setMediaItems` 重置了 repeat/advance 设置。

## 建议修复

在 `STATE_ENDED` 回调里显式判断 `hasNextMediaItem()` → `seekToNextMediaItem(); prepare(); play()`；队列尾按产品口径停住或循环。「ENDED 点播放=重播当前曲」保留在 `togglePlayPause` 里，二者分开处理。

## 时间线

- 0.2.2：已修复 ENDED 自动切下一首（P0-6 初版）。
- 0.2.4：**回归**，三类场景全失效（在线/本地/队列尾）。
- 0.2.5（UI 线修复包）：声称已补；待 0.2.6 复验。
- 0.2.6：必须平板 P0-6 PASS 才能放行车机测试。

## 验收标准（0.2.6 复验）

1. 在线 酷狗 03:48 播完 → 自动切搜索队列下一首（标题变、时间从 0 起、dumpsys audio 记新的 `started`）。
2. 本地 晨光 00:10 播完 → 自动切到晚霞。
3. 队列尾 咪咕 03:59 播完 → 按产品口径停住或循环（不得 stuck paused）。
4. ENDED 态按播放键仍 = 重播当前曲（保留 0.2.2 正确行为）。

## 复验方法

可脚本化：seek 到末尾-3s → 等 8s → 读 UI 标题变化 / dumpsys audio `started` 条目 / Media3 `isPlaying` 状态。

## 0.2.6 复验（80c8d6b）— 追加 2026-12-21

> 原文不动。完整记录见 `docs/平板复验报告_AURORA06-0.2.6_80c8d6b.md` §阻塞 1（sha256 79701637 · 23831 B）。

### 主项：自动切下一首 — **PASS（三场景全过）**

1. 在线 酷狗 03:48 → 自动切搜索队列 #25 → 换源网易云 06:09（窗口 3.28 s / 复跑 2.23 s）。
2. 本地 3 首（晨光 00:10 → 晚霞 → 夜色 → 晨光…）循环不 stuck。
3. 队列尾 咪咕 03:59 → 自动回队首 酷狗 03:48（窗口 **0.51 s**）。

### 子判据：ENDED 态按播放键=重播当前曲 0 起 — **FAIL，但 owner 裁定作废**

- 源码互斥：`STATE_ENDED → advanceAfterEnded() → resolveAndPlay()` 置 `resolving=true, track=null`，`togglePlayPause()` 首行 `if (current.resolving || current.track == null) return` 直接吞掉播放键。
- 实测两次：14:13 手动 + 14:33 脚本干净复测（ENDED 后 68 ms 按播放 → 3.71 s 后下一首起播，**没有重播**）。
- `playPauseAction()` 里的 `STATE_ENDED → REPLAY` 是**死分支**（到 STATE_ENDED 时 track 已清空）。

**Owner 裁定（2026-12-21）**：「自动切歌取代 ENDED 静止态」是 0.2.6 的有意设计变更；原复测卡子句「ENDED 按播放=重播」属遗留口径，**不作为阻塞**，0.2.6 主项 PASS。

### 时间线（追加）

- 0.2.6（80c8d6b）：主项 PASS，子判据 FAIL → owner 裁定作废。
- 建议后续：复测卡更新子句（或 0.2.7 再顺手让 `togglePlayPause` 在 resolving 窗口内按播放 = 取消自动切歌并重播）。
