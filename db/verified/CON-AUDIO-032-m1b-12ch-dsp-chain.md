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
source: 分支 feat/m1b-12ch-dsp-chain（基于 3d38ac5）；src/engine；docs/引擎契约_v1.md v1.2；docs/引擎_契约变更评审_v1.2.md；docs/引擎_CurveGuard_rel口径分析_v1.md
evidence: ["src/engine/src/main/java/com/xiaota/engine/core/ThreeDaRenderPipeline.kt", "src/engine/src/main/java/com/xiaota/engine/core/MasterLimiter.kt", "src/engine/src/main/java/com/xiaota/engine/api/EngineModels.kt", "src/engine/src/main/java/com/xiaota/engine/android/EngineImpl.kt", "src/engine/src/test/java/com/xiaota/engine/core/ThreeDaDspTest.kt", "src/engine/src/test/java/com/xiaota/engine/core/PresetJsonTest.kt", "src/engine/src/test/java/com/xiaota/engine/android/EngineImpl3daTest.kt", "docs/引擎_契约变更评审_v1.2.md"]
related: [CON-AUDIO-027, CON-AUDIO-031, PND-AUDIO-007, PND-AUDIO-036, PND-AUDIO-052]
owner: 引擎线
---

# 结论（2026-12-20，JVM 单测；未实机）

`ThreeDaRenderPipeline` 从仅 FL/FR 升级为完整 12 路 DSP 链，3DA 输出不再只填 FL/FR；同时按契约评审流程把 `TuningPreset` 增补到 v1.2（`API_VERSION = 3`）。

## 实现口径

- **12 路链**：输入 PCM → 48 kHz 立体声 → 全局 `preampDb` → AutoEQ 独立层（`enabled` / `strategy` / `bands` / `preampDb` / `amount`，`preampDb` 与 bands 同乘 `amount`，`amount=0` 逐位旁路）→ 2→12 上混 → LR24 分频 → 12 路 `ChannelProcessor`（逐通道增益/PEQ/延时/极性/静音，参数取自 `TuningPreset.channels[0..11]`）→ 10 ms 预设淡变 + 130 ms 主音量 → 12 路联动主 limiter（`limiter.thresholdDb`，零延迟峰值检测 + 60 ms release）→ 12 路 `LoudnessMeter` 计量。
- **上混**：`upmix.mode=off`（默认）保持 FL/FR 逐位直通、其余 10 路静音；`safe` 按方案 §3.4 系数展开 FL/FR/FC/LFE/BL/BR/SL/SR，`widthDb` 夹 0..+3 dB，`heightMode=decorrelated` 按 496 mode3 高度层 2–6 kHz −16 dB 派生 TFL/TFR/TBL/TBR（默认 off）。
- **LR24 分频**：仅 `safe` 时生效；非 LFE 通道 LR24 HP `hpHz`（60..200 Hz 夹紧）、LFE LR24 LP `lpHz`（60..200 Hz）、`satellitesLpHz` 非空时非 LFE 通道追加 LR24 LP；`lfeLpHz` 保留给离散 LFE 输入。
- **契约 v1.2**：`TuningPreset` 增补 `preampDb`、`limiter.thresholdDb`（默认 −1.0 dBFS，对齐 496 `cabin` 资产）、`autoEq` 独立层（`strategy` 为 `AutoEqStrategy` 枚举 EXACT/NATURAL/GRID，默认 NATURAL，JSON 仍为小写字符串并兼容旧字符串解析；`name` 仅资产/显示标识；`preampDb` 与 bands 同乘 `amount`）、`vocalRider`（v1 只保留 enabled/amount，**仅契约/JSON 透传、不影响音频**，默认 enabled=false）；新增字段均有默认值，`schemaVersion` 保持 1；`API_VERSION`=3 与 `schemaVersion`=1 分层语义见契约 §4.1；守卫/回退/`selfTest` 语义不变。`PresetGuard` 覆盖生效 AutoEQ 层：按 `amount` 缩放后的有效 bands 单独及与通道 PEQ 合成过 `CurveGuard`，超限缩违规层增益，`amount`/`preampDb` 不改写。
- **EngineImpl**：`applyPreset` 将完整 `TuningPreset` 下发 3DA 12ch 流水线；`meter()` 3DA 路由读回 12 路 RMS/峰值；2ch 回退链保持原 FL/FR 行为。

## 验证

- `cd src && gradle :engine:testDebugUnitTest --no-daemon`：**124 项全过**（原 102 + 新增 22）。
- 新增：`ThreeDaDspTest`（8：12 通道逐通道增益/极性/静音、延时、PEQ；上混系数/宽度/高度层；LR24 分频；主 limiter 阈值与 12 路联动；preamp/AutoEQ 独立层与 `amount=0` 逐位旁路、`preampDb` 随 `amount` 缩放；VocalRider v1 逐位透传）、`PresetJsonTest`（v1.2 字段往返、v1.2 之前旧 JSON 缺四字段按默认值加载、`strategy` 旧字符串兼容解析与小写输出）、`PresetGuardTest`（10：原 4 + AutoEQ 层超限回缩、按 `amount` 缩放后有效曲线判定、禁用/amount=0 不改写、通道 PEQ+AutoEQ 合成曲线守卫、可选基线透传、模态保护窗内正增益回缩/窗外与负增益不动）、`CurveGuardTest`（9：原 6 + 基线相对上限/默认绝对 7.0、enforce 基线透传、保护窗内正增益回缩/窗外与负增益不动）、`EngineImpl3daTest`（上混 safe 全 12 路输出与 12 路计量）、`EngineContractV11Test`（`API_VERSION=3`、`schemaVersion=1` 分层与默认值）。
- 环境限制：仅 JVM 单测，未实机/未上车；无真车出声、12 路逐项回采、通话态/长稳/切歌验证。

## 未覆盖（不得据此下可靠性结论）

- `vocalRider` v1 明确仅契约/JSON 透传、不影响音频（实时算法未做）；`autoEq.strategy` 默认档按 DSP 线指示暂写 `natural`，待 496 源码最终确认（不同仅改默认值）。
- 随速补偿、5 ms 前瞻限幅、>2ch 源直映射、2ch 回退链新全局字段未接入。
- 真车出声仍待 probe18；12 路逐项回采（PND-AUDIO-007）、M1b 实车验收（PND-AUDIO-036 / PND-AUDIO-052）未做。
- 契约变更评审：DSP 线三处差异 + 版本语义、求解器对齐后引擎侧修订（`strategy` 枚举 + AutoEQ 守卫）已并入 v1.2（不开新版本）；待项目负责人签署（`docs/引擎_契约变更评审_v1.2.md`）。
- `CurveGuard` 的 `cap_modal` 相对口径已按项目负责人批准实施：`report/enforce` 增加可选 `baselineModalDb`，`effectiveModalCap = max(7.0, baseline + 0.5)`，未传保持绝对 7.0；模态回缩只削 90.3/118.3/149.1 Hz ±0.35 oct 窗口内正增益，`cap_curve`/`cap_side`/limiter 不变；`PresetGuard.enforce` 透传同一基线参数；求解器与运行期统一口径后「求解通过、上车被砍」差异消失（调用方需传同一基线，未传双方均绝对 7.0）。分析见 `docs/引擎_CurveGuard_rel口径分析_v1.md`，`API_VERSION` 仍为 3。
