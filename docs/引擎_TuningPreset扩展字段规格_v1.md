# 引擎 · TuningPreset 扩展字段规格 v1

> 范围：**只写规格，不改 `src/`**。覆盖全局 preamp、limiter 阈值、AutoEQ 独立层、VocalRider 四类扩展。
> 基线：`src/engine/src/main/java/com/xiaota/engine/api/EngineModels.kt`（`TuningPreset` / `PresetMeta` / `PeqBand` / `GuardCfg` / `EngineSpec`）、`docs/引擎契约_v1.md` v1.1、`docs/调音数据模型_v1.md` v1。
> 命名基线：沿用现有契约的 `camelCase`、`*Db / *Ms / *Hz` 单位后缀、配置块对象（`crossover / upmix / compensation / guards / meta`）和 `PeqBand` 结构；不新增与现有字段同义的第二套命名。
> 关联实现：运行时守卫 `src/engine/src/main/java/com/xiaota/engine/core/CurveGuard.kt`、`PresetGuard.kt`；离线闭环 `tools/tuning-solver/`。
> 口径修订（本次）：① `autoEq` 明确 `name`（仅 AutoEQ 文件名，不承载档位）与 `strategy` 枚举 `exact/natural/grid`；② 新增 `autoEq.preampDb` 并与 `amount` 等比联动；③ `vocalRider` 只保留 `enabled/amount`，仅契约与 JSON 透传、不进实时链、不影响音频；④ 分层说明 `API_VERSION` 与 `schemaVersion`，`schemaVersion` 保持 `1`（除非引擎线另有定义）。

---

## 0. 结论摘要

1. 四类扩展全部以**带默认值的可选顶层字段/配置块**追加到 `TuningPreset`，JSON `schemaVersion` 仍为 `1`；`PresetMeta` **不增加任何字段**。
2. 下沉到 AutoEQ 层的余量字段为 `autoEq.preampDb`：基础值按 `amount=1` 定义，层内有效值 `preampDb_eff = autoEq.preampDb * amount`；`amount=0` 时层内 preamp 一并归零且整层旁路。顶层 `preampDb` 是全局 preamp，不随 `amount` 缩放。两者在 dB 上线性相加，不要重复放同一份 AutoEQ 余量。
3. 处理顺序固定为：`全局 preampDb` → `channels[].peq`（现有 10 段/逐通道主 PEQ）→ `autoEq` 独立层（`autoEq.preampDb_eff` + `bands[j].gainDb_eff`）→ 分频/空间/上混 → `compensation` → `limiter` → TPDF dither / PCM16。**`vocalRider` 不在实时链中**，仅做契约与 JSON 透传，不影响音频。
4. 三道守卫顺序不可换：`cap_curve 8.0` → `cap_side 2.5（软 1.2）` → `cap_modal 80–170 Hz 7.0（rel 口径）`。守卫只看静态合成曲线（主 PEQ + 生效的 AutoEQ `bands`），不含任何 `preampDb`、`compensation` 与 `limiter`；`autoEq.amount=0` 时逐位等价旁路。
5. 旧预设缺这些字段时：`preampDb=0.0`、`limiter.thresholdDb=-1.0 dBFS`、`autoEq(enabled=false, name="", strategy="exact", amount=0.0, preampDb=0.0, bands=[])`、`vocalRider(enabled=false, amount=0.0)`；旧引擎读新预设时忽略未知字段，行为与新增前一致。
6. 与《调音数据模型 v1》§6 的关系：该文档 §6 曾冻结“不得向 `TuningPreset`/`PresetMeta` 增加新字段”；本规格按任务要求在**契约层**定义四类向后兼容扩展（只写规格，不改 `src/`，也不改写数据模型 v1 文档）。测量侧 provenance（provisional/校准/run_id 等）仍留在数据层伴随记录，不进入 `PresetMeta`。

---

## 1. 版本分层与现有契约基线

### 1.1 `API_VERSION` 与 `schemaVersion` 分层

