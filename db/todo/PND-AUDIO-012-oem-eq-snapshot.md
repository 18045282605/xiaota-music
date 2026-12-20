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
related: [CON-AUDIO-003, CON-AUDIO-005, CON-AUDIO-020, MEA-20261220-02]
owner: 引擎线 / AURORA-06 引擎线
---

# 原厂快照 / 9 段均衡器现值留底

- 目标：读原厂 9 段现值留底，做原厂快照 / 恢复验证。
- 2026-12-20 更新：探针侧 p22 已读取快照并在 full2 后恢复（surround=2, eq=[1,-1,-1,1,1,1,0,0,0], loudness=1, smartVol=1, volAdaptive=0, headrest=0，媒体音量 6），见 `MEA-20261220-02`。
- 仍未做：完整「启动 pin / 退出恢复」进 App 引擎与读回校验（HYBRID 口径）仍待落代码；App 内 SDK 其余 getter 可用性见 `CON-AUDIO-003`/`CON-AUDIO-020`。
- **2026-12-20 实车复核**：原厂不会自动恢复；实测中断后 EQ 全 0、surround=3，需手动恢复。引擎必须 dirty journal 启动恢复；正常 save→pin→100–300 ms→读回；退出 try/finally + shutdown hook。

## 2026-12-20 12:25 实车快照（R3258H241597，`com.probe.audiosdk` op=snapshot）

- eqMode=CUSTOMIZE
- eqPara（BAND order）= [bass0=1, superbass=-1, bass=-1, bassmid=1, mid=1, midtre=1, treble=0, supertreble=0, treble0=0] → `[1,-1,-1,1,1,1,0,0,0]`
- surround=2；loudness=1；volAdaptive=0；headrest=0；spatialEffect=1；soundSim=10；soundField balance=0 fader=0；specField=3；sweetSpot=0；ssAdaptive=1；smartVol=1；mediaFeature=1
- `STREAM_MUSIC` 音量 = 12（与 full2 恢复基线 6 不同，动前/恢复时按当次读回的 12 记录/恢复）
- 证据日志：`records/run_20261220/oem_snapshot_1221_logcat.txt`（856 B，sha256 `8f20f87d959737d39a5198acadec331f368d158c2046204948ab9c16415b153a`；两次快照值一致）
