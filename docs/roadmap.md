# 小塔音乐 · 路线图

> 每个阶段写清：目标、验收标准、交付物路径、负责线。
> 责任线：**引擎线**＝声学引擎（本对话）；**UI 线**＝Compose 壳 / 播放核心 / 音源（兄弟对话）。
> 详细分工见 `docs/裁决_20261220.md`，接口契约见 `docs/引擎契约_v1.md`。

## 立项信息（2026-12-20 已补）

- **项目定位**：阿维塔 06 车机音乐播放器 + 调音工作台（内部代号 AURORA-06）
- **方案**：`docs/AURORA-06_总体方案_v1.0.md`（评审通过；修订见 `docs/裁决_20261220.md`）
- **目标设备 / 分辨率**：阿维塔 06 ICHU3200E16-ADV，Android 12 / API 31，user 12，无 root；2560×1440 @ 2.6625；25 喇叭 7.1.4
- **技术栈**：
  - 语言 / UI：Kotlin 2.0.21 + Jetpack Compose（Material3 + 自建 token）
  - 播放核心：AndroidX Media3 / ExoPlayer 1.7.0（单实例、统一 Provider 队列、MediaSession）
  - 声学引擎：`:engine` Android library（Kotlin 实时 DSP 基线，纯核心 JVM 可测）；C++ NDK 内核为可选性能替换，保持同一 API
  - 数据：Room + DataStore；JSON 用 kotlinx.serialization 1.7.3
  - 离线求解：Python（numpy/scipy）→ `tools/tuning-solver`
  - 构建：Gradle 8.9 / AGP 8.7.3 / JDK 17 / compileSdk 35 / minSdk 26；源码根 `src/`
  - 输出：12ch 3DA16 直出（`bus10_3da_out`，44,472 B 包）+ 2ch 立体声回退
- **外接依赖**：Media3（Apache-2.0）；QsMusic / QsmCore（MIT，合入前复核 LICENSE 与依赖）；**不引入** ffmpeg-kit（GPLv3）进新主体（见裁决修订 2）
- **仓库结构**：`src/engine`（引擎线）；`src/app / core / ui / feature`（UI 线，待建）；契约 `docs/引擎契约_v1.md`

## 里程碑

| 阶段 | 内容 | 验收标准 | 交付物 | 负责线 | 状态 |
|---|---|---|---|---|---|
| M0 | 方案冻结 + 仓库骨架 | 方案归档、评审通过、依赖白名单（无 AGPL/GPL 进新主体） | `README.md`、`.gitignore`、`docs/AURORA-06_总体方案_v1.0.md`、`docs/裁决_20261220.md` | 两线 | 完成（2026-12-20） |
| M1a | 引擎核心（纯逻辑 + 测试向量） | `:engine:testDebugUnitTest` 全绿：3DA 包头金标准 / 44,472 B 包、Biquad vs Python <1e-4 dB、BS.1770-4 <0.1 LUFS、三道守卫、Preset JSON | `src/engine/**/api + core`、`docs/引擎契约_v1.md` | 引擎线 | 完成首批（2026-12-20，31 单测） |
| M1b | 引擎 Android 桥接 | 平板：2ch fallback 可播、sink 反压单测；3DA 缺失时自检明确失败；Media3 `EngineRenderersFactory` 可接 ExoPlayer | `src/engine/**/android + factory + diagnostics`、`EngineImpl` | 引擎线 | 未开始 |
| M1c | M1 真车验收 | `docs/引擎_真车验收清单_v1.md` 第一节全过（150 包自检、12ch 回采、30 min、回退、原厂叠加）；含 16ch 内部母线与 §7.6 五条听感门（见下节） | 验收记录（`docs/measurements/`） | 引擎线 | 未开始（待真车） |
| M2 | 播放核心与统一音源 | 三音源统一搜索/队列/切源不重建 ExoPlayer、切源保进度、失败 2 s 回退、MediaSession/媒体键、含 QQ 104009 预检回滚语义 | `src/core/**`、`src/app` 播放服务 | UI 线（播放核心） | 未开始 |
| M3 | 新 UI 壳与歌词 | 2560×1440 安全区无溢出、≤350 ms 转场、横屏双栏歌词、行车降级、玻璃档位可关 | `src/app/**`、`src/ui/**`、`src/feature/player|library|settings` | UI 线 | 未开始 |
| M4 | 调音工作台与求解器 | 12 通道条/总览/自动调音/A-B/测量/预设导入导出；Python 求解器（主动集 + λ=0.3 + 三守卫 + 三档 + 曲线域回缩）与现有脚本一致；含 §7.6 五条听感门与 16ch 控制面（驻车可编辑、行车只读/锁定） | `tools/tuning-solver/**`（引擎线）、`src/feature/tuning/**`（UI 线） | 两线 | 未开始 |
| M5 | 系统集成与实车校准 | 原厂叠加验证、25 喇叭→12 通道映射、逐座位测量、热/电/长稳 | 映射表、全车实测报告 | 两线 | 未开始 |
| M6 | 切换与收尾 | 新 App 设为主用、云屿 484 保留回退、清理临时 APK（保留 `directinstallhdb.dex`）、手册与许可证页 | 使用手册、许可证清单 | 两线 | 未开始 |

