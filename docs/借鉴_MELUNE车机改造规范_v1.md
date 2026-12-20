# MELUNE 交互拆解 → AURORA-06 车机改造规范 v1.0

> 版本：v1.0（2026-12-20）· 归属：UI 线（车机界面）
> 参考对象：弥音 MELUNE，仓库 <https://github.com/xhd2005/puretone>（GPL-3.0）
> 本文基线：`main@e3496ab` / `package.json version 2.8.6-beta.2`（**用户口径为 v2.5，存在版本差**，见 §0.2）
> 输入边界：`git clone --depth 1` 浅克隆至 `/tmp/ref/puretone`（仓库外），**只读 21 个文件**（Grep 定位 + 分段 Read），未构建、未全仓通读、未取素材
> 许可边界：**只学思路，不复制代码**；GPL 代码、美术/音乐/字体/图标/海报模板一律不进 xiaota-music
> 适用：AURORA-06 车机，Android 12 / API 31，2560×1440 固定横屏，Compose + Material3
> 关联：`docs/借鉴_MELUNE交互拆解_v1.md`（v1 只用官网公开文案，本文补充源码级行为事实，**不改 v1 结论**）、`docs/AURORA-06_总体方案_v1.0.md` §6、`docs/裁决_20261220.md`
> 本次交付：**不改 xiaota-music 代码、不提交**；仅新增本文件

---

## 0. 结论先行

1. **可借鉴的是"节奏与状态纪律"**，不是实现：延后切歌（动画落定才 `next()`）、空闲零重绘、单一时钟源、弹簧帧率无关——这四条直接决定车机是否稳。
2. **手势阈值全部要重标定**：22% / 420 px/s、28 px 边缘带、95 px 下滑关闭、290 ms 双击都是**手机竖屏口径**，车机需放大或改触发方式。
3. **参考对象的"车机形态"没有行车/驻车区分**（`src/car/**` 未见车速/挡位信号，只有缩放与布局），因此行车降级整套必须自研。
4. **HUD 自动隐藏、3D 封面墙、黑胶旋转、780 ms 光晕交叉淡入在车机上都要降级**（行车常显 / 2D / 静态）。
5. **插件架构不碰**（`melune-ext/v1`：registry + SHA-256 + 沙箱存储 + JSON 视图树 + 独立 OTA），与 v1 判断一致。

### 0.2 版本与证据等级

| 事项 | 说明 |
|---|---|
| 版本差 | 用户口径 v2.5；仓库 main 为 v2.8.6-beta.2（2026-12-20）。`docs/PLUGIN_SPEC.md` 标注协议适用 v2.5.0+。本文按 main 的行为事实拆解，**不承诺与 v2.5 逐条一致**；差异以车机判断为准。 |
| 证据等级 | 本文所有数值均来自源码常量并标注 `文件:行号`；标注「未确认」的条目不得作为验收依据。 |
| 与 v1 的关系 | v1 的"输入边界"为仅官网文案；本文把 UX-MEL-01/02/04/05/06/12/13 的证据从「公开文案/推断」提升为「源码行为事实」。v1 的保留 3 / 改造 9 / 不适用 6 结论不变。 |

### 0.3 合规边界（前置条件）

- 不复制任何 GPL-3.0 代码、片段、注释、命名体系；本文只写**行为与数值**。
- 不引入 ffmpeg-kit 及任何 GPL/AGPL 依赖；新增依赖先审 LICENSE。
- 不使用其封面、演示音乐、字体、图标、5 套海报模板、品牌名/Logo。
- 临时克隆 `/tmp/ref/puretone` 仅用于本次只读调研，**交付后删除**；不得进仓库、不得进 CI 缓存。
- 建议由引擎线在 `db/resources/catalog.json` 登记 MELUNE 为 `study_only`（本文不写 `db/**`）。

---

## 1. 交互拆解表

> 依据列格式：`文件:行号`（均相对 `/tmp/ref/puretone`）。「可打断性」= 动画进行中是否可被新输入接管。

