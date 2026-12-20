# 01 · 全项目地图：我们到底学过、做过哪些线

> 截至 2026-12-20。按线而非按时间组织；每条线给「目标 → 学到的硬结论 → 现在在哪 → 去哪看原文」。
> 通用座舱侧的逐条事实都在 `cockpit/阿维塔座舱知识库.db`（39 表）与 `cockpit/tables/`，这里给索引与骨架。

## 0. 总览表

| 线 | 一句话目标 | 现状 | 主入口 |
|---|---|---|---|
| A 座舱 HMI / 3D 车模 | 阿维塔 06 中控 2560×1440 的 3D 桌面、一镜到底 | 多轮迭代，形成完整 UI/动效/渲染规格与 21 条死路 | `cockpit/` 的 `ui` `camera` `part` `material` `perf` `principle` `pitfall` 表；`db/` 里的 3D/显示条目 |
| B 远端屏 / 副屏投送 | 把导航/浮窗/卡片投到 4032×284 远端屏 | 整窗 Activity 投屏路线打通；浮窗路线判死；`remotescreen` 仍 disable-user | `cockpit/tables/fact.md`、`decision.md`、`sealed.md` |
| C 控车与导航 | 空调/座椅/灯光控车、百度/高德车机版改包 | 控车只走无障碍点原车 dock；百度改包已判死（加固）；导航走独立改包线 | `cockpit/tables/control.md` `nav.md` `sealed.md` |
| D 座舱音频（原车 + 自研调音） | 从「闷罐/轰头」到可解释、可复现的调音链 | 原厂 SDK 可写参数矩阵、9 段 EQ、四声场、3DA 协议、自研 DSP 全部成文 | `03-cockpit-audio-and-dsp.md`、`archive/audio-notes/` |
| E 三音源与云屿音乐 | 一个壳接网易/QQ/酷狗，自研 DSP 跑在 float PCM 出口 | 最新 496；QQ 只留 Q001；网易/酷狗/QQ 接口与坑成体系 | `02-cloudisle-playbook.md`、`04-sources-and-qq-tiers.md` |
| F QQ 车机版拆解 / 注入 / 卡片 | 要 3.18 新界面 + 云屿调音 + 原车媒体卡片 + 不 root | 改包线被签名墙判死；官方包 + 桥接 App 线成品已出待装车 | `05-qq-car-injection-card.md`、`archive/qq-card/` |
| G 空间音频 / 开源参考 | 分清空间层与频响层，选可用的开源 DSP/渲染参考 | 空间层硬边界明确；Resonance Audio 等只作参考；f0lock 只读算法 | `06-spatial-and-dsp-references.md` |
| H 新工程 xiaota-music / AURORA-06 | 把知识落成自己的声学引擎 + 新 App | 仓库即事实源；`:engine` 76 单测通过（M1a + M1b-2ch）；`:app/:core/:ui/:feature` 已进 main | 根 `README.md`、`docs/`、`db/`、`src/engine/` |
| I 方法论 | 取证、验收、协作的固定套路 | 12 条原则 + 三重建账 + 双数值验收 + 证据四件 | `07-methodology-and-pitfalls.md`、`cockpit/tables/principle.md` |

## A. 座舱 HMI / 3D 车模线

- 目标平台：阿维塔 06 中控 **2560×1440**，系统栏 0–128px、原车 Dock 983–1312px、导航栏 1312–1440px，可用主带约 128–983（855px，321dp 安全区是算术结果不是审美）。
- 技术栈：WebView + three.js r160（`threejs-r160-hmi` 口径），车模 `ktx2 + glb`，Compose/原生壳只做容器与系统桥；后期全部界面挪进 H5 `assets/home/{index.html,home.js}`。
- 视觉与交互沉淀：
  - 四条明度层级 `#06090d / #0d131b / #141c26 / #1b2531`，1px 白 12% 内高光定边界；圆角 24/16/12 + 胶囊；禁彩色描边、四层卡并列、渐变遮罩（P7）。
  - 一镜到底四件套、镜头机位表、变化藏在运动 35–45% 处（P4）；刷新率按数据属性分四档（P3）；传标量不传坐标（P2）。
  - 共享状态单一所有者（P1）；两条渲染管线不打架（unshaded 壳 vs PBR，P5）；降级三级（P6）；无灰度的性能优化没有退路（P9）。
