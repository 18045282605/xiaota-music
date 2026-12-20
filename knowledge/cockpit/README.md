# 通用座舱知识库（cockpit）

> 源：`阿维塔座舱知识库.db`（SQLite，schema 1，built 2026-12-04，车 `阿维塔 06（ICHU3200E16-ADV）`）。
> 规模：**39 张表 / 2,659 条**，DB 1,298,432 B。

## 仓库收录与本地留档

- 本仓库收录：本说明、`tables/sealed.md`（21 条已判死路线）、`tables/principle.md`（12 条工程原则），以及 `knowledge/01–07` 的编级总账。
- 本地工作区另存：`阿维塔座舱知识库.db` 原库（1.3MB）、`卡片线知识点_逻辑导出.md`（85 条相关）、`原库说明.md`、`tables/*.md` 全量 39 张表导出（共约 1.3MB）。单文件体积超 GitHub 文本提交通路携带能力，保留在工作区本地 commit 中。

## 怎么查（本地全量）

- 用 SQLite：`sqlite3 阿维塔座舱知识库.db "select * from sealed"`；或 DB Browser。
- 直接读 Markdown：`tables/<表名>.md`，每条带原字段。
- 卡片/QQ 音乐相关条目单独逻辑导出：`卡片线知识点_逻辑导出.md`（85 条相关）。
- 原库自带说明：`原库说明.md`。

## 重点表

- **先扫死路**：`sealed.md`（21 条）+ `pitfall.md`（392 条）。
- **做决定前**：`decision.md`（40 条，每条带 reason/alt/condition/date/src）、`principle.md`（12 条）。
- **找数值**：`fact.md`（775 条实测常量）、`audio_dsp_src.md`（169 条源码级常量）。
- **找参考**：`repo.md`（58 个开源/商业项目评估与许可）。
- **落地动作**：`recipe.md`（69 条步骤）、`control.md`（119 条原车面板坐标）。

## 表索引（39 张，全量导出在本地 `tables/`）

| 表 | 条数 | 内容 |
|---|---:|---|
| `api` | 182 | 原车/系统/三方 API 调查 |
| `app` | 8 | 车机预装/目标 App 台账 |
| `asset3d` | 11 | 3D 资产（车模面数/压缩/LOD） |
| `audio_autohang` | 18 | 虚拟声 Hang/随速层音频条目 |
| `audio_band` | 6 | 调音频段与 Q |
| `audio_calib` | 10 | 声场/DSP 校准步骤 |
| `audio_chain` | 10 | 音频链路节点 |
| `audio_dsp_src` | 169 | DSP 源码级常量 |
| `audio_eq10` | 10 | 10 段/5 段 EQ 对照 |
| `audio_macro` | 8 | 宏参数取舍（Bass/Surround/Clarity…） |
| `audio_mode` | 5 | 原厂声场模式 |
| `audio_ref` | 11 | 音频参考/资料 |
| `audio_test` | 6 | 音频实测记录 |
| `audio_tool` | 24 | 音频工具 |
| `camera` | 12 | 机位表 |
| `card` | 11 | 卡片尺寸规格 |
| `channel` | 5 | 声道/通道 |
| `component` | 17 | UI 组件规格 |
| `control` | 119 | 车控面板坐标 |
| `decision` | 40 | 裁决（均带理由） |
| `fact` | 775 | 实测常量 |
| `gfx_pipeline` | 12 | 渲染管线 |
| `gfx_scene_abi` | 15 | 场景 ABI 参数 |
| `machine` | 5 | 机器/环境事实 |
| `material` | 10 | 车漆/材质参数 |
| `meta` | 3 | 库元信息 |
| `nav` | 8 | 导航 App 调查 |
| `note` | 270 | 过程记录 |
| `part` | 17 | 车模部件与动画/信号映射 |
| `perf` | 20 | 性能基线 |
| `pitfall` | 392 | 踩坑 |
| `plugin_abi` | 8 | 插件 ABI |
| `principle` | 12 | 工程原则（已收录 `tables/principle.md`） |
| `recipe` | 69 | 可复用配方 |
| `repo` | 58 | 参考仓库/项目评估 |
| `sealed` | 21 | 已判死路线（已收录 `tables/sealed.md`） |
| `signal` | 31 | 车机信号可读可写 |
| `todo` | 186 | 待办 |
| `ui` | 65 | UI 交互条目 |

## 说明

- 这是 2026-12-04 建库时的通用座舱知识库，覆盖 HMI/3D、控车、导航、显示、音频、性能、参考项目等全线；音频/云屿的最新进展见 `knowledge/03~06` 与 `db/`。
- `tables/*.md` 由原库自动导出，字段名保持原样；如与 DB 不一致以 DB 为准。
- 原库的 `kb.py` 依赖未随档的扩展表脚本，本目录只归档数据与导出，不归档可执行脚本。