| # | 交互 | 触发 / 手势 | 转场与时长 | 状态保留 | 可打断性 | 依据 |
|---|---|---|---|---|---|---|
| 1 | 进入横屏舞台 | 自动：设置项 + 播放页打开 + 插件具备横屏能力；原生路径调 `setScreenOrientation` | 原生"流体幕布"盖住旋转过程，`autoDismissMs=1100`（退出竖屏 320）；等待旋转上限 380 ms，GPU 稳定延迟 90 ms | 目标舞台在幕布后**只挂载一次** | 序号 `seq` 守卫，过期回调丢弃 | `NowPlayingSheet.vue:95,218-221,232-236,283-285`；`orientationTransition.ts:3-7` |
| 2 | 舞台模式切换（studio / mosaic / coverflow） | 角标按钮循环切到"下一个模式" | 瞬时切换，注释明确"zero out-in lock"；模式变更抛 `mode-change`/`opaque-change` | 会话内记住用户覆盖（`userOverrodeModeInSession`），不再被默认值改回 | 立即生效，无排队 | `LandscapeStudioStage.vue:119-140,153-154,236-243,620-629,643` |
| 3 | 封面 ↔ 黑胶 | 角标按钮 `toggleArtStyle` | 入场 opacity 220 ms + transform 290 ms（弹簧曲线）；出场 130 / 140 ms；黑胶 `22s linear infinite` 旋转，暂停即停 | 播放/进度不受影响；黑胶与封面共用同一舞台槽 | 出入场可被下一次切换接管 | `LandscapeStudioStage.vue:245-249,655,677,1104-1121,1305-1322` |
| 4 | HUD 自动隐藏 | 播放中、studio 模式、正在播放、无偏移条、非队列面板时计时 | 3500 ms 后隐藏；任意点击/交互 `revealHud` 重新计时 | 队列面板、偏移条打开时**不隐藏** | 计时器可被任何交互清除重置 | `LandscapeStudioStage.vue:188-217` |
| 5 | Cover Flow 拖拽 / 滚轮 / 点击 | 指针拖拽；滚轮 `abs(delta)≥4` 步进 1；点击卡片或空白 | 临界阻尼弹簧 `ω=13.5, εpos=0.004, εvel=0.04`，`dt` 钳制 1–50 ms；松手投影 `v×0.24`（±5 格）、初速 `v×0.5`（±16） | 可见窗口 `center±8` 槽位固定，DOM 与已解码封面不随平移重建 | 拖拽开始即清空动画目标；弹簧未停时新目标直接接管 | `CoverFlowStage.vue:120-138,326-366,368-380,443-445,458-464` |
| 6 | Cover Flow 3D 投影 | 随 `scrollPos` 逐帧写 transform | 单卡 `translate3d + scale`，倾斜层 `perspective(920px) rotateY`；tilt 18°→32°；spread 0.84/0.46（紧凑 0.72/0.36）；卡片边长 `min(300, 0.78H, 0.35W)`，下限 156 px | 中心卡 tilt=0 保持纯平面（避免抖动）；`z-index` 仅在变化时写 | 弹簧落定即停 rAF（空闲零重绘） | `CoverFlowStage.vue:113-118,148-200,260-266,350-354` |
| 7 | Cover Flow 激活与点播 | 滚动位置四舍五入到索引并触发 haptic；点击偏离 >0.35 格 → 弹簧到该格；点中心卡 → 播放/暂停或切到该曲 | — | 中心索引变化才重算卡片变换 | — | `CoverFlowStage.vue:293-303,407-431` |
| 8 | 横滑切歌（竖屏封面环） | 仅 cover 模式、非横屏、封面区；轴锁阈值 9 px；跟手系数 0.96（单曲 0.24） | 提交阈值 `22% stride` 或 `abs(v)>420 px/s 且 abs(dx)>18 px`；`stride=max(220, 封面宽+34)`；落定弹簧 `ω=20.5, ε 0.75/14`，约 150–190 ms | **3 个固定槽位原地轮换**；落定后才调用 `next()/previous()`（延后提交）；±1 封面预解码（3000 ms 超时） | 触摸取消 → 目标归零弹簧回弹；上一段弹簧未落定时新提交直接终局 | `NowPlayingSheet.vue:412-425,896-898,1041-1052,1084-1099,1614-1674`；`heroMorph.ts:516-518` |
| 9 | 竖屏封面点击 / 双击 / 下滑关闭 | 点击判定 `abs(dx),abs(dy)<12 px`；双击 290 ms 内 → 收藏；下滑 `>95 px` → 关闭播放页 | 收藏动效 650 ms | — | — | `NowPlayingSheet.vue:1676-1694` |
| 10 | 单 Canvas 歌词 | 单 canvas + 按需 rAF；`needsRaf()` 判定（逐字/播放/弹簧/惯性/透明度收敛） | 每帧单 pass：视口外 ±96 px 裁剪；当前行两遍绘制（未唱底色 + `clipRect` 左→右扫光）；非当前行静态；上下边缘 `destination-in` 淡出 | 行布局缓存（字体/视口/对齐/翻译/罗马音为键）；当前行变化才触发滚动 | 用户滚动即取消弹簧；`snapToActiveNow` 强制对齐 | `lyricCanvasEngine.ts:261-370,372-405,451-463,510-613`；`KrcLyricsView.vue:285-296,344-357,367-399,407-425` |
| 11 | 歌词滚动与回正 | 拖动（判定 `abs(dy)>6 且 abs(dy)≥0.75·abs(dx)`）；惯性衰减 `exp(-5.4·dt)`，阈值 12 px/s，上限 2400 px/s；越界阻尼 0.28、越界 ±72 px | 回正弹簧 `ω=10.5`，落定阈值 0.45 px / 8 px·s⁻¹；**用户停止后 3000 ms 自动回到当前行** | 用户滚动期间行透明度受保护，不被高亮逻辑覆盖 | 触摸开始即 `cancelMotion()` | `KrcLyricsView.vue:88,298-342,441-505,427-436` |
| 12 | 歌词点击 seek 与防误触 | 点击行 → seek；滚动结束后 **350 ms 内忽略点击**；底部 28 px 安全区不响应；触摸后 450 ms 内忽略合成 click | — | — | — | `KrcLyricsView.vue:438-440,507-513,524-528` |
| 13 | 歌词时钟 | 位置来自播放器；单调化：回退 <450 ms 时保持上一值；行定位二分 + **90 ms 提前量** | — | seek/暂停/切歌强制重置（`forceSnap`） | — | `lyricClock.ts:7-40`；`KrcLyricsView.vue:285-288,414-415` |
| 14 | 歌词海报 | 5 套主题（glass/vinyl/polaroid/cinema/melune）；可选歌词摘录、翻译、日期戳 | 离屏 canvas **1080×1520**；预览用 0.42 缩放；封面 24×34 → 180×254 降采样取色 | 选择状态（主题/摘录/开关）随弹层保留 | 渲染为异步任务，可重入 | `LyricPosterModal.vue:36,50-55,139-143,258`；`lyricPosterRenderer.ts:23,101-130,281-287,702` |
| 15 | 一镜到底 / 共享元素 | 列表 → 播放页封面/标题 | FLIP：transform + 反向缩放圆角；标题块**只平移不缩放**；缓动 `cubic-bezier(0.22,1,0.36,1)`；弹簧积分器默认 `ω=16` | 三卡同步变换（与横滑共用一套几何） | 帧率无关积分（60/90/120/144 Hz 通用） | `heroMorph.ts:20,44,102,225,526-551` |
| 16 | 面板切换（tab） | 点击分段控件 | **260 ms** 状态机（push/pop 类名），持久 DOM 不卸载 | 各 tab **独立滚动位置**；无空白间隙 | 新切换直接改方向并重置计时 | `useApplePaneTransition.ts:13-46,52-67` |
| 17 | 边缘返回手势 | **左边缘 0–28 px** 起手；轴锁 `dx>6 且 dx>1.25·abs(dy)` | 提交 `max(92 px, 32% 宽)` 或 `v≥520 px/s 且 dx≥42 px`；落定 **155–250 ms**（按速度自适应）；取消回弹 240 ms；曲线 `cubic-bezier(0.32,0.72,0,1)` | 直接写 `translate3d`，零框架重渲染 | 提交/回弹均可在下次触摸时清除 | `useEdgeSwipeBack.ts:4-8,13-32,96-99,122-131,165-186` |
| 18 | 背景光晕 | 封面取色，固定 **4 色**（或默认四色） | 双缓冲 A/B 交叉淡入 **780 ms**；四个 GPU 径向光斑 102–124 vmin，漂移周期 20/24/27/22 s alternate；**明确不用 `filter:blur(56px)`** | 换曲不硬切（跨缓冲淡入） | 动画可 `paused` | `FluidCoverBackground.vue:17-24,44-79,181-187,199-237,257-261` |
| 19 | 车机形态 | 形态切换（auto/car/mobile/tv）+ 视口宽高判定 | 以 **1280×720 为基准**整体缩放，吸附到 0.05 步长、范围 1.10–2.00；≥1520 px 时栅格改为 `76px + 420px + 1fr` | 切换后 **12 s 无确认自动回滚**到原形态 | 倒计时可被"保留/立即返回"取消 | `settings.ts:256-281`；`car-cockpit.css:19,771-773`；`ui.ts:240-272` |
| 20 | 焦点 / 空间导航（TV 遥控器） | 四向键 | 打分 `score = primary + secondary × (aligned ? 0.55 : 2.3)`；`primary ≤ 4 px` 排除；正交重叠带 ±10 / ±8 px 判对齐 | **按 zone 记忆焦点**；`scrollIntoView(nearest)` 跟随；虚拟焦点类兜底 | 焦点随时可改 | `useSpatialNav.ts:42-90,131-148,165-188` |
| 21 | 插件架构（只作了解） | 用户打开"扩展插件"页才同步 registry | — | 独立于 App 的插件热更新（Decoupled OTA） | — | `docs/PLUGIN_SPEC.md:10-18` |

