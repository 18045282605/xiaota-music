# 引擎 · TuningPreset 扩展字段规格 v1

> 范围：**只写规格，不改 `src/`**。覆盖全局 preamp、limiter 阈值、AutoEQ 独立层、VocalRider 四类扩展。
> 基线：`src/engine/src/main/java/com/xiaota/engine/api/EngineModels.kt`（`TuningPreset` / `PresetMeta` / `PeqBand` / `GuardCfg`）、`docs/引擎契约_v1.md` v1.1、`docs/调音数据模型_v1.md` v1。
> 命名基线：沿用现有契约的 `camelCase`、`*Db / *Ms / *Hz` 单位后缀、配置块对象（`crossover / upmix / compensation / guards / meta`）和 `PeqBand` 结构；不新增与现有字段同义的第二套命名。
> 关联实现：运行时守卫 `src/engine/src/main/java/com/xiaota/engine/core/CurveGuard.kt`、`PresetGuard.kt`；离线闭环 `tools/tuning-solver/`。

---

## 0. 结论摘要

1. 四类扩展全部以**带默认值的可选顶层字段/配置块**追加到 `TuningPreset`，`schemaVersion` 仍为 `1`；`PresetMeta` **不增加任何字段**。
2. 处理顺序固定为：`preampDb` → `channels[].peq`（现有 10 段/逐通道主 PEQ）→ `autoEq` 独立层 → 分频/空间/上混 → `compensation` → `vocalRider` → `limiter` → TPDF dither / PCM16。
3. 三道守卫顺序不可换：`cap_curve 8.0` → `cap_side 2.5（软 1.2）` → `cap_modal 80–170 Hz 7.0（rel 口径）`。守卫只看静态合成曲线（主 PEQ + 生效的 AutoEQ），不含 `preampDb`、`compensation`、`vocalRider` 与 `limiter`；`autoEq.amount=0` 时逐位等价旁路。
4. 旧预设缺这些字段时：`preampDb=0.0`、`limiter.thresholdDb=-1.0 dBFS`、`autoEq` 关闭且 `amount=0.0`、`vocalRider` 关闭且 `amount=0.0`；旧引擎读新预设时忽略未知字段，行为与新增前一致。
5. 与《调音数据模型 v1》§6 的关系：该文档 §6 曾冻结“不得向 `TuningPreset`/`PresetMeta` 增加新字段”；本规格按本次任务要求在**契约层**定义这四类向后兼容扩展（只写规格，不改 `src/`，也不改写数据模型 v1 文档）。测量侧 provenance（provisional/校准/run_id 等）仍留在数据层伴随记录，不进入 `PresetMeta`；实现落地前需引擎线与调音线确认版本策略。

---

## 1. 现有契约基线与命名约束

`EngineModels.kt` 中现有 `TuningPreset` 顶层字段（只读基线）：

| 现有字段 | 类型 | 默认值 | 说明 |
|---|---|---|---|
| `schemaVersion` | `Int` | `1`（`EngineSpec.PRESET_SCHEMA_VERSION`） | 预设 schema 版本 |
| `id` | `String` | `"default"` | 预设 ID |
| `channels` | `List<ChannelParams>` | 12 路默认通道 | `index/gainDb/delayMs/polarity/mute/peq` |
| `crossover` | `CrossoverCfg` | `LR24, hpHz=60, lpHz=120, lfeLpHz=120, satellitesLpHz=null` | 分频 |
| `upmix` | `UpmixCfg` | `off, widthDb=0.0, heightMode="off"` | 上混 |
| `compensation` | `CompensationCfg` | `enable=false, speedLevel=0, volumeCompEnabled=true` | 随速/音量补偿 |
| `guards` | `GuardCfg` | `capCurveDb=8.0, capSideHardDb=2.5, capSideSoftDb=1.2, capModalDb=7.0` | 三道守卫上限 |
| `meta` | `PresetMeta` | `name="", source="", seat="driver", createdAt="", factoryBaselineHash=""` | 元数据，**不扩展** |

命名沿用规则：

