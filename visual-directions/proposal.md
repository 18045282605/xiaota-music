# AURORA-06 视觉返工方向提案（基于 0.2.8 · 65b721e）

> 分支：`design/visual-directions`（从 `65b721e` 拉出）
> 性质：视觉方向提案，仅预览渲染；**不改功能、不改播放/登录/歌单/调音逻辑、不改 `src/engine/**`、不合并、不部署**。
> 预览代码位于 `src/app/src/test/java/com/xiaota/app/visual/`（仅 test 源集，不进入 APK）。
> 截图：9 张 2560×1440 PNG（Robolectric + Compose，`w961dp-h540dp-426dpi`，与既有 UI 截图测试同方案）。

## 0. 三套方向总览

| 方向 | 名称 | 主张 | 适合场景 | 相对现状改动 | 预估工作量 |
|---|---|---|---|---|---|
| A | 极夜玻璃 / Aurora Glass 2.0 | 现有冷青 OLED + 玻璃的精致化：大留白、层次更清晰的玻璃面板、青绿单一强调色 | 想要“稳、快、不换品牌感”，优先 0.3 前落地 | 低（token 增量 + 三页布局微调） | **4 人日** |
| B | 曜金剧院 / Amber Atelier | 暖黑 + 香槟金 + 衬线标题，弱玻璃重材质，像豪华座舱里的私人剧院 | 想要明显品牌差异化、豪华感与夜间低眩光 | 中（暖色 token + 三页重排 + 图表换色） | **5.5 人日** |
| C | 晨雾石英 / Quartz Daylight | 暖白纸面 + 墨黑 + 朱砂橙，高对比、零模糊、仪表化信息排版 | 追求日间强光可读性、极致性能/扁平 | 高（需浅色 token/主题策略 + 三页重排） | **6.5 人日** |

三套都保留现有信息架构与功能入口：左侧一级导航（播放 / 资料库 / 音源 / 调音 / 设置）、播放页 RC-106 路由胶囊（`12CH · 48K · 3DA` / `STEREO FALLBACK`）、驻车/行车与玻璃档位入口、非播放页底部迷你播放条；不改任何点击行为与数据来源。

---

## 1. 方向 A · 极夜玻璃 / Aurora Glass 2.0

**关键词**：OLED 真黑、冷青 #54E3D4、玻璃层次、大封面、行级歌词。
**视觉语言**
- 背景：真黑到深青径向渐变（#03090D → #07161E），只保留极低透明度光束与角落光晕，不刷大面积主色。
- 表面：`#0D1A24` 半透玻璃 + 1 px 白 10% 描边 + 顶部 1 px 内高光；卡片 22 dp、内层 12 dp、胶囊全圆。
- 字：无衬线，标题 SemiBold、正文 400；数字/小标签加字距（1.2–1.6 sp）做仪表感。
- 强调色只出现在当前 tab、主播放键、进度条、选中档位与路由胶囊；告警仍用琥珀 #FFB454。

**三页布局**
- **播放页**：左 42% 封面 + 曲目 + 来源/音质/收藏胶囊 + 四档音质条 + 进度与传输；右 58% 玻璃歌词面板，顶部「歌词 / 队列 12」+ 提案标记，底部预设快捷胶囊。路由胶囊、驻车、玻璃档位位于页面顶部右。
- **我的歌单**：左侧搜索框 + 5 个歌单列表（选中态青色描边）+ 本机库统计；右侧玻璃表格，行内展示封面、来源胶囊、时长（咪咕缺时长显示 `--:--`），底部标注拖拽排序与已加载计数。
- **调音工作台**：顶栏路由胶囊 + 导入测量/引擎自检；预设条；主体三栏：12 路通道（2 列 6 行）｜频响曲线 + 相位/延时 + 守卫摘要｜10 段 EQ 竖向推子 + 延时/极性 + 重置/应用到引擎。

