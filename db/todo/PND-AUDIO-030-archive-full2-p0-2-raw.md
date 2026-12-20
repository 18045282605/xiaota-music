---
id: PND-AUDIO-030
title: 归档 full2 / scan / 12-19 P0 #2 原始日志与测法（补数据缺口）
type: pending
status: todo
confidence: high
date: 2026-12-20
updated: 2026-12-20
vehicle: none
tags: [audio, handover, data, log, todo]
source: 交接回复_云屿调音_给AURORA06_20261220.md
evidence: []
related: [MEA-20261219-01, MEA-20261220-02, PND-AUDIO-005, PND-AUDIO-015]
owner: AURORA-06 线 / 云屿调音线
---

# 归档 full2 与 12-19 P0 #2 原始日志 / 测法

- 目标：把「full2 原厂 DSP 叠加」「p22 scan」和「12-19 P0 #2 五态」的原始日志、分析脚本、调度与测法说明归档到可追溯位置，不能只剩结论小结。
- 数据缺口：
  - full2：`p22_full2.log`、`analyze22.py` 原在 Windows 临时目录，尚未进仓库/固定目录（需确认所在机器并补档）。
  - p22 scan：34 s 12 路存在性测试的原始日志/命令参数尚未进仓库。
  - 12-19 P0 #2：目前只有小结；需要把「写 0 无变化」被判定为方法缺陷的原始记录与复现步骤写清（避免再次误判 EQ 不生效）。
  - 12-19 `avtr_measure` 原始目录（含 WAV/脚本/结果）仍未整体进仓库；大文件需定共享归档位置。
- 已定位在本机 DESKTOP-HMMEEES（2026-12-20）：
  - `C:\Users\Administrator\Doubao\chats\2026-12-19\new-chat-10\avtr_measure\records\phone_p0_2\sequence_logcat.txt`（sha256 `285516ed90909d80f547501af374d74c0bccfed00deddbdd5ec9fb92ef6e2b07`）
  - `...\phone_p0_2\schedule.json`（sha256 `ec0104b5f4a2a6995f7cdaa8e81f8aee7ab9b560556526bd3d9e413936a0ffb7`）
  - `...\phone_p0_2\phone_p0_2_results.json`（sha256 `b5790628950f466119468693f446f4ea97f4e03940c3c1afdbeef16e1abc23d9`）
  - `...\phone_p0_2\avtrrec_20261219_201721.wav`（8.56 MB，sha256 `62aad2ebcde9cf10c477785772d34db655e36891a9c64f24e501bcf60904299f`）
  - `...\avtr_measure\run_p0_2.py`（sha256 `070baef85c8eef718a4d1392adde1fc8c46a2a7fcccfce4f213fee9fbaf36f71`）
- 验收标准：每个原始产物有固定路径 + sha256（或入库相对路径）；正文写清测量链路、方法缺陷与复现步骤；`MEA-20261219-01` / `MEA-20261220-02` 的 `evidence` 能指到这些产物。
- 当前状态：**todo**——12-19 产物已定位；full2 的 `p22_full2.log` / `analyze22.py`、p22 scan 原始日志与完整 `avtr_measure` 目录待归档。
