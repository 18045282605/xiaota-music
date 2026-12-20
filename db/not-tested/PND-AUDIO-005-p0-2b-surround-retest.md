---
id: PND-AUDIO-005
title: P0 #2b surround 复测：五态内置麦已完成，重复/校准麦待做
type: pending
status: not_tested
confidence: high
date: 2026-12-20
updated: 2026-12-20
vehicle: none
tags: [audio, surround, oem-dsp, pending]
source: 交接回复_云屿调音_给AURORA06_20261220.md
evidence: []
related: [CON-AUDIO-015, CON-AUDIO-022, CON-AUDIO-023, MEA-20261220-02, MEA-20261220-06, MEA-20261220-07, CON-AUDIO-004]
owner: 云屿调音/测量线
---

# P0 #2b 原厂 surround 复测

- 目标：s1 / s2 / s3 / s5 / s7 各 2–3 次重复、交替顺序、手机同位置，钉死 surround 取值与声场指纹
- 当前状态：**not_tested 未实测**；只有 full2 单轮指纹（CON-AUDIO-015）
- **2026-12-20 13:00 进展**：内置麦 A/B 已证 `surround=2` 屏蔽用户 EQ、`surround=1` 生效（MEA-20261220-06 / CON-AUDIO-022）。
- **2026-12-20 13:12–13:18 进展**：内置麦完成 s1/s2/s3/s5/s7 五态 flat 指纹 + 逐态 `bass0=+3`（basic 全五态、旧路径 s3/s5/s7）：**仅 s1 激活 EQ，s2/s3/s5/s7 全部屏蔽**（MEA-20261220-07 / CON-AUDIO-023）。**仍缺**：每态 2–3 次重复、交替顺序、手机同位置、外部校准麦复核；本条保持 not_tested（部分完成）。

- 前置条件：车机 R3258H241597 在线；原厂现场状态先冻结在 s2、不依赖；调音前必须显式写定 surround + 读回
- 验收标准：各模式重复测量可复现，频响差值稳定；写入值读回与实测一致