### 1.1 参数速查（供车机重新标定）

| 名称 | 参考值 | 含义 | 车机初判 |
|---|---|---|---|
| Cover Flow 弹簧 | `ω=13.5`, `ε=0.004/0.04` | 卡片归位 | 可沿用，车机建议 `ω=12` 更稳 |
| 切歌弹簧 | `ω=20.5`, `ε=0.75/14` | 封面环落定（150–190 ms） | 沿用，落定时间对齐 `MotionSpec.local=220` 以内 |
| 歌词回正弹簧 | `ω=10.5`, `ε=0.45/8` | 滚动回当前行 | 沿用 |
| 共享元素弹簧 | `ω=16`（默认） | FLIP 落定 | 沿用 |
| 切歌提交阈值 | 22% stride / 420 px·s⁻¹ / 18 px | 竖屏手势 | **放大**（§2.4） |
| 边缘返回带 | 28 px | 手机竖屏 | **改 24 dp**（§2.2） |
| 轴锁 | 9 px（切歌）/ 8 px（边缘返回） | 防抖 | 8–12 dp 均可，取 10 dp |
| 面板转场 | 260 ms | tab 切换 | 沿用，对齐 `MotionSpec.pageTransition=260` |
| HUD 自动隐藏 | 3500 ms | 驻车沉浸 | **行车常显**（§2.5） |
| 歌词自动回正 | 3000 ms | 用户浏览后 | 驻车沿用；行车 1500 ms |
| 时钟回退保护 | 450 ms | 防 IPC 抖动 | 沿用（我们抖动源不同，需实测） |
| 行定位提前量 | 90 ms | 提前高亮 | 沿用 |

