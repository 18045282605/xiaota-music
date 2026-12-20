# 小塔音乐（xiaota-music）

阿维塔 06 车机音乐项目。仓库是唯一事实源：方案、代码、验收记录都落这里。

> 状态（2026-12-20，main `ee007cb`）：引擎线 M1a + **M1b-2ch** 已落地（`:engine` 76 项单测）；UI · 播放核心线已进 main（`:ui/:feature/:app` 壳与 `:core` 三音源，6 项单测）。**未完成**：3DA 12ch 直出、原厂 pin/restore、12 路 DSP 完整链、调音求解器、真车验收。

## 目录

| 路径 | 用途 |
|---|---|
| `docs/` | 方案、调研、接口契约、验收记录；阶段清单见 `docs/roadmap.md` |
| `db/` | AI 可读知识数据库：原车接口调查、实车实测数据、已验证 / 未验证结论、未实测 / 待办；入口 `db/README.md`，机器索引 `db/index.json`；外部开源资源在 `db/resources/`（`catalog.json`） |
| `knowledge/` | 全项目过程知识总库：项目地图、云屿音乐落地总账、座舱音频/DSP、三音源实测、QQ 车机版注入与卡片线、空间音频与开源参考、方法论；原始备忘与通用座舱知识库归档；入口 `knowledge/README.md` |
| `src/` | Gradle 工程根（Kotlin 2.0.21 / AGP 8.7.3 / JDK 17）；模块：`:engine`（声学引擎）、`:core`（音源 + 播放核心）、`:ui`（设计系统）、`:feature`（引擎入口 + 调音工作台骨架）、`:app`（车机壳） |
| `assets/` | 设计素材、图标、字体、示意图（大文件不入库，放链接） |
| `tools/` | 构建、打包、截帧、测量类脚本（`tools/tuning-solver/` 为离线调音求解器） |

构建产物（`build/`、`dist/`、APK）仅本地留存，已 gitignore。

## 构建 / 单测

仓库**不提交 gradlew**，统一用系统 Gradle 8.9 + JDK 17（`JAVA_HOME` 指向 JDK 17）：

```bash
cd src
gradle :engine:testDebugUnitTest --no-daemon   # 76 项
gradle :core:testDebugUnitTest --no-daemon     # 6 项
gradle :app:assembleDebug --no-daemon          # debug APK（仅本地，不入库）
```

## 必读文档

- 方案原文：`docs/AURORA-06_总体方案_v1.0.md`
- 评审与两线分工：`docs/裁决_20261220.md`
- 引擎契约（公开 API / Preset JSON / 播放器接入）：`docs/引擎契约_v1.md`
- 引擎真车验收清单：`docs/引擎_真车验收清单_v1.md`
- 路线图：`docs/roadmap.md`
- 知识数据库（原车接口 / 实测 / 结论）：`db/README.md`（索引 `db/index.json`）
- 外部开源播放器/音源资源库（链接 / 许可 / 可抄清单）：`db/resources/README.md`（机器目录 `db/resources/catalog.json`）
- 全项目知识总库（含已做进云屿音乐的全部工程知识、原始备忘与通用座舱知识库）：`knowledge/README.md`

## 协作约定

- 一个文件同一时间只有一个写者；要改别人正在改的文件，先在对端对话里说一声。
- 分工：**引擎线**写 `src/engine/**`、`tools/tuning-solver/**`、`docs/引擎*.md`、`db/**`；**UI 线**写 `src/app|core|ui|feature/**`。依赖方向单向：`app/core/feature/ui → engine`。
- 提交信息用 `type(scope): 说明`，例如 `feat(player): 三段式播放切换`。
- 不提交 APK / 构建产物 / 签名文件 / 密钥（见 `.gitignore`；`local.properties` 自己本地建）。
- 契约类文档（字段定义、接口、常量表）改动后同步给所有对接方。
- 新结论 / 实测写进 `db/` 并登记 `db/index.json`（规范见 `db/schema.md`）；不要只留在对话里。

## 现状

- [x] 仓库骨架（README / docs / src / assets / tools / .gitignore）
- [x] 方案评定 + 两线分工（`docs/裁决_20261220.md`）
- [x] 技术栈与目录划分（`docs/roadmap.md`、`docs/引擎契约_v1.md`）
- [x] 引擎 M1a：`src/engine` 核心（`:engine` 76 单测全过）
- [x] 引擎 M1b-2ch：AudioTrack 2ch 直出 + Media3 sink/factory + 自检按路由判定（JVM 验证，未实机）
- [x] 知识数据库骨架 + 首批种子条目（`db/`，2026-12-20）
- [x] 外部开源资源入库：8 项（`db/resources/`，`catalog.json`，2026-12-20）
- [x] UI 视觉底座 M2.2 进 main：`:ui` 设计系统 + `:app` 横屏双栏壳 + 迷你条 + 行车降级
- [x] 播放核心 `:core`：网易 / QQ / 酷狗三音源统一搜索、解析、播放与跨源兜底（6 单测）
- [ ] 引擎 M1b 其余：3DA 12ch 直出 / 12 路 DSP 完整链 / 原厂 pin-restore
- [ ] 真车验收（`docs/引擎_真车验收清单_v1.md`）
- [ ] 调音求解器（`tools/tuning-solver/`）与调音工作台完整版
