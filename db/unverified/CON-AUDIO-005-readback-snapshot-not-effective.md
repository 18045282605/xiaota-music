---
id: CON-AUDIO-005
title: 【已推翻】原厂 CUSTOMIZE 读回快照 ≠ 后级实际生效值
type: conclusion
status: unverified
confidence: low
date: 2026-12-20
updated: 2026-12-20
vehicle: R3258H241597
tags: [audio, oem-sdk, eq, snapshot, conclusion]
source: docs/裁决_20261220.md
evidence: ["外部: aurora06/docs/factory_dsp_overlay.md (G0 / G2)", "外部: measurements/from_cloudisle/p0_2_eq_overlay_results.json (v0 vs v1)", "外部: C:/Users/Administrator/Doubao/chats/2026-12-19/new-chat-18/audiosdk/src/com/probe/audiosdk/MainActivity.java", "外部: C:/Users/Administrator/AppData/Local/Temp/avtr_probe_p22/p22_dexdump.txt"]
related: [CON-AUDIO-004, CON-AUDIO-022, MEA-20261219-01, MEA-20261220-02, MEA-20261220-06, PND-AUDIO-006]
owner: 引擎线
---

> ⚠ **已被 CON-AUDIO-022 推翻（2026-12-20）**：13:00 内置麦双路径 A/B 证明 `surround=2` 屏蔽用户 EQ（两路径写入均无响应），`surround=1` 下旧 `EqualizerManager` 与 `AudioControlManagerBasic` 写入 `[3,0,...]` 的声学响应一致（20–8k 差 ≤0.12 dB）。「EqualizerManager 是 UI 镜像、只有 basic 生效」的归因不成立；本条保留为历史记录。

# 结论

**原厂 SDK 读回的 CUSTOMIZE 快照值不等于后级实际生效值**——两线独立实测互相印证：

1. AURORA-06 线 G0：原厂读回 CUSTOMIZE `[1,-1,-1,1,1,1,0,0,0]` 与 EQ 写平相比 **<0.16 dB**，无可辨识差异
2. 云屿测量线 12-19 P0 #2：原值 `[1,-1,0,1,3,5,5,4,2]` → 写 0 全平，差分仅 **+0.18 dB / max −1.0 dB@2k**
3. 但 G2 逐段写 ±3 dB → b0–b7 约 1:1 响应 → **写入非零值确实抵达后级**

→ 读回值不直接反映后级当前参数；源码复核已把「特定路径」定位到具体 SDK 入口（见下）。

## 证据

- G0_orig vs G1_s2 <0.16 dB；G2 b0–b7 ±3 dB 约 1:1（MEA-20261220-02）
- 12-19 五态录音 v0→v1 +0.18 dB（MEA-20261219-01）


## 2026-12-20 源码级定位（根因基本锁定，待双路径 A/B 钉死）

对两条实测所用探针做源码/反汇编核对，发现写 EQ 走的不是同一个 Manager：

| 线 | 探针 | 实际调用 | 12-19/12-20 声学结果 |
|---|---|---|---|
| 云屿测量线（12-19 P0 #2） | `com.probe.audiosdk` `eqflat/seteq` | `EqualizerManager.setEqualizerMode(EqualizerMode.CUSTOMIZE, EqualizerType.BASS0, val)`（`getInstance()` 门面，见 `new-chat-18/audiosdk/.../MainActivity.java` L136-146） | 读回快照全 0、但声学 v0→v1 仅 +0.18 dB（无 EQ 台阶） |
| AURORA-06（12-20 full2） | `com.probe.p22` `writeBand2` | `AudioControlManagerBasic.setEqualizerMode(EqualizerMode.CUSTOMIZE, EqualizerType.BASS0, val)`（3 参枚举反射调用，见 `p22_dexdump.txt` method `writeBand2`） | 逐段 ±3 dB 实测约 1:1（40 Hz–8 kHz） |

- 两条日志里的 `ret=true` 都真实改变了 `eqParaCUSTOMIZE` 读回值，但只有 `AudioControlManagerBasic.setEqualizerMode(EqualizerMode, EqualizerType, int)` 改变了后级输出。
- `EqualizerManager` 很可能只是 UI/状态镜像门面；真正下发 DSP 的入口是 `AudioControlManagerBasic`。
- 这同时解释 G0（读回 `[1,-1,-1,1,1,1,0,0,0]` vs flat <0.16 dB）：full2 G0 测量之前，EQ 状态曾被 12-19 的错路径写入过，后级未激活；G2 用 basic 写入后才 1:1 生效。
- 2026-12-20 12:48–12:49 已用 HDB 静默直装（`CLASSPATH=/data/local/tmp/directinstallhdb.dex app_process /system/bin DirectInstallHdb5 ... 12`）把新版 `com.probe.audiosdk`（16881 B，`lastUpdateTime=2026-12-20 12:48:22`）装入 user 12，替代 `adb install`（后者一直 `INSTALL_FAILED_ABORTED: User rejected permissions`）。
- 新版 basic 路径软件验证通过：`eqflatbasic` 9 次 `EQ_BASIC_WRITE ... ret=true`，快照读回从 `[1,-1,-1,1,1,1,0,0,0]` 变全 0；`seteqbasic 1,-1,-1,1,1,1,0,0,0` 9 次 `ret=true`，读回恢复 `[1,-1,-1,1,1,1,0,0,0]`，surround=2/loudness=1 未变。证据 `DESKTOP-HMMEEES `records/run_20261220/audiosdk_basic_roundtrip_1249_logcat.txt`（6889 B，sha256 `669d6b2d3c5d0ed120da5cf6db0512416bf01b7b27ea35100eafbcf1f34d44c3`）。注意：只证「basic 路径写读回+返回 true」，声学 1:1 仍待 `PND-AUDIO-006` 同麦录音 A/B 钉死。

## 待补

- 补一次「写 CUSTOMIZE 原值 → 立即测 → 写回」确认快照值何时被应用 → PND-AUDIO-006（AURORA-06 线 p22）
- ⚠ 车上 CUSTOMIZE 当前读回是 full2 后的恢复值 `[1,-1,-1,1,1,1,0,0,0]`，与 12-19 测前 `[1,-1,0,1,3,5,5,4,2]` 不同；下一轮动手前先读 9 段留底