---

## 2. 车机适配规范

> 现有 token 事实：`CarMetrics.touchTarget=48dp`、`primaryControlSize=64dp`、`navRailItemSize=64dp`、`screenHorizontalPadding=32dp`、`MotionSpec.screen=350 / local=220 / pageTransition=260 / longPressThreshold=350 / gestureSpring(520, 0.92)`、`MotionSpec.Driving`（≤5°、≤60°/s、关呼吸/模糊/横滑）。

### 2.1 点击热区

- 普通可点控件 **≥ 48 dp**（现值）；主控（播放/暂停）**≥ 64 dp**（现值）；导航项 64 dp。
- **行车档放大**：普通 ≥ 56 dp、主控 ≥ 72 dp；实现上由 `CarMetrics` 提供 driving 变体，不在页面里写死。
- 相邻热区净距 **≥ 8 dp**；不可逆操作与高频操作净距 **≥ 24 dp**。
- 左右各 **32 dp** 为系统/边缘手势保留带，页面内任何横滑热区不得侵入。
- 命中判定按"整块容器"而非图标；文字按钮高度 ≥ 48 dp。
- 封面横滑热区 = 封面外扩 **24 dp**，封面以外区域一律不响应横滑。
- 状态栏（0–128 px）与底部导航（1312–1440 px）由 `WindowInsets` 避让，禁止用热区覆盖。