- JSON 字段使用现有契约的 `camelCase`，单位后缀与现有字段一致：dB → `*Db`，毫秒 → `*Ms`，赫兹 → `*Hz`，无量纲比例用 `amount`。
- 滤波器段复用现有 `PeqBand(type, fcHz, gainDb, q)`，不另造 `AutoEqBand` 等平行类型。
- 配置块复用现有“对象 + 默认构造”的方式（与 `CrossoverCfg` / `UpmixCfg` / `CompensationCfg` / `GuardCfg` 一致）。
- 新增顶层字段追加在 `TuningPreset` 末尾并使用默认值；`kotlinx.serialization` 现有解码配置为 `Json { ignoreUnknownKeys = true; encodeDefaults = true }`（见 `PresetJsonTest.kt`），因此旧 JSON 缺字段取默认值、新 JSON 的未知字段被旧引擎忽略。
- 不在本规格中新增 `EngineSpec` 常量；如实现时需要常量，应复用现有 `EngineSpec.SAMPLE_RATE`、`DEFAULT_PEAK_Q`、`BUTTERWORTH_Q` 等，不复制第二份字面量。

---

## 2. 四类扩展字段定义

### 2.1 全局 preamp

| 项 | 定义 |
|---|---|
| 字段名 / 类型 | `preampDb : Double`（`TuningPreset` 顶层） |
| 单位 | dB（数字增益，0 dBFS 参考，线性功率增益 `10^(preampDb/20)`） |
| 取值域 | `[-24.0, +12.0]`；生产预设建议 `≤ 0.0`（仅作 headroom 余量，不用正增益抬整体音量） |
| 默认值 | `0.0` dB |
| 缺省语义 | 旧预设/字段缺失/字段为 `null`（若启用 `coerceInputValues`）→ 按 `0.0` 处理，即不改变电平；显式非法类型 → 预设校验失败 |
| 叠加方式 | 全局标量，对 12 路求和前/后等效（当前实现为输入/输出统一乘增益），与 `channels[].gainDb` **线性相加（dB 相加）**，不乘算 |
| 处理位置 | 声源/下混之后、现有的 `channels[].peq` 之前；位于自动余量/头空间层，等价云屿 496 `avtr_tuning.json` 的“前级”字段（`cabin` 基线参考值 `-0.9 dB`，见 `db/vehicle/VEH-AUDIO-004-measurement-data-format.md`） |
| 与守卫关系 | **不参与**三道守卫的曲线 dB 计算（守卫看的是相对频响形状，避免 `preampDb=-0.9` 把曲线峰人为压低 0.9 dB）；只作为 limiter 输入电平的一部分 |
| 求解器规则 | 默认取 `preampDb = -max(0, max_j(gainDb_eff_j))`，即用最大正提升抵消 AutoEQ 可能带来的峰值增长；若全部为非正增益则 `0.0`。该值是求解器派生值，不是实测值 |

### 2.2 limiter 阈值

| 项 | 定义 |
|---|---|
| 字段名 / 类型 | `limiter : LimiterCfg`，其中 `thresholdDb : Double`（`LimiterCfg` 为新增配置块） |
| 单位 | dBFS（数字满幅参考，阈值即输出峰值上限） |
| 取值域 | `[-24.0, 0.0]` dBFS；`0.0` 表示只做 0 dBFS 削波保护；`-1.0` 为车舱基线默认值（`VEH-AUDIO-004`：限幅 `-1.0 dBFS`） |
| 默认值 | `limiter = LimiterCfg(thresholdDb = -1.0)` |
| 缺省语义 | 缺 `limiter` 块或缺 `thresholdDb` → `-1.0 dBFS`；旧预设不写即保持现有引擎默认安全 ceiling；`null`/越界 → 校验错误，运行时夹到取值域并记录告警 |
| 固定算法参数 | 不在预设里暴露 attack/release：沿用云屿 496 口径 `5 ms` lookahead + `1 ms` attack + `60 ms` release（`knowledge/03-cockpit-audio-and-dsp.md` §2.4）；如未来要开放，另立字段 |
| 叠加方式 | 末级母带 limiter，位于 `vocalRider` / 动态 / 补偿之后、TPDF dither 与 PCM16 量化之前；只按峰值压制，不改变静态频响 |
| 与守卫关系 | 不参与三道曲线守卫；`preampDb + EQ` 的正增益由 limiter 兜底防削波。守卫通过仍需 limiter 阈值合法 |
| 求解器规则 | 求解器保留默认 `-1.0 dBFS`，不根据 provisional 测量值改写阈值 |

`LimiterCfg` 建议定义（仅规格，不在本次改 `src/`）：

```kotlin
@Serializable
data class LimiterCfg(
    val thresholdDb: Double = -1.0,
)
```

### 2.3 AutoEQ 独立层

