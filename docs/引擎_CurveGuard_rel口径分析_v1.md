# `CurveGuard` 的 `cap_modal` 相对口径分析（仅结论，未改代码）

- 日期：2026-12-20
- 提出：音频引擎线（响应求解器对齐待办第 3 条）
- 状态：**项目负责人已批准（2026-12-20）；按本分析建议实施，仍属 v1.2、`API_VERSION` 保持 3**
- 规格依据：`docs/AURORA-06_总体方案_v1.0.md` §3.5（L202）、`knowledge/03-cockpit-audio-and-dsp.md` §2.7（L83）

## 1. 现状差异

| 项 | DSP 规格 | 当前 `CurveGuard` 实现 |
|---|---|---|
| `cap_modal` 上限 | 80–170 Hz 合成峰 ≤ 7.0 dB，**默认 `rel = max(7.0, 改前 + 0.5)`**（不要一刀切） | 绝对上限：`modalMax > caps.capModalDb`（默认 7.0）即报 `modal` 并触发回缩（`CurveGuard.kt` L103 / L126） |
| 回缩对象 | 只收**保护点 ±0.35 oct 内的正增益** | `report` 扫描 80–170 Hz 全频点取最大合成峰，不区分频点归属；`enforce` 对 10 段网格 `out[1..3]` 及 `out[0]` 的正增益按超出量削减（L126–L130） |
| “改前”基准 | `rel` 需要改前/基线模态峰值 | `report`/`enforce` 没有 baseline/改前参数；`PresetGuard` 以 `ZERO_MAIN` + 当前候选曲线独立判定（`PresetGuard.kt` L84–L108），无历史/上一版曲线上下文 |
| 其他两道守卫 | `cap_curve` 8.0 dB 绝对上限；`cap_side` 2.5/1.2 dB | 与规格一致，本次不在差异范围 |

## 2. 影响面

1. **已有模态峰 > 6.5 dB 的预设会被多砍**：若改前/基线在 80–170 Hz 的合成峰为 8.5 dB，规格 `rel` 上限为 `max(7.0, 8.5 + 0.5) = 9.0 dB`，原曲线应通过；当前实现按绝对 7.0 dB 判失败，`PresetGuard` 会把通道 PEQ / AutoEQ 正增益逐次减半，最多砍掉约 1.5 dB 甚至更多，改变既有车舱/调音结果。
2. **增量调整语义不一致**：基线 9.2 dB 上新增 +0.3 dB 到 9.5 dB，规格 `rel` 上限 9.7 dB 应允许；当前实现直接判超限并回缩到 ≤7.0 dB，无法表达“只允许比改前多 0.5 dB”的保护语义。
3. **求解器与运行期口径漂移**：求解器按 `rel=max(7.0, 改前+0.5)` 产出的曲线，运行期 `PresetGuard` 仍按绝对 7.0 复检并二次回缩；同一预设可能“求解通过、上车被砍”，A/B 与验收结果不可复现。
4. **保护点窗口未显式实现**：当前只对 80–170 Hz 整体取峰，未按 90.3/118.3/149.1 Hz 的 ±0.35 oct 保护点归属正增益；对保护点外的正增益/整体模态峰可能误伤，也无法区分是哪一段造成模态峰。
5. **不影响的部分**：基线 ≤6.5 dB 时 `rel` 上限仍为 7.0 dB，与当前绝对口径一致，现有平直基线单测（`CurveGuardTest`、`PresetGuardTest`）结果不变；`cap_curve`、`cap_side`、主 limiter 不受影响。

## 2.2 落地结果（2026-12-20，已批准实施）

- `CurveGuard.report/enforce` 已增加可选 `baselineModalDb: Double? = null`；`modalCapDb = max(caps.capModalDb, baseline + 0.5)`，未传/非有限基线时保持绝对 `caps.capModalDb`（默认 7.0 dB）。
- `cap_modal` 回缩只在 90.3 / 118.3 / 149.1 Hz ±0.35 oct 窗口内削正增益（`CurveGuard.isInModalProtectionWindow`）；保护窗外正增益、保护窗内负增益不动；`cap_curve` 8.0 dB、`cap_side` 2.5/1.2 dB 与主 limiter 未改。
- `PresetGuard.enforce(preset, baselineModalDb = null)` 透传同一基线；`cap_modal` 单独违规时只回缩保护窗内正增益。
- 求解器与运行期统一走同一 `modalCapDb` 口径与基线参数：传入同一改前基线时判定/回缩一致，未传时双方都按绝对 7.0 默认，“求解通过、上车被砍”的双口径差异消失。
- 新增单测：`CurveGuardTest`（基线相对上限、默认绝对 7.0、enforce 基线、保护窗回缩边界）与 `PresetGuardTest`（基线透传、模态保护窗回缩）；全套 **124 项全过**。
- 遗留：`baselineModalDb` 的具体来源（上一版已应用预设/车舱基线/求解器下发）由调用方传入，当前不新造预设字段。

## 3. 建议改法（已按此实施，保留原文备查）

1. **显式引入基线/改前模态峰**：给 `CurveGuard.report` / `enforce` 增加可选参数（如 `baselineModalDb: Double? = null` 或 `GuardCfg` 增加 `modalRelMarginDb = 0.5` + 调用侧传入 `preChangeModalDb`）；计算
   `effectiveModalCapDb = if (baselineModalDb == null) caps.capModalDb else max(caps.capModalDb, baselineModalDb + 0.5)`。
   未传基线时保持绝对 7.0 dB，保证旧调用/平直基线测试不变；命中信息写明实际使用的 cap（如 `modal=9.5dB>9.7?` 或 `modal=9.8dB>9.7`）。
2. **明确“改前”数据来源**：`PresetGuard.enforce` 目前只拿到候选 `TuningPreset`，无法自行推导基线。需要契约/产品拍板由谁提供：上一版已应用预设、当前车舱基线资产，或求解器随预设下发的 `baselineModalDb`（若走预设字段则属 JSON schema/契约变更，需评审并同步版本语义）。建议先由调用方（求解器/UI/引擎上一版预设）显式传入，不新造预设字段。
3. **按保护点归属回缩**：在合成曲线域定位 90.3/118.3/149.1 Hz 各自 ±0.35 oct 窗口内的正增益贡献，只削减保护点窗口内、且导致超过 `effectiveModalCapDb` 的正增益；保护点外频段与负增益不动，与规格“只收保护点 ±0.35 oct 内的正增益”一致。10 段网格与 AutoEQ 任意段都应走同一归属逻辑。
4. **契约与测试**：该改动改变守卫判定/回缩行为，属契约行为变更，需走评审（建议单独记入 v1.2 之后的契约变更或明确是否仍归 v1.2）。补测试：基线 8.5 → cap 9.0（9.0 通过、9.1 失败）；基线 0 → cap 7.0 与现行为一致；增量 +0.5 允许、+0.6 拒绝；保护点外正增益不被误砍；求解器与运行期同一曲线判定一致。
5. **暂不做**：本次仅记录结论并报项目负责人，不修改 `CurveGuard.kt` / `PresetGuard.kt` 的 `cap_modal` 逻辑；待确认“改前”来源与是否升契约版本后再排实现。