### 2.2 返回层级与手势返回

- 固定三层：**L0** 一级导航（播放/资料库/调音/设置）→ **L1** 页面内面板（歌词/队列、舞台模式、封面墙）→ **L2** 弹层（海报、歌词偏移、预设详情、确认框）。
- 硬件返回键 / 屏幕返回按钮：L2 → L1 → L0；L0 再按不产生"空返回"（按项目约定处理退出）。
- 手势返回：**仅驻车**；起手带 = 左边缘 **24 dp**；轴锁 `dx>6 dp 且 dx>1.25|dy|`；提交 `max(92 dp, 32% 宽)` 或 `v≥520 dp·s⁻¹ 且 dx≥42 dp`；落定 155–250 ms；取消回弹 240 ms。
- **行车禁用边缘手势**，只保留硬件返回 + 常显返回按钮。
- 返回时焦点回到触发元素；关闭弹层不改变页面滚动位置；面板切换保留各自滚动位置（借鉴"持久容器不卸载"）。

### 2.3 旋钮 / 焦点导航

- 输入：硬件旋钮/方向盘按键 → `Modifier.focusable` + `FocusRequester` + `onPreviewKeyEvent`；**媒体键走 MediaSession，不进焦点链**。
- 方向决策自研，参考其打分式 `primary + secondary × (aligned ? 0.55 : 2.3)`、`primary ≤ 4` 排除；用我们自己的实现，不复制其代码。
- **焦点记忆按 zone**（页面 id + 面板 id）；返回/切面板后回到上次焦点；长列表用 `bringIntoView`（nearest 语义）。
- 焦点环：**≥ 3 dp**、跟随控件圆角、对比度 ≥ 4.5:1、**行车常显不淡出**。
- 旋钮步进：1 格 = 1 项，不做惯性跳项；长列表是否每 5 格加速需实测后定。
- 触摸与焦点并存：点击后把焦点移到被点元素（避免双焦点）；弹层打开时焦点锁定在弹层内（focus trap）。
- 行车时焦点移动**瞬时完成**（`MotionSpec.effectiveDuration(·, driving=true)=0`）。

### 2.4 误触防护

- 横滑切歌：**仅驻车 + 仅封面区**；提交阈值上调为 **30% stride 或 `|v| ≥ 600 dp·s⁻¹` 且 `|dx| ≥ 24 dp`**（手机口径 22% / 420 px·s⁻¹ / 18 px）。
- **延后切歌**：先让封面动画落定，再调用 `next()/previous()`（借鉴其"landed 后才 commit"），避免连跳；动画期间锁输入；两次切歌最小间隔 **350 ms**。
- 封面**单击不做任何不可逆动作**；参考实现的"双击 290 ms 收藏"改为**长按 350 ms**（`MotionSpec.longPressThreshold`）。
- **不提供下滑关闭**播放页/弹层（参考实现 95 px 下滑关闭为手机口径，车机与纵向滚动冲突）；只留关闭按钮与返回键。
- 歌词：滚动结束后 **350 ms** 内忽略点击；底部 **28 dp** 安全区不响应；**行车禁用点击行 seek**，驻车保留。
- 不可逆操作（海报导出、预设应用、自检、清缓存）：**驻车 + 二次确认**；行车只读或隐藏入口。
- 可选（P2）：进入高开销舞台（黑胶 / 3D 封面墙）后 **12 s 无操作自动回退**到安全档（借鉴其形态切换 12 s 自动回滚的"试错保护"思路）。

### 2.5 行车降级

- 沿用 `DriveMode` + `MotionSpec.Driving`：动画 ≤5°、角速度 ≤60°/s、关呼吸/模糊/横滑。
- 新增降级矩阵（建议落为 `StageDegrade`）：