**改哪些页面 / 文件级范围**
- 主题与组件：`src/ui/.../design/AuroraTokens.kt`（玻璃透明度、圆角、字距微调）、`GlassSurface.kt`（高光/描边细化，可选新增 `chip` 高度 token）、`components/MiniPlayerBar.kt`、`GlassLevelSelector.kt`、`DriveModeToggle.kt`、`StatusCapsule.kt`（统一胶囊高度/字距）。
- 页面：`src/app/.../screens/NowPlayingScreen.kt`（左栏比例微调、顶部状态行整合）、`screens/LibraryScreen.kt`（我的歌单双栏与行密度）、`shell/AuroraShell.kt`（导航栏/顶栏/迷你播放条样式）、`src/feature/.../tuning/TuningWorkbenchScreen.kt`（三栏比例与卡片统一）、`tuning/ResponseChart.kt`（网格与曲线配色）。
- 不动 `src/core/**`、`src/engine/**`；不改任何回调与状态逻辑。

**与 token / 玻璃档位 / 行车降级的关系**
- 最贴近现有 token：`AuroraColors` 仅补充/调整透明度与层次值，`AuroraRadius`/`AuroraSpacing` 基本沿用；旧 token 名称全部保留，回滚成本最低。
- 玻璃档位继续沿用 `GlassLevel.Parking/Driving/Off` 语义：驻车 = 半透玻璃 + 高光 + 光晕；行车 = 0 模糊、无光晕、纯明度分层；关 = 实底卡片。`driving=true` 仍强制无模糊。
- 行车降级：沿用现有行为（禁用调音编辑/自检、锁定深度参数、只留预设切换；车机降级提示与路由胶囊不隐藏）。

**工作量拆分（4 人日）**：token/组件 0.5；壳层/迷你条 0.5；播放页 1.0；我的歌单 0.75；调音工作台 0.75；2560×1440 截图回归与平板/车机走查 0.5。

---

## 2. 方向 B · 曜金剧院 / Amber Atelier

**关键词**：暖黑、香槟金 #E6B45C、衬线标题、黑胶唱片、剧院幕线、波形进度。
**视觉语言**
- 背景：#0A0705 → #1B120B 暖黑渐变，右下琥珀光晕 + 极细金色圆弧。
- 表面：`#1C1510` 暖玻璃 + 金色 20% 描边 + 左上暖高光；卡片 24 dp、内层 14 dp；弱化冷色，整体像暖木/皮革包覆的座舱。
- 字：主标题/大歌名/歌词用 Serif，界面标签用无衬线小字 + 大字距；金色只给强调、选中态与图表主线。

**三页布局**
- **播放页**：左 46% 黑胶唱片封面 + 大号衬线歌名；右 54% 歌词面板：金色竖线高亮当前行 + 波形进度 + 走带控制；底部独立「QUALITY」条承载四档音质、切源、预设与音效。路由/驻车/玻璃胶囊在顶栏右侧。
- **我的歌单**：上方 4 张「歌单封面架」横向卡片（当前收藏金色描边），下方暖色列表面板展示收藏曲目；行内大号衬线序号 + 金线分隔，底部迷你播放条。
- **调音工作台**：左侧「通道推子」控制台（FL/FR/FC/LFE 竖向推子 + 其余 8 路标签）；中间大频响曲线 + 10 段增益卡片；右侧预设列表 + 守卫状态 + 重置/应用到引擎。整体像实体调音台。

**改哪些页面 / 文件级范围**
- 主题与组件：`AuroraTokens.kt`（新增 `Amber` 暖色 token 组或替换默认调色板、Serif 展示字阶）、`AuroraTheme.kt`（colorScheme/typography）、`GlassSurface.kt`（暖色玻璃与描边）、`components/MiniPlayerBar.kt`、`GlassLevelSelector.kt`、`DriveModeToggle.kt`、`StatusCapsule.kt`。
- 页面：`NowPlayingScreen.kt`（布局改为封面+歌词+底栏，歌词区/波形组件可拆至 `ui/components`）、`LibraryScreen.kt`（新增歌单封面架 + 列表布局）、`AuroraShell.kt`（窄导航栏、顶栏金色描边、迷你条）、`TuningWorkbenchScreen.kt` + `ResponseChart.kt`（推子控制台、暖色曲线/网格）。
- 新增共享组件（建议放 `src/ui`）：`WaveformProgress`、`SerifDisplay`、`GoldDivider` 等；不触碰 core/engine。

