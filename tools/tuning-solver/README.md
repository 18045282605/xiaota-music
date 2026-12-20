# tools/tuning-solver — 调音闭环最小求解器

用途：把 `evidence/20261220-R597/measurement/` 的实测样本按《调音数据模型 v1》解析、校验、求解 AutoEQ 10 段，并跑三道守卫（rel 口径）与曲线域回缩，输出可被 `TuningPreset` 加载的 JSON（含 `preamp/limiter/autoEq/vocalRider` 扩展字段）与求解/校验报告。只读 `evidence/**`，不改 `src/` 与 `db/` 已有结论。

## 文件

| 文件 | 作用 |
|---|---|
| `parse_measurements.py` | 解析 15 个测量样本（CSV/JSON + BOM），按数据模型 v1 校验：网格、通道、幅度、时间/延时、diff 方向、provisional/origin/validity、manifest sha256 |
| `curve_guard.py` | Python 参考 RBJ/Biquad 响应；三道守卫 `cap_curve 8.0 → cap_side 2.5 → cap_modal 7.0 (rel)`；曲线域二分回缩 |
| `solve.py` | 最小闭环：选 R597 直接测量曲线 → 目标曲线与容差 → 主动集（越界边界冻结）+ 正则 λ=0.3 → 深谷 >6 dB 只提示 → 回缩 → 输出 preset + report + sample input |
| `validate_preset.py` | 校验输出 JSON 的 schema、取值域、单位、旧 `TuningPreset` 兼容性、`amount=0` 旁路、守卫复算，并可与 report 交叉校验；另读取 `8cff229` `EngineModels.kt` 做 `contract_loadability` 字段级反序列化核对 |
| `selftest.py` | 29 项行为自测（旁路、主动集、守卫顺序/rel/回缩、深谷、校验器），同时生成 synthetic 样例 |
| `samples/` | 真实 R597 样例输入/输出/报告/解析校验报告 + synthetic 行为样例 |

## 用法

在仓库根目录执行：

```bash
# 1) 解析 + 校验全部 15 个样本（生成报告）
python3 tools/tuning-solver/parse_measurements.py \
  --input-dir evidence/20261220-R597/measurement \
  --out tools/tuning-solver/samples/parse_validation_report.json

# 2) 求解 R597 候选预设（输出 preset / report / input 样例）
python3 tools/tuning-solver/solve.py

# 3) 校验输出 JSON（schema/值域/单位/守卫/兼容性）
python3 tools/tuning-solver/validate_preset.py \
  tools/tuning-solver/samples/r597_candidate_preset.json \
  --report tools/tuning-solver/samples/r597_solver_report.json

# 4) 行为自测（含 amount=0 逐位等价旁路、合成主动集/守卫回缩样例）
python3 tools/tuning-solver/selftest.py

# 可选：amount=0 逐位旁路 / amount=0.5 / strict 门禁
python3 tools/tuning-solver/solve.py --amount 0 \
  --out-preset /tmp/amount0_preset.json --out-report /tmp/amount0_report.json --out-input /tmp/amount0_input.json
python3 tools/tuning-solver/solve.py --strict-provisional
```

## 求解口径（与 `docs/引擎_TuningPreset扩展字段规格_v1.md` 对齐）

