---
id: CON-AUDIO-007
title: 原厂 CUSTOMIZE 读回快照不等于后级生效值；写非零才生效
type: conclusion
status: verified
confidence: high
date: 2026-12-20
updated: 2026-12-20
vehicle: R3258H241597
tags: [audio, dsp, eq, oem-sdk]
source: 交接回复_云屿调音_给AURORA06_20261220.md
evidence: ["外部: /home/user/Doubao/chats/38461143341889794/交接回复_云屿调音_给AURORA06_20261220.md", "外部: /home/user/Doubao/chats/38461143341889794/aurora06/docs/factory_dsp_overlay.md", "外部: /home/user/Doubao/chats/38461143341889794/measurements/from_cloudisle/p0_2_eq_overlay_results.json"]
related: [MEA-20261220-02, CON-AUDIO-004, PND-AUDIO-014]
owner: AURORA-06 引擎线
---

# 结论

原厂 CUSTOMIZE 的读回快照值不等于当前后级实际生效值；**只写 0（eqflat）测不出差异，写非零值会生效**。

## 证据

- 本线 G0：原厂快照 CUSTOMIZE `[1,-1,-1,1,1,1,0,0,0]` vs flat EQ 差 <0.16 dB
- 本线 G2：逐段写 ±3 dB，b0–b7 约 1:1 生效（`CON-AUDIO-004`）
- 对方 12-19 v0→v1（写 0 全平）仅 +0.18 dB、−1.0 dB@2k，没有预期台阶；只做“写 0”是方法缺陷，**12-19「原厂 9 段不叠加」结论已撤回**
- 双方合起来：读回快照没反映到后级，后级当时处于平/默认态；写非零值生效

## 未决

- 快照值何时会应用（写回才激活、UI 保存才下发、还是仅特定模式）未定 → `PND-AUDIO-014` 补「写 CUSTOMIZE 原值→立即测→写回」
- 当前车上读回值为 full2 恢复后的 `[1,-1,-1,1,1,1,0,0,0]`，下一轮前先读一遍留底
