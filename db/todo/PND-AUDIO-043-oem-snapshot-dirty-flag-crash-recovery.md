---
id: PND-AUDIO-043
title: 原厂快照脏标记、崩溃/断电恢复与回退壳口径
type: pending
status: todo
confidence: high
date: 2026-12-20
updated: 2026-12-20
vehicle: R3258H241597
tags: [audio, snapshot, recovery, rollback, todo]
source: 对话 2026-12-20 给原厂系统集成工程师的建议
evidence: []
related: [PND-AUDIO-012, PND-AUDIO-014, PND-AUDIO-032, CON-AUDIO-004, CON-AUDIO-026, CON-AUDIO-028, CON-AUDIO-030]
owner: 原厂系统集成工程师
---

# 原厂快照脏标记、崩溃 / 断电恢复与回退壳

- 目标：
  1. **写前快照 + 落盘脏标记**：任何原厂参数写入前先快照原值并写盘带脏标记；退出、切歌给别的 App、休眠前恢复；崩溃 / 断电后下次启动看到脏标记也要恢复。
  2. **启动核对**：启动时对比上次快照与当前原厂读回值，不一致就恢复。
  3. **回退壳**：建议原文「保留 CloudIsle 496 作回退一直到 M6 切换完成，新 App 出问题用户能一键退回旧壳」。
- 差异 / 备注：
  - 「CloudIsle」在本仓库通用名为「云屿」（`com.cloudisle.music`）；`CON-AUDIO-026` 已将迁移基线统一为云屿 496（484 + 495/496 修补，以 496 为准）；`docs/roadmap.md` M6 仍写「云屿 484 保留回退、清理临时 APK（保留 `directinstallhdb.dex`）」。回退壳版本 **496 vs 484** 待与 roadmap 对齐，不覆盖旧记录（见 `CON-AUDIO-030`）。
  - 恢复目标按 `CON-AUDIO-028`：使用写前当次读回快照，不硬编码 `[2,1,2,4,1,4,6,5,3]` / `surround=1`。
  - 一键回退的入口、权限、数据保留方式尚未定义。
- 与既有条目的关系：`PND-AUDIO-014` 已有「退出 / 强杀 / 崩溃看门狗恢复原厂快照」；本条补**持久化脏标记**、**跨断电下次启动核对**与**回退壳**。快照现值和读回校验见 `PND-AUDIO-012`。
- 当前状态：**todo 未进行**——代码未写，脏标记格式与恢复状态机未定。
- 验收标准：
  - 正常退出 / 强杀 / 崩溃 / ACC 断电四种场景，下次启动后原厂读回值 = 写前快照；
  - 脏标记读写有 logcat 证据，启动不一致时触发恢复并记录；
  - 回退壳可一键退回且保留登录态（与 `VEH-AUDIO-005` 同 keystore 覆盖装口径联动）；
  - 实车证据。
