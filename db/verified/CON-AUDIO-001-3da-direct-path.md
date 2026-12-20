---
id: CON-AUDIO-001
title: 3DA 12ch 直出链路本身是通的（HAL DIRECT 12ch/48k/3DA16，underruns=0）
type: conclusion
status: verified
confidence: high
date: 2026-12-20
updated: 2026-12-20
vehicle: R3258H241597
tags: [audio, 3da, hal, direct, conclusion]
source: docs/真车大测试_20261220.md
evidence: ["docs/真车大测试_20261220.md", "外部: af_now.txt", "外部: logcat_p10.txt"]
related: [VEH-AUDIO-001, CON-AUDIO-002]
owner: 引擎线
---

# 结论

**3DA 12ch 直出链路本身是通的**：HAL 按 12ch/48k/3DA16 开了 DIRECT 输出线程；AudioTrack 以 `dev=29:bus10_3da_out` 建轨成功，66 包 / 122,298 帧（约 2.55 s 采样）`underruns=0`。

## 证据

- `dumpsys media.audio_flinger`（09:29 正常运行窗口，`af_now.txt`）：Output thread `AudioOut_CD`、type 1 (DIRECT)、48000 Hz、format `0x3d000001 (AUDIO_FORMAT_3DA_16BIT)`、12 ch、mask `0x0002d63f`、device `0x1000000 OUT_BUS`、flags `DIRECT|DIRECT_PCM`、buffer 44,472 B / 1,853 frames、Total writes 66 / Frames written 122,298 / underruns 0
- `logcat_p10.txt`：`auto_audio_output: opening output stream handle: 165 ... zone: bus10_3da_out, ch_num: 12`、`out_create_pcm: ... channels 24, format 3, rate 48000`、`avc_route: selectedDeviceId 29`

## 适用范围

- 车机 `R3258H241597` / Android 12 (API 31)，被测 云屿 484；采样窗口仅 ~2.5 s，30 分钟长稳未测（见 `db/not-tested/`）。
- 链路结论 = 硬件 / 路由 / 协议 / 打包全对，问题不在这段（见 `CON-AUDIO-002`）。