- 参考工程结论：Matrix Engine / MESample / MEFrost 只能参考架构与性能基线（MEDPL 水印+禁量产）；cardesk、HiPhi Z、纳米 3D HMI 拆解、HIMA 等只抄设计与做法；Filament 车模在 MuMu 与真车都黑屏已判死。
- 性能与资产：`perf` 表 20 条基线（8295 / 2560×1440 / 30fps 等）；`asset3d` 11 条、`material` 10 条（车漆金属/珠光/变色龙、清漆、橘皮）。
- 原文入口：`cockpit/tables/{ui, camera, part, material, gfx_pipeline, gfx_scene_abi, perf, card, component, plugin_abi}.md`；技能口径 `avartr06-ui-spec`、`avartr06-motion-camera`、`avartr06-render-material`、`avartr06-visual-baseline` 等。

## B. 远端屏 / 副屏投送线

- 硬件：远端屏 display 1 `cluster_panel` 4032×284；主屏 2560×1440。
- 已打通：**整窗 Activity 形态投副屏**——`am start --display 1` 被 DisplayControlPolicy 拦（result=102）时用 `am display move-stack <rootTaskId> 1` 搬任务可绕过并覆盖原厂远端屏；副屏浮窗必须换 WM、`setLaunchDisplayId(1)+NEW_TASK`；`remotescreen` 处于 `disable-user`（恢复两条命令见 `db` 或技能 `avartr06-remote-panel-overlay`）。
- 已判死：`Presentation` / `startActivity --display 1` / `wm size -d 1`（WM 无法布局这块屏）；浮窗路线放弃，只认 Activity + owner 通道。
- 关键口径：状态栏/导航栏/Dock 三条带透明衔接（`avartr06-immersive-bars`）；远端屏字号不按比例照抄主屏（主数字 96–110px）、取消 2px 竖分隔线、每段 2–3 元素。
- 原文入口：`cockpit/tables/decision.md`（远端屏/副屏条目）、`fact.md`、`sealed.md`、`pitfall.md`。

## C. 控车 / 导航线

- 车控边界（全部实测）：
  - 这台车机**没有 `car_service`**；`adb install/pm install` 被 `installpolicy=4` 拦死；无 root/remount；`startActivity` 原车车控页全部 `signature|privileged`；8 个车控 ContentProvider 全部 not exported；`hwcarcontrol` 352 个组件 exported=0；`hosauto` SDK 466 个 Manager 全是 stub。
  - 座椅加热/通风/按摩/方向盘加热/除霜读不到；无车外温度/IMU/增程器状态/油量液位/能耗信号；`/proc/stat` 普通 App 不可读；`input tap` 仅 shell 可用。
  - 唯一可落地：无障碍服务点原车 Dock 入口 + 原车面板坐标（`control` 表 119 条：panel/rid/x/y/kind/status）。
- 导航：
  - 百度车机版 22.2.1.64 任何改包被 Sagittarius v6 加固 + 签名自校验判死；整车改包线不碰。
  - 百度车机版改包线（历史验证）：四层叠加 sr1–sr9（高帧率/节拍器/资源/冷启巡航+运镜）、高德 b6 dex 补丁偏移与签名重算；百度车道线/红绿灯归百度原生图层，WebView 只兜底。
  - 巡航两路线并存：路线 A 原厂 ADS SR 底图 + 我方红绿灯/车道浮层；路线 B 覆盖原厂 ADS、百度整窗投副屏。
- 原文入口：`cockpit/tables/control.md`、`nav.md`、`signal.md`、`api.md`、`sealed.md`；技能 `avartr06-vehicle-ui-control`、`avartr06-navigation-mods`、`avartr06-hard-boundaries`。

## D. 座舱音频线（核心）

三段并进，详见 `03-cockpit-audio-and-dsp.md`：

1. **原车音频架构**：25 扬声器 7.1.4 / 24 独立声道 / 2016W；AudioFlinger 17 路 HAL 总线，`bus0_media` 与 `bus1_navigation` 物理分离；原厂 NXP Equalizer/Virtualizer/BassBoost + Meridian/NXP DSP + `amp_controller.so`；3DA 直出 `bus10_3da_out`（dev 29）。
2. **原厂可写面**：反射 HMS AudioControl SDK（`AudioControlManagerAdvanced` / `EqualizerManager` / `SoundFieldManager` / `SoundEffectManager` 等）已实测可写 surround 2/3/5/7、9 段 CUSTOMIZE、balance/fader、headrest、loudness、smartVolume、soundSim 等；`AudioEffect` session0、`AudioSystem.setParameters`、horizon、`/cust`、`/dev`、root 全判死。
3. **自研调音链**：云屿进程内 float PCM 上的 10 段 biquad + 空间层 + 双段动态 + 5ms 前瞻限幅 + AutoEQ 12 段 + 随速/等响 + 三道曲线守卫；BS.1770-4 响度监视；458/463/464/489 多次按实测重编。