| 项 | 定义 |
|---|---|
| 字段名 / 类型 | `autoEq : AutoEqCfg`（顶层配置块，独立于 `channels[].peq`） |
| 子字段 | `enabled: Boolean`、`amount: Double`、`strategy: String`、`bands: List<PeqBand>` |
| 单位 | `amount` 无量纲；`bands` 复用 `PeqBand`：`fcHz` Hz、`gainDb` dB、`q` 无量纲、`type` 枚举字符串 |
| `enabled` | 默认 `false`；缺省 → `false`；只有 `enabled=true && amount>0` 时该层生效 |
| `amount` | 取值域 `[0.0, 1.0]`，默认 `0.0`；缺省/`null` → `0.0`；**`amount=0.0` 必须逐位等价旁路**：引擎跳过整个 AutoEQ 层（不调用 biquad、不更新滤波器状态、不乘 0），不是“乘 0 后仍跑滤波” |
| `strategy` | 枚举 `"exact" \| "natural" \| "grid"`，默认 `"exact"`；对应方案 §3.5 三档（精确 10 段 Q=1.414、自然 10 段 Q=1.0、网格 5 段 Q=1）；缺省/未知值 → 按 `"exact"` 处理并记录告警；`strategy` 只用于校验与复现，运行期以 `bands` 的实际 `type/fcHz/gainDb/q` 为准 |
| `bands` | 默认 `[]`；最多 `20` 段（方案 §3.5 防过拟合上限；云屿 496 默认资产为 12 段以内）；`type ∈ {PK, LS, HS, HP, LP}`，未知 type 忽略；`fcHz ∈ (0, 20000]` 且 `< 24000`（Nyquist）；`gainDb ∈ [-24.0, +12.0]`（方案 §3.5 通用上限）；求解器默认另按 `[-6.0, +3.0]`（削峰 −6 / 抬谷 +3，2:1）夹紧并做深谷 >6 dB 只提示不补；`q ∈ [0.1, 3.0]`，缺省 `EngineSpec.DEFAULT_PEAK_Q = 1.4142135623730951`；HP/LP 用 `EngineSpec.BUTTERWORTH_Q = 0.7071067811865476` |
| 缺省语义 | 缺 `autoEq` 块 → `enabled=false, amount=0.0, strategy="exact", bands=[]`（完全旁路）；旧预设不写即无 AutoEQ 层；缺 `bands` → `[]` |
| 有效增益 | `gainDb_eff = gainDb * amount`（`amount=0` 时直接短路返回，不产生 `-0.0`/舍入值；`amount=1` 时与 `gainDb` 逐位相同） |
| 与现有 10 段 PEQ 的先后与叠加 | **独立层，不合并进 `channels[].peq`**。信号处理在主 10 段 PEQ 之后、分频/空间层之前串接；频域响应按 dB 相加：`combined(f) = sum(main PEQ_b(f)) + sum(autoEq_b(f))`。AutoEQ 的 10 段可位于 `EngineSpec.CABIN10_HZ` 网格（0=LS 60、9=HS 14000、中间 PK Q=1.414…），但不占用 `channels[].peq` 字段 |
| 与三道守卫的关系 | 守卫对**主 PEQ + 量化后的 AutoEQ** 的合成曲线运行，顺序固定 `cap_curve 8.0 → cap_side 2.5 → cap_modal 7.0（rel）`；`preampDb` 不计入；超限时先对 AutoEQ 层做曲线域回缩（`gainDb` 等比缩放/二分），主 PEQ 本身已超限时才按现有 `PresetGuard` 回缩主 PEQ。`amount=0` 时 AutoEQ 对守卫贡献恰为 0 |
| 求解器输出 | `autoEq.enabled=true`、`amount=1.0`（`--amount` 可设）、`strategy="exact"`、`bands` 为求解后的 10 段（含被冻结在边界/0 dB 的段），主 `channels[].peq` 保持空 |

`AutoEqCfg` 建议定义（仅规格）：

```kotlin
@Serializable
data class AutoEqCfg(
    val enabled: Boolean = false,
    val amount: Double = 0.0,
    val strategy: String = "exact",
    val bands: List<PeqBand> = emptyList(),
)
```

### 2.4 VocalRider

