---
id: PND-AUDIO-006
title: G0 残留：写 CUSTOMIZE 原值→立即测→写回 未做
type: pending
status: not_tested
confidence: high
date: 2026-12-20
updated: 2026-12-20
vehicle: none
tags: [audio, oem-sdk, eq, pending]
source: aurora06/docs/factory_dsp_overlay.md
evidence: []
related: [CON-AUDIO-005, CON-AUDIO-004, MEA-20261219-01, MEA-20261220-02]
owner: AURORA-06 线
---

# G0 残留实验

- 目标：确认 CUSTOMIZE 读回快照何时被激活（写入才激活 / 仅 UI 保存才下发 / 与后级无关）
- 当前状态：**not_tested 未实测**——full2 G0 只证“读回值 vs flat <0.16 dB”；G2 证“写入非零生效”
- 负责：AURORA-06 线（有 p22）+ 云屿测量线配合录音；前置：车在线 + 先读 9 段留底（当前读回 [1,-1,-1,1,1,1,0,0,0]，与 12-19 的 [1,-1,0,1,3,5,5,4,2] 不同）
- **2026-12-20 源码级新线索 → 改为双路径 A/B：** `com.probe.audiosdk` 旧 `eqflat/seteq` 走 `EqualizerManager.setEqualizerMode(EqualizerMode, EqualizerType, int)`（读回变、声学 0 响应）；`p22` `writeBand2` 走 `AudioControlManagerBasic.setEqualizerMode(EqualizerMode,EqualizerType,int)`（±3 dB 1:1）。需同一套录放条件下 A/B 两条路径各写 ±3 dB，确认「只有 basic 路径生效」。新版 `audiosdk.apk` 已新增 `eqflatbasic` / `seteqbasic` op（本地已编译，装车 `adb install -r --user 12` 因无人在车未确认，待补装）。
- 2026-12-20 离线脚本更新：`run_p0_2.py` 改为动态快照（`snapshot` 解析 eqPara/surround/loudness，不再硬编码 12-19 的 [1,-1,0,1,3,5,5,4,2]），改用 `eqflatbasic` / `seteqbasic`（AudioControlManagerBasic 路径），输出到 `records/phone_p0_2_basic_<时间戳>/` 不覆盖旧证据；若检测不到 `EQ_BASIC_WRITE`（旧版 APK）立即停止并用旧路径尽力恢复。sha256 `729f357ba17c091e9d618bc0d745d1df1cd6182abdaceebeb9d9a0d3fbf59a77`。新版 `audiosdk.apk`（16881 B，含 eqflatbasic/seteqbasic）再次尝试 `pm install -r --user 12` 仍报 `INSTALL_FAILED_ABORTED: User rejected permissions`（车机无人确认），继续等上车装。
- 验收标准：写 CUSTOMIZE 原值后立即测出等效 EQ 台阶，或明确证明快照值与后级无关
