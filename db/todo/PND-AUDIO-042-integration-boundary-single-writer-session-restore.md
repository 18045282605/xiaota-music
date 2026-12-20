---
id: PND-AUDIO-042
title: 系统集成职责边界、单写者与会话级原厂还原
type: pending
status: todo
confidence: high
date: 2026-12-20
updated: 2026-12-20
vehicle: none
tags: [audio, integration, ownership, todo]
source: 对话 2026-12-20 给原厂系统集成工程师的建议
evidence: []
related: [VEH-AUDIO-002, VEH-AUDIO-005, CON-AUDIO-004, CON-AUDIO-018, PND-AUDIO-009, PND-AUDIO-014, PND-AUDIO-032, PND-AUDIO-043]
owner: 原厂系统集成工程师
---

# 系统集成职责边界、单写者与会话级原厂还原

- 目标：
  1. **边界**：只做第三方 App 在合法能力面内能做的事——HMS AudioControl SDK 反射参数、3DA 设备申请与降级、音频焦点 / 中断、音量映射、开机自启、安装更新通道。**不碰** root、系统签名、HAL/DSP 固件、`/cust`、白名单签名绕过；这些已在 `VEH-AUDIO-002`、`knowledge/03` §3.5、`knowledge/07` §9 判死，不重复投入。
  2. **职责与单写者**：引擎负责「怎么算声」；系统集成负责「什么时候写、写给谁、出问题怎么恢复」。原厂参数写入所有权只留一处，UI、调音师、引擎不得各写一份。
  3. **会话级叠加**：只在本 App 自己的播放会话内做 `HYBRID / FACTORY_IN_CHAIN` 叠加；用户切到 QQ / 网易 / 原厂音乐、或退后台失去音频焦点时立即还原原厂态，避免原厂音效被本 App 设置残留。不与原厂 AutoVolume / 音量等响双重补偿，自动音量只能一家管。
- 与现有口径的关系：`CON-AUDIO-004` / `PND-AUDIO-014` 写的是「启动 pin 后级 + 退出 / 强杀 / 崩溃恢复」；本条补「会话 / 焦点边界即还原」与写入所有权。两者需合并成一张状态机（启动 / 获焦 / 失焦 / 切歌给别 App / 退出 / 休眠）。
- 当前状态：**todo 未进行**——策略未写入引擎契约，代码未写；需与 `PND-AUDIO-014`、`PND-AUDIO-032` 一起拍板。
- 验收标准：
  - 写入接口单写者（只有集成层持有写锁 / 反射封装），UI 与引擎只读状态；
  - 切到别家音乐 / 失去音频焦点后读回原厂态与写前快照一致；
  - 本 App 会话内恢复叠加不重复写入；
  - 自动音量无双补偿（与 `PND-AUDIO-009` 联动，原厂 `CON-AUDIO-018` 的开关口径需实车复核）；
  - 实车 logcat 与读回证据。