| 项 | 定义 |
|---|---|
| 字段名 / 类型 | `vocalRider : VocalRiderCfg`（顶层配置块，对应云屿 496 `VocalRider.kt` / 人声平衡入口；新引擎中作为独立动态人声层） |
| 子字段 | `enabled: Boolean`、`amount: Double`、`targetLiftDb: Double`、`maxBoostDb: Double`、`maxCutDb: Double` |
| 单位 | `amount` 无量纲 `[0,1]`；其余为 dB |
| 取值域 / 默认 | `enabled=false`；`amount=0.0`（`[0,1]`）；`targetLiftDb=0.0`（`[-6,+6]`）；`maxBoostDb=3.0`（`[0,+6]`）；`maxCutDb=-3.0`（`[-6,0]`）；约束 `maxCutDb ≤ 0 ≤ maxBoostDb` 且 `maxCutDb ≤ targetLiftDb ≤ maxBoostDb` |
| 缺省语义 | 缺 `vocalRider` 块或字段缺失 → 上述默认值（关闭、`amount=0`、零提升）；`amount=0` 必须逐位等价旁路（跳过动态检测与增益调制，不更新包络状态） |
| 有效目标 | `targetEffDb = clamp(targetLiftDb * amount, maxCutDb, maxBoostDb)`；`amount=1` 时等于 `targetLiftDb` |
| 处理位置 | 静态 PEQ / AutoEQ / 分频、空间层 / `compensation` 之后，母带 `limiter` 之前；人声检测频带固定为引擎常量（建议 `300–3400 Hz`，不写入预设）；对中频侧链做动态增益，增益限制在 `maxBoostDb / maxCutDb` 内 |
| 与守卫关系 | **不参与**三道静态曲线守卫，也不纳入 AutoEQ 贴合度评分（动态层与补偿层一样不算进 `err` 贴合度）；其最大提升必须由 `preampDb` 余量与 `limiter` 兜底，不能把 `maxBoostDb` 加进静态守卫曲线 |
| 与其他动态的关系 | 方案 §3.6 规定任一时刻只允许一套动态处理生效：`vocalRider.enabled=true && amount>0` 时，它优先于其他动态增强；默认关闭，不改变现有预设行为 |
| 求解器输出 | 目前测量样本无 VocalRider 标定数据，求解器输出 `enabled=false, amount=0.0, targetLiftDb=0.0` 默认值，不编造数值；缺省字段在报告中明确标 `provisional/default` |

`VocalRiderCfg` 建议定义（仅规格；字段值域为 v1 建议默认，待声学测量调音工程师确认）：

```kotlin
@Serializable
data class VocalRiderCfg(
    val enabled: Boolean = false,
    val amount: Double = 0.0,
    val targetLiftDb: Double = 0.0,
    val maxBoostDb: Double = 3.0,
    val maxCutDb: Double = -3.0,
)
```

---

## 3. 处理链路、守卫顺序与叠加规则

### 3.1 信号处理顺序（固定）

```
输入/下混（≤8ch → 48 kHz float）
  → preampDb（全局 dB）
  → channels[].gainDb / delayMs / polarity / mute / peq（现有 10 段或逐通道主 PEQ）
  → autoEq 独立层（仅 enabled && amount>0；gainDb_eff = gainDb*amount）
  → crossover / 空间层 / upmix（现有）
  → compensation 随速/音量（现有；两层低频取 max）
  → vocalRider 动态人声（仅 enabled && amount>0）
  → limiter（thresholdDb，5 ms lookahead）
  → TPDF dither → PCM16 → 3DA16 / 2ch
```

- 频域静态合成曲线只由 `channels[].peq` 与生效的 `autoEq` 构成；`preampDb` 是平坦标量，`compensation`、`vocalRider` 是动态/工况层，`limiter` 是非线性末级，它们都不改变静态曲线守卫的判定对象。
- `channels[].peq` 与 `autoEq.bands` 在频域以 dB 相加（级联 biquad），不合并、不互相覆盖；`autoEq` 不写回 `channels[].peq`。

### 3.2 三道守卫（顺序不可换）

对每个通道（12 路合成；当前 `PresetGuard.enforce` 逐通道合并报告）按下列顺序检查：

