---
id: MEA-20261220-01
title: 实车大测试 · 云屿 484 3DA 看门狗误判与 failedThisBoot 锁 2ch
type: measurement
status: verified
confidence: high
date: 2026-12-20
updated: 2026-12-20
vehicle: R3258H241597
tags: [audio, 3da, watchdog, cloudisle-484, measurement]
source: docs/真车大测试_20261220.md
evidence: ["docs/真车大测试_20261220.md", "外部: stream_retest1.txt (4.2 MB, PC 本地)", "外部: af_now.txt", "外部: logcat_p10.txt", "外部: 当天截图"]
related: [CON-AUDIO-001, CON-AUDIO-002, PND-AUDIO-011]
owner: 引擎线
---

# 实测记录 · 2026-12-20

- 被测对象：云屿 `1.9.8-own.484`（`com.cloudisle.music`，versionCode 484，uid 10057）
- 实车：`R3258H241597` / `ICHU3200E16-ADV` / Android 12 (API 31) / 2560×1440 426dpi / 活跃 user 12 / 系统 `5.2.0.223(SP19C00E100R1P100)`
- 取证方式：PC 端 `adb logcat -v time` 流式落盘（车机主缓冲 ~20 s）、`dumpsys media.audio_flinger`、截图、`/proc/<pid>/stat`

## 观察 1（P0）· 冷启动 8 s 内 −101 掉 2ch

- `configure` 后 ExoPlayer 等 NE 流地址未 `play()`；NE 匿名接口 400 重试 3 次耗时 ~5.7 s，期间往 sink 灌静音占位
- AudioTrack `buf=11118f`（231.6 ms 缓冲）被填满 → `AudioTrack.write` 不排空 → `drainPending` 返回 `DRAIN_BLOCKED` → **6 s 超时**（`STALL_TIMEOUT_MS = 6000`，不看 playing）
- 日志：`09:49:09.439 W/AvtrRoute: 3DA runtime failure code=-101 posUs=0 -> 2ch fallback`；`posUs=0` 是 `playing=false` 的指纹
- 代码位置：`Avtr3daAudioSink.kt` 的 `drainPending()`

## 观察 2（P1）· `failedThisBoot` 锁死整进程

- `AudioRouteController.preferThreeDa()` 只要 `failedThisBoot` 置位就永久回退 2ch；`setMode()` 与 H5 `routeSet(mode)` 只写 `mode` 不清锁 → UI 点 3DA 无效，需杀进程重启

## 观察 3（P2，观察项）

- DSP 引擎性能：`avgBlock=0.06–0.20 ms · maxBlock=0.07–0.59 ms · rt=129–430× · clip=0 · miss=0`（回退后首条冷启 avgBlock=0.926 / maxBlock=2.305 ms、rt=28×）
- CPU：播放 + UI 约 8.1% 单核
- 原厂 SDK（app_process 裸跑）：`getApiVersion=1.1.8.400`、`getEqualizerMode=CUSTOMIZE`、EQ 段范围 −7..7、`Advanced.getSurroundMode=1` 可读；12 个带 `ohos.rpc` 的 getter 抛 `UnsatisfiedLinkError`
- QQ 音源 104009 风控；Q001 / Q003 阻塞
- UI 自动化被同机另一会话抢前台干扰，结果不作数

## 处置

- cloudisle 本地 `dd9ab10`（未 push / 未编译）：看门狗只在 playing 计时；切非 2ch 清 `failedThisBoot`
- 待 485 编译上车复验 → `PND-AUDIO-011`
