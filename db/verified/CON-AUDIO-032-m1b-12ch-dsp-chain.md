---
id: CON-AUDIO-032
title: M1b 12 路 DSP 链落地（逐通道/上混/LR24/主 limiter + 契约 v1.2，仅 JVM 验证未实机）
type: conclusion
status: verified
confidence: high
date: 2026-12-20
updated: 2026-12-20
vehicle: none
tags: [audio, engine, m1b, dsp, 12ch, unit-test]
source: 分支 feat/m1b-12ch-dsp-chain（基于 3d38ac5）；src/engine；docs/引擎契约_v1.md v1.2；docs/引擎_契约变更评审_v1.2.md
evidence: ["src/engine/src/main/java/com/xiaota/engine/core/ThreeDaRenderPipeline.kt", "src/engine/src/main/java/com/xiaota/engine/core/MasterLimiter.kt", "src/engine/src/main/java/com/xiaota/engine/api/EngineModels.kt", "src/engine/src/main/java/com/xiaota/engine/android/EngineImpl.kt", "src/engine/src/test/java/com/xiaota/engine/core/ThreeDaDspTest.kt", "src/engine/src/test/java/com/xiaota/engine/core/PresetJsonTest.kt", "src/engine/src/test/java/com/xiaota/engine/android/EngineImpl3daTest.kt", "docs/引擎_契约变更评审_v1.2.md"]
related: [CON-AUDIO-027, CON-AUDIO-031, PND-AUDIO-007, PND-AUDIO-036, PND-AUDIO-052]
owner: 引擎线
---

# 结论（2026-12-20，JVM 单测；未实机）

`ThreeDaRenderPipeline` 从仅 FL/FR 升级为完整 12 路 DSP 链，3DA 输出不再只填 FL/FR；同时按契约评审流程把 `TuningPreset` 增补到 v1.2（`API_VERSION = 3`）。

## 实现口径

- **12 路链**：输入 PCM → 48 kHz 立体声 → 全局 `preampDb` → AutoEQ 独立层（`enabled` / `bands` / `preampDb` / `amount`，`amount=0` 逐位旁路）→ 2→12 上混 → LR24 分频 → 12 路 `ChannelProcessor`（逐通道增益/PEQ/延时/极性/静音，参数取自 `TuningPreset.channels[0..11]`）→ 10 ms 预设淡变 + 130 ms 主音量 → 12 路联动主 limiter（`limiter.thresholdDb`，零延迟峰值检测 + 60 ms release）→ 12 路 `LoudnessMeter` 计量。
- **上混**：`upmix.mode=off`（默认）保持 FL/FR 逐位直通、其余 10 路静音；`safe` 按方案 §3.4 系数展开 FL/FR/FC/LFE/BL/BR/SL/SR，`widthDb` 夹 0..+3 dB，`heightMode=decorrelated` 按 496 mode3 高度层 2–6 kHz −16 dB 派生 TFL/TFR/TBL/TBR（默认 off）。
- **LR24 分频**：仅 `safe` 时生效；非 LFE 通道 LR24 HP `hpHz`（60..200 Hz 夹紧）、LFE LR24 LP `lpHz`（60..200 Hz）、`satellitesLpHz` 非空时非 LFE 通道追加 LR24 LP；`lfeLpHz` 保留给离散 LFE 输入。
- **契约 v1.2**：`TuningPreset` 增补 `preampDb`、`limiter.thresholdDb`（默认 −1.0 dBFS，对齐 496 `cabin` 资产）、`autoEq` 独立层、`vocalRider`（仅字段/JSON 透传，形态待 DSP 线确认）；新增字段均有默认值，`schemaVersion` 保持 1；守卫/回退/`selfTest` 语义不变。
- **EngineImpl**：`applyPreset` 将完整 `TuningPreset` 下发 3DA 12ch 流水线；`meter()` 3DA 路由读回 12 路 RMS/峰值；2ch 回退链保持原 FL/FR 行为。

## 验证

- `cd src && gradle :engine:testDebugUnitTest --no-daemon`：**111 项全过**（原 102 + 新增 9）。
- 新增：`ThreeDaDspTest`（7：12 通道逐通道增益/极性/静音、延时、PEQ；上混系数/宽度/高度层；LR24 分频；主 limiter 阈值与 12 路联动；preamp/AutoEQ 独立层与 `amount=0` 逐位旁路）、`PresetJsonTest`（v1.2 字段往返 + 旧 JSON 默认）、`EngineImpl3daTest`（上混 safe 全 12 路输出与 12 路计量）、`EngineContractV11Test`（`API_VERSION=3`）。
- 环境限制：仅 JVM 单测，未实机/未上车；无真车出声、12 路逐项回采、通话态/长稳/切歌验证。

## 未覆盖（不得据此下可靠性结论）

- `vocalRider` 字段形态与 DSP 效果待 DSP 线确认，当前未进实时链。
- 随速补偿、5 ms 前瞻限幅、>2ch 源直映射、2ch 回退链新全局字段未接入。
- 真车出声仍待 probe18；12 路逐项回采（PND-AUDIO-007）、M1b 实车验收（PND-AUDIO-036 / PND-AUDIO-052）未做。
- 契约变更评审待项目负责人/DSP 线签署（`docs/引擎_契约变更评审_v1.2.md`）。