## E. 三音源与云屿音乐线

- 选型：云屿 CloudIsle（MIT，Kotlin + Compose + Media3 1.7.0，自带网易云源与 float AudioProcessor 插入点）四项全过；QueMusic（C++20/Qt 工具链）、Rhine 增强版（版权锁）、RMD4A（arm64 Qt + MediaPlayer 无 PCM 插入点）、YesPlayMusic（GPL-3.0 + Flutter）、yaym（音源须出网）、LingMusic（无源码/无 float 通路）全部淘汰。
- 现状 496：三音源（网易/QQ/酷狗）、H5 主导界面、自研 AVTR DSP、Space 5 档、AutoEQ、人声平衡、车调助手；QQ 只保留 Q001 全景声 5.1，Q000/Q003/Q005/DTS/杜比/A000 等已下线。
- 详见 `02-cloudisle-playbook.md`、`04-sources-and-qq-tiers.md`。

## F. QQ 车机版 3.18 / 注入 / 卡片线

- 改包 3.18 → V19：新界面 + 云屿调音 + DTE 推送跑通第一道门，死在第二道门 `carmediaui` 签名白名单（非 root 不可解）。
- 官方 3.18 + 桥接 App `com.cloudisle.cardbridge`：NotificationListener 读 MediaSession，反射 `IntelligenceApiManager.notifyMediaInfo/notifyPlayState`，载荷包名报 `com.tencent.qqmusiccar`；服务端不校验调用方 uid 与所报包名的对应关系——成品已出待装车验收。
- SuperSound3 音效链、反射 `SuperSoundManager.A()` / `V(EqSetting)` 上车 `ok=true`、可达/不可达矩阵、native 参数 taxonomy 均已成文；云屿自研 DSP 已绕过这条注入线，但知识保留。
- 详见 `05-qq-car-injection-card.md`、`archive/qq-card/`。

## G. 空间音频 / 开源参考线

- 华为音乐 `libaisar.so`（MCR，多声道渲染器）确定是 App 进程内原生自渲染，不走系统 Spatializer；QQ 车机版内嵌 Google Resonance Audio + 可能的索尼 360RA HRTF。
- 结论：车舱 RT60 0.15–0.21s，不叠长混响；只做 mid/side 宽度（S ≤ +3dB → width ≤ 1.4125）、侧低频回中置、频变宽度、高度层；不做假 7.1.4 对象渲染、不做 HRTF/逐座 FIR。
- 详见 `06-spatial-and-dsp-references.md`。

## H. 新工程线 xiaota-music / AURORA-06

- 本仓库即新工程：`docs/` 方案/契约/裁决/验收；`db/` 结构化知识；`src/engine/` Kotlin 声学引擎 M1a + M1b-2ch（76 单测全过）；`:app/:core/:ui/:feature` 已进 main（M2.2 视觉底座 + 三音源播放核心）；`tools/tuning-solver/` 离线调音求解器（未实现）；`db/resources/` 外部开源资源目录。
- 2026-12-20 实车首轮大测试：3DA 看门狗误判根因与修复、逐项结果已记 `docs/真车大测试_20261220.md` 与 `db/measured/MEA-20261220-01~07`。
- 待办：M1b 剩余（3DA 12ch 直出 / 12 路 DSP 完整链 / 原厂 pin-restore）、MediaSession 与切源保进度、调音求解器、真车验收。

## I. 卡片线 / 其它已闭环的小线

- QQ 媒体卡（Dock 融合智能）：权限模型、`carmediaui` 签名白名单、DTE 服务、五张现场截图、服务端冒烟结论全在 `archive/qq-card/`。
- 网易云 / QQ / 酷狗音质档位与取流实测（Q001/Q003/Q005、酷狗 SSA 30020、QQ 扫码 `p_skey`）。
- 开源自研派生：AMLL 歌词引擎、Raven Ambient 视觉、星空/封面轮播、档案架等 UI 迭代（308–496 版本线）。
- 已死路线清单（别重试）：见 `cockpit/tables/sealed.md`（21 条）与各线文档中的「已判死」小节。
