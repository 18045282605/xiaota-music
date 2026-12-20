---
id: PND-AUDIO-053
title: 16ch 内部母线实车待验：150 包/12ch 回采/30min/通话态/原厂 journal
type: pending
status: todo
confidence: high
date: 2026-12-20
updated: 2026-12-20
vehicle: none
tags: [audio, 16ch, internal-bus, real-car, pending]
source: docs/引擎_16ch内部母线_v1.md；分支 feat/16ch-internal-bus-v2（基线 813f667）
evidence: []
related: [CON-AUDIO-032, CON-AUDIO-031, PND-AUDIO-052, VEH-AUDIO-003]
owner: 引擎线 / 原厂集成线
---

# 待办（2026-12-20）

16ch 内部母线目前仅完成离线内核 + JVM 单测 + 合成 PCM 回归，以下需实车（R3258H241597）补齐：

1. 150 包自检与真正 12ch 回采：采集合法 3DA16 44,472 B 包样本与 sha、underruns=0；当前无样本/sha，12ch 采集通路未验证；不得声称与实车逐字节对齐。
2. 30 min 连续播放/切歌/切预设/开关氛围实车长稳；JVM 10 分钟离线渲染只作参考。
3. 通话态（486 蓝牙通话冷启 status -38 / 487 瞬态回退 + `onRouteReallowed`）：先做最小复现与日志采集，485 未复验，不把 484 的 -101 当作已修复。
4. 原厂 pin/restore dirty journal 实车验证：启动读当前快照落盘 → pin → 100–300 ms 读回；强杀后下次启动 journal 兜底；车机重启后的读回未验证，下次上车先读当前快照再决定。
5. 12 路→25 喇叭 physical/delay_ms/极性表闭环前不得填写猜测值；等响/氛围/预设需真车盲听 A/B 与校准麦复核。
6. 16ch 实车实验协议（52,704 B / 1647 帧 / frame1=19840 / totalChans=12，B0–B11 + O0–O3 经 SpatialRenderer）仅作口径参考；主输出始终 12ch，禁止发 16ch 包。
