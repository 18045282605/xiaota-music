# 参考池 v2 · 四项目统一拆解 · AURORA-06

> 版本：v2.0（2026-12-20）· 归属：项目负责人（需求拆分 / 验收）
> 参考对象：TwilightEcho Nova（Apache-2.0）· Aureel v1.2.1 + 上游 RhineLabUI（MIT）· SideBStudio v2.0.8 + SideB-SDK（AGPL-3.0-only）· Salam Player（GPL-3.0）
> 输入边界：**只读公开文本**（GitHub REST API 元数据、LICENSE / THIRD-PARTY-NOTICES / README / CHANGELOG / 发行说明、项目官网与 GitHub Pages）。**未 clone 源码、未下载 APK、未复制任何素材、字体、模型、截图入仓**；所有判定基于公开描述，不声称已阅读其实现代码。
> 目标形态：AURORA-06 车机音乐播放器 + 调音工作台，Kotlin 2.0.21 + Compose + Media3，2560×1440 横屏，Android 12 / API 31，无 root，无锁屏、无桌面，走原厂 HAL（3DA 12ch 直出）。
> 关联：`docs/roadmap.md`、`docs/裁决_20261220.md`、`docs/借鉴_MELUNE交互拆解_v1.md`、`docs/引擎契约_v1.md`、`db/index.json`

---

## 0. 结论先行

### 0.1 一句话

> **四个项目里只有两个能“碰”：MIT 的 Aureel/RhineLabUI 与 Apache-2.0 的 TwilightEcho；AGPL 的 SideB 与 GPL 的 Salam 只能看交互与架构，不能搬一行代码。真正能落进车机的，是“歌词信息层级 + 封面取色 + 链路可视化 + 曲库检索”四件事，不是它们的播放器壳。**

### 0.2 四项目 + 两上游总表

| # | 项目 | 版本锚点 | 许可证（实测） | 代码可搬 | 素材可搬 | 车机可借鉴度 | 最大的坑 |
|---|---|---|---|---|---|---|---|
| 1 | TwilightEcho Nova（Rust + GPUI） | main @ 2026-12-20 | **Apache-2.0** + 第三方混合（含 LGPL-2.1+ 的 FFmpeg dstdec、小米 MiSans 字体） | 可搬（保留 NOTICE），但 Rust/C++/GPUI 与本仓 Kotlin 栈不通用 | 字体**不可**；其余图片属项目版权，无必要 | 中（歌词/调音/链路表达） | WASAPI/ASIO/DSD 全是 Windows 专有，Android + HAL 上无处落地 |
| 2 | Aureel v1.2.1（Electron + Three.js） | tag v1.2.1（2026-12-07） | **MIT**（双版权：LBEILC 原始 + Ches051 修改） | 可搬（保留声明），但 WebGL/Electron 与 Compose 不通用 | 代码/模型可搬，**《明日方舟》元素与 MiSans 等第三方字体不可搬** | 高（封面取色、双层歌词） | 扫码登录 v1.2.1 已有、音源模组 v1.3.0 起引入，两者都是合规红线 |
| 2b | RhineLabUI（Aureel 上游） | main @ 2026-12-20 | **MIT**（README 明确授权 GLB 模型/Blender 工程/原创配乐） | 可搬（保留版权声明） | 自建模型可搬；Arknights IP、MiSans/Novecento/Rolling Number 不可搬 | 中（性能档位、玻璃层次） | 本体是“档案终端”不是播放器，没有歌词/曲库/播放能力 |
| 3 | SideBStudio v2.0.8（Rust + Slint + Skia） | tag v2.0.8（2026-12-18） | **AGPL-3.0-only**（README / Cargo.toml / LICENSE 三处一致） | **不可搬**（传染性 copyleft） | 不可搬（第三方素材保留各自许可） | 中高（只学思路） | 插件运行时 + 市场 + Boa 脚本引擎，安全面与合规面都不适合车机 |
| 3b | SideB-SDK（插件 SDK） | main @ 2026-12-20 | **AGPL-3.0-only** | **不可搬** | 不可搬 | 中（只学权限模型） | 同上；其“按插件+域名授权”的设计值得抄思想 |
| 4 | Salam Player（Android，Kotlin + C++ + Rust） | tag v1.0.2（2026-09-07） | **GPL-3.0** | **不可搬**，且仓库**未公开完整 App 源码**（仅 SuperDeep 节选） | 不可搬 | 中（SuperDeep 渲染分层） | AudioTrack 立体声自研 DSP 链与 3DA 12ch HAL 直出路线直接冲突 |

> 星标与活跃度（2026-12-20）：RhineLabUI 999★、TwilightEcho 488★、Salam 285★、Aureel 3★、SideBStudio 3★、SideB-SDK 0★。Aureel / SideB 都是 2026-11～12 新建的年轻仓库，版本漂移快，**必须以本文锚点为准，不追最新版**。

### 0.3 三件先做、三件不做

先做（详见 §7）：

1. **双层歌词 + 逐字高亮的单 Canvas 骨架**（Aureel 分层 + SideB 局部重绘思路 + Salam SDF 图集），驻车逐字、行车逐行。
2. **封面四象限 HSV 取色**（Aureel 的 32×32 色相聚类），一次切歌只算一次，成本可忽略，直接决定 2560×1440 大屏的“氛围感”。
3. **“音源→处理→输出”链路自检面板**（TwilightEcho HiFi 控制台改造版）：判据换成 **3DA 12ch/48k DIRECT 是否成立**，而不是比特完美。

不做：

1. **不做任何在线音源模组 / 扫码登录 / 洛雪音源导入**（Aureel 的免责声明不能转移合规责任；Salam 的洛雪框架在公开资料中无法核实）。
2. **不做插件系统 / 插件市场 / VST3 / 脚本宿主**（SideB、TwilightEcho 都有，属 AGPL 或 Windows 专有，且与“行车安全 + 无维护人力”冲突）。
3. **不做 DSD / DoP / SACD ISO / 独占输出**（TwilightEcho 的护城河在 Android + 原厂 HAL 上不成立，且解码链会引入 FFmpeg/LGPL 依赖）。

### 0.4 与当前仓库的关系

- 本文只新增 `docs/reference-pool-v2.md`，**不碰** `src/engine/**`、`docs/引擎契约_v1.md`、`src/settings.gradle.kts`，不改变 M1b / M1c 验收范围。
- 仓库当前已有 M2.2 视觉底座（`NowPlayingScreen` 横屏双栏、`LyricsStage` 行级歌词、`DriveMode` 驻车/行车降级）。本文所有歌词与降级建议都以“在既有 `LyricsStage` / `DriveMode` 上扩展”为前提，**不新起第二套歌词组件、不新增第二个降级开关**。
- M2 播放核心、M3 UI 壳、M4 调音工作台的落点建议集中在 §7，均为“准入条件 + 判定标准”，不替代 `docs/roadmap.md`。
- 本文不新增 `db/` 条目；若后续形成可复用结论（如“车机不做在线音源”“封面取色算法参数”），由对应线在 `db/` 新增并按 `db/index.json` 规范同步。

