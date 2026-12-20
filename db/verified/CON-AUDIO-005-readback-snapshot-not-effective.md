---
id: CON-AUDIO-005
title: 原厂 CUSTOMIZE 读回快照 ≠ 后级实际生效值
type: conclusion
status: verified
confidence: high
date: 2026-12-20
updated: 2026-12-20
vehicle: R3258H241597
tags: [audio, oem-sdk, eq, snapshot, conclusion]
source: docs/裁决_20261220.md
evidence: ["外部: aurora06/docs/factory_dsp_overlay.md (G0 / G2)", "外部: measurements/from_cloudisle/p0_2_eq_overlay_results.json (v0 vs v1)"]
related: [CON-AUDIO-004, MEA-20261219-01, MEA-20261220-02, PND-AUDIO-006]
owner: 引擎线
---

# 结论

**原厂 SDK 读回的 CUSTOMIZE 快照值不等于后级实际生效值**——两线独立实测互相印证：

1. AURORA-06 线 G0：原厂读回 CUSTOMIZE `[1,-1,-1,1,1,1,0,0,0]` 与 EQ 写平相比 **<0.16 dB**，无可辨识差异
2. 云屿测量线 12-19 P0 #2：原值 `[1,-1,0,1,3,5,5,4,2]` → 写 0 全平，差分仅 **+0.18 dB / max −1.0 dB@2k**
3. 但 G2 逐段写 ±3 dB → b0–b7 约 1:1 响应 → **写入非零值确实抵达后级**

→ 读回值不直接反映后级当前参数；可能需写入才激活，或仅 UI 保存/特定路径才下发。

## 证据

- G0_orig vs G1_s2 <0.16 dB；G2 b0–b7 ±3 dB 约 1:1（MEA-20261220-02）
- 12-19 五态录音 v0→v1 +0.18 dB（MEA-20261219-01）

## 待补

- 补一次「写 CUSTOMIZE 原值 → 立即测 → 写回」确认快照值何时被应用 → PND-AUDIO-006（AURORA-06 线 p22）
- ⚠ 车上 CUSTOMIZE 当前读回是 full2 后的恢复值 `[1,-1,-1,1,1,1,0,0,0]`，与 12-19 测前 `[1,-1,0,1,3,5,5,4,2]` 不同；下一轮动手前先读 9 段留底
