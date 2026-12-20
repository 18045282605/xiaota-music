# 变更评审 · M1b selfTest 契约冻结增补（v1）

> 记录版本：v1 · 2026-12-20 · 类型：公开契约变更评审（contract）
> 基准：`origin/main` @ `b54c1f9`
> 关联契约：`docs/引擎契约_v1.md` v1.1（`API_VERSION = 2`）

## 一、变更内容

1. `SelfTestReport` 末尾追加两个带默认值字段，保持旧 5 参构造可用：
   - `degraded: Boolean = false`
   - `degradedReason: String? = null`
2. `selfTest()` 语义改为**按当前生效输出路由判定**：
   - 2ch 已打开（含 3DA 打开失败后的 `open(STEREO_2CH)` 回退、运行期 `fallbackToStereo`）属合法回退：`passed = true`；存在 `fallbackReason` 时置 `degraded = true`、`degradedReason = fallbackReason`。
   - 12ch/3DA 未就绪或打开失败（以及 2ch 自身未打开 / 建轨失败）：`passed = false`，`details` 写明原因。

## 二、批准

| 角色 | 姓名/岗位 | 日期 | 结论 |
|---|---|---|---|
| 批准人 | 项目负责人 | 2026-12-20 | 批准，契约冻结生效 |

## 三、影响范围

| 项 | 说明 |
|---|---|
| 公开契约 | `AudioEngine` / `EngineModels`（`SelfTestReport`） |
| API 版本 | `API_VERSION = 2` **不变**，属向后兼容增补，不升版本 |
| 向后兼容 | 旧 5 参数构造仍可编译运行；`FakeEngine` 依赖新字段默认值；`EngineGateway` 仅透传 `SelfTestReport`，未引用 `degraded` / `degradedReason` |
| 消费方 | UI 工作台可直接读取 `degraded` / `degradedReason` 展示「2ch 合法降级」态，无需改动既有接口 |

## 四、验证

| 检查项 | 命令 | 结果 |
|---|---|---|
| 引擎单测 | `cd src && gradle :engine:testDebugUnitTest --no-daemon` | **76 项全过** |
| 核心模块单测 | `cd src && gradle :core:testDebugUnitTest --no-daemon` | **6 项通过** |
| App 构建 | `cd src && gradle :app:assembleDebug --no-daemon` | **通过** |

验证提交：`b54c1f9`（`fix(engine): 自检按路由区分 2ch 合法回退与 3DA 失败`）。

## 五、关联

- `docs/引擎契约_v1.md` §3.1 / §5 / §6（路由语义、`SelfTestReport` 字段与自检判定、变更记录）
- `db/verified/CON-AUDIO-028-m1b-selftest-route-semantics.md`（结论与验证明细）

## 六、结论

变更批准并冻结：`SelfTestReport` 的 `degraded` / `degradedReason` 与 `selfTest()` 按路由判定语义自 2026-12-20 起生效，后续实现与消费方以本记录及 `docs/引擎契约_v1.md` v1.1 为准。