---

## 1. 依据与口径

### 1.1 抓取记录（全部 2026-12-20）

| 编号 | 来源 | 读到的内容 | 用途 |
|---|---|---|---|
| S1 | `GET /repos/Px-asen/Twilight_Echo` | Apache-2.0、Rust、488★、main 分支 pushed 2026-12-20 | 许可证与维护度 |
| S2 | `raw…/Twilight_Echo/HEAD/LICENSE` | Apache License 2.0 全文（10,258 B，无附加限制条款） | 许可证核查 |
| S3 | `raw…/Twilight_Echo/HEAD/THIRD-PARTY-NOTICES.txt` | BSD-3、MIT（VST3 SDK / Beat This / Signalsmith / BS2B / apple-like-waves）、Apache-2.0（YAMNet）、**MiSans 小米字体单独许可** | 第三方与素材边界 |
| S4 | `raw…/Twilight_Echo/HEAD/README.md` | 功能清单、支持格式、FAQ、下载形态 | 功能拆解 |
| S5 | `raw…/Twilight_Echo/HEAD/audio-engine/README.md` | C++20 引擎、FFmpeg 解码、**Native DSD / DoP / PCM 决策链**、vendored `dstdec`（LGPL-2.1+）、WASAPI/ASIO/CoreAudio/ALSA 后端、DSP 清单 | 判定 DSD/DoP 与依赖红线 |
| S6 | `raw…/Twilight_Echo/HEAD/docs/DEVELOPER_README.md`、`docs/README.md` | GPUI 仅 Windows x64；插件宿主独立进程；文档索引 | 架构与平台边界 |
| S7 | `GET /repos/Ches051/Aureel` + `tags` + `releases` | MIT、TypeScript、v1.2.1（2026-12-07）、最新 v1.4.1（2026-12-16） | 版本锚点 |
| S8 | `raw…/Aureel/v1.2.1/LICENSE` + `README.md` | MIT 双版权全文；v1.2.1 功能清单与素材权利声明 | 许可证与功能 |
| S9 | `GET /repos/Ches051/Aureel/releases`（v1.3.0 / v1.4.1 正文） | 音源模组 `.aureel-mod.zip`、10 段 EQ、增量更新 | 识别“v1.2.1 之后才有的功能” |
| S10 | `GET /repos/LBEILC/RhineLabUI` + `raw LICENSE` + `README.md` | MIT（1,063 B）；README「开源许可」段明确授权 GLB/Blender/原创配乐，排除 Arknights 与第三方字体 | 素材授权边界 |
| S11 | `raw…/RhineLabUI/HEAD/PR15-ATTRIBUTION.md` | 性能优化移植的贡献者与署名说明 | 佐证 MIT 项目的署名习惯 |
| S12 | `GET /repos/ZUENS2020/SideBStudio` + `tags` + `raw v2.0.8/Cargo.toml`、`v2.0.8/README.md`、`CHANGELOG.md` | AGPL-3.0-only、`license = "AGPL-3.0-only"`、vendored `i-slint-renderer-skia` 1.19.1、2560×1440 性能表 | 许可证与性能基线 |
| S13 | `GET /repos/ZUENS2020/SideB-SDK` + `raw README.md` | AGPL-3.0-only；API 2 十类 kind、Boa 引擎、域名级联网授权、Ed25519/SHA-256、输入输出上限 | 插件安全模型 |
| S14 | `GET /repos/HuberHaYu/Salamander-Music-` + `releases` + `raw HEAD/LICENSE`、`v1.0.2/README.md`、`SuperDeep/PIPELINE.md` | GPL-3.0 全文、285★、发行仅 APK、Android + Kotlin/C++/Rust 分层、AudioTrack Salam API | 许可证与技术路线 |
| S15 | `https://huberhayu.github.io/Salamander-Music-/` | 与 README 同源的功能页 | 功能交叉核对 |

> 抓取方式：GitHub REST API（`/repos`、`/contents`、`/tags`、`/releases`、`/commits`）+ `raw.githubusercontent.com` 原文。全部为公开可读文本，未使用任何认证内容、未解包安装包。

### 1.2 未能核实 / 必须打问号的三件事

| 事项 | 状态 | 处理 |
|---|---|---|
| Salam Player「洛雪音源导入框架」 | **公开仓库未记载**：README（main 与 v1.0.2）、发行说明、issue 检索（`洛雪`/`音源` 均 0 命中）均无此描述，仓库也没有 App 源码 | 按“用户口述前提”记录，标注**待实测**；不作为借鉴依据，且无论成立与否都判**不适用**（合规） |
| TwilightEcho「DoP」 | README 只写“原生 DSD / DFF/DSF/SACD ISO / PCM→DSD 实验性”；**DoP 出现在 `audio-engine/README.md` 的 Native DSD / DoP / PCM 决策链里** | 采信为“引擎具备 DoP 能力”，但对车机判定不变（不适用） |
| Aureel v1.2.1 ↔ v1.4.1 差异 | 音源模组、10 段 EQ、增量更新均为 **v1.3.0 起**；v1.2.1 只有多源在线、沉浸歌词、取色、自动更新 | 功能拆解以 v1.2.1 为准，v1.3+ 能力只作“风险提示”，不进入判定统计 |

### 1.3 判定口径

| 判定 | 含义 | 处理 |
|---|---|---|
| **保留** | 交互意图与技术路线在车机上成立 | 只做安全区、字号、性能档位、输入方式适配 |
| **改造** | 意图成立，但触发方式、布局、渲染栈或合规边界必须重做 | 保留体验目标，重写实现 |
| **不适用** | 车机没有对应载体，或收益不抵安全/合规/维护成本 | 不进入 M2/M3/M4 |

四类“车机不可用”的固定来源，后文逐条引用：

- **无锁屏 / 无桌面**：桌面歌词、悬浮窗、灵动岛、迷你窗、置顶、托盘、任务栏预览、开机自启、桌面快捷方式一律无载体。
- **固定横屏 2560×1440**：所有“窗口自由缩放 / 拖拽画布 / 多窗口”交互无意义；安全区与方向盘遮挡必须重算。
- **行车安全**：逐字歌词大规模动画、镜头运动、解密开场、长时间遮挡、需要精确点击的小热区，行车态必须降级或禁用。
- **原厂 HAL**：输出固定 3DA 12ch/48k/3DA16 直出（`CON-AUDIO-001`），没有 WASAPI/ASIO 式独占，没有 USB DAC 直通，不允许绕开 `bus10_3da_out` 自建输出链。

