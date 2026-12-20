---
id: CON-AUDIO-030
title: 实车复核修正：12ch 仅 66 包旁证、pin/restore 不自动恢复、EQ 限 20–8k、路由需 reconfigure
type: conclusion
status: verified
confidence: high
date: 2026-12-20
updated: 2026-12-20
vehicle: R3258H241597
tags: [audio, 3da, oem-sdk, routing, m1c]
source: 2026-12-20 本地 AI 实车结论；docs/引擎_真车验收清单_v1.md §五
evidence: ["docs/引擎_真车验收清单_v1.md", "docs/引擎契约_v1.md §3.0/§3.1/§5", "docs/真车大测试_20261220.md"]
related: [CON-AUDIO-001, CON-AUDIO-004, CON-AUDIO-022, CON-AUDIO-023, PND-AUDIO-001, PND-AUDIO-012, PND-AUDIO-014, PND-AUDIO-032, PND-AUDIO-042]
owner: 项目负责人
---

# 实车复核修正（2026-12-20）

> 本条修正/限定既有结论的适用范围；原记录不删不改。

- **mask**：Java 入参 `0x000B58FC`；HAL 报 `0x0002d63f`，是 **12 bit（不是 11 bit）**，对应 12 路。sink 建轨处打印实际 mask（`PND-AUDIO-042`）。
- **12ch 起播 / 150 包**：实车仅有 66 包 / 122,298 帧 / 2.55 s / `underruns=0`、随后 −101 的**旁证**；没有合法包样本/sha，12ch 采集通路未验证。150 包与 12ch 回采均**未完成**；`CON-AUDIO-001` 不能作为 150 包/回采验收依据。
- **pin/restore**：**原厂不会自动恢复**；实测中断后 EQ 全 0、surround=3，需手动恢复。必须 dirty journal 启动恢复；正常 save→pin→100–300 ms→读回；退出 try/finally + shutdown hook。
- **EQ**：s1 下旧 `seteq` 与 Basic `seteqbasic` 等效（20–8000 Hz 均值差 +0.02 dB、最大 0.12 dB）；s2/3/5/7 写入被屏蔽（≤0.23 dB）；Advanced 无 A/B、b8 无数据；>10 kHz 内置麦不可信，结论限 **20–8000 Hz**。
- **默认 surround**：s2 候选；s5 染色最大不建议；s1 需写平并读回；最终待 owner 拍板。
- **路由**：routeSet 只写偏好，sink 只在 `configure()` 选路；必须 reconfigure/reload；`setMode` 清 `failedThisBoot` 锁；485 未复验。
- **通话态**：新引擎无真车数据，标待实测；云屿 486/487 只作参考。
- **16ch 冲突处理**：Owner 拍板 16ch 可暴露，PND-028 保留 16ch/SpatialPreset 入口（默认页 12ch + 16ch 摘要，驻车可编辑矩阵/AUX 发送返回/预延时/宽度，行车只读/锁定）；O0–O3 旧名做别名，主名 AUX1–4；旧 16ch 包长 59,296/52,704 标历史；`SpatialRenderer` 4 预设映射到 AUX/矩阵，不新增输出路径；`TuningPreset` 公开 API 不动，矩阵/AUX 参数另立 `EngineConfig` JSON。
- **留 owner**：顶棚适用范围与等响默认值不擅自定。
