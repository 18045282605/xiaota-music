# 外部开源资源库（db/resources/）

> **用途**：给 AI / 开发者快速查「去哪里看、能借鉴什么、能抄到什么程度」。
> **机器可读目录**：`db/resources/catalog.json`（AI 优先读这个）
> **入口位置**：`db/resources/`，在 `db/README.md` 与根 `README.md` 均有入口；独立的 `catalog.json` 作为外部资源机器索引（不挤占 PND/CON 编号）。
> **核对日期**：2026-12-20。许可与功能以各仓库的 `LICENSE` / `README` 为准，复制代码前再确认一次当前版本。

## AI 读取协议

1. 读 `db/resources/catalog.json`，按 `priority`、`use_for`、`copy_policy` 筛选。
2. `copy_policy` 只有两档：
   - `direct_reuse_with_notice`：可直接复用代码/实现，**必须**在 `THIRD_PARTY_NOTICES` 保留原作者版权声明和许可全文。
   - `study_only`：**只读不抄代码**，只吸收架构、交互、算法思路，由我们自己重新实现。
3. 不把账号 Cookie、token、Client ID、Client Secret 写进仓库或日志；音源接口受各平台条款与版权约束。
4. 不修改云屿音乐旧工程（冻结、只作回退）；新代码落 AURORA-06 / `xiaota-music`。

## 许可红线（先看这一行）

| 许可 | 涉及资源 | 在本项目中的用法 |
|---|---|---|
| **MIT** | QsMusic | 可直接复用；保留版权与 MIT 许可文本 |
| **Apache-2.0** | QsmCore | 可直接复用；保留 LICENSE、NOTICE，并保留其沿用的 QsMusic MIT 声明 |
| **GPL-3.0** | Salamander-Music- / SuperDeep | **只学设计，不拷代码** |
| **AGPL-3.0** | Olbyine、AM++ | **只学设计，不拷代码**；AGPL 还有网络分发传染性，车机端更不能混入 |

## 核心资源（用户提供 + 必要延伸）

| ID | 资源 | 链接 | 许可 | 可复用级别 | 我们主要拿什么 |
|---|---|---|---|---|---|
| RES-001 | Salamander Music（蝾螈播放器） | https://github.com/HuberHaYu/Salamander-Music- | GPL-3.0 | `study_only` | SuperDeep 3D 沉浸歌词的整体形态与分层；仅作设计参考 |
| RES-002 | SuperDeep 底层渲染流程 | https://github.com/HuberHaYu/Salamander-Music-/blob/main/SuperDeep/PIPELINE.md | GPL-3.0（随仓库） | `study_only` | TextureView + 独立 GL 线程 + Rust 内核、SDF 字形图集、60/30fps 门控、播放时钟同步 |
| RES-003 | QsMusic | https://github.com/Qiersee/QsMusic | **MIT** | `direct_reuse_with_notice` | **P0**：网易/QQ/酷狗/汽水等音源协议、跨平台队列、歌词、均衡器/响度均衡、液态玻璃 UI |
| RES-004 | QsMusic 官网（APK / 更新日志） | https://qsmusic.qiersee.com | 代码 MIT；APK/截图/封面归各自权利人 | 仅作版本核对 | 下载与核对最新版本（当前 0.1.4.b14，2026-12-19）；不把第三方封面/截图纳入 MIT |
| RES-005 | Olbyine 1.5.0 | https://github.com/Huliang2597/olbyine-music/releases/tag/v1.5.0 | AGPL-3.0 | `study_only` | 全屏封面无缝展开、LyricKt 逐字扫光/对唱、MV 歌词 18 样式、锁屏/小组件、设置归类；USB DAC 独占不在我们范围 |
| RES-006 | AM++ | https://github.com/Zennmn/AM-plus-plus | AGPL-3.0 | `study_only` | 液态玻璃底栏（折射/收缩回弹）、双向模糊歌词、Ruby 注音、LLM 翻译、AutoMix、平板双栏、插件系统 |
| RES-007 | AM++ 免 Root 嵌入版 | https://github.com/Zennmn/AM-plus-plus/releases/tag/embedded | AGPL-3.0 | `study_only` | 只看 npatch 嵌入形态；它是 Apple Music 的增强模块，不是独立播放器，不能直接套车机 |
| RES-008 | QsmCore（调研延伸，源自 QsMusic README） | https://github.com/Qiersee/QsmCore | **Apache-2.0**（沿用 QsMusic 部分保留 MIT 声明） | `direct_reuse_with_notice` | **P0**：`MusicProvider` / `DescribedMusicProvider`、能力声明、`MediaId`、错误枚举、取消与生命周期；适合做 AURORA-06 `:core` 多源抽象 |

## 重点拆解

### QsMusic（MIT，能直接用，优先级最高）

- **音源侧**：README 明示支持网易云、QQ、酷狗、哔哩哔哩、汽水、Apple Music、YouTube Music，Spotify 默认关闭需自带 Client ID。我们已做的 `aurora-source-kit` 就是复刻它的网易云 weapi/eapi、QQ vkey、酷狗二维码登录/concept/priv_url 取流思路（见 `THIRD_PARTY_NOTICES.md`）。
- **播放侧**：跨平台搜索、统一播放队列、本地与在线混排、自动缓存/批量下载、听歌识曲、ZIP 备份。
- **体验侧**：均衡器 + 响度均衡、逐字歌词、双语歌词、悬浮歌词、液态玻璃底栏与菜单、首页布局/底栏顺序/主题色自定义、启动页、中文/西文字体与字号缩放、歌词倾斜/曲率/行距、背景律动。
- **许可注意**：自有代码 MIT；但截图、封面、歌词、平台标识不在 MIT 内，第三方组件另看 `THIRD_PARTY_NOTICES.md`。

