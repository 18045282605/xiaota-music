---
id: PND-AUDIO-073
title: OBS-B：换源后进度条 seek 用旧时长映射（pointerInput key=Unit 闭包 stale）
type: pending
status: 0.2.8 待复测
confidence: high
date: 2026-12-21
updated: 2026-12-22
vehicle: none
tags: [audio, ui, seek, pointerinput, stale-closure, kotlin, compose, todo]
source: docs/平板复验报告_AURORA06-0.2.6_80c8d6b.md §OBS-B
evidence:
  - docs/平板复验报告_AURORA06-0.2.6_80c8d6b.md §OBS-B（sha256 79701637 · 23831 B）
  - 源码：src/app/.../NowPlayingScreen.kt @ 80c8d6b L551-553 / L585-590
  - ui_obsB_before.xml · ui_obsB_tap1240.xml · ui_obsB_tap932.xml · OBS-B_seek-map.png
related: [PND-AUDIO-063]
owner: UI 线 / NowPlaying Compose 层
---

# OBS-B：换源后进度条 seek 用旧时长

## 现象（0.2.6 / 80c8d6b，平板复验 OBS-B）

换源后曲目进度条点击 seek 用**上一首的时长**做比例映射：

- 当前曲 06:09（369 s），UI 显示 `00:04 / 06:09`（正确）。
- 点进度条 x=1240 → UI 落 **03:39**（应为 ~05:48）。
- 点进度条 x=932 → UI 落 **02:20**（应为 ~03:52）。
- 拟合用的时长 = **228 s**（= 上一首酷狗 03:48）。
- 复测 2 次一致（14:13 / 14:26）；而咪咕 03:59（239 s）映射正常。

## 根因（源码级）

`src/app/.../NowPlayingScreen.kt @ 80c8d6b`：

```kotlin
// L551-553
onSeekFraction = { tapped ->
    if (duration > 0L) onSeek((duration * tapped).toLong())
},
// L585-590
Modifier.pointerInput(Unit) {  // ← key 是 Unit！
    detectTapGestures { offset ->
        // … 用 onSeekFraction / duration 的闭包值算进度
        onSeekFraction(offset.x / width)
    }
}
```

`pointerInput` 的 `key` 是 **`Unit`**，块首次启动时 capture 当时的 `onSeekFraction` / `duration`。曲目换源后 `duration` 从 228 s 变 369 s，UI 文本（`Text(state.durationMs)`）因每次重组读新值 → 显示正确 **06:09**；但手势块的闭包仍是旧 **228 s** → 比例映射完全错误。

## 影响

用户换源后拖进度条落点偏差显著（最多落后 ~2 分钟），是**可感知的交互 bug**，非偶发、稳定复现。x≥1270 可能误触「下一首」按钮热区（曾把曲目直接切走）。

## 修复（一行 key 的改动）

```kotlin
// 改成：
Modifier.pointerInput(duration) {  // ← 用 duration 作 key，换源 → 自动重启手势块 capture 新值
```

或用 `rememberUpdatedState(onSeekFraction)` 在块内每次读最新值。顺手复核 ProgressTrack height(24.dp) 热区与「下一首」按钮间距。

## 时间线

- 0.2.6（80c8d6b）：OBS-B 首次记录，稳定复现。
- 建议：无论 0.2.6 放行与否，**0.2.7 必须修**（改动一行 key，风险极低，收益直接）。

## 验收标准

换源后（如酷狗 03:48 → 网易云 06:09），在 06:09 进度条上任意点击 → seek 落点比例正确（≈ `(tapX / width) * 369s`），不再用 228 s 映射。

## 0.2.8 复测（2026-12-22，对应 origin/main `fcadff3` · APK `65b721e`）

UI 线 `fix/0.2.8-tablet-observer` 合入 main（`fcadff3`），修复就是 `Modifier.pointerInput(duration)` 一行 key 改动。平板复测卡 `docs/平板复测卡_0.2.8.md` 第 2 项（OBS-B）覆盖：换源后分别在长曲 / 短曲进度条上点 50% / 75%，落点必须用当前曲自身时长（误差 ≤ 1s）、不再落到旧时长映射位置（原 0.2.6 现象 ~03:39 / ~02:20 一类）。
