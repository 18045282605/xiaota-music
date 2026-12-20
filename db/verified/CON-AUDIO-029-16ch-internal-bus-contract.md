---
id: CON-AUDIO-029
title: 16ch 内部母线口径冻结（12ch 不变 / ch12–15 AUX 默认静音 / 12×16 矩阵）
type: conclusion
status: verified
confidence: high
date: 2026-12-20
updated: 2026-12-20
vehicle: none
tags: [audio, engine, 16ch, contract, matrix, m1c]
source: docs/引擎契约_v1.md §8.1/§8.2；docs/变更评审_16ch内部母线_v1.md
evidence: ["docs/引擎契约_v1.md", "docs/roadmap.md", "docs/变更评审_16ch内部母线_v1.md"]
related: [VEH-AUDIO-003, CON-DSP-001, PND-AUDIO-014, PND-AUDIO-028, PND-AUDIO-036]
owner: 项目负责人
---

# 16ch 内部母线口径冻结（M1c）

- **12ch 输出始终不变**：3DA16 44,472 B、`totalChans=12`、通道顺序、mask `0x000B58FC`、ENC=1001、48 kHz、`AudioTrack.volume=1.0f` 不变。
- **16ch 仅存在于 `:engine` 内部音频路径**：不新增 16ch 音频输入/输出 API、不产出 16ch 包、输入仍 ≤8ch PCM；UI 可暴露内部母线摘要与参数（默认页 12ch 输出 + 16ch 摘要，驻车可编辑矩阵/AUX 发送返回/预延时/宽度，行车只读/锁定）。
- **ch12–15 = 4 条 AUX 氛围返回**（前场/后场/顶棚/低频填充），默认静音；只能经 **12×16 矩阵**（12 输出 × 16 内部母线）显式非零系数进入 12ch；默认矩阵列 12–15 全 0。
- **HYBRID pin/restore 不变**：pin 顺序、写定值、快照与退出/崩溃恢复不因 16ch 母线改变。
- **禁止猜 physical/delay/polarity**：无实测证据保持 TBD，不由母线/矩阵/预设推导。
- **默认直通逐字节一致**：相同输入、预设、TPDF 种子与打包状态下，默认 16ch 母线输出与现有 12ch 输出逐字节相同；基线待 M1b 12ch 交付后冻结。
- **§7.6 听感约束同步**：AUX 湿声比主声低 15–25 dB、ER 10–40 ms、关闭等价直通；上混 <120 Hz 单声道、顶棚只给氛围/空气感、干湿过渡 150–300 ms；等响跟随系统音量、慢插值无泵动、输出峰值 ≤ −1 dBFS、预设 A/B 响度差 ≤1 LU；随速/路噪仅接口默认关闭；麦克风类默认关闭。
- **状态**：文档口径已冻结，**未改代码、未实车**；M1c G1 因 12ch 直出基线未交付而阻塞。冲突（PND-028/036、SpatialRenderer、16ch 包长等）见 `docs/变更评审_16ch内部母线_v1.md` §三，既有记录不删不改。
