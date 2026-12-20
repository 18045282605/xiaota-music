---
id: PND-AUDIO-061
title: 结论取证四件套与“真值+噪声底”验收规范
type: pending
status: todo
confidence: high
date: 2026-12-20
updated: 2026-12-20
vehicle: none
tags: [audio, evidence, methodology, todo]
source: 对话 2026-12-20 给原厂系统集成工程师的建议
evidence: []
related: [CON-AUDIO-012, MEA-20261220-07, PND-AUDIO-035, PND-AUDIO-037, PND-AUDIO-062]
owner: 原厂系统集成工程师
---

# 结论取证四件套与「真值 + 噪声底」验收规范

- 目标：每个结论带四件套——**路径 + 字节数 + SHA256 + 原始日志 / 截图**；每个「过」带**真值 + 噪声底**，不只回「试了可以」。
- 现状：
  - `db/README.md` / `db/schema.md` 已有 evidence 与大文件不入库规则；
  - `knowledge/07` P10 / P11 已有「结论要有两个数字（真值 + 噪声底）」「交付物即证据（文件名 + 字节数 + SHA / 版本号 + 机位参数）」原则；
  - 本条要求把上述原则写成真车验收清单的硬门槛。
- 当前状态：**todo 未进行**——尚未写入验收清单模板或检查项。
- 验收标准：
  - 新真车验收项均按四件套提交；缺件退回；
  - 测量类结论同时给真值与噪声底，差值 ≤ 噪声底才判无损；
  - 大文件只留链接 + sha256；
  - 在 `docs/引擎_真车验收清单_v1.md` 或后续验收模板中落地（本条只登记 db，不改 docs）。
