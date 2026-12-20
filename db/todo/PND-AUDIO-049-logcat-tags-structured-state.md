---
id: PND-AUDIO-049
title: 统一 logcat tag 与切换结构化状态行
type: pending
status: todo
confidence: high
date: 2026-12-20
updated: 2026-12-20
vehicle: none
tags: [audio, observability, logcat, todo]
source: 对话 2026-12-20 给原厂系统集成工程师的建议
evidence: []
related: [VEH-AUDIO-001, CON-AUDIO-012, PND-AUDIO-050]
owner: 原厂系统集成工程师
---

# 统一 logcat tag 与切换结构化状态行

- 目标：每个子系统统一 logcat tag（建议：`AvtrRoute` / `AvtrOem` / `AvtrAudioFocus` 等）；路由 / OEM / 焦点切换时打一行结构化状态：路由、设备 address、原厂快照 id、焦点状态、音量映射值；日志只记状态不刷屏。
- 现状：
  - 已有 tag：`AvtrRoute` / `Avtr3DA` / `AvtrEQ` / `AvtrNcm`（`VEH-AUDIO-001`）；
  - `AvtrOem`、`AvtrAudioFocus` 为建议新增，尚未实现。
- 注意：车机 logcat 主缓冲仅 ~20 s，必须 PC 端 `adb logcat -v time > file` 流式抓（`CON-AUDIO-012` 踩坑清单）。
- 当前状态：**todo 未进行**——tag 清单与结构化字段未写进引擎契约 / 实现。
- 验收标准：
  - 固定 tag 清单写入契约或诊断文档；
  - 路由 / OEM / 焦点 / 音量切换各打一行结构化状态，可被脚本解析；
  - 不刷屏、无敏感信息（路径 / 账号 / token）；
  - 实车日志样例（四件套，`PND-AUDIO-050`）。
