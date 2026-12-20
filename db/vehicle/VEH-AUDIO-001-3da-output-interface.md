---
id: VEH-AUDIO-001
title: 3DA 12 通道直出接口调查（AvtrRoute / Avtr3DA / HAL）
type: interface
status: verified
confidence: high
date: 2026-12-20
updated: 2026-12-20
vehicle: R3258H241597
tags: [audio, 3da, hal, routing, avtr]
source: docs/真车大测试_20261220.md
evidence: ["docs/真车大测试_20261220.md", "外部: stream_retest1.txt", "外部: af_now.txt", "外部: logcat_p10.txt"]
related: [CON-AUDIO-001, CON-AUDIO-002]
owner: 引擎线
---

# 3DA 12 通道直出接口调查

## 已知接口 / 日志 tag

- `AvtrRoute`：路由配置与回退（`route=3DA` / `route=2ch`、`3DA runtime failure code=-101 ... -> 2ch fallback`）
- `Avtr3DA`：3DA AudioTrack 建立（`cockpit dsp cfg inRate=44100 inCh=2 enc=2 -> 48000/12ch ...`、`AudioTrack built minBuf=46176 bufBytes=266832 pref=true dev=29:bus10_3da_out`）
- `AvtrEQ`：EQ 路由（`route=3DA` / `route=2ch`）
- `AvtrNcm`：网络音源（冷启动匿名接口 400 → bare guest）

## 输出链路（实车 12-20）

- 设备地址：`dev=29:bus10_3da_out`（按地址发现，不写死 29）
- AudioTrack：`in=2ch sr=44100 enc=2 -> out=48000/12ch`，`buf=11118f`，minBuf 拉伸后 266,832 B（约 231.6 ms 缓冲）
- HAL：`Output thread AudioOut_CD, type 1 (DIRECT)`、48000 Hz、`AUDIO_FORMAT_3DA_16BIT`（0x3d000001）、12 ch、mask `0x0002d63f`（FL FR FC LFE BL BR SL SR TFL TFR TBL TBR）、device `0x1000000 OUT_BUS`、flags `DIRECT|DIRECT_PCM`、HAL buffer 44,472 B / 1853 frames
- 子系统日志：`auto_audio_output: opening output stream handle: 165 ... zone: bus10_3da_out, ch_num: 12`、`out_create_pcm: ... channels 24, format 3, rate 48000`、`avc_route: selectedDeviceId 29`

## 备注

- `AudioRouteController.preferThreeDa()` = `mode != STEREO_2CH && !failedThisBoot && findThreeDaDevice() != null`，即 `failedThisBoot` 会锁死整进程。
- 详见实测记录 `MEA-20261220-01`。