---

## 2. TwilightEcho Nova（Apache-2.0）

### 2.1 许可证核查

| 项 | 结论 | 依据 |
|---|---|---|
| LICENSE | **Apache License 2.0** 全文，无 Commons Clause / 非商用 / 附加限制 | S2 |
| GitHub API license | `Apache-2.0` | S1 |
| THIRD-PARTY-NOTICES | 存在（9,729 B），列出 stream-json/stream-chain（BSD-3）、Steinberg VST3 SDK（MIT）、Beat This（MIT）、YAMNet（Apache-2.0）、Signalsmith Stretch/Linear（MIT）、BS2B（MIT）、Rhine 界面音效（MIT）、Playlist Bridge（MIT）、apple-like-waves（MIT）、**Rhine MiSans native faces（小米字体许可，非 MIT）** | S3 |
| 引擎内 LGPL 组件 | `audio-engine/README.md`：vendored FFmpeg `dstdec`（**LGPL-2.1+**，保留归属，未 relicense 为 Apache）；整链解码基于 FFmpeg | S5 |
| 素材 | 代码与文档受 Apache-2.0 覆盖；**MiSans 字体不在 Apache 范围内**；README/截图/演示图属项目版权，可搬但无价值 | S2/S3 |
| 对本项目的结论 | **代码：可搬（Apache-2.0，需保留 LICENSE + NOTICE + 第三方声明）。素材：字体不可搬，其余不建议搬。** 但真正阻碍不是许可证，而是 **Rust + C++ + GPUI + Windows 音频栈与 Kotlin/Compose/Android HAL 完全不通用**；能搬的只有算法与格式经验 | — |

> 风险点：若照搬其解码链，会连带引入 FFmpeg（及其 `dstdec` 的 LGPL-2.1+）——直接撞 `docs/裁决_20261220.md` 的“不引入 ffmpeg-kit（GPLv3）/ GPL / AGPL”红线。**结论：代码层“可搬”不等于“该搬”，本仓判为“只读参考”。**

### 2.2 功能与交互拆解（20 项）

| # | 功能 / 交互（公开描述） | 车机判定 | 理由 |
|---|---|---|---|
| T1 | 封面即配色：从当前封面取最多 3 主色，标题卡/按钮/进度条/网点一起换色，深浅两套分别调校，切歌平滑过渡 | **改造** | 取色算法与“3 色 + 双主题”变量表可直接用；但 2560×1440 下大面积换色需限幅（避免整屏闪烁），行车态改为“仅强调色渐变，背景不整屏跳变” |
| T2 | 海报式排版 + 六边形半调网点 | **改造** | 大标题 + 一行数据的层级对车机合适；半调网点需预生成位图缓存，不能每帧算，否则 GPU 预算不够 |
| T3 | 沉浸歌词：逐行/逐字、原文 + 翻译 + 罗马音分层显示 | **保留** | 与 `借鉴_MELUNE交互拆解_v1.md` 结论一致：单 Canvas 分层渲染，驻车逐字、行车逐行 |
| T4 | 背景随封面流光晕染、可按需开启背景 MV | **不适用** | 背景 MV = 视频解码 + 持续全屏动画；行车态属干扰源，且车机 GPU/功耗不允许长开 |
| T5 | 桌面歌词（横排/竖排）、灵动岛、迷你播放器 | **不适用** | 无桌面、无锁屏、无悬浮窗权限；迷你窗在固定横屏单窗口下没有对应形态 |
| T6 | WASAPI 共享/独占、比特完美判定、独占自动启停 | **不适用** | Windows 音频会话概念；车机输出被 HAL 固定为 3DA 12ch DIRECT，App 无权“独占声卡”，bit-perfect 判据不存在 |
| T7 | 原生 DSD（DSF/DFF/SACD ISO）、DoP、PCM→DSD（实验性） | **不适用** | ① HAL 只吃 48k/3DA16；② DSD 解码依赖 FFmpeg/LGPL；③ 车机曲库以流媒体/普通无损为主，收益极低 |
| T8 | HiFi 控制台：实时展示“音源→处理→输出”链路并判定是否比特完美 | **改造** | **最值得抄的表达**：把链路换成“源 → 12ch 渲染 → 3DA16 打包 → HAL DIRECT”，判定换成 `underruns=0 / 12ch / 48k / DIRECT`；M1c 自检面板直接复用这个信息结构 |
| T9 | 32 段参量 EQ + 实时频谱 + 耳机频响校正 + 等响度 A/B 快照 | **改造** | EQ 段数不跟（原厂 9 段 + 引擎侧 PEQ 已定，见 `CON-AUDIO-002`/`PND-AUDIO-014`）；**A/B 快照对比**与 M4 的 A/B 需求一致，可借交互 |
| T10 | 模块化效果链挂载 VST3 插件 | **不适用** | Android 无 VST3 宿主生态；插件进程 + 授权 + 稳定性不适合车机量产 |
| T11 | AutoEQ / OPRA 目标曲线导入 | **改造** | 目标曲线可作为“调音目标”导入格式参考（CSV/参数化），落进 `tools/tuning-solver`；**不搬其数据文件**，只借字段与流程 |
| T12 | AutoMix：自然/DJ 过渡、人声/贝斯分轨增强包（CPU/GPU） | **不适用** | 分轨需模型权重 + 算力（车机无 NPU 余量）；DJ 对拍属驻车娱乐且版权/体验风险高；无缝与交叉淡化本仓已由 Media3 承担 |
| T13 | 余晖模式：关闭界面后释放渲染资源，音频引擎继续播放 | **改造** | 车机对应“息屏/切后台保播放 + UI 资源释放”，对热管理有实际价值；实现落点是 Media3 服务 + Compose 资源回收，不搬其子进程架构 |
| T14 | 多文件夹实时监听、六种浏览、Focus 组合查询、CUE 整轨分曲、SACD ISO 入库 | **改造** | 多文件夹 + 组合查询对车机（USB/本地/网络盘）价值高，但 Android 侧要换成 MediaStore/SAF 并控制监听功耗；**CUE 分曲是纯逻辑，建议单独立项**；SACD ISO 不做 |
| T15 | 网络源 WebDAV / SMB / SFTP / FTP，NAS 串流不落地 | **改造** | 驻车/充电场景有用；行车态限制浏览深度；SMB/SFTP 需自研或用 Apache/MIT 库，注意与三音源统一队列的冲突 |
| T16 | 网络电台 + RSS 播客 | **改造** | 可选支线；优先级低于本地 + 三音源；需要弱网 2 s 回退语义（对齐 M2） |
| T17 | 内置网易云插件（每日推荐/漫游/云盘/排行）+ 扩展中心（第三方音源/主题/界面插件） | **不适用** | 合规红线（第三方私有接口 + 账号态）+ 插件市场运维；与 MELUNE 结论一致：不做插件热更新 |
| T18 | Ctrl+K 命令面板、全局快捷键、局域网远程控制 | **改造** | 车机无键盘：命令面板改为“方向盘/语音/长按唤出”的统一检索入口；局域网遥控不做（安全面） |
| T19 | 听歌统计仪表盘、个人数据备份与迁移（路径映射） | **改造** | 统计可做（轻量）；备份迁移的“旧路径→新目录映射”对换 U 盘场景很实用 |
| T20 | 变速、A-B 循环、睡眠定时、播放书签 | **改造** | 睡眠定时（驻车休息）保留；变速行车禁用；A-B 循环仅驻车 |