| 名称 | 定义位置 / 载体 | 当前值 | 含义与升级规则 |
|---|---|---|---|
| `EngineSpec.API_VERSION` | Kotlin 接口契约常量（`EngineModels.kt` / `docs/引擎契约_v1.md`）；**不写入预设 JSON** | `2`（契约 v1.1） | **引擎接口版本**：描述 Kotlin API 签名/行为兼容性（如回调、模式增补）。只由引擎线在接口契约变化时决定是否升版；本规格的四类预设扩展不自动改变它 |
| `TuningPreset.schemaVersion` | 预设 JSON 顶层字段，默认取 `EngineSpec.PRESET_SCHEMA_VERSION` | `1` | **JSON 预设 schema 版本**：目前四类扩展均为带默认值的向后兼容追加，因此保持 `1`；除非引擎线另有定义，不因新增字段而升版；只有破坏性字段改名/语义变更才考虑升级 |

- 两者独立：`API_VERSION=2` 不意味着 `schemaVersion=2`；`schemaVersion=1` 也不限制 `API_VERSION` 由引擎线维护。
- `autoEq.strategy` 是三档求解策略枚举，不是接口版本或 schema 版本；`autoEq.name` 只是文件名，也不承载版本或档位。

### 1.2 现有 `TuningPreset` 顶层字段（只读基线）

| 现有字段 | 类型 | 默认值 | 说明 |
|---|---|---|---|
| `schemaVersion` | `Int` | `1`（`EngineSpec.PRESET_SCHEMA_VERSION`） | 预设 JSON schema 版本 |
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
| 字段名 / 类型 | `preampDb : Double`（`TuningPreset` 顶层，全局 preamp） |
| 单位 | dB（数字增益，0 dBFS 参考，线性功率增益 `10^(preampDb/20)`） |
| 取值域 | `[-24.0, +12.0]`；生产预设建议 `≤ 0.0`（仅作 headroom 余量，不用正增益抬整体音量） |
| 默认值 | `0.0` dB |
| 缺省语义 | 旧预设/字段缺失 → 按 `0.0` 处理，即不改变电平；显式非法类型 → 预设校验失败；导出端不写 `null` |
| 叠加方式 | 全局标量，与 `channels[].gainDb`、`autoEq.preampDb_eff` **线性相加（dB 相加）**，不乘算；不随 `autoEq.amount` 缩放 |
| 处理位置 | 声源/下混之后、现有 `channels[].peq` 之前；位于自动余量/头空间层，等价云屿 496 `avtr_tuning.json` 的“前级”字段（`cabin` 基线参考值 `-0.9 dB`，见 `db/vehicle/VEH-AUDIO-004-measurement-data-format.md`） |
| 与守卫关系 | **不参与**三道守卫的曲线 dB 计算（守卫看相对频响形状，避免 `preampDb=-0.9` 把曲线峰人为压低 0.9 dB）；只作为 limiter 输入电平的一部分 |
| 求解器规则 | 求解器默认写全局 `preampDb = 0.0`（中性，不重复削减）；AutoEQ 所需 headroom 写入 `autoEq.preampDb`，按 §2.3 与 `amount` 联动。总 preamp = `preampDb + autoEq.preampDb * amount`；两项均为求解器派生/配置值，不是实测值 |

### 2.2 limiter 阈值

| 项 | 定义 |
|---|---|
| 字段名 / 类型 | `limiter : LimiterCfg`，其中 `thresholdDb : Double`（`LimiterCfg` 为新增配置块） |
| 单位 | dBFS（数字满幅参考，阈值即输出峰值上限） |
| 取值域 | `[-24.0, 0.0]` dBFS；`0.0` 表示只做 0 dBFS 削波保护；`-1.0` 为车舱基线默认值（`VEH-AUDIO-004`：限幅 `-1.0 dBFS`） |
| 默认值 | `limiter = LimiterCfg(thresholdDb = -1.0)` |
| 缺省语义 | 缺 `limiter` 块或缺 `thresholdDb` → `-1.0 dBFS`；旧预设不写即保持现有引擎默认安全 ceiling；`null`/越界 → 校验错误，运行时夹到取值域并记录告警 |
| 固定算法参数 | 不在预设里暴露 attack/release：沿用云屿 496 口径 `5 ms` lookahead + `1 ms` attack + `60 ms` release（`knowledge/03-cockpit-audio-and-dsp.md` §2.4）；如未来要开放，另立字段 |
| 叠加方式 | 末级母带 limiter，位于 `compensation` 之后、TPDF dither 与 PCM16 量化之前；只按峰值压制，不改变静态频响 |
| 与守卫关系 | 不参与三道曲线守卫；`preampDb + autoEq.preampDb_eff + EQ` 的正增益由 limiter 兜底防削波。守卫通过仍需 limiter 阈值合法 |
| 求解器规则 | 求解器保留默认 `-1.0 dBFS`，不根据 provisional 测量值改写阈值 |