| 能力 | 驻车 | 行车 |
|---|---|---|
| 封面墙 | 3D（`rotationY` + `cameraDistance`，≤7 张） | 2D 横滑卡片或静态 |
| 黑胶 | 旋转（周期 ≥ 20 s，暂停即停） | 静态封面 |
| 背景光晕 | 2 色静态 + 低频漂移（≥20 s 周期） | 静态 2 色，无交叉淡入、无漂移 |
| HUD | 3500 ms 自动隐藏 | **常显** |
| 歌词 | 逐字扫光 | 行级高亮 |
| 横滑切歌 / 边缘手势 | 启用 | **禁用** |
| 焦点移动 | 标准动效 | 瞬时 |

- 无车速/挡位信号时**保守按行车**；进入驻车增强需手动确认（沿用 v1 口径）。
- 参考对象**没有**行车/驻车区分，本节全部为自研要求。

### 2.6 60Hz 帧预算（16.6 ms / 帧）

- **总原则**：状态写进 `Animatable` / `graphicsLayer` lambda，**不触发重组**；弹簧用帧率无关积分（`dt` 钳制 1–50 ms）；**空闲即停**（无动画时零重绘）。
- 歌词：单 Canvas，只重绘当前行（视口外 ±96 px 裁剪）；`TextMeasurer` 行布局缓存；绘制期零分配；扫光用 `clipRect`；预算 **≤ 4 ms**。
- 封面墙：同屏 **≤ 7 张**（参考实现 `center±8` 共 17 槽位，车机减半）；transform 走 `graphicsLayer`；封面按目标尺寸解码，±1 预解码各 1 张；预算 **≤ 5 ms**。
- 背景光晕：预渲染静态位图 + 大半径渐变，**禁止每帧 blur**、禁止模糊半径动画；预算 **≤ 2 ms**。
- HUD / 面板淡入淡出：**≤ 1 ms**；页面转场 ≤ 350 ms、面板 260 ms。
- 验收：真机 FrameMetrics / Perfetto；30 分钟连续播放 underrun=0；**不承诺 120Hz**（沿用 v1 口径）。

---

## 3. 落地方案（文件级）

> 全部为**建议**，本次未改代码。阶段对齐 v1 §5：M2.2 低风险视觉底座、M2.3 驻车增强原型、M3 正式化。