**统计：保留 1 · 改造 12 · 不适用 7（共 20 项）。**

### 2.3 不可搬清单（TwilightEcho）

| 不可搬 | 原因 |
|---|---|
| GPUI / Rust 界面层（`crates/twilight-app`、`twilight-pages`、`twilight-windows`、`twilight-gpu-fx`） | 技术栈不通用；GPUI 仅 Windows x64 |
| C++20 引擎与全部后端（WASAPI / ASIO / CoreAudio / ALSA） | Android 无这些后端；车机输出由 HAL 固定 |
| FFmpeg 解码链与 vendored `dstdec`（LGPL-2.1+） | 撞本仓“不引入 ffmpeg-kit / GPL / AGPL”红线；LGPL 亦需动态链接与可替换性设计，量产不划算 |
| VST3 宿主与扫描器（Steinberg SDK，MIT 但仅 Windows 助手） | 平台不可用 + 插件生态不可控 |
| 插件宿主 / `twilight-plugin-host.exe` / QuickJS 运行时 / 插件市场 | 独立进程沙箱是桌面模型；车机不做插件 |
| AutoMix 分轨模型与权重（Beat This / YAMNet 派生资产） | 体积 + 算力 + 分发许可链（虽有 asset lock，但无收益） |
| MiSans 字体（Rhine native faces） | 小米字体单独许可，**不在 Apache-2.0 内**，不可随仓再分发 |
| README / banner / 截图 / 演示图 | 属项目版权，搬入无收益且增加 NOTICE 负担 |
| Wallpaper Engine 桥接、独立 Rust 服务端（`twilight-server`）、局域网遥控页面 | 依赖桌面/壁纸宿主或另立服务端，车机无载体 |

### 2.4 可落地的三件事

1. **T8 链路自检面板**（M1c/M3）：照它的“源→处理→输出”三段式，写我们自己的判定（12ch / 48k / DIRECT / underruns）。这是给 QA 与实车验收看的，不是给用户看的炫技。
2. **T9 的 A/B 快照**（M4）：调音前后对比的交互与“等响度补偿”提示。
3. **T3/T14 的歌词分层与 CUE 分曲**（M3）：歌词分层已验证；CUE 分曲随 T14 一并改造，但它是纯逻辑，可先行单独验证。

---

## 3. Aureel v1.2.1 + 上游 RhineLabUI（MIT）

### 3.1 许可证核查

| 项 | 结论 | 依据 |
|---|---|---|
| Aureel LICENSE | **MIT**，双版权行：`Copyright (c) 2026 LBEILC (Original project: RhineLabUI / walnut-archive)` + `Copyright (c) 2026 Ches051 (Aureel modifications & desktop distribution)`，无附加限制 | S8 |
| GitHub API license | `MIT` | S7 |
| 上游 RhineLabUI LICENSE | **MIT**（`Copyright (c) 2026 LBEILC`） | S10 |
| RhineLabUI 授权范围（README 明文） | 明确授权：程序代码、建模脚本、技术文档、**Blender 源工程、GLB 模型**、原创配乐与音效、图像/动图；**允许商用/闭源/再分发**，仅需保留版权声明与 MIT 全文 | S10 |
| RhineLabUI 明确排除 | ①《明日方舟》及莱茵生命相关名称、标志、设定、原 PV、原作视觉设计、原片音频采样及其衍生片段；② MiSans、Novecento、Rolling Number 等第三方字体/素材 | S10 |
| Aureel 自述排除 | 原项目参考作品《明日方舟》相关权利不在 MIT 内；MiSans、Rolling Number、Three.js、Electron 各循原许可 | S8 |
| 在线音源 | v1.2.1 README 仅称“多源在线搜歌/扫码登录/歌单同步”；**v1.3.0 起**才明确“音源模组 `.aureel-mod.zip` + 知情同意门控 + 免责声明”。免责声明写明“仅限个人技术学习，严禁商业盈利/会员破解” | S9 |
| 对本项目的结论 | **代码：可搬（MIT，保留双版权声明）。素材：自建 GLB 模型/Blender 工程/原创配乐可搬（保留声明）；Arknights 相关视觉与音频、MiSans/Novecento/Rolling Number 字体不可搬。** 但 WebGL/Three.js/Electron 栈与 Compose 不通用，实际只搬算法与交互 | — |

> **注意**：Aureel 的“音源模组 + 免责声明”是**风险转移而非风险消除**——它把第三方平台接口的合规责任推给用户，但分发方仍可能被追责。本仓已有裁决：三音源统一走合法 Provider，不做用户导入模组。

### 3.2 功能与交互拆解（16 项）