`LimiterCfg` 定义（仅规格，不在本次改 `src/`）：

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
| 子字段 | `enabled: Boolean`、`name: String`、`strategy: String`、`amount: Double`、`preampDb: Double`、`bands: List<PeqBand>` |
| 单位 | `amount` 无量纲；`preampDb` dB；`bands` 复用 `PeqBand`：`fcHz` Hz、`gainDb` dB、`q` 无量纲、`type` 枚举字符串；`name` 为文件名文本 |
| `enabled` | 默认 `false`；缺省 → `false`；只有 `enabled=true && amount>0` 时该层（含层内 preamp）生效 |
| `name` | `String`，默认 `""`；**只作 AutoEQ 文件名/文件标识**（basename，如 `r597-candidate-autoeq.json`），仅可用于展示与导出命名；**不承载档位**，不得用 `name` 推断/替代 `strategy`，不得作为路径；不参与音频、守卫或评分。求解器写派生文件名（如 `r597-candidate-autoeq.json`），不含档位词 |
| `strategy` | 枚举 `"exact" \| "natural" \| "grid"`，默认 `"exact"`；对应方案 §3.5 三档（`exact`=精确 10 段 Q=1.414、`natural`=自然 10 段 Q=1.0、`grid`=网格 5 段 Q=1）；缺省/未知值 → 按 `"exact"` 处理并记录告警；只用于校验与复现，运行期以 `bands` 的实际 `type/fcHz/gainDb/q` 为准；与 `name` 相互独立 |
| `amount` | 取值域 `[0.0, 1.0]`，默认 `0.0`；缺省/`null` → `0.0`；**`amount=0.0` 必须逐位等价旁路**：引擎跳过整个 AutoEQ 层（不调用 biquad、不更新滤波器状态、不乘 0、不施加层内 preamp），不是“乘 0 后仍跑滤波” |
| `preampDb` | `Double`，默认 `0.0`，单位 dB，取值域 `[-24.0, +12.0]`，生产建议 `≤ 0.0`；是 AutoEQ **层内**余量，基础值按 `amount=1` 定义。**联动公式**：`autoEq.preampDb_eff = clamp_guard(autoEq.preampDb * amount)`，在合法取值域内即 `autoEq.preampDb * amount`；`amount=1` 时 `preampDb_eff = preampDb`；`amount=0` 时 `preampDb_eff = 0.0` 且整层旁路（不产生 `-0.0`）。边界：`amount ∉ [0,1]` 校验失败/运行时夹取；`preampDb ∉ [-24,+12]` 校验失败；`preampDb_eff` 随乘数落在 `[-24,+12]`；导出 `amount=0` 的旁路预设时归一化写 `autoEq.preampDb = 0.0`。与全局 `preampDb` 独立，总 preamp = 顶层 `preampDb + autoEq.preampDb_eff` |
| `bands` | 默认 `[]`；最多 `20` 段（方案 §3.5 防过拟合上限；云屿 496 默认资产为 12 段以内）；`type ∈ {PK, LS, HS, HP, LP}`，未知 type 忽略；`fcHz ∈ (0, 20000]` 且 `< 24000`（Nyquist）；`gainDb ∈ [-24.0, +12.0]`（方案 §3.5 通用上限）；求解器默认另按 `[-6.0, +3.0]`（削峰 −6 / 抬谷 +3，2:1）夹紧并做深谷 >6 dB 只提示不补；`q ∈ [0.1, 3.0]`，缺省 `EngineSpec.DEFAULT_PEAK_Q = 1.4142135623730951`；HP/LP 用 `EngineSpec.BUTTERWORTH_Q = 0.7071067811865476` |
| 缺省语义 | 缺 `autoEq` 块 → `enabled=false, name="", strategy="exact", amount=0.0, preampDb=0.0, bands=[]`（完全旁路）；旧预设不写即无 AutoEQ 层；缺 `name` → `""`；缺 `strategy` → `"exact"`；缺 `preampDb` → `0.0`；缺 `bands` → `[]` |
| 有效增益 | `gainDb_eff = gainDb * amount`（`amount=0` 时直接短路返回，不产生 `-0.0`/舍入值；`amount=1` 时与 `gainDb` 逐位相同）；层内 preamp 同比例：`autoEq.preampDb_eff = autoEq.preampDb * amount` |
| 与现有 10 段 PEQ 的先后与叠加 | **独立层，不合并进 `channels[].peq`**。信号处理在主 10 段 PEQ 之后、分频/空间层之前串接；层内先/后施加 `autoEq.preampDb_eff`（标量与线性 biquad 可交换），频域响应按 dB 相加：`combined(f) = sum(main PEQ_b(f)) + sum(autoEq_b_eff(f))`；preamp 是平坦标量，不计入曲线形状。AutoEQ 的 10 段可位于 `EngineSpec.CABIN10_HZ` 网格（0=LS 60、9=HS 14000、中间 PK Q=1.414…），但不占用 `channels[].peq` 字段 |
| 与三道守卫的关系 | 守卫对**主 PEQ + 量化后的 AutoEQ `bands` 有效增益**的合成曲线运行，顺序固定 `cap_curve 8.0 → cap_side 2.5 → cap_modal 7.0（rel）`；全局 `preampDb` 与 `autoEq.preampDb` 均不计入；超限时先对 AutoEQ 层做曲线域回缩（`gainDb` 等比缩放/二分），主 PEQ 本身已超限时才按现有 `PresetGuard` 回缩主 PEQ。`amount=0` 时 AutoEQ 对守卫贡献恰为 0 |
| 求解器输出 | `enabled = amount > 0`、`name` 为派生 AutoEQ 文件名、`strategy` 写入命令行/求解策略（默认 `exact`）、`amount` 按 `--amount`、`autoEq.preampDb` 基础值 = `-max(0, max_j(stored gainDb_j))`（按回缩后存储增益派生，保留 2 位小数；`amount=0` 时导出字段写 `0.0`）、`bands` 为求解后的段（含被冻结在边界/0 dB 的段；`exact/natural` 为 10 段、`grid` 为 5 段），主 `channels[].peq` 保持空；全局 `preampDb=0.0` |