1. **`cap_curve`**：合成曲线在探测频点上的最大值 ≤ `guards.capCurveDb`（默认 `8.0 dB`）。**只收正**（负值/削减不触发）。探测频点沿用 `CurveGuard.probeHz`（20–20000 Hz 的固定 39 点）。
2. **`cap_side`**：非模态侧段探测点 `{230, 480, 910, 2000, 3600, 14000}` Hz 上，合成曲线负偏差不得低于 `-guards.capSideHardDb`（默认 `-2.5 dB`）；低于 `-guards.capSideSoftDb`（默认 `-1.2 dB`）记软告警 `softHits`，不阻断。**只收负**（正提升不触发）。
3. **`cap_modal`（rel 口径）**：80–170 Hz 内合成峰相对基准不得越界。设 `P_pre` 为“当前层修改前”的 80–170 Hz 合成峰（默认主 PEQ 的峰；无主 PEQ 时为 `0.0`），有效上限 `C_modal = max(guards.capModalDb, P_pre + 0.5)`；要求 80–170 Hz 合成曲线最大正增益 ≤ `C_modal`（默认 `guards.capModalDb=7.0`，平坦基线时即 7.0 dB）。**只收保护点 ±0.35 oct（约 80–170 Hz）内的正增益**，负增益不触发；曲线域回缩按整层等比缩放（见下），不按单段硬裁剪。报告同时给出 `modalMaxDb`（绝对峰）与 `modalRelCeilingDb`（rel 上限）。该口径避免随速/补偿等工况层被绝对 7 dB 误杀。

**回缩规则（曲线域回缩，非单段裁剪）**：

- 先按 `cap_curve → cap_side → cap_modal` 记录 `hits/softHits`。若 `hits` 非空：
  1. 若主 `channels[].peq` 为空或自身已通过，仅对 `autoEq` 层有效增益做等比缩放（二分 / 逐次减半），直到三道守卫通过或缩放趋近 0；缩放不改变原始 `autoEq.bands` 的边界冻结状态记录（求解报告保留缩放因子）。
  2. 若主 PEQ 自身已超限，按现有 `PresetGuard.enforce` 曲线域减半回缩主 PEQ，再重跑守卫；最多 8 轮，仍不通过则清零 PEQ 增益并返回 `ok=false` 的最终报告。
- 守卫失败（`ok=false`）的预设不得进入生产；只能作为候选并在伴随报告里保留 `GuardReport`。
- **与当前 `CurveGuard.kt` 的差异**：现有 `CurveGuard.report` 的 `cap_modal` 仍按绝对峰比较 `caps.capModalDb`（`CurveGuard.kt` 未改，本任务不改 `src/`）；本规格要求求解器与服务端/未来运行时统一按上述 **rel 口径** 计算并报告；当主 PEQ 为 0 时两者数值相等。

### 3.3 与 `amount` / preamp / limiter 的叠加顺序

- 求解/加载后先应用 `amount`：`autoEq.bands[j].gainDb *= autoEq.amount`；`amount=0` 直接标记旁路并跳过整个层。随后计算主 PEQ + AutoEQ 合成曲线并跑三道守卫；再计算 `preampDb`（求解器按最大正提升取负余量）；limiter 阈值独立在末级生效。
- `preampDb` 不参与守卫、也不参与 AutoEQ 评分；`limiter.thresholdDb` 不参与评分；`vocalRider` 不参与评分与静态守卫。

---

## 4. 向后兼容性与加载行为

| 场景 | 行为 |
|---|---|
| 旧预设 JSON 缺 `preampDb` / `limiter` / `autoEq` / `vocalRider` | `kotlinx.serialization` 按数据类默认值补齐：`preampDb=0.0`、`limiter.thresholdDb=-1.0`、`autoEq(enabled=false, amount=0.0, strategy="exact", bands=[])`、`vocalRider(enabled=false, amount=0.0, targetLiftDb=0.0, maxBoostDb=3.0, maxCutDb=-3.0)`；无需数据迁移 |
| 旧预设显式带未知字段 | 现有 `Json { ignoreUnknownKeys = true }` 忽略，加载不失败 |
| 旧引擎（未实现扩展的数据类）读新预设 | 新顶层字段视为未知字段被忽略；旧引擎保持原有 10 段 PEQ/三道守卫/默认 limiter 行为；`limiter.thresholdDb=-1.0` 与旧默认一致，因此默认新预设与旧引擎行为等价 |
| 新引擎读旧预设 | 扩展字段默认旁路/中性：preamp 0 dB、limiter -1.0 dBFS、AutoEQ 关闭、VocalRider 关闭；输出音频与旧引擎一致（除既有默认 limiter 安全阈值已存在） |
| `schemaVersion` | 保持 `1`；属于增补字段的向后兼容扩展，不升 `EngineSpec.PRESET_SCHEMA_VERSION`。若未来出现破坏性字段改名/语义变更再升版本 |
| `PresetMeta` | 不新增字段；`name/source/seat/createdAt/factoryBaselineHash` 语义不变。测量 provenance（run_id、mic model、校准、provisional、求解器版本）继续留在数据层伴随 `PresetProvenance`，可写入 `meta.source` 文本摘要但不塞入新字段 |
| 字段为 `null` | 当前 Kotlin 非空 `Double/Boolean/List` 字段对显式 `null` 会解码失败；规格要求导出端不写 `null`，缺失即省略。如需兼容 `null`，实现端需显式开启 `coerceInputValues` 并在测试中固定行为（不在本次改动范围） |
| 许可/依赖 | `kotlinx-serialization-json:1.7.3` 现有依赖即可；不引入 ffmpeg-kit 或 GPL/AGPL 代码 |