| # | 功能 / 交互（公开描述） | 车机判定 | 理由 |
|---|---|---|---|
| A1 | 三维透明档案盒/磁带阵列：Three.js 实时折射、景深、惯性浏览 | **改造** | 目标是“实体感 + 深度层次”；Compose 无 Three.js，需换 RenderEffect/自绘 GLES 或降级为 2.5D 层叠；**行车态必须静态化**，仅驻车开动效 |
| A2 | 白底开场 + 逐字输入 + 圆环/Logo 绘制 + 身份验证解密序列 | **不适用** | 车机要求点火即用（M3 转场 ≤350 ms）；数秒开场动画 = 不可用 + 行车干扰。可保留“400 ms 极简启动过渡”，不搬解密叙事 |
| A3 | 封面四象限实时光学配色：32×32 色相聚类 + 四象限空间采样，背景与歌词字色可独立启用“跟随封面” | **保留** | **本次最高性价比项**：纯算法、每切歌一次、毫秒级；直接决定大屏氛围。落点：`ColorScheme` 生成 + DataStore 记住用户开关 |
| A4 | 双层歌词：原文 + 译文分层、逐字同步、多套舞台动效 | **保留** | 与 T3、MELUNE 结论合流：单 Canvas 两层排版，行级/字级时间轴共用一份 LRC/TTML 解析 |
| A5 | 沉浸歌词舞台（多套动效舞台、拍点环、声波） | **改造** | 驻车可用；行车降级为“静态渐变 + 当前行高亮”；声波/拍点环需 FFT tap，注意与引擎 `LoudnessMeter` 的算力竞争 |
| A6 | 桌面悬浮歌词（置顶、穿透、光标显隐感知） | **不适用** | 无桌面/无悬浮窗/无鼠标；Win32 光标检测在 Android 无对应 |
| A7 | Lyrics Studio 歌词工坊（可视化编辑） | **改造** | 可作 M4 调音工作台的“歌词微调”tab（仅驻车）；但优先级低于 12 通道条，建议 M4 之后再看 |
| A8 | 多源在线音乐：主流平台检索、扫码登录态持久、歌单同步 | **不适用** | 合规红线；且车机账号态与风控（QQ 104009）已有实测坑（`MEA-20261220-03`） |
| A9 | 音源模组宿主（`.aureel-mod.zip` 热插拔、订阅清单、SHA-256 校验、同意门控） | **不适用** | 与“不做插件/不做在线音源”裁决冲突；仅“SHA-256 + 明示授权 + 一键停用”的**产品态度**值得记录 |
| A10 | 10 段声学 EQ + 大师预设 + 智能响度平衡 + 双卡座交叉淡化（v1.3.0） | **改造** | **不新增第二套 UI 侧 DSP**（MELUNE 结论）；EQ 参数模型可对齐引擎 `TuningPreset`；交叉淡化归 Media3/引擎，不在 UI 层重复实现 |
| A11 | Local Vinyl Vault：本地文件夹/无损导入、拖拽排序、路径迁移一键重定位 | **改造** | 曲库导入 + 换 U 盘后的路径重映射实用；拖拽改为触控长按拖动 |
| A12 | 双卡座交叉淡入淡出（无缝切歌） | **保留** | 与 M2 的 gapless/淡变合流，只保留“行为定义”，不搬其 WebAudio 实现 |
| A13 | Electron 托盘/无边框自绘标题栏/最小化驻留/WPF 安装器/GitHub 自动更新 | **不适用** | 车机无托盘、无窗口装饰、无自更新（OTA 归车厂） |
| A14 | 画质四档 + “减少动态效果”开关 + 独立音量（RhineLabUI 设置） | **保留** | 正好对应车机“性能档位 + 行车降级”的产品开关，建议 M3 直接落成三档（性能/标准/驻车） |
| A15 | 键鼠/滚轮/拖拽/快捷键操作模型（`←/→`、`Enter`、`/`、`Esc`） | **不适用** | 车机为触控 + 方向盘；键盘语义需重映射为触控热区与长按 |
| A16 | 三轨配乐 + 玻璃/电子交互音效 | **改造** | 车机提示音必须与系统提示音、导航播报抢占策略统一；只保留“极短、可关、低音量”的交互音 |

**统计：保留 4 · 改造 6 · 不适用 6（共 16 项）。**

### 3.3 不可搬清单（Aureel + RhineLabUI）

| 不可搬 | 原因 |
|---|---|
| Electron 主进程 / WPF 安装器 / 自动更新引擎（含增量补丁器） | 桌面分发链路，车机无载体 |
| 在线音源模组、扫码登录态、歌单同步、`.aureel-mod.zip` 宿主 | 合规红线 + 账号风控实测坑 |
| 《明日方舟》相关名称/标志/设定/视觉设计/原片音频采样 | 权利人不授权，MIT 明确排除 |
| MiSans / Novecento / Rolling Number 字体 | 第三方字体各自许可，不可随仓再分发；车机字体另需授权评估 |
| Three.js 场景代码、GLSL 玻璃/折射着色器 | WebGL 与 Compose/GLES 不通用，搬了要重写 |
| RhineLabUI 的 GLB 模型 | **技术上可搬（MIT 明确授权）**，但含 Arknights 元素的呈现需逐件甄别；建议不搬，自建更省心 |
| README 截图、演示图、`docs/aureel/*.png` | 素材本身无必要，且增加 NOTICE 负担 |
| 桌面歌词的 Win32 穿透/光标检测实现 | 平台无对应 API |
| Lyrics Studio 的完整编辑器实现（若后续引入） | 重交互 + 键盘依赖，与行车/触控模型不符 |

### 3.4 可落地的三件事

1. **A3 封面四象限 HSV 取色**（M3，优先）：一次切歌算一次，输出“背景主色 / 强调色 / 歌词字色”三组 token，带深浅两套校验。
2. **A14 三档画质 + 减少动态**（M3）：直接映射成车机“性能 / 标准 / 驻车”开关，成为行车降级的统一闸门。
3. **A4 双层歌词**（M3）：与 T3 合并为一个组件，避免两套歌词实现。

---

## 4. SideBStudio v2.0.8 + SideB-SDK（AGPL-3.0-only）

### 4.1 许可证核查

| 项 | 结论 | 依据 |
|---|---|---|
| LICENSE | **GNU AGPL v3.0** 全文（34,523 B） | S12 |
| README / Cargo.toml | README“原创代码采用 GNU AGPL v3.0 only”；`[workspace.package] license = "AGPL-3.0-only"` | S12 |
| GitHub API license | `AGPL-3.0` | S12 |
| 上游/依赖 | `slint = 1.19.1`（Slint 自身为 GPLv3 / 商业 / Royalty-free 三轨）、**vendored `i-slint-renderer-skia` 1.19.1**（`vendor/` 目录 + `[patch.crates-io]`）、`rodio`、`lofty`、`notify` | S12 |
| SideB-SDK | 独立仓库同为 **AGPL-3.0-only**（README 明文“原创代码采用 GNU AGPL v3.0 only”） | S13 |
| 第三方素材 | README/SDK 均声明“第三方组件、素材及索引指向的外部项目保留各自许可” | S12/S13 |
| 对本项目的结论 | **代码：不可搬。** AGPL-3.0 的传染性覆盖“修改 + 网络交互”场景，任何并入本仓（Kotlin 主体 + 未来可能的分发/云服务）都会要求整体以 AGPL 开源；本仓裁决明确排除 AGPL。**素材：不可搬**（第三方保留各自许可，且演示曲库/封面无授权凭据）。**只能借鉴思路。** | — |

> 说明：Slint 与 Skia 的**上游**许可（Skia 为 BSD-3）本身不与本仓冲突，但 SideB 的**组合与修改**以 AGPL-3.0-only 发布；想复用其渲染优化只能回到上游自行实现，不能从 SideB 取代码。

### 4.2 功能与交互拆解（16 项）