## M1c 交付定义（DoD）与验收门（2026-12-20 增补：16ch 内部母线 + §7.6 听感约束）

> 口径来源：`docs/引擎契约_v1.md` §8.1 / §8.2；影响面、冲突与风险见 `docs/变更评审_16ch内部母线_v1.md`。本节只增补 16ch 内部母线与听感门，不降低 M1c 原有真车项。

### 交付定义（DoD）

| 编号 | DoD | 判定证据 |
|---|---|---|
| M1c-D1 | 12ch 输出始终不变 | 3DA16 44,472 B、12ch 顺序、mask 入参 `0x000B58FC`（HAL 可回报 `0x0002d63f`，12 bit）/ENC/采样率/volume 与基线一致；150 包/回采/30 min 回归全过 |
| M1c-D2 | 16ch 只存在于引擎内部 | 无 16ch 公开 API/UI/包；`totalChans=12`；`AudioTrack` 仍 12ch |
| M1c-D3 | ch12–15 默认静音，仅 12×16 矩阵显式进入 12ch | 默认矩阵列 12–15 全 0；显式非零才可回采到；无隐式上混/预设注入 |
| M1c-D4 | HYBRID pin/restore 不变 | pin 顺序/写定值/快照/恢复与 M1b 基线逐项一致；正常退出、强杀、崩溃三场景通过 |
| M1c-D5 | 禁止猜 physical/delay/polarity | 引擎/矩阵/预设无推导或默认回填；无实测证据保持 TBD；测量记录可追溯 |
| M1c-D6 | 默认直通与现有 12ch 输出逐字节一致 | 固定输入/预设/TPDF 种子/打包状态下，包 SHA-256 相同、字节差异 0 |

### §7.6 五条听感门（M1c / M4 共用）

| 编号 | 口径 | M1c 判定 | M4 判定 |
|---|---|---|---|
| 7.6-1 | ch12–15 为前场/后场/顶棚/低频填充 4 条 AUX 氛围返回；默认静音；湿声比主声低 15–25 dB；早期反射 10–40 ms；关闭等价直通 | 默认四路静音；显式开启后湿声/ER 在范围内；关闭后默认直通逐字节一致 | 工作台可调氛围强度/干湿/ER，但不得暴露 16ch 通道或矩阵；预设保存后重启行为一致 |
| 7.6-2 | 声场上混：120 Hz 以下单声道；顶棚只给氛围和空气感；干/湿 A/B 过渡 150–300 ms | 上混开启时低频单声道、顶棚无主声像、过渡在范围内且无爆音/泵动 | A/B 控件与试听流程按 150–300 ms 过渡；不把顶棚当主声道调音 |
| 7.6-3 | 等响补偿跟随系统音量；小音量温和、大音量收敛；慢插值无泵动；输出峰值 ≤ −1 dBFS；预设 A/B 响度差 ≤1 LU 才让人判断 | 音量扫描无泵动/跳变；真峰值 ≤ −1 dBFS；A/B 前响度对齐 | 工作台显示/对齐 LU 差，>1 LU 时阻止或提示后再 A/B |
| 7.6-4 | 车速/路噪补偿只留接口、默认关闭 | `compensation.enable=false`、`speedLevel=0`；无默认闭环 | 工作台仅显示禁用态/接口说明，不默认启用 |
| 7.6-5 | 麦克风类功能默认关闭 | 测量麦/车内麦/降噪默认关闭；诊断状态可读 | 工作台不默认申请/启用麦克风；需显式授权 |

