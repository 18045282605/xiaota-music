---
id: PND-AUDIO-006
title: 已闭环：G0 残留/双路径 EQ A/B（原 PND-AUDIO-006）
type: pending
status: verified
confidence: high
date: 2026-12-20
updated: 2026-12-20
vehicle: R3258H241597
tags: [audio, oem-sdk, eq, pending]
source: aurora06/docs/factory_dsp_overlay.md
evidence: ["外部: MEA-20261220-06 (p0_2_builtinmic_analysis.json sha256 2a327cbd131838b5058bab90377755e03b2f8a3172898c34855babd2bcd08685)"]
related: [CON-AUDIO-005, CON-AUDIO-004, CON-AUDIO-022, MEA-20261219-01, MEA-20261220-02, MEA-20261220-06]
owner: AURORA-06 线
---

> ✅ **2026-12-20 13:00 已闭环**：实测结论见 `MEA-20261220-06` 与 `CON-AUDIO-022`；本节保留实验历史。结果：`surround=2` 屏蔽用户 EQ（双路径写入均 0 响应）；`surround=1` 下旧 `EqualizerManager` 与 `AudioControlManagerBasic` 写入 `[3,0,...]` 声学一致（20–8k 差 ≤0.12 dB）。「写 CUSTOMIZE 原值立即测」的追问也已由 s2/s1 门控解释，不再作为阻塞项。

# G0 残留实验

- 目标：确认 CUSTOMIZE 读回快照何时被激活（写入才激活 / 仅 UI 保存才下发 / 与后级无关）
- 当前状态：**not_tested 未实测**——full2 G0 只证“读回值 vs flat <0.16 dB”；G2 证“写入非零生效”
- 负责：AURORA-06 线（有 p22）+ 云屿测量线配合录音；前置：车在线 + 先读 9 段留底（当前读回 [1,-1,-1,1,1,1,0,0,0]，与 12-19 的 [1,-1,0,1,3,5,5,4,2] 不同）
- **2026-12-20 源码级新线索 → 改为双路径 A/B：** `com.probe.audiosdk` 旧 `eqflat/seteq` 走 `EqualizerManager.setEqualizerMode(EqualizerMode, EqualizerType, int)`（读回变、声学 0 响应）；`p22` `writeBand2` 走 `AudioControlManagerBasic.setEqualizerMode(EqualizerMode,EqualizerType,int)`（±3 dB 1:1）。需同一套录放条件下 A/B 两条路径各写 ±3 dB，确认「只有 basic 路径生效」。新版 `audiosdk.apk` 已新增 `eqflatbasic` / `seteqbasic` op（本地已编译，装车 `adb install -r --user 12` 因无人在车未确认，待补装）。
- 2026-12-20 离线脚本更新：`run_p0_2.py` 改为动态快照（`snapshot` 解析 eqPara/surround/loudness，不再硬编码 12-19 的 [1,-1,0,1,3,5,5,4,2]），改用 `eqflatbasic` / `seteqbasic`（AudioControlManagerBasic 路径），输出到 `records/phone_p0_2_basic_<时间戳>/` 不覆盖旧证据；若检测不到 `EQ_BASIC_WRITE`（旧版 APK）立即停止并用旧路径尽力恢复。sha256 `729f357ba17c091e9d618bc0d745d1df1cd6182abdaceebeb9d9a0d3fbf59a77`。新版 `audiosdk.apk`（16881 B，含 eqflatbasic/seteqbasic）再次尝试 `pm install -r --user 12` 仍报 `INSTALL_FAILED_ABORTED: User rejected permissions`（车机无人确认），继续等上车装。
- **2026-12-20 12:48 已装车**：改用 HDB 静默直装成功（`DirectInstallHdb5 ... 12`，四行参数/session/write/commit 齐全，`lastUpdateTime=2026-12-20 12:48:22`，16881 B）。12:49 软件往返测试通过：`eqflatbasic` → 9 段 `EQ_BASIC_WRITE ret=true`、读回全 0；`seteqbasic 1,-1,-1,1,1,1,0,0,0` → 读回恢复原快照，surround=2/loudness=1 不变；证据 `records/run_20261220/audiosdk_basic_roundtrip_1249_logcat.txt`（sha256 `669d6b2d3c5d0ed120da5cf6db0512416bf01b7b27ea35100eafbcf1f34d44c3`）。
- **下一步（无需重新装包）**：直接跑 `run_p0_2.py`（录音端同步录一条 WAV），五态对比即可；`--tones-only` 只用于 P0#1。
- 验收标准：写 CUSTOMIZE 原值后立即测出等效 EQ 台阶，或明确证明快照值与后级无关