| # | 功能 / 交互（公开描述） | 车机判定 | 理由 |
|---|---|---|---|
| S1 | Skia GPU 动态背景 + 玻璃着色器（局部折射、边缘高光）+ 120 FPS 上限 | **改造** | “玻璃层次 + 背景随封面流动”可保留；实现换 Compose/RenderEffect 或自绘 GLES，并按车机 GPU 分档（驻车 60、行车 30/静态） |
| S2 | 双语歌词：工作线程排版、字形遮罩缓存、GPU 移动行、逐字高亮只更新变化区域 | **保留** | **方案级最值得抄**：把“排版/栅格化”移出主线程 + 只重绘变化区域，直接对应车机 2560×1440 的帧预算 |
| S3 | 点封面从资料库展开为沉浸播放页（原位过渡、收起还原） | **改造** | 展开/收起动效可保留（≤350 ms），热区改为整卡触控；无 hover 态 |
| S4 | 表达式搜索（`ext:flac & plays>=3`）+ 保存为智能播放列表 | **保留** | 纯查询语法，落 Room/SQL 即可；车机大曲库（U 盘）非常需要 |
| S5 | 多文件夹曲库（含只读目录、已挂载网络盘）、移集合不删文件 | **改造** | 语义保留；Android 侧换 MediaStore/SAF，注意“移除不删盘”必须显式二次确认 |
| S6 | 插件系统 API 2（十类 kind：decoder/lyrics/js-provider/effects/js-ui…）+ 插件市场 + 热重载 | **不适用** | AGPL + 脚本运行时（Boa）+ 市场运维 + 车机安全面；与既定裁决冲突 |
| S7 | 插件安全模型：默认无网、按插件+精确域名授权、SHA-256 清单、Ed25519 签名、脚本 ≤128 KiB、输出 ≤8 KiB、单次 HTTPS GET / 1 MiB | **改造** | **只借安全设计**：若未来必须接外部歌词/音源，按“默认无网 + 域名白名单 + 摘要校验 + 输入输出上限”设计，且由宿主代发请求 |
| S8 | 迷你播放器（置顶/原译切换）、托盘、全局快捷键、任务栏预览 | **不适用** | 无窗口系统 |
| S9 | 沉浸页控件 hover 显示、移开淡出 | **改造** | 触控没有 hover：改为“3 s 无操作淡出，点任意处唤回”，并把音量/队列控件固定在安全区 |
| S10 | gapless / 交叉淡化 / 带限重采样 / EQ 抬升削波修复 | **保留** | 全是可复用的 DSP 结论：44.1k 源 → 48k 必须带限；EQ 抬升必须给限幅余量（对应本仓 `CurveGuard`） |
| S11 | 播放队列展开/收起，收起回到当前歌词 | **保留** | 横屏右栏可直接用“队列 ⇄ 歌词”切换，比双栏常驻更省空间 |
| S12 | 歌词缓存管理与手动换歌词、未匹配 6 小时退避 | **改造** | 缓存与退避语义保留；车机弱网下退避建议延长并支持手动重试 |
| S13 | NCM 解码插件 + FFmpeg 转码（需系统 ffmpeg/ffprobe） | **不适用** | NCM 属平台加密格式（合规风险）；FFmpeg 撞红线 |
| S14 | VST3 效果器宿主（x64 单文件，512 帧立体声 f32，超时旁路） | **不适用** | Windows 专属 + 插件生态不可控 |
| S15 | 2560×1440 性能基线：120.0 FPS / CPU 0.84% / GPU 0.43% / 私有工作集 56.6 MiB | **保留** | 作为 M3 的 KPI 参照（注意其渲染栈为 Skia 直绘，Compose 需打折，建议目标 60 FPS / ≤150 MiB） |
| S16 | 逐字高亮只更新变化区域、可见行复用 GPU 纹理 | **改造** | 思路保留；Compose 侧落点是 `drawWithCache` + 局部 `invalidate`，不是照搬纹理复用 |

**统计：保留 5 · 改造 7 · 不适用 4（共 16 项）。**

> 版本提示：**封面墙**（拖动浏览/滚轮缩放/单击播放）与 **2.0.9+ 原生界面插件**不在 v2.0.8 锚点内，本文不计入判定；若未来评估封面墙，按“改造（触控 + 大曲库性能）”处理。

### 4.3 不可搬清单（SideBStudio + SDK）

| 不可搬 | 原因 |
|---|---|
| 全部 Rust / Slint 源码（`src/**`、`engine/**`） | AGPL-3.0-only，传染本仓 |
| `vendor/i-slint-renderer-skia` 及其补丁 | 同上；若要 Skia 应直接用上游 BSD-3 版本 |
| 插件运行时（Boa）、插件市场索引、`.sbp` 打包器 `sdk/pack.py`、`*.d.ts`、示例插件 | AGPL；且插件体系本仓不做 |
| NCM 解码插件、FFmpeg 转码集成 | 合规 + 红线 |
| VST3 宿主与 LADSPA 式效果链 | 平台不可用 |
| 安装器/便携包/托盘/迷你窗/全局快捷键实现 | 桌面载体 |
| 演示曲库 “After Hours” 封面与截图、`docs/media/**` | 第三方素材，无授权凭据 |
| 性能测试工具 `tools/showcase`（若需性能基线） | AGPL；自行编写压测脚本 |

### 4.4 可落地的三件事

1. **S2 + S16 歌词渲染方案**（M3）：排版/字形栅格化下沉到工作线程，逐字只重绘变化区域 —— 这是 2560×1440 能否稳 60 FPS 的关键。
2. **S4 表达式搜索**（M2/M3）：`ext:`、`plays>=`、`!has:lyrics` 这类语法直接映射 SQL，是车机大曲库的检索解。
3. **S7 安全设计模板**（仅存档）：若未来确需外部歌词源，按“默认无网 + 域名白名单 + 摘要校验 + 上限”设计。

---

## 5. Salam Player（GPL-3.0）

### 5.1 许可证核查

| 项 | 结论 | 依据 |
|---|---|---|
| LICENSE | **GNU GPL v3.0** 全文（35,149 B，无附加限制条款） | S14 |
| README / 页面 | 页脚标注 `GPL-3.0` | S14/S15 |
| GitHub API license | `GPL-3.0` | S14 |
| 仓库内容 | 根目录仅 `LICENSE` / `README.md` / `SuperDeep/`（文档 + 代码节选）/ `image` / `screenshots` / `video`；**没有 Gradle 工程、没有 App 源码** | S14 |
| 发行资产 | 仅 `SalamPlayer1.0.2.APK`、`SalamPlayer-1.0.1-GIT.APK`、`SalamPlayer-1.0-GIT.APK`；release notes 正文极简 | S14 |
| 对本项目的结论 | **代码：不可搬。** ① GPL-3.0 强 copyleft；② 更根本的是**仓库没有完整 App 源码**，GPL 复用的前提（拿到对应源码）不成立，需向上游索取。**素材：不可搬**（截图/视频/演示资产无授权凭据）。**只借架构与交互。** | — |
| 观察项 | GPL-3.0 要求随二进制分发提供对应源码；公开仓库只有节选，源码是否另行提供无法从公开信息确认 | 记录，不追究（非本仓义务） |