- **输入**：R597 直接测量 `p0_2b_5modes_analysis.json::s2_flat`（`origin=measured`, `validity=provisional`，未校准内置麦、单次、20–8000 Hz 可信）。`provisional: true` 的 estimated/derived 记录（目标曲线、room_modes、layout、channel_delays、12-19 ch12/overlay）不作为实测值；目标曲线只作 target；provisional 延时/极性/物理映射不写入预设。
- **目标/容差**：`target_curve_cabin10_provisional.json` 10 带（estimated/provisional）；评分只用 `err = target − measured`，不含 compensation/VocalRider。
- **变量**：`CABIN10_HZ` 10 段（0=LS 60、9=HS 14000、中间 PK Q=1.414…），主 `channels[].peq` 保持空，结果放独立 `autoEq.bands`。
- **边界**：抬谷 `+3 dB`、削峰 `−6 dB`（2:1）；主动集把越界变量钉到最近边界并冻结后重解其余变量。深谷 `err = target − measured > 6 dB` 只写入 `deep_valleys` 提示，对应段冻结 0 不补偿；14000 Hz 超出 20–8000 可信区，冻结 0 并在 `coverage.unsupported_target_bands` 说明。
- **正则**：`λ=0.3` 加入正规方程 `(AᵀA + λI)g = Aᵀerr`；`A[i][j]` 为第 j 段 +1 dB 的响应基，最终曲线/守卫/评分用精确 RBJ biquad 重算。
- **三道守卫**：`cap_curve 8.0 → cap_side 2.5（软 1.2）→ cap_modal 80–170 Hz 7.0（rel：上限 `max(7.0, 基准峰+0.5)`，只收保护点 ±0.35 oct 内正增益）`；超限时对 AutoEQ 有效增益整体二分回缩（不逐段裁剪）。
- **AutoEQ 口径（对齐 `8cff229`）**：`strategy ∈ {exact, natural, grid}`（**默认 `natural`**，输出写入实际策略；`natural` 10 段 Q=1.0、`exact` 10 段 Q=1.414、`grid` 5 段 Q=1）；`name` 只作 AutoEQ 文件名/资产标识（如 `r597-candidate-autoeq.json`），不承载档位；`autoEq.preampDb` 基础值 = `-max(0, max stored band gainDb)`（以 `amount=1` 定义），层内有效值 `autoEq.preampDb_eff = autoEq.preampDb * amount`，`amount=0` 时层内 preamp 归零（导出字段写 `0.0`）。全局 `preampDb=0.0` 中性且不随 `amount` 缩放，总前级 = `全局 preampDb + autoEq.preampDb_eff`。
- **amount**：`0..1` 线性缩放 AutoEQ 有效增益与层内 preamp；`amount=0` 跳过整个 AutoEQ 层（含 preamp），响应在每个探测点精确 `0.0`，评分与旁路逐位相同。实际契约 `AutoEqCfg.amount` 默认值为 `1.0`（`enabled` 默认 `false`，缺省仍旁路）。
- **vocalRider**：只保留 `enabled` / `amount`，仅契约与 JSON 透传、不进实时链、不影响音频；求解器固定输出 `{"enabled": false, "amount": 0.0}`。
- **扩展字段默认与实际序列化**：`limiter.thresholdDb=-1.0 dBFS`（域 `[-60,0]`）；`TuningPreset`/`AutoEqCfg` 无 `@SerialName`，JSON key=Kotlin 属性名；`strategy` 为普通 `String`；输出 key 顺序对齐 EngineModels（`AutoEqCfg`: enabled/strategy/name/bands/preampDb/amount；顶层 preampDb/limiter/autoEq/vocalRider 在 guards 与 meta 之间）；`ignoreUnknownKeys=true`、`encodeDefaults=true`。
- **版本分层**：`EngineSpec.API_VERSION=3`（契约 v1.2，不入 JSON）与 `TuningPreset.schemaVersion=1`（JSON schema 版本，除非引擎线另有定义保持 1）独立；详见规格 §1.1/§1.3。
- **契约加载核对**：沙箱无 java/kotlinc/gradle，无法跑真实 JVM 解码；`validate_preset.py` 直接解析 `8cff229` 的 `EngineModels.kt`，按 kotlinx.serialization 规则核对字段名、类型、默认值、必填项、未知字段与 key 顺序，输出 `contract_loadability` 与 `contract_alignment`（`strategy_match` / `name` / `preampDb_linkage` / `vocalRider_passthrough`）。

## 样例文件

- `samples/r597_solver_input.json`：从 15 个样本解析出的实际求解输入（含曲线 31 点、目标、可信区、排除项）。
- `samples/r597_candidate_preset.json`：R597 候选预设（可直接被 `TuningPreset` 读取；扩展字段按规格）。
- `samples/r597_solver_report.json`：provenance、active set、深谷、未支撑频段、评分、守卫 before/after、解析 issues。
- `samples/r597_amount0_input.json` / `r597_amount0_preset.json` / `r597_amount0_report.json`：`amount=0` 逐位旁路用例；`autoEq.enabled=false`、`autoEq.preampDb=0.0`、层内有效 preamp 与有效响应精确为 `0.0`，评分前后完全一致。
- `samples/parse_validation_report.json`：15 文件解析/校验报告（21 issues：1 error=`V-DIFF-005` 0.2 dB 舍入超差，20 warnings 均为样本本身 provisional/缺失/旧列名等真实提示）。
- `samples/synthetic_modal_notch_*.json`：合成行为样例（三模态 + 910 Hz 8 dB 深谷 + 2000 Hz 峰），演示主动集上下界冻结与守卫回缩。

## 结果边界

现有证据全部未校准/单次，输出 `candidate=true`、`production_ready=false`，列有 6 项门禁原因；不构成实车量产调音结论。`V-DIFF-005` 是解析器按文档 ±0.15 dB 规则发现的源文件舍入差异（0.2 dB），只报告、不修改源文件。
