---
id: MEA-20261219-02
title: ch12_final 12 路 U7 Pro 中心耳位 ESS 基线（tau / drift / rms / 31 带）
type: measurement
status: verified
confidence: medium
date: 2026-12-19
updated: 2026-12-20
vehicle: R3258H241597
tags: [audio, 3da, baseline, ch12, measurement]
source: 对话 2026-12-19 19:40；ch12_baseline_U7Pro_center_ear_subset.csv
evidence: ["外部: measurements/from_cloudisle/ch12_baseline_U7Pro_center_ear_subset.csv (sha256 dc7668d18d7a6368d2d733a028ce955bb7a1a6892872d11c748ff455cdc7ff2d)", "外部: measurements/from_cloudisle/ch12_baseline_meta.json (sha256 fa12415695b3d2e2de6b1747401dc2f20f65f4b6a86ef631fa03465a2cdf9572)", "外部: DESKTOP-HMMEEES records/ch12_final/ch12_baseline.csv (sha256 d08e0625160a58745ba1ec5967ebb85d3312869ed464f02fbd04bb2888cf7869)", "外部: DESKTOP-HMMEEES records/ch12_final/results.json (sha256 f1e1dd60d5bbf33ba5b51753f1dcdee0613e66931eb4a66feebefa583ae7545b)"]
related: [MEA-20261219-01, PND-AUDIO-004, CON-AUDIO-012]
owner: 云屿调音/测量线
---

# 实测记录 · 2026-12-19 19:40（ch12_final 12 路 ESS 基线）

- 被测对象：3DA 12ch 直出，逐通道 ch0–ch11 扫频
- 实车 / 系统：R3258H241597 / Android 12 (API 31) / user 12
- 取证方式：`com.probe.meas` AudioTrack 12ch 3DA16（ENC=1001, 48k, mask=0x000B58FC, dev=bus10_3da_out, setVolume 1.0f），每路 20–20k ESS T=6.0s amp=24000 + 双 chirp 标记；Loostone PureMic U7Pro-K（WASAPI 48k）中心耳位

## 12 路基线（tau / delta_vs_ch0 / drift / rms_sig）

| ch | 名 | tau_ms | delta_vs_ch0_ms | drift_ppm | rms_sig_dbfs |
|---|---|---|---|---|---|
| 0 | FL | −8.23 | 0.00 | 155 | −66.0 |
| 1 | FR | −7.42 | +0.81 | 5 | −71.0 |
| 2 | FC | −7.94 | +0.29 | −142 | −67.0 |
| 3 | LFE | +2.25 | +10.48 | −47 | −60.5 |
| 4 | BL | −5.27 | +2.96 | 105 | −79.6 |
| 5 | BR | −3.52 | +4.71 | −37 | −76.7 |
| 6 | SL | −7.29 | +0.94 | −293 | −79.0 |
| 7 | SR | −3.25 | +4.98 | 15 | −78.0 |
| 8 | TFL | −6.04 | +2.19 | 9 | −74.4 |
| 9 | TFR | −2.40 | +5.83 | 13 | −74.2 |
| 10 | TBL | −3.83 | +4.40 | −131 | −77.1 |
| 11 | TBR | −2.46 | +5.77 | 3 | −74.9 |

- 十带（63 / 125 / 160 / 250 / 500 / 1k / 2k / 4k / 8k / 10k Hz）的 rel 值见子集 CSV；完整 31 频带（20–20k Hz，372 数据行）已生成 `channel_frequency_response.csv`（sha256 `4a5f00620c5a2b3f8110c3b5b422e9ae5b0e3b65b3699f3b64b1fc57ecaf7dbf`），延时表 `channel_delays.csv`（sha256 `86f9414c0ab9b0ace3197ab995f3ad32c141ac7c6a2c527e10a0cc0a9310e677`），均已放 vm `measurements/from_cloudisle/`；ch3 LFE 在 125 Hz 有峰（实测 66.9 dB）已验证

## 局限（confidence medium）

- ch4（BL）仅 1 次有效；ch3（LFE）复测不一致 → 整体按 provisional 看
- 仅 63–10k 子集；完整 31 频带 `ch12_baseline.csv`（2725 B，sha256 `d08e0625160a58745ba1ec5967ebb85d3312869ed464f02fbd04bb2888cf7869`）/ `results.json`（17667 B，sha256 `f1e1dd60d5bbf33ba5b51753f1dcdee0613e66931eb4a66feebefa583ae7545b`）/ `analyze_multi.py`（sha256 `bdb474a633bb894ae1056682bf80c2edb30a50f67b642fc9f43c219d0539679b`）/ `measure_all.py`（sha256 `da28c18815cdbd9b26d6c8b0378bc6c2af902f54a2908e977a42257836604852`）已同步到 vm `measurements/from_cloudisle/`（PND-AUDIO-015）
- 声道顺序按逻辑名 FL FR FC LFE BL BR SL SR TFL TFR TBL TBR；**物理喇叭对应（12 路→25 喇叭）未做短音定位** → PND-AUDIO-004
- 该延时表换算成的 provisional layout 只可当解析器测试输入，不可当调音值（CON-AUDIO-012）