### 5.2 功能与交互拆解（14 项）

| # | 功能 / 交互（公开描述） | 车机判定 | 理由 |
|---|---|---|---|
| L1 | SuperDeep 沉浸歌词：立体空间 ⇄ 平面海报、城区/空间幕布/平面三种场景 + 智能转场（主歌平面、副歌立体、白块过渡） | **改造** | 创意可借：**“段落驱动的场景切换”**比逐帧动画更省算力。车机必须砍掉镜头运动与白块闪烁（行车禁用），驻车可开“城区/幕布” |
| L2 | SDF 字形距离场 + 图集（R8 2048×4096）+ 按需上传 | **保留** | 大字号 + 多语言歌词的必由之路；与 SideB 的字形遮罩缓存同源，建议合并为一套 |
| L3 | `TextureView` 承载 + 独立 GL 线程 + 垂直同步出帧 + 与 HWUI 合成 | **改造** | 思路可留（独立渲染线程）；Compose 侧优先 `AndroidExternalSurface`/`GLSurfaceView` 包装，避免 TextureView 额外拷贝 |
| L4 | 播放时钟同步（以播放位置为准，而非动画时钟） | **保留** | 与 MELUNE 结论一致；这也是歌词不漂移的唯一正确做法 |
| L5 | 自研 AudioTrack “Salam API”（全链路同步低延迟） | **不适用** | 与 3DA 12ch HAL 直出路线冲突；绕开 HAL 会丢掉原厂路由与 25 喇叭映射 |
| L6 | 独立 DSP 链：IIR（HP/LS/中频/HS）+ 动态低搁架 + peaking cut + 末端限幅 + soft clip | **不适用** | 本仓 DSP 已在 `:engine`（Biquad/ChannelProcessor/CurveGuard/LoudnessMeter）成型，且必须跑在 12ch 母线上；不引入第二套 2ch 处理链 |
| L7 | USB 独占 + 外挂 DSP 芯片探测（USB 描述符读取 vendor/product/serial） | **不适用** | 车机无 USB DAC 直通；USB 口留给媒体盘 |
| L8 | 沉浸封面、逐字歌词、实时播放列表（播放页三件套） | **保留** | 层级简单直接，适合车机首屏；实时队列与 S11 合并 |
| L9 | 在线音乐 / 歌单 / 艺人 / DJ 歌单 | **不适用** | 在线音源红线；DJ 歌单无对应数据源 |
| L10 | 洛雪音源导入框架（用户口述） | **不适用（且未核实）** | 公开仓库无任何记载（见 §1.2）；即便成立也属第三方音源导入，红线 |
| L11 | 外挂字幕/歌词文件的使用（issue #1「字幕该如何使用？」） | **改造** | 对应“外部 LRC/TTML/ASS 歌词文件解析”，可并入 T3/A4 的解析器，不支持 ASS 特效渲染 |
| L12 | 帧率与功耗策略（按场景控帧、静止降帧） | **保留** | 直接对应车机热管理；建议写成 M3 的“帧预算表” |
| L13 | 异常与降级（Surface/EGL 生命周期、渲染失败回退） | **保留** | 车机必须能在 GL 上下文丢失后回退到静态封面，不能黑屏 |
| L14 | “新功能窗口”内嵌预览组件（DemoView） | **不适用** | 车机没有“实验室/新功能预览”入口，且增加包体与风险 |

**统计：保留 5 · 改造 3 · 不适用 6（共 14 项）。**

### 5.3 不可搬清单（Salam Player）

| 不可搬 | 原因 |
|---|---|
| 全部 Kotlin / C++ / Rust 源码及 SuperDeep 代码节选 | GPL-3.0；且仓库未提供完整 App 源码 |
| APK 本体与反编译产物 | 任务边界（不下载 APK）+ 许可 + 合规 |
| `Salam API` AudioTrack 低延迟链路、USB DSP 探测、IIR/限幅 DSP 链 | 与 HAL 12ch 路线冲突；且 GPL |
| SuperDeep 渲染内核（场景编排/镜头/投影/SDF 生成） | GPL；思路可借、代码不可取 |
| 洛雪音源与任何第三方音源、DJ 歌单数据 | 合规红线 |
| `screenshots/`、`video/`、`image/` 素材 | 无授权凭据 |

### 5.4 可落地的三件事

1. **L1 的“段落驱动场景”**（M3 驻车模式）：按 LRC 段落标签切换布局，避免持续动画。
2. **L2 SDF 字形图集**（M3）：与 SideB S2 合并成一套歌词渲染底座。
3. **L12/L13 帧预算与 GL 降级**（M3 验收项）：写进 `docs/roadmap.md` M3 的验收标准。

---

## 6. 汇总

### 6.1 四项目判定矩阵（合计 66 项）

| 项目 | 保留 | 改造 | 不适用 | 合计 | 一句话 |
|---|---:|---:|---:|---:|---|
| TwilightEcho Nova | 1 | 12 | 7 | 20 | 调音与链路的“表达方式”值得抄，音频实现全不可用 |
| Aureel + RhineLabUI | 4 | 6 | 6 | 16 | 取色与双层歌词可直接落，3D 与在线音源是坑 |
| SideBStudio + SDK | 5 | 7 | 4 | 16 | 歌词渲染方案与检索语法最实用，代码一行不能碰 |
| Salam Player | 5 | 3 | 6 | 14 | 渲染分层与降级策略可借，DSP 路线与 HAL 冲突 |
| **合计** | **15** | **28** | **23** | **66** | “能搬的都很小，不能搬的都很重” |

### 6.2 合并不可搬清单（跨项目）

