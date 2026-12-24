---
id: PND-AUDIO-077
title: 外部单点参考（AI音响校准·ACOUSTIC WAKE 阿维塔06 原厂频响样本#158）——不可作校准、不可直接反推 12ch PEQ
type: pending
status: unverified
confidence: low
date: 2026-12-25
updated: 2026-12-25
vehicle: none（第三方 App 外部样本，非本项目实车测量）
tags: [audio, measurement, external-reference, factory-dsp, freq-response, unverified]
source: 用户提供手机截图 3 张（IMG_20261225_000623 / 000639 / 000656，2026-12-25）；项目负责人转述；评估全文见 docs/第三方_AI音响校准_阿维塔06原厂频响_可用性评估_v1.md
evidence: ["外部截图: .attachments/file_qtozu9exxk4zlt-f23d67bd/file_qtozu9exxk4zlt_IMG_20261225_000623.jpg", "外部截图: .attachments/file_9wweza9-rd6e1r-9507550f/file_9wweza9-rd6e1r_IMG_20261225_000639.jpg", "外部截图: .attachments/file_luw9dh8c8989-r-16610b3a/file_luw9dh8c8989-r_IMG_20261225_000656.jpg（截图 sha256 待归档补录）"]
related: [CON-AUDIO-014, CON-AUDIO-016, CON-AUDIO-023, PND-AUDIO-004, PND-AUDIO-023, PND-AUDIO-031, PND-AUDIO-035, PND-AUDIO-061]
owner: 声学测量/调音工程师 / 引擎线
---

# 外部单点参考样本：AI音响校准·ACOUSTIC WAKE 阿维塔06 原厂频响（样本 #158）

- **一句话定位**：第三方 App 单点相对频响观察，**外部参考样本**；**不可作校准目标、不可直接反推 12ch PEQ**；仅「轻V型」形态（40 Hz +2.37 dB、7.1 kHz +3.54 dB、人声区 1k −0.88 dB）可作「原厂味」主观方向的待验旁证。
- **当前状态**：**unverified / low**（第三方单点单次、元数据缺失、无原始 CSV、无校准麦信息）。
- **编号**：PND-AUDIO-077，按 db/index.json 现有最大号 PND-AUDIO-076 顺延，2026-12-25 项目负责人确认。

## 记录最小字段（已照抄自截图）

| 字段 | 值 |
|---|---|
| App / 品牌 | AI音响校准-何岸文 · ACOUSTIC WAKE（转述误写为「RI 音响校准」，以截图为准） |
| 车型 / 样本 | 阿维塔 06 · 原厂车载音响 · 样本 #158 |
| 销量参考年 | 2025（盖世汽车最高累计销量 36,566 辆；App 明示不能推定具体版本） |
| 实测年款 | **未注明** |
| 测点 / 麦位 / 音量 / 信号 / 环境 | **全部未披露** |
| 11 点相对偏差 | 40 +2.37 / 63 +1.14 / 125 +1.50 / 250 +0.54 / 500 +1.46 / 1k −0.88 / 2k +0.94 / 3.15k −0.05 / 5k +0.81 / 10k +2.98 / 16k −4.29 dB |
| 核心统计 | RMSE 1.36 dB · MAE 1.11 dB · 峰谷差 4.44 dB · 最大正峰 3.54 dB · 最大深谷 −0.90 dB · 人声区 MAE 0.72 dB |
| 突出频点 | 7096 Hz +3.54 dB（听感标签「轻V型氛围调音」） |
| App 评分 | 均衡分 69.1 · 原厂排名 48/137（App 口径：只描述频响均衡程度） |
| App 自注统计口径 | 取自原表 50 Hz–12.5 kHz，可能含 11 个采样点之外的峰谷；点间仅示趋势 |
| App 十段建议 | 31.5 −2 / 125 −1 / 500 −1 / 8k −2.5 dB，其余 0；自述「先试建议值的一半」 |

## 为什么未验证（不可升 verified 的原因）

- 单点、单次、单一样本 #158；相对值自归一，非绝对 SPL；测点/音量/信号/环境/校准麦全部缺失，不可重复、不可比对。
- >10 kHz 段（16k −4.29 dB）与仓库既有结论一致——分析链 >10k 不可信（CON-AUDIO-014/016，PND-AUDIO-023 待外部校准麦复核），该点不参与任何判定。
- 12ch→25 喇叭映射未验收（probe18 待做，PND-AUDIO-004/031）、SpeakerLayout 延时全 0 且 provisional；单点读数是多喇叭 + 原厂 DSP 混合输出，无法归属通道、无法区分模态驻波与直达叠加，直接反推 12ch PEQ 必然过拟合。
- 原厂状态未知（无法关联 CUSTOMIZE 真基线 [2,1,2,4,1,4,6,5,3] 与 surround 门控 CON-AUDIO-023），无法区分原厂染色与目标曲线。

## 用途限定（边界）

- 仅作「原厂味」主观方向旁证与两条削 1 dB 假设（7.1 kHz / 40 Hz）的 A/B 验证候选；**禁止**当目标曲线、禁止反推 PEQ 参数、禁止入 measured/。
- 若后续要据此做预设，最小验证步骤与必需原始数据清单见 `docs/第三方_AI音响校准_阿维塔06原厂频响_可用性评估_v1.md` §3（原厂基线确认 → 环境固化 → PND-AUDIO-035 全频基线 → 同响度 A/B ±0.1 LUFS → 过三道守卫）；证据按 PND-AUDIO-061 四件套归档。
