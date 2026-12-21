---
id: PND-AUDIO-057
title: 中断场景 3DA/参数/路由恢复回归（通话/语音/导航/焦点）
type: pending
status: not_tested
confidence: high
date: 2026-12-20
updated: 2026-12-21
vehicle: R3258H241597
tags: [audio, 3da, interruption, focus, pending]
source: 对话 2026-12-20 给原厂系统集成工程师的建议
evidence: []
related: [CON-AUDIO-002, CON-AUDIO-006, CON-AUDIO-007, MEA-20261220-03, VEH-AUDIO-006, PND-AUDIO-014, PND-AUDIO-016, CON-AUDIO-030, PND-AUDIO-062]
owner: 原厂系统集成工程师
---

# 中断场景恢复回归

## 待验中断场景

1. 来电 / 蓝牙通话；
2. 语音助手（主音区 0，语音助手 −1，别写错 zone）；
3. 导航播报（`bus0_media` 与 `bus1_navigation` 物理分离，导航混音不应经过本 App 的 DSP）；
4. 音频焦点 transient / duck / loss。

每条中断都要有「恢复后参数 / 音量 / 路由回到中断前」的回归用例，记录实际路由、读回值与日志。

## 既有事实

- `CON-AUDIO-007` / `MEA-20261220-03`：车机蓝牙通话态 `MODE_IN_CALL` 下系统拒绝 3DA direct 输出（AudioPolicy `direct output can not be supported when in call`），486 冷启因此误锁 `failedThisBoot`；**487** 改为通话中瞬态回退（不写 `failedThisBoot`），挂断后 `onRouteReallowed` 自动重载当前曲。全链路复现仍待 `PND-AUDIO-016`。
- 看门狗误判修复规则（`dd9ab10` / 485 复验）必须带进新 App：看门狗只在 `playing==true` 计时，显式切路由清 `failedThisBoot`（`CON-AUDIO-002`、`CON-AUDIO-006`、`PND-AUDIO-014`）。
- 语音助手 zone、导航总线隔离的接口口径见 `VEH-AUDIO-006`（当前 unverified，db 无原始日志）。

## 差异标注

- 建议原文称「486 的通话自动恢复 3DA 逻辑」；db 证据是 486 冷启失败现场、**487** 修复并带挂断自动重载（`MEA-20261220-03`、`CON-AUDIO-007`）；`knowledge/02` §3 版本线把「通话自动恢复 3DA」记在 486。落地时按 db 的 487 口径，不覆盖旧条目（见 `CON-AUDIO-030`）。

## 当前状态

**not_tested 未实测**——仅通话态有已验证根因与修复；语音助手、导航播报、音频焦点 transient/duck/loss 的恢复全未验。

## 验收标准

- 四类中断逐一实车，中断前后读回快照、音量、路由一致；
- 无 `failedThisBoot` 误锁，恢复后路由回到中断前（3DA / 2ch）且无爆音；
- 每项有原始 logcat / 读回值证据（四件套，`PND-AUDIO-061`）。

## 2026-12-21 owner 豁免标注（仅加注，不改原文）

- 状态标注：**owner 豁免 / 不要求**（豁免日期：2026-12-21；适用范围：本轮 / 0.2.3；**不计入 NO-GO**）。
- owner 决定原文要点：30 分钟长稳与中断矩阵（RC-206、RC-601～610 等）不再作为本轮放行门槛，风险由 owner 自用承担；0.2.3 仍按现有最小集跑，这两类不得计入 NO-GO 理由。
- 原 `not_tested` 状态、原四类中断场景与验收标准/证据要求均保留，仅加状态标注。