`AutoEqCfg` 定义（仅规格）：

```kotlin
@Serializable
data class AutoEqCfg(
    val enabled: Boolean = false,
    val name: String = "",
    val strategy: String = "exact",   // enum: exact | natural | grid
    val amount: Double = 0.0,         // [0,1]; 0 = bitwise bypass incl. preamp
    val preampDb: Double = 0.0,       // [-24,+12]; effective = preampDb * amount
    val bands: List<PeqBand> = emptyList(),
)
```

### 2.4 VocalRider（仅契约与 JSON 透传）

| 项 | 定义 |
|---|---|
| 字段名 / 类型 | `vocalRider : VocalRiderCfg`（顶层配置块，**仅契约与 JSON 透传**） |
| 子字段 | **只保留** `enabled: Boolean`、`amount: Double`；**删除** `targetLiftDb` / `maxBoostDb` / `maxCutDb`，不再定义其他 DSP 参数 |
| 单位 | `amount` 无量纲 `[0, 1]`；`enabled` 布尔的纯透传开关 |
| 取值域 / 默认 | `enabled = false`；`amount = 0.0`（`[0, 1]`）；缺省/`null`（若启用 coerce）→ 默认值 |
| 运行时行为 | **仅契约与 JSON 透传、不进实时链、不影响音频**：引擎只负责反序列化/序列化并保留这两个字段；不得据此创建动态人声检测、增益调制、包络或任何 DSP 节点；即使 `enabled=true`、`amount>0`，输出音频也必须逐位不变（与关闭时完全一致），不得引入延迟、电平变化或状态更新 |
| 与现有链路的关系 | **不进入 §3.1 信号处理链**；不占用 `vocalRider` 动态处理槽位，也不影响其他动态/补偿逻辑；不参与三道曲线守卫与 AutoEQ 评分；`amount=0` 不触发任何旁路切换以外的行为（因为本就不进链） |
| 缺省语义 | 缺 `vocalRider` 块或字段缺失 → `enabled=false, amount=0.0`；旧预设不写即无效果；导出端只写这两个字段，不写旧参数 |
| 求解器输出 | 目前无 VocalRider 数据；求解器固定输出 `{"enabled": false, "amount": 0.0}`，仅作 JSON 透传占位，不编造数值、不影响音频/评分/守卫；报告中明确标 `仅契约与 JSON 透传、不进实时链、不影响音频` |

`VocalRiderCfg` 定义（仅规格）：

```kotlin
@Serializable
data class VocalRiderCfg(
    val enabled: Boolean = false,   // JSON passthrough only
    val amount: Double = 0.0,       // [0,1] passthrough only
)
```