| 文件 | 现状 | 改造内容 | 阶段 |
|---|---|---|---|
| `src/ui/.../design/AuroraTokens.kt`（`CarMetrics`） | 已有安全区、导航栏、`touchTarget=48dp`、`primaryControlSize=64dp` | 新增：双栏比例 42/58、封面横滑热区 24 dp、边缘返回带 24 dp、焦点环 3 dp、行车档热区（56/72 dp）、封面墙同屏上限 7 | M2.2 |
| `src/ui/.../design/MotionSpec.kt` | 已有 `press/local/screen/pageTransition/longPressThreshold`、`gestureSpring`、`Driving` | 新增：`coverFlowSpring(ω≈12)`、`swipeSpring`、`lyricSpring(ω=10.5)`、`backSettle(155–250ms)`、`hudAutoHideMs=3500`、`lyricAutoResumeMs`（驻车 3000 / 行车 1500）、`edgeSwipe` 阈值组 | M2.2 |
| `src/ui/.../design/DriveMode.kt` | 仅 `Parking/Driving` 枚举 + 注释 | 扩展行车降级矩阵（§2.5 表），集中声明而非散落页面 | M2.2 |
| `src/ui/.../design/Focus.kt`（**新增**） | 无 | 焦点环、`rememberZoneFocus`（zone 记忆）、2D 方向决策、focus trap、点击后焦点跟随 | M2.2 |
| `src/ui/.../components/StageHud.kt`（**新增**） | 无 | 角标 HUD：驻车 3500 ms 自动隐藏、行车常显；模式切换/退出入口 | M2.2 |
| `src/ui/.../components/AuroraBackdrop.kt`（**新增**） | 壳层只有纵向渐变 | 封面取色 **2 色**静态光晕；驻车低频漂移；行车静态；文字对比度校验失败回退主题底色 | M2.2 |
| `src/ui/.../components/CoverStage.kt`（**新增**） | `AuroraCoverPlaceholder` 占位 | `STATIC / FLOW / VINYL` 三态；方图圆形裁切兜底；黑胶仅驻车；不使用其唱片纹理 | M2.3 |
| `src/ui/.../components/CoverFlowRail.kt`（**新增**） | 无 | `LazyRow` + snap + `graphicsLayer`；≤7 张；±1 预解码；弹簧归位；haptic | M2.3 |
| `src/ui/.../components/LyricCanvasStage.kt`（**新增**） | 无 | 单 Canvas 歌词：行布局缓存、只重绘当前行、`clipRect` 扫光、±96 px 裁剪、点击 seek（驻车）、350 ms 防误触 | M2.3 |
| `src/app/.../screens/NowPlayingScreen.kt` | 左 40% / 右 60%，注释明确"不做横滑" | 42/58；封面区横滑（驻车，阈值按 §2.4）；舞台模式切换 + HUD；面板切换保留滚动；主控热区行车放大 | M2.2 → M2.3 |
| `src/app/.../screens/LyricsStage.kt` | 行级 `LazyColumn`，行车瞬时定位 | 保留为行车档；驻车逐步替换为 `LyricCanvasStage`；时钟改走 `LyricClock` | M2.3 |
| `src/app/.../shell/AuroraShell.kt` | 一级导航 + 顶栏 + 迷你条 | 三层返回、边缘手势（驻车）、焦点 zone 记忆、无信号保守按行车 | M2.2 |
| `src/core/.../player/AuroraPlayer.kt` | 播放/切歌/队列 | 切歌**延后到动画落定**；最小切歌间隔 350 ms；相邻封面预解码；进度作为唯一时钟源 | M2.2 |
| `src/core/.../lyrics/`（**新增目录**） | 无（歌词为占位数据） | `LyricDoc` / `LyricClock`（回退保护 450 ms、提前量 90 ms、seek 强制重置）/ LRC·TTML 解析 | M2.2 |
| `src/feature/poster/`（**新增目录**） | 无 | 驻车海报：离屏 1080×1520、**2 套自有模板**、MediaStore / SAF、二次确认、失败提示 | M2.3 |

**不碰**：`src/engine/**`、`docs/引擎*.md`、`db/**`、`src/settings.gradle.kts` 的 `include(":engine")`；契约字段变更走引擎线评审。

---

## 4. 不能照搬清单

| 类别 | 具体项 | 原因 | 我们的替代 |
|---|---|---|---|
| WebView / Vue 技术栈 | Vue 3 + Capacitor + Tauri、DOM/CSS transform、canvas 2D + rAF、`matchMedia` 断点、`--spring-ease` CSS 变量、`echoSystem` 原生桥（`setScreenOrientation` / `FluidTransitionCurtainView` / `haptic` / `shareImage`） | 车机是 Compose 单 Activity、固定横屏，无 WebView、无旋转 | Compose + `Animatable` / `graphicsLayer` / `Canvas`；触觉用系统 `HapticFeedback` |
| GPL 代码 | `heroMorph.ts`、`lyricCanvasEngine.ts`、`useSpatialNav.ts`、`CoverFlowStage.vue`、`KrcLyricsView.vue` 等全部源码与命名体系 | GPL-3.0 传染性，闭源主体合规风险 | 只取**行为档位**（阈值/时长/状态纪律），参数重新标定后自研 |
| 手机竖屏手势 | 竖屏封面环横滑切歌、左边缘 28 px 返回、下滑 95 px 关闭、双击 290 ms 收藏、旋转手机进横屏 | 车机固定横屏、触控精度与抖动不同、返回靠硬件键 | 封面区横滑（驻车、阈值放大）、硬件返回、长按 350 ms 收藏、关闭按钮 |
| 旋转相关时序 | `autoLandscapeNowPlaying`、幕布 `autoDismissMs` 1100 / 320、GPU 稳定 90 ms、旋转等待上限 380 ms | 无屏幕旋转，舞台切换不需要遮罩 | 面板 260 ms / 页面 ≤350 ms，可打断 |
| 车机形态缩放 | 1280×720 基准 + 整体 `zoom` + 0.05 步长吸附（1.10–2.00） | 我们是固定 2560×1440 + dp token，整体缩放会破坏热区与安全区 | `CarMetrics` 换算 + `WindowInsets` |
| 插件架构 | `melune-ext/v1`：registry、SHA-256 校验、沙箱存储、JSON 视图树、独立 OTA | 安全/合规/维护成本；v1 已判"不适用" | 编译期 feature flag + 静态模块 |
| 素材与美术 | 5 套海报模板（glass/vinyl/polaroid/cinema/melune）、唱片纹理与标签、iconify 图标、字体、文案、品牌名 | 版权/商标 | 自有 token、2 套自有模板、系统/OFL 字体 |
| 行为细节 | 17 槽位 Cover Flow（`center±8`）、780 ms 光晕交叉淡入 + 4 色、行车态仍自动隐藏 HUD、4 色极光 | 性能与行车安全口径不同 | ≤7 张、2 色静态、行车 HUD 常显 |
| 形态切换回滚 | 多设备形态切换 + 12 s 自动回滚 | 单设备固定形态 | 仅借鉴"试错保护"思路，用于高开销舞台（P2，可选） |