**与 token / 玻璃档位 / 行车降级的关系**
- Token 改动为“新增暖色主题 + 字阶扩展”，属于中等改动；需要同步调整图表、语义色（Warning 需与金色主色拉开差异，用更橙的 #F08A4B）。
- 玻璃档位：驻车档 = 暖色半透 + 高光 + 轻光晕（可关闭模糊，性能更稳）；行车档 = 不透明暖黑面板、金色降为低亮描边；关 = 实底。仍遵守 `driving` 强制无模糊、无光晕。
- 行车降级：调音编辑/自检锁死逻辑不变；行车时建议隐藏波形动画、保持静态进度条，金色文字对比度需 ≥ 4.5:1（暖黑底上 #F7EFDF 主文字、#C9B89F 次文字已满足）。

**工作量拆分（5.5 人日）**：暖色 token/主题/Serif 字阶 1.0；壳层/导航/迷你条 0.75；播放页（黑胶封面+波形+新布局）1.5；我的歌单封面架+列表 1.0；调音控制台 1.0；截图回归与走查 0.25。

---

## 3. 方向 C · 晨雾石英 / Quartz Daylight

**关键词**：暖白纸面 #F5F1E9、墨黑 #1B1A17、朱砂橙 #E2542C、墨绿 #0E6B66、方格纸、包豪斯封面、零模糊。
**视觉语言**
- 浅色纸面 + 极淡 38 px 方格 + 1 px 墨线；卡片 14 dp、内层 7 dp、胶囊 5 dp 小圆角，全部实底描边，无模糊、无渐变光晕（仅封面图形用色块）。
- 字：无衬线粗黑标题（ExtraBold/Black），大字号歌名 50 sp；数字/表头用大字距小标签；信息以表格/索引组织，像精密仪表。
- 强调色朱砂橙负责活动态、主按钮与曲线；墨绿只做辅助数据/通道状态；告警用深朱砂 #C64A24。

**三页布局**
- **播放页**：左侧 55% 大字号「晴天」+ 元信息 + 4 行歌词（当前行橙色竖条）+ 细进度条 + 三键控制；右侧 45% 包豪斯几何封面（橙圆/墨绿圆/黑块）+ 曲目元信息 + 切源/收藏/音效胶囊。路由/驻车/玻璃胶囊在顶部右。
- **我的歌单**：左「歌单索引」列表（橙色竖条 + 浅橙底选中）；右侧表格：序号 / 曲目 / 来源 / 时长列对齐，行高 47 dp，选中行橙色竖条，缺时长（咪咕 `--:--`）用警示色加粗。
- **调音工作台**：左 58% 大幅方格纸频响曲线 + 下方 10 段 EQ 迷你柱；右 42% 通道矩阵（12 格，FL 橙底选中）+ 参数列表 + 守卫说明 + 重置/应用到引擎；预设条与自检按钮在顶栏。

**改哪些页面 / 文件级范围**
- 主题与组件：`AuroraTokens.kt`（新增 Daylight 浅色 token 组或 `AuroraLightColors`）、`AuroraTheme.kt`（支持明/暗主题切换，`AuroraColorScheme` 参数化）、`GlassSurface.kt`（浅色玻璃档位映射）、`components/MiniPlayerBar.kt`、`GlassLevelSelector.kt`、`DriveModeToggle.kt`、`StatusCapsule.kt`（直角化/墨线样式）、`AuroraIcons.kt`（可选粗线图标适配）。
- 页面：`NowPlayingScreen.kt`（左文右图 + 表格化元信息）、`LibraryScreen.kt`（索引 + 表格布局）、`AuroraShell.kt`（浅色导航与顶栏、迷你条）、`TuningWorkbenchScreen.kt` + `ResponseChart.kt`（方格纸图表、柱状 EQ、矩阵）。
- 若采纳为「日间模式」，还需在 `AuroraShell.kt` / 设置页增加主题切换入口（属于新功能，不在本次视觉提案内；建议 owner 先定“仅浅色”或“日夜双主题”）。