---

## 3. 处理链路、守卫顺序与叠加规则

### 3.1 信号处理顺序（固定）

```
输入/下混（≤8ch → 48 kHz float）
  → 全局 preampDb（顶层，dB，不随 amount 缩放）
  → channels[].gainDb / delayMs / polarity / mute / peq（现有 10 段或逐通道主 PEQ）
  → autoEq 独立层（仅 enabled && amount>0；层内 preampDb_eff = preampDb*amount；bands gainDb_eff = gainDb*amount）
  → crossover / 空间层 / upmix（现有）
  → compensation 随速/音量（现有；两层低频取 max）
  → limiter（thresholdDb，5 ms lookahead）
  → TPDF dither → PCM16 → 3DA16 / 2ch
```

- **`vocalRider` 不在上述实时链中**：它只作为 `TuningPreset` 的 JSON 字段透传，不产生音频效果；即使值非默认也不得插入任何处理节点。
- 频域静态合成曲线只由 `channels[].peq` 与生效的 `autoEq.bands` 构成；全局 `preampDb` 与 `autoEq.preampDb_eff` 都是平坦标量，`compensation` 是动态/工况层，`limiter` 是非线性末级，它们都不改变静态曲线守卫的判定对象。
- `channels[].peq` 与 `autoEq.bands` 在频域以 dB 相加（级联 biquad），不合并、不互相覆盖；`autoEq` 不写回 `channels[].peq`。

### 3.2 三道守卫（顺序不可换）

对每个通道（12 路合成；当前 `PresetGuard.enforce` 逐通道合并报告）按下列顺序检查：

1. **`cap_curve`**：合成曲线在探测频点上的最大值 ≤ `guards.capCurveDb`（默认 `8.0 dB`）。**只收正**（负值/削减不触发）。探测频点沿用 `CurveGuard.probeHz`（20–20000 Hz 的固定 39 点）。
2. **`cap_side`**：非模态侧段探测点 `{230, 480, 910, 2000, 3600, 14000}` Hz 上，合成曲线负偏差不得低于 `-guards.capSideHardDb`（默认 `-2.5 dB`）；低于 `-guards.capSideSoftDb`（默认 `-1.2 dB`）记软告警 `softHits`，不阻断。**只收负**（正提升不触发）。
3. **`cap_modal`（rel 口径）**：80–170 Hz 内合成峰相对基准不得越界。设 `P_pre` 为“当前层修改前”的 80–170 Hz 合成峰（默认主 PEQ 的峰；无主 PEQ 时为 `0.0`），有效上限 `C_modal = max(guards.capModalDb, P_pre + 0.5)`；要求 80–170 Hz 合成曲线最大正增益 ≤ `C_modal`（默认 `guards.capModalDb=7.0`，平坦基线时即 7.0 dB）。**只收保护点 ±0.35 oct（约 80–170 Hz）内的正增益**，负增益不触发；曲线域回缩按整层等比缩放（见下），不按单段硬裁剪。报告同时给出 `modalMaxDb`（绝对峰）与 `modalRelCeilingDb`（rel 上限）。该口径避免随速/补偿等工况层被绝对 7 dB 误杀。

**回缩规则（曲线域回缩，非单段裁剪）**：

- 先按 `cap_curve → cap_side → cap_modal` 记录 `hits/softHits`。若 `hits` 非空：
  1. 若主 `channels[].peq` 为空或自身已通过，仅对 `autoEq` 层有效增益做等比缩放（二分 / 逐次减半），直到三道守卫通过或缩放趋近 0；缩放不改变原始 `autoEq.bands` 的边界冻结状态记录（求解报告保留缩放因子）。`autoEq.preampDb` 随后按回缩后的存储增益派生，不单独重复削减。
  2. 若主 PEQ 自身已超限，按现有 `PresetGuard.enforce` 曲线域减半回缩主 PEQ，再重跑守卫；最多 8 轮，仍不通过则清零 PEQ 增益并返回 `ok=false` 的最终报告。
- 守卫失败（`ok=false`）的预设不得进入生产；只能作为候选并在伴随报告里保留 `GuardReport`。
- **与当前 `CurveGuard.kt` 的差异**：现有 `CurveGuard.report` 的 `cap_modal` 仍按绝对峰比较 `caps.capModalDb`（`CurveGuard.kt` 未改，本任务不改 `src/`）；本规格要求求解器与未来运行时统一按上述 **rel 口径** 计算并报告；当主 PEQ 为 0 时两者数值相等。