### 验收门（顺序执行）

| 门 | 内容 | 通过标准 | 当前状态 |
|---|---|---|---|
| G0 契约门 | §8.1/§8.2 与影响面评审冻结，冲突有结论或书面豁免 | 文档评审通过，owner 签字 | 本次文档提交（待评审签字） |
| G1 离线门 | JVM/离线：默认矩阵逐字节比对；ch12–15 静音；显式矩阵单音路由；矩阵零列；AUX 关闭等价直通 | 字节差异 0；静音列无泄漏；显式路由可测；单测全绿 | 阻塞：12ch 仅 66 包/122,298 帧/2.55 s/underruns=0 旁证，随后 −101；无合法包样本/sha，12ch 采集通路未验证 |
| G2 真车 12ch 回归门 | 带 16ch 母线默认配置复跑 150 包/12 路回采/30 min/回退/原厂叠加 | 与 M1c 原门槛一致，无回归 | 未开始 |
| G3 真车 16ch 显式路由门 | 显式矩阵把指定 ch12–15 路由到目标输出；默认态无串音 | 回采可辨、无爆音/underrun、默认态与基线一致 | 未开始 |
| G4 恢复门 | 16ch 母线/氛围启用下正常退出/强杀/崩溃 | 原厂快照恢复一致，pin/restore 日志无新增写 | 未开始 |
| G5 听感门 | §7.6 五条在真车/工作台逐条验收 | 五条均有证据；A/B 响度差 ≤1 LU | 未开始 |

### 入口 / 退出条件

- 入口：G0 通过；M1b 12ch 3DA 直出落地并冻结基线（否则 G1/C6 无法判定）。
- 退出：M1c-D1…D6 与 7.6-1…7.6-5 全部有证据，G1–G5 全过；缺一项不得宣布 M1c 完成。
- 证据：`docs/引擎_真车验收清单_v1.md` 对应条目勾选 + 包 SHA-256/字节差异报告 + pin/restore 三场景日志 + §7.6 测量/试听记录；不把 JVM 单测当真实车结论。

## 当前迭代（M1a → M1b）

- [x] `EngineSpec` / `AudioEngine` / `TuningPreset`（schemaVersion=1）/ `EngineStatus` / `MeterSnapshot` / `GuardReport` / `SelfTestReport`
- [x] `ThreeDaProtocol` / `ThreeDaPacketizer`（44,472 B 金标准 + TPDF + 尾包 + 反压）
- [x] `Biquad`（PK/LS/HS/HP/LP）+ `Lr24Crossover`
- [x] `ChannelProcessor`（增益/PEQ/延时/极性/静音，逐位直通）
- [x] `LoudnessMeter`（BS.1770-4 官方 K 加权；1 kHz −20 dBFS 立体声 −20.0 ±0.1 LUFS）
- [x] `CurveGuard`（三道守卫）+ `CompensationWeights`
- [ ] M1b：`Avtr3daAudioSink` / `RoutingAudioSink` / 2ch `DefaultAudioSink` 包装 / `EngineRenderersFactory`（从云屿 484 已验证实现迁入）
- [ ] M1b：12 路 DSP 完整链（从云屿 484 `CockpitDspEngine` 迁入：重采样、渲染/上混、布局/低音管理、限幅、热切换 10 ms 平滑）
- [ ] M1b：原厂反射封装、快照/恢复、`selfTest`、诊断 JSON
- [ ] M1c：16ch 内部母线（§8.1）与 §7.6 五条听感门契约冻结、影响面评审
- [ ] M1c：sink 建轨处打印实际 mask（Java 入参 `0x000B58FC` / HAL 可能 `0x0002d63f`，12 bit；见 `PND-AUDIO-042`）
- [ ] M1c：默认直通逐字节一致离线门（G1）、ch12–15 静音/显式矩阵、AUX 关闭直通
- [ ] M1c：真车 12ch 回归（G2）、16ch 显式路由（G3）、pin/restore 三退出（G4）、§7.6 听感门（G5）
- [ ] M1c：真车验收（见 `docs/引擎_真车验收清单_v1.md`）