---

## 5. 待确认（不阻塞 M2.2）

1. 车机是否有硬件旋钮/方向盘方向键？无则 §2.3 只保留触摸 + 屏幕返回。
2. 面板实际刷新率与 GPU 余量（60/120 Hz）——真车 `Display.refreshRate` + Perfetto。
3. 车速/挡位信号是否对普通 App 可用；不可用时"手动驻车确认"的交互形态。
4. 歌词点击 seek 是否保留（驻车）——建议保留但需二次确认口径。
5. 12 s 自动回退高开销舞台是否需要（P2）。

---

## 附录 A：本次读取范围（只读）

克隆：`git clone --depth 1 https://github.com/xhd2005/puretone.git` → `/tmp/ref/puretone`（仓库外，**交付后删除**）。未构建、未运行、未全仓通读、未读取 `android/`、`ios/`、`src-tauri/`、`tests/`。

读取的 21 个文件：`src/components/{LandscapeStudioStage,CoverFlowStage,NowPlayingSheet,KrcLyricsView,LyricPosterModal,FluidCoverBackground}.vue`、`src/utils/{lyricCanvasEngine,lyricClock,heroMorph,orientationTransition}.ts`、`src/composables/{useApplePaneTransition,useEdgeSwipeBack,useResponsiveViewport}.ts`、`src/car/{CarShell.vue,car-cockpit.css}`、`src/tv/useSpatialNav.ts`、`src/stores/{ui,settings,plugins}.ts`、`src/services/share/lyricPosterRenderer.ts`、`docs/PLUGIN_SPEC.md`（仅前 55 行）。

其中 `CarShell.vue`、`useResponsiveViewport.ts`、`orientationTransition.ts`、`FluidCoverBackground.vue` 的部分结论由只读子代理按关键词分段读取后回传，主线未逐行复核；子代理另附带读取了 `src/platform/runtime.ts`、`src/App.vue`（形态切换确认弹窗与 12 s 回滚提示），未纳入上表数值引用。

**未确认项**：Cover Flow 卡片圆角/阴影/反光的具体视觉参数；海报模板的版式细节；`prefers-reduced-motion` 是否覆盖舞台组件（仅在 `apple-music.css:1030`、`desktop-glass.css:979` 命中）；`CarShell.vue` 全量交互（仅按关键词分段读取）。

## 附录 B：与 v1 文档的关系

| 事项 | v1（`借鉴_MELUNE交互拆解_v1.md`） | 本文 |
|---|---|---|
| 输入边界 | 仅官网公开文案，未 clone、未读源码 | 浅克隆只读 21 个文件，补充源码级行为事实 |
| 交互判断 | 保留 3 / 改造 9 / 不适用 6 | **结论不变**，仅提升证据等级 |
| 新增维度 | 无 | 手势阈值、转场时长、状态保留、可打断性四类事实 + 车机规范 |
| 行车降级 | 原则性描述 | 降级矩阵 + 具体阈值 |
| 落地方案 | 组件级 | 文件级（含新增文件与阶段） |
