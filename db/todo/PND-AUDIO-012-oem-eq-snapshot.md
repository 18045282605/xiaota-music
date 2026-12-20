---
id: PND-AUDIO-012
title: 原厂快照 / 9 段均衡器现值留底
type: pending
status: todo
confidence: high
date: 2026-12-20
updated: 2026-12-20
vehicle: R3258H241597
tags: [audio, oem-sdk, eq, snapshot]
source: docs/真车大测试_20261220.md
evidence: ["外部: /home/user/Doubao/chats/38461143341889794/aurora06/docs/factory_dsp_overlay.md"]
related: [CON-AUDIO-003, CON-AUDIO-007, CON-AUDIO-009, MEA-20261220-02]
owner: 引擎线 / AURORA-06 引擎线
---

# 原厂快照 / 9 段均衡器现值留底

- 目标：读原厂 9 段现值留底，做原厂快照 / 恢复验证。
- 2026-12-20 更新：探针侧 p22 已读取快照并在 full2 后恢复（surround=2, eq=[1,-1,-1,1,1,1,0,0,0], loudness=1, smartVol=1, volAdaptive=0, headrest=0，媒体音量 6），见 `MEA-20261220-02`。
- 仍未做：完整「启动 pin / 退出恢复」进 App 引擎与读回校验（HYBRID 口径）仍待落代码；App 内 SDK 其余 getter 可用性见 `CON-AUDIO-003`/`CON-AUDIO-009`。