### 3.3 与 `amount` / preamp / limiter 的叠加顺序

- 求解/加载后先应用 `amount`：
  - `autoEq.bands[j].gainDb_eff = autoEq.bands[j].gainDb * autoEq.amount`；
  - `autoEq.preampDb_eff = autoEq.preampDb * autoEq.amount`；
  - `amount=0` 直接标记旁路并跳过整个 AutoEQ 层（含层内 preamp），有效增益与有效 preamp 均为精确 `0.0`；导出旁路 JSON 时 `autoEq.preampDb` 字段写 `0.0`。
- 全局 `preampDb` 独立于 `amount`，不参与该乘法。
- 随后计算主 PEQ + AutoEQ 合成曲线并跑三道守卫；再按 `preampDb + autoEq.preampDb_eff` 计算总前级余量（dB 相加）；limiter 阈值独立在末级生效。
- 任何 `preampDb` 都不参与守卫、也不参与 AutoEQ 评分；`limiter.thresholdDb` 不参与评分；`vocalRider` 仅 JSON 透传，不参与评分、守卫或实时链。

---

## 4. 向后兼容性与加载行为

| 场景 | 行为 |
|---|---|
| 旧预设 JSON 缺 `preampDb` / `limiter` / `autoEq` / `vocalRider` | `kotlinx.serialization` 按数据类默认值补齐：`preampDb=0.0`、`limiter.thresholdDb=-1.0`、`autoEq(enabled=false, name="", strategy="exact", amount=0.0, preampDb=0.0, bands=[])`、`vocalRider(enabled=false, amount=0.0)`；无需数据迁移 |
| 旧预设带已删除的 `vocalRider.targetLiftDb / maxBoostDb / maxCutDb` | 新数据类不再声明这三个字段；在 `ignoreUnknownKeys=true` 下被忽略、不产生音频效果；导出端不再写这些字段，校验器拒绝输出中包含它们 |
| 旧预设显式带未知字段 | 现有 `Json { ignoreUnknownKeys = true }` 忽略，加载不失败 |
| 旧引擎（未实现扩展的数据类）读新预设 | 新顶层字段视为未知字段被忽略；旧引擎保持原有 10 段 PEQ/三道守卫/默认 limiter 行为；`limiter.thresholdDb=-1.0` 与旧默认一致，因此默认新预设与旧引擎行为等价 |
| 新引擎读旧预设 | 扩展字段默认旁路/中性：全局 preamp 0 dB、limiter -1.0 dBFS、AutoEQ 关闭（`name=""`、`strategy="exact"`、`amount=0.0`、`preampDb=0.0`、`bands=[]`）、VocalRider 关闭且仅透传；输出音频与旧引擎一致（除既有默认 limiter 安全阈值已存在） |
| `schemaVersion` | 保持 `1`（除非引擎线另有定义）；属于增补字段的向后兼容扩展，不升 `EngineSpec.PRESET_SCHEMA_VERSION`；与 `EngineSpec.API_VERSION=2` 分层独立，详见 §1.1 |
| `PresetMeta` | 不新增字段；`name/source/seat/createdAt/factoryBaselineHash` 语义不变。测量 provenance（run_id、mic model、校准、provisional、求解器版本）继续留在数据层伴随 `PresetProvenance`，可写入 `meta.source` 文本摘要但不塞入新字段 |
| 字段为 `null` | 当前 Kotlin 非空 `Double/Boolean/List/String` 字段对显式 `null` 会解码失败；规格要求导出端不写 `null`，缺失即省略。如需兼容 `null`，实现端需显式开启 `coerceInputValues` 并在测试中固定行为（不在本次改动范围） |
| 许可/依赖 | `kotlinx-serialization-json:1.7.3` 现有依赖即可；不引入 ffmpeg-kit 或 GPL/AGPL 代码 |

---

## 5. 预设 JSON 示例（含四类扩展；数值取自 R597 样例）