**与 token / 玻璃档位 / 行车降级的关系**
- 改动最大：现有 `AuroraColors` 是单一暗色常量，直接替换成浅色会破坏其他页面与截图；建议新增浅色 token 组并在 `AuroraTheme` 里做双主题，旧暗色保留作夜间/行车回退。
- 玻璃档位在浅色方向退化为“对比度层级”：驻车 = 纸白面板 + 细墨线（无模糊）；行车 = 纯白不透明 + 更粗墨线（最高对比）；关 = 纸底卡片。`driving` 仍强制无模糊/无动画，并且因为零模糊，在低性能车机上开销最低。
- 风险与取舍：夜间驾驶时大面积浅底可能刺眼并增加 OLED 功耗；建议仅日间/驻车启用，或由系统时间/环境光切换回暗色方向；行车仍保持高对比同时需要控制亮度。调音行车锁死逻辑不变。

**工作量拆分（6.5 人日）**：浅色 token + 双主题策略 1.5；壳层/导航/迷你条 1.0；播放页 1.25；我的歌单 1.25；调音工作台（方格纸+矩阵+柱状 EQ）1.25；截图回归与走查 0.25。

---

## 4. 截图与复现

截图目录（工作区）：`visual-directions/screenshots/`
| 文件 | 页面 | 方向 |
|---|---|---|
| `A-now-playing.png` | 播放页 | A 极夜玻璃 |
| `A-my-playlists.png` | 我的歌单 | A 极夜玻璃 |
| `A-tuning-workbench.png` | 调音工作台 | A 极夜玻璃 |
| `B-now-playing.png` | 播放页 | B 曜金剧院 |
| `B-my-playlists.png` | 我的歌单 | B 曜金剧院 |
| `B-tuning-workbench.png` | 调音工作台 | B 曜金剧院 |
| `C-now-playing.png` | 播放页 | C 晨雾石英 |
| `C-my-playlists.png` | 我的歌单 | C 晨雾石英 |
| `C-tuning-workbench.png` | 调音工作台 | C 晨雾石英 |

全部 2560×1440；由 `VisualDirectionsScreenshotTest` 通过 Robolectric `w961dp-h540dp-426dpi` 渲染 `decorView` 直接导出（若窗口非 2560×1440 会等比缩放到目标尺寸，并在日志打印实际尺寸）。

复现命令（在 `src/` 下）：
```bash
export JAVA_HOME=/home/trae/tools/jdk-17.0.21.1+2
export ANDROID_HOME=/home/trae/tools/android-sdk
export PATH=$JAVA_HOME/bin:/home/trae/tools/gradle-8.9/bin:$PATH
gradle :app:testDebugUnitTest --tests com.xiaota.app.visual.VisualDirectionsScreenshotTest \
  --no-daemon --console=plain -Dkotlin.compiler.execution.strategy=in-process
```
输出在 `src/app/build/outputs/ui-screenshots/visual-directions/`。

## 5. 边界与建议

- 本分支只新增 test 源集的预览组件与截图测试，以及本提案文档；**未改生产代码、未改 `src/engine/**`、未改播放/登录/歌单/调音逻辑、未改 `docs/README.md`、未合并、未部署**。
- 三套方向都保留了现有信息架构、RC-106 路由胶囊、驻车/行车/玻璃档位入口、咪咕 `--:--` 时长占位等 0.2.x 既有语义。
- 建议：若优先稳定落地选 **A**（约 4 人日，token 兼容性最好）；若希望品牌一眼不同、夜间氛围更强选 **B**；若明确要日间强光可读性/零模糊性能，再评估 **C** 并先定日夜切换策略。等 owner 选定后再开实现分支，按上表文件级范围逐页替换，不混入功能改动。