### QsmCore（Apache-2.0，适合先学接口再实现）

- `MusicProvider` 只强制 `id + search`，推荐实现 `DescribedMusicProvider`，用能力集合声明 `TRACK / ALBUM / ARTIST / PLAYLIST / LYRICS / RESOLVE`。
- 核心约定：`MediaId("source", "native-id")`；失败要分 `SignInRequired / PermissionRequired / NotFound / Unavailable / Timeout / InvalidResponse`；临时播放地址不进队列/日志/缓存；切账号取消旧任务并清空临时资源。
- 文档入口：`README_CN.md`、`docs/provider_CN.md`、`docs/api.md`、`docs/android.md`。
- 适合我们：把三源音源、跨源兜底、播放队列拆成实现 `MusicProvider` 的独立模块。

### Olbyine 1.5.0（AGPL-3.0，只看交互与视觉）

- 1.5.0 更新点：全屏封面播放页（从迷你条无缝展开）、全屏歌词（LyricKt 原生引擎：逐字扫光、弹簧滚动、对唱分左右）、MV 歌词 18 种动画（Vulkan 渲染 + 时域超分）、控制面板、16 种锁屏 + 息屏显示 + 锁屏设计器、网易云 Apple Music 风格艺人主页、USB 独占、设置按用途重排、桌面小组件、二次元主题、电视版/手机投屏。
- 与我们相关的：**封面到播放页转场、歌词引擎动效、锁屏/小组件、设置信息架构**。
- 明确不做：USB DAC 独占、DSD/DoP（已拍板放下，重心是调音和音源可用性）。

### AM++（AGPL-3.0，只看 UI / 歌词 / 插件思路）

- 液态玻璃：常规/清透双材质、扩散强度、背景自动反色、滚动收缩回弹；底栏胶囊随滚动收缩、mini 播放条。
- 歌词：双向渐变模糊、CJK 长尾辉光与逐字扫光、左右对唱、Ruby 振假名/罗马音、LLM 翻译音译、多源自动补全（AMLL / AM-Lyrics / Lunabeat / 手动 TTML）。
- AutoMix：按节拍无缝过渡 + 双封面溶解；三段 EQ。
- 插件系统：SDK v2 插件 ZIP，兼容 v1，支持原生库、链式 Hook、优先级、ART 反优化——可借它设计「音效/歌词主题插件」的接口，但代码自己写。
- **注意**：它是 Apple Music 的 LSPosed / npatch 模块（`com.apple.android.music`），不是本地播放器；只能学设计，不能作为车机播放器基座。

### Salamander / SuperDeep（GPL-3.0，只看渲染方案）

- 分层：Kotlin 视图/歌词预处理 → C++ 独立渲染线程（EGL / GLES 3、AChoreographer 垂直同步、A8 字形图集）→ Rust 内核（场景编排、镜头投影、几何抗锯齿、顶点和命令表、SDF 距离场）。
- 关键数据：字形图集 `2048×4096 GL_R8`，104×104 格 × 741 格，80px 字号，SDF 半径 12px；形状顶点 `ShapeV` 16B，字形顶点 `GlyphV` 44B；60fps 上限，静态页降约 30fps，暂停只画一帧后休眠。
- 可学：**播放时钟锚点 + 18% 误差修正（单次 ±12ms）**、异步消息队列、Command 批处理、TextureView 合成不遮挡 HWUI。
- 注意：仓库只放了摘录源码，完整 Plus 版付费；GPL-3.0 不拷代码；我们的实现应更轻，优先级低于调音与音源。

## 延伸线索（来自上述项目官网/README，可用但未逐项核许可）

| 链接 | 为什么记它 | 出处 |
|---|---|---|
| https://github.com/mytv-android/myMusic | QsMusic 官网特别鸣谢：酷狗概念版 VIP 播放授权与每日领取参考 | QsMusic 官网更新日志 0.1.4.b14 |
| https://github.com/NEORUAA/Glasmio | QsMusic / AM++ 的液态玻璃菜单、底栏来源 | QsMusic README / AM++ README |
| https://github.com/Kyant0/AndroidLiquidGlass | AM++ 液态玻璃 Backdrop 上游 | AM++ README |
| https://github.com/amll-dev/applemusic-like-lyrics | AMLL 歌词核心（Olbyine 内置修改版 AMLL，AGPL-3.0） | AM++ / Olbyine README |
| https://github.com/compose-miuix-ui/miuix | Miuix 风格设置页（AM++ 致谢） | AM++ README |

> 这些不是用户直接投喂的仓库，先记为线索；真要复用时单独核 LICENSE 和版本。

## 未收录的噪声链接

早期消息里夹带的一批 `search.bilibili.com/all?...keyword=github...` 链接，是复制 B 站评论文本时平台自动包上的搜索超链接，**不是用户指定的项目/网站**，因此不写入目录，避免污染检索。

## 关联的本库条目

- `CON-AUDIO-008` QQ 104009 风控与音源结论
- `CON-AUDIO-009` 网易云非会员降级 320k
- `CON-AUDIO-012` 2026-12-20 技术裁决与新壳口径
- `db/resources/CONTEXT-20261220.md` 本轮对话上下文与产物快照
