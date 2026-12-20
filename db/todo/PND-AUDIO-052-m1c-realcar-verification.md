---
id: PND-AUDIO-052
title: M1c 3DA 12ch 实车待验：选路/150 包/12ch 回采/通话态/dirty journal 恢复
type: pending
status: todo
confidence: high
date: 2026-12-20
updated: 2026-12-20
vehicle: none
tags: [audio, 3da, 12ch, real-car, pending]
source: 分支 feat/m1c-12ch-sink-v3（基于 ea93073 / origin/main edce16e）；docs/引擎契约_v1.md §8；docs/云屿496_移交说明_v1.md
evidence: []
related: [CON-AUDIO-031, CON-AUDIO-026, PND-AUDIO-008, PND-AUDIO-014]
owner: 引擎线 / 原厂集成线
---

# 待办（2026-12-20）

M1c 仅在 JVM 单测验证，以下需实车（R3258H241597）补齐：

1. **真车出声 probe18 未验收**：各通道单音/扫频外采确认 12ch→25 喇叭映射、metadata 最小集、buffer 节奏；确认 N 是否固定 826、尾部 195 帧处理；协议层已到 MCR metadata 层，但真车是否真出声尚未验收。
2. `bus10_3da_out` 设备按 address 命中（不写死 dev id 29）、`setPreferredDevice` 实际路由与 AudioTrack 建轨日志（request mask `0x000B58FC` / actual mask `0x0002d63f`）核对。
3. 连续 150 包 / 12ch 回采：采集合法 3DA16 包样本与 sha、underruns=0、短写=0；当前仅有 66 包/122,298 帧/2.55 s、underruns=0、-101 旁证，12ch 采集通路未验证。
4. 运行期写失败/6 s 看门狗自动回退 2ch、`failedThisBoot` 锁与 `onRouteChanged`/`onFallbackResync(positionUs)` 真机行为；显式切路由清锁后 reconfigure/reload。
5. 通话态（`MODE_IN_CALL`）：先做最小复现与日志采集，不先下可靠性结论。
6. 原厂 pin/restore 不在本线；原厂不会自动恢复，需原厂集成线实现 dirty journal 启动恢复并实车验证。
7. 切歌/seek/长稳、ExoPlayer 真实解码本地文件走 3DA 路由未实机验证。
