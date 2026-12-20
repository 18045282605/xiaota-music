---
id: PND-AUDIO-062
title: 系统集成真车验收矩阵（建议写入验收清单）
type: pending
status: not_tested
confidence: high
date: 2026-12-20
updated: 2026-12-20
vehicle: R3258H241597
tags: [audio, integration, acceptance, pending]
source: 对话 2026-12-20 给原厂系统集成工程师的建议
evidence: []
related: [PND-AUDIO-001, PND-AUDIO-003, PND-AUDIO-008, PND-AUDIO-016, PND-AUDIO-017, PND-AUDIO-035, PND-AUDIO-056, PND-AUDIO-057, PND-AUDIO-058, PND-AUDIO-059, PND-AUDIO-061]
owner: 原厂系统集成工程师
---

# 系统集成真车验收矩阵

- 目标：把建议的测试矩阵写进真车验收清单（本条只在 db 登记，`docs/` 验收清单未改）：

  | # | 场景 | 记录要求 |
  |---|---|---|
  | 1 | 冷启动、ACC 断电重上、休眠唤醒 | 实际路由、读回值、日志 |
  | 2 | 音量 0→100 全扫 | 实际档位 / 音量映射值、无「滋啦」/泵动 |
  | 3 | 三家音源来回切 | 实际路由、读回值、日志 |
  | 4 | App 与 QQ / 网易 / 原厂音乐互相切前台 | 原厂态是否还原、焦点变化、路由 |
  | 5 | 来电、语音助手、导航播报打断 | 中断前 / 中 / 后路由、参数、音量 |
  | 6 | 长时间 30 分钟 3DA 播放 | underrun、路由、读回值、日志 |
  | 7 | 平板无 SDK / 无 3DA 场景 | 降级 2ch、不崩、日志 |
  | 8 | 异常恢复（强制杀进程后原厂状态是否还原） | 写前快照 vs 恢复后读回 |

- 每项记录实际路由、读回值与日志；结论按四件套提交（`PND-AUDIO-061`）。
- 与既有项关系：30 分钟 3DA 长稳见 `PND-AUDIO-003`；长播 / 暂停 / seek / 切路由见 `PND-AUDIO-008`；通话态瞬态回退全链路见 `PND-AUDIO-016`；车机独占时间窗见 `PND-AUDIO-017`；校准麦基线见 `PND-AUDIO-035`。
- 当前状态：**not_tested 未实测**——矩阵未执行；新 App 已落 M1b/M1c 代码（仅 JVM），系统集成项仍待实现/实车（`PND-AUDIO-054…061`）。
- 验收标准：8 项逐项有实际路由、读回值、原始日志 / 截图与四件套；缺项写明阻塞原因；平板项与真车项分开记录，不互相顶替。