```json
{
  "schemaVersion": 1,
  "id": "r597-candidate-autoeq",
  "preampDb": 0.0,
  "limiter": { "thresholdDb": -1.0 },
  "autoEq": {
    "enabled": true,
    "name": "r597-candidate-autoeq.json",
    "strategy": "exact",
    "amount": 1.0,
    "preampDb": -3.0,
    "bands": [
      { "type": "LS", "fcHz": 60.0, "gainDb": 0.0, "q": 0.7071067811865476 },
      { "type": "PK", "fcHz": 90.3, "gainDb": 0.0, "q": 1.4142135623730951 },
      { "type": "PK", "fcHz": 118.3, "gainDb": 0.0, "q": 1.4142135623730951 },
      { "type": "PK", "fcHz": 149.1, "gainDb": 0.0, "q": 1.4142135623730951 },
      { "type": "PK", "fcHz": 230.0, "gainDb": 3.0, "q": 1.4142135623730951 },
      { "type": "PK", "fcHz": 480.0, "gainDb": 0.23, "q": 1.4142135623730951 },
      { "type": "PK", "fcHz": 910.0, "gainDb": 0.25, "q": 1.4142135623730951 },
      { "type": "PK", "fcHz": 2000.0, "gainDb": 2.14, "q": 1.4142135623730951 },
      { "type": "PK", "fcHz": 3600.0, "gainDb": 1.5, "q": 1.4142135623730951 },
      { "type": "HS", "fcHz": 14000.0, "gainDb": 0.0, "q": 0.7071067811865476 }
    ]
  },
  "vocalRider": {
    "enabled": false,
    "amount": 0.0
  },
  "channels": ["12 路默认通道（index 0..11，gainDb=0.0，delayMs=0.0，polarity=1，mute=false，peq=[]）"],
  "crossover": { "type": "LR24", "hpHz": 60.0, "lpHz": 120.0, "lfeLpHz": 120.0, "satellitesLpHz": null },
  "upmix": { "mode": "off", "widthDb": 0.0, "heightMode": "off" },
  "compensation": { "enable": false, "speedLevel": 0, "volumeCompEnabled": true },
  "guards": { "capCurveDb": 8.0, "capSideHardDb": 2.5, "capSideSoftDb": 1.2, "capModalDb": 7.0 },
  "meta": {
    "name": "R597 车舱 AutoEQ 候选（provisional）",
    "source": "solver:tuning-solver/1.0;run=20261220-R597;input=p0_2b_5modes_analysis.json::s2_flat;candidate;provisional",
    "seat": "cabin",
    "createdAt": "2026-12-20T00:00:00+08:00",
    "factoryBaselineHash": ""
  }
}
```

> 注：完整文件以 `tools/tuning-solver/samples/r597_candidate_preset.json` 为准；`meta.source` 只描述 provenance，不代替数据层的 `provisional/candidate` 门禁。`vocalRider` 仅透传这两个字段，不进实时链、不影响音频。

---

## 6. 校验与实现边界

- **数据层校验**：扩展字段值域、`autoEq.strategy` 枚举、`autoEq.name` 仅文件名校验、`autoEq.preampDb` 与 `amount` 联动（`amount=0` 时必须归零）、`vocalRider` 只允许 `enabled/amount`、旧 `TuningPreset` 基础字段兼容性、守卫复算均由 `tools/tuning-solver/validate_preset.py` 承担；`src/` 不新增解析实现（本次任务边界）。
- **运行时实现待办**（后续引擎线落地，不在本次改动）：在 `EngineModels.kt` 追加 `LimiterCfg` / `AutoEqCfg` / `VocalRiderCfg` 与 `TuningPreset` 顶层默认字段；`AutoEqCfg` 实现 `name/strategy/amount/preampDb` 与 `amount` 联动；`CurveGuard` 的 `cap_modal` 改为 rel 口径；`PresetGuard` 接入 `autoEq` 独立层与曲线域缩放；`EngineImpl`/渲染管线按 §3.1 顺序接入全局 preamp、AutoEQ（含层内 preamp）、limiter 阈值；**`VocalRiderCfg` 只做数据类与 JSON 透传，不进实时链、不影响音频**。`EngineSpec.API_VERSION` 是否升版由引擎线按接口契约决定，本规格不因新增预设字段改动它；`schemaVersion` 保持 `1`（除非引擎线另有定义）。
- **待调音线确认**：全局 `preampDb` 是否允许正值（当前允许到 +12 dB，但建议生产 ≤0）；`autoEq` 段数上限采用方案 §3.5 的 20 段（云屿默认资产 12 段以内）；`strategy` 三档的求解器默认限幅仍按 `exact/grid −6/+3`、`natural −3/+1.5` 口径在求解侧逐步补齐。