| 类别 | 具体项 | 原因 |
|---|---|---|
| **强 copyleft 代码** | SideBStudio 全部、SideB-SDK 全部、Salam Player 全部 | AGPL-3.0-only / GPL-3.0，传染本仓 |
| **音频后端与解码** | WASAPI/ASIO/CoreAudio/ALSA 后端、FFmpeg + `dstdec`、NCM 解码、FFmpeg 转码 | 平台不可用 + 撞“不引入 ffmpeg-kit / GPL / AGPL”红线 |
| **插件/脚本宿主** | TwilightEcho 插件宿主与 QuickJS、SideB Boa + 市场、VST3 宿主、`.aureel-mod.zip` 宿主 | 平台、安全、运维、合规四重不适合 |
| **在线音源** | 网易云内置插件、多平台扫码登录、洛雪音源、DJ 歌单 | 合规红线 + 账号风控实测坑 |
| **桌面载体** | 桌面/悬浮歌词、灵动岛、迷你窗/置顶、托盘、任务栏预览、无边框标题栏、Electron 壳、WPF 安装器、自更新 | 无锁屏、无桌面、固定横屏单窗口 |
| **平台专有能力** | 原生 DSD / DoP / SACD ISO / 独占输出、USB DAC 直通、Win32 光标检测 | 原厂 HAL 固定 3DA 12ch/48k |
| **字体** | MiSans（小米）、Novecento、Rolling Number | 第三方字体单独许可，不可随仓再分发 |
| **IP 素材** | 《明日方舟》/莱茵生命名称、标志、设定、原 PV、原片音频采样 | 权利人未授权，MIT 明确排除 |
| **演示资产** | 各项目 README 截图、banner、演示曲库封面、GIF/视频 | 无授权凭据且无必要 |
| **模型权重** | AutoMix 分轨增强包（Beat This / YAMNet 派生） | 体积 + 算力 + 许可链 |

### 6.3 许可证处置（若未来确需引用）

| 项目 | 若引用代码需做什么 | 本仓当前决定 |
|---|---|---|
| TwilightEcho（Apache-2.0） | 保留 `LICENSE`、`NOTICE`、第三方声明；标注修改；LGPL 组件需动态链接 + 可替换 | 不引用，仅参考 |
| Aureel / RhineLabUI（MIT） | 保留双版权行 + MIT 全文；模型/配乐同样署名 | 不引用，仅参考（取色算法自行实现） |
| SideBStudio / SDK（AGPL-3.0-only） | 整体开源 + 网络交互暴露源码 | 明确排除 |
| Salam Player（GPL-3.0） | 整体开源 + 提供完整对应源码（当前仓库未提供） | 明确排除 |

---

## 7. 排期建议（只给准入条件，不改路线图）

### 7.1 进 M2（播放核心与统一音源）

| 项 | 来源 | 准入条件 |
|---|---|---|
| gapless / 交叉淡化语义 | A12 + S10 | 不新增 UI 侧音频处理；44.1k 源必须带限重采样到 48k |
| 表达式检索与智能播放列表 | S4 | 语法固定在 M2 文档，Room 查询可用；不引入插件 |
| 多文件夹曲库与“移除不删盘” | S5 + T14 | SAF/MediaStore 权限模型先落；二次确认文案定稿 |
| 网络盘（可选支线） | T15 | 仅驻车/充电可用；失败 2 s 回退语义与三音源一致 |

### 7.2 进 M3（新 UI 壳与歌词）

| 项 | 来源 | 准入条件 |
|---|---|---|
| 封面四象限 HSV 取色 | A3 | 切歌一次计算；深浅两套 token 校验；行车只渐变强调色 |
| 双层歌词 + 单 Canvas | T3/A4/S2/S16 | 在既有 `LyricsStage`（已行级高亮）上扩成原文/译文两层；驻车逐字、行车逐行；排版与字形栅格化在工作线程 |
| SDF 字形图集 | L2 | 图集上限与回收策略确定（参考 R8 2048×4096，按车机显存下调） |
| 三档画质 + 减少动态 | A14 | 复用 `DriveMode` 作为唯一降级闸门，不新增第二个开关 |
| 链路自检面板 | T8 | 判据为 12ch/48k/DIRECT/underruns=0，不是 bit-perfect |
| 触控淡出与安全区 | S9 + T5 | 3 s 无操作淡出；热区 ≥ 48 dp；方向盘遮挡区不放控件 |
| 帧预算与 GL 降级 | L12/L13 | GL 上下文丢失回退静态封面，不黑屏 |

### 7.3 进 M4（调音工作台）

| 项 | 来源 | 准入条件 |
|---|---|---|
| A/B 快照与等响度提示 | T9 | 复用引擎 `LoudnessMeter`，不新建测量链 |
| 目标曲线导入（AutoEQ/OPRA 格式） | T11 | 只借字段与流程，不搬数据；进 `tools/tuning-solver` 输入契约 |
| 12 通道条 + 预设 | A10 的反面教材 | **不新增第二套 UI 侧 EQ**；UI 只改 `TuningPreset` |

### 7.4 明确不做（写死）

在线音源模组、洛雪导入、插件系统与市场、VST3、DSD/DoP/SACD、USB DAC 直通、桌面/悬浮歌词、托盘与自更新、Arknights 素材、MiSans 字体。

---

## 8. 维护与同步

### 8.1 版本漂移监控

| 项目 | 本文锚点 | 已知最新 | 触发重评条件 |
|---|---|---|---|
| TwilightEcho | main @ 2026-12-20 | 同 | 出现 Android 端或 DSD→PCM 许可变更 |
| Aureel | v1.2.1（2026-12-07） | v1.4.1（2026-12-16） | 音源模组架构变更、许可证变更 |
| RhineLabUI | main @ 2026-12-20 | 同 | 素材授权条款变更（尤其 GLB） |
| SideBStudio | v2.0.8（2026-12-18） | v2.2.0 | 许可证变更（若转 MIT/Apache 立刻重评） |
| SideB-SDK | main @ 2026-12-20 | 同 | 同上 |
| Salam Player | v1.0.2（2026-09-07） | 同 | 公开完整源码 / 许可证变更 |

> 季度复核一次即可；**只要许可证仍是 AGPL/GPL，其余变化都不影响“不可搬”的结论。**

### 8.2 与 `db/` 的同步约定

- 本文属 `docs/` 层拆解，不新增 `db/` 条目，`db/index.json` 的 75 条记录（verified 40 / unverified 4 / not_tested 13 / todo 18）保持不变。
- 若后续把某条落成可复用结论（例：封面取色参数、歌词帧预算、检索语法），由对应线新增 `db/` 条目并同步 `db/index.json`；**历史结论不删不改**。
- 本文与 `PND-AUDIO-004/005/014` 无依赖关系；不因其结论调整待办优先级。

### 8.3 复核清单（下次抓取时逐项打勾）

- [ ] 六个仓库的 `LICENSE` 与 GitHub API `license` 是否仍一致
- [ ] 是否新增 `THIRD-PARTY-NOTICES` / `NOTICE` / 素材授权说明
- [ ] SideB / Salam 许可证是否变更（唯一可能翻盘的条件）
- [ ] RhineLabUI 的 GLB 授权段是否被改写
- [ ] Aureel 是否把在线音源从“可选模组”变成“内置”
- [ ] Salam 是否公开完整 App 源码
