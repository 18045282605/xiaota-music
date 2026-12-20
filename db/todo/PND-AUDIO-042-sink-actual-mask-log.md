---
id: PND-AUDIO-042
title: sink 建轨处打印实际 mask（Java 0x000B58FC / HAL 0x0002d63f）
type: pending
status: todo
confidence: high
date: 2026-12-20
updated: 2026-12-20
vehicle: R3258H241597
tags: [audio, 3da, mask, sink, todo]
source: 2026-12-20 本地 AI 实车结论
evidence: ["docs/真车大测试_20261220.md", "db/vehicle/VEH-AUDIO-001-3da-output-interface.md"]
related: [CON-AUDIO-001, CON-AUDIO-029, PND-AUDIO-001]
owner: 引擎线
---

# sink 建轨处打印实际 mask

- 背景：Java 建轨入参 `MASK=0x000B58FC`；HAL 回报 `0x0002d63f`。后者是 **12 bit（不是 11 bit）**，对应 12 路，属正常。
- 待办：在 `AudioTrack` / `Avtr3daAudioSink` 建轨处打印 Java 入参与实际/回报 mask，写入诊断 JSON 或日志，便于真车核对。
- 验收：建轨日志同时出现 `0x000B58FC`（入参）与 `0x0002d63f`（HAL/实际，若可读）；不因 mask 差异误判通道数或改写入参。