---

## 5. 预设 JSON 示例（含四类扩展）

```json
{
  "schemaVersion": 1,
  "id": "r597-candidate-autoeq",
  "preampDb": -3.0,
  "limiter": { "thresholdDb": -1.0 },
  "autoEq": {
    "enabled": true,
    "amount": 1.0,
    "strategy": "exact",
    "bands": [
      { "type": "LS", "fcHz": 60.0, "gainDb": 0.0, "q": 0.7071067811865476 },
      { "type": "PK", "fcHz": 90.3, "gainDb": 0.0, "q": 1.4142135623730951 },
      { "type": "PK", "fcHz": 118.3, "gainDb": 0.0, "q": 1.4142135623730951 },
      { "type": "PK", "fcHz": 149.1, "gainDb": 0.0, "q": 1.4142135623730951 },
      { "type": "PK", "fcHz": 230.0, "gainDb": 3.0, "q": 1.4142135623730951 },
      { "type": "PK", "fcHz": 480.0, "gainDb": 0.0, "q": 1.4142135623730951 },
      { "type": "PK", "fcHz": 910.0, "gainDb": 0.0, "q": 1.4142135623730951 },
      { "type": "PK", "fcHz": 2000.0, "gainDb": 3.0, "q": 1.4142135623730951 },
      { "type": "PK", "fcHz": 3600.0, "gainDb": 0.0, "q": 1.4142135623730951 },
      { "type": "HS", "fcHz": 14000.0, "gainDb": 0.0, "q": 0.7071067811865476 }
    ]
  },
  "vocalRider": {
    "enabled": false,
    "amount": 0.0,
    "targetLiftDb": 0.0,
    "maxBoostDb": 3.0,
    "maxCutDb": -3.0
  },
  "channels": [12 路默认通道……],
  "crossover": { "type": "LR24", "hpHz": 60.0, "lpHz": 120.0, "lfeLpHz": 120.0, "satellitesLpHz": null },
  "upmix": { "mode": "off", "widthDb": 0.0, "heightMode": "off" },
  "compensation": { "enable": false, "speedLevel": 0, "volumeCompEnabled": true },
  "guards": { "capCurveDb": 8.0, "capSideHardDb": 2.5, "capSideSoftDb": 1.2, "capModalDb": 7.0 },
  "meta": {
    "name": "R597 candidate",
    "source": "solver:tuning-solver/1.0;run=20261220-R597;candidate;provisional",
    "seat": "cabin",
    "createdAt": "2026-12-20T00:00:00+08:00",
    "factoryBaselineHash": ""
  }
}
```

> 注：示例中的增益数值仅演示 JSON 结构，实际求解输出以 `tools/tuning-solver/samples/` 为准；`meta.source` 只描述 provenance，不代替数据层的 `provisional/candidate` 门禁。

---

## 6. 校验与实现边界

- **数据层校验**：扩展字段值域校验由预设校验器/solver 承担（`tools/tuning-solver/validate_preset.py`）；`src/` 不新增解析实现（本次任务边界）。
- **运行时实现待办**（后续引擎线落地，不在本次改动）：在 `EngineModels.kt` 追加 `LimiterCfg` / `AutoEqCfg` / `VocalRiderCfg` 与 `TuningPreset` 顶层默认字段；`CurveGuard` 的 `cap_modal` 改为 rel 口径；`PresetGuard` 接入 `autoEq` 独立层与曲线域缩放；`EngineImpl`/渲染管线按 §3.1 顺序接入 preamp、AutoEQ、VocalRider、limiter 阈值。
- **待调音线确认**：`VocalRider` 的具体检测频带/attack/release 与 `targetLiftDb` 语义（当前按方案 §3.6 与云屿 496 口径给出建议默认）；`preampDb` 是否允许正值（当前允许到 +12 dB，但建议生产 ≤0）；`autoEq` 段数上限采用方案 §3.5 的 20 段（云屿默认资产 12 段以内）。
