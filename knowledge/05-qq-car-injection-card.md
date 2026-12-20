# 05 · QQ 音乐车机版 3.18：音效链 / 注入路线 / 改包与卡片线

> 材料来自 `archive/audio-notes/QQ车机版音效链深扒备忘.md`、`QQ车机版音效资源包深挖备忘.md`、`音效注入QQ车机版路线规划.md`、`archive/qq-card/`（含 01 根因定论、02 改包流水线、可复用知识、handoff README、服务端 uid 校验结论）。
> 结论是历史沉淀：云屿已改走自研底座，但 QQ 侧的可达性矩阵与签名墙结论仍然有效，别重踩。

## 1. QQ 车机版音效链（SuperSound3，壳层可见）

包 `com.tencent.qqmusiccar` 3.18.0.3（versionCode 3180003）；播放走自有 AudioTrack（session 例 24201，usage MEDIA），**不经过 ExoPlayer**。

| 单元 | Param 类 | 可见字段/标识 | 听感 |
|---|---|---|---|
| 10 段图形 EQ | `SuperEq_Param` | `gain_buf[10]`, `gain_len`, `octave`, `start_f`, `window_bits`, `ssId` | 固定 Q 图形 EQ |
| 自定义 EQ | `CustomEq_Param` | 继承 SuperEq | 固定频点，无 Q/频点入参 |
| 3D 环绕 | `Dfx3DSurround_Param` | `"surround"` | 环绕/声场 |
| 混响 | `AlReverb_Param` | decay_time/density/diffusion/early_delay/gain/late_delay/gain/echo/modulation/高低切/air absorption 等 20+ 字段 | 房间混响 |
| 清晰度 | `Fidelity_Param` | `"fidelity"` | 中高频解析 |
| 重低音 | `DfxHyperBass_Param` | `"bass"` | 低音增强 |
| 动态增强 | `DynamicBoost_Param` | `"dynamic"` | 抬弱音（不是压限） |
| 氛围 | `Ambience_Param` | `"ambience"` | 环境感 |
| 耳机 | `DfxHeadphone_Param` / `HeadphoneMatch_Param` | — | 车机不用 |

- 枚举：`SUPERSOUND_NONE_TYPE=-1`、`SURROUND=0x1f4(500)`、`BASS=0x1f5(501)`、`VOCAL=0x1f6(502)`；预设 `STUDIO/WARM/RETRO/WIDE 503–506`；强度 DFX 默认 0.0 范围 0–127，普通参数默认 63.0。
- 原生接口（`SuperSoundJni`）：`supersound_car_effect_set_eq10_value(I [F)I`、`supersound_set_custom_eq_item_param(String F)I`、`supersound_set_editable_effect_param(I String F)I`、`set_editable_effect_bytes_param` / `string_param`、`supersound_set_effect(J I I)I`、`supersound_set_modulator(String D)I`；只读 `get_*_item_list`；内部 `audio_feature_analyzer_*`、`rubber_band_*`、`soundDrive*`、`ae_dispatcher` 不直接调。
- 响度层（独立于 SuperSound）：`LoudnessInsurer`（`libloudnessInsurer.so`，`nInit→nConfig→nProcess→nGetRemainingSamples→nRelease`，16bit/float32/8bit 三变体）+ `VolumeEnhancer`（`nSetScale`）+ `LoudnessInsurerManager.AutoVolume`（远端配置）；外层 `AudioEffectInterceptor` + 策略。
- 反射实拆（3.18.0.3）：单例 `SuperSoundManager.A()`；EQ setter `Manager.V(EqSetting)→boolean`，内部 `Effect.k(EqSetting)→g→SuperEq_Param→l(SSEffect,type=4)`；`unit is null` 返回 false，`ok=true` 仅代表单元已初始化、setter 返回 true，**不等于频响已改**（要 RTA 差分）。

### 1.1 上车实测（2026-12-12，R3258H241597 / Android 12）

- 注入包 `com.cloudisle.tune`：广播 `com.cloudisle.tune.CMD` → `TuneReceiver`；发 `gains` 全 0 → 日志 `CloudIsleTune: applyEq tier=0 ok=true gains=0.0,...` → **EQ 反射链路首次上车跑通**。
- 注入层类：`com.cloudisle.card`（CardBridge/CardDteService/CloudCardService）+ `com.cloudisle.tune`（Bridge/CloudFactoryWrapper/Immersive/MerProbe/MerSpoof/SigCtx/SigPM/TuneInitProvider/TuneReceiver/TuneService），打 `classes7.dex`（50KB），在 `assets` 未打进 `avtr_tuning.json`，T0/T1/T2 当时是旧占位。
- 装配坑：发 `tier 1` 只改 Bridge 静态档，没同步 `TuneService` 的 `target/cur`，ramp 仍推 T0；修复方向是 Receiver/Service 共用同一份档位与目标增益。
- 进程内 QQ 播放在跑，系统 AudioEffect 看不到其单元；`dumpsys audio` 无 Spatializer/head/HRTF → 空间渲染倾向 TENCENT/UWA 自渲染（另有索尼 360RA HRTF provider 线索）。

### 1.2 可达性矩阵（v307 自研链 → QQ 原生）

| 自研环节 | QQ 侧路径 | 可达性 |
|---|---|---|
| 10 段宽刀 EQ、静态曲线 | `set_eq10_value` / EqSetting | ✅ 可达（固定频点 32/62/125/250/500/1k/2k/4k/8k/16k，无独立 Q） |
| 三根窄峰 notch（90.3/118.3/149.1，Q3.5/3.8/4.2） | 无 | ❌ 死路（CustomEq 也不给频点/Q；只能欠压相邻段） |
| 随速补偿 / 音量等响 | 折成按车速格/音量格的 10 段增益表 | ◐ 部分可达（注意别和原厂 AutoVolume 叠） |
| 环绕 / 氛围 | `Dfx3DSurround` / `Ambience` 单参 0–127 | ◐ 只给开关/强度 |
| 混响 | AlReverb 20+ 参数 | ◐ 反射面确认，待车上验生效 |
| 重低音 | HyperBass / SSSuperBass(Gain,FreqCut) | ◐ 可达 |
| 双段动态 / 前瞻限幅 | DynamicBoost 是抬弱音；LoudnessInsurer 不可控 | ❌ 不可达（依赖原厂） |
| 自研早反射/晚混响尾/M-S 宽度/AutoEQ 任意段 | 无 PCM 插入点 | ❌ 不可达 |

### 1.3 全景声 / 环绕参数面（openapi 模型，反射桥可走）

- `SoundEffect51Param`：Distance + 六声道 Weight（LF/RF/Center/Bass/LR/RR）+ frontAngle/rearAngle（共 11 float，effectId 0x327=807）；`SS51Effect` 构造 11 float；参数 key：`Distance, LeftFrontWeight, RightFrontWeight, CenterWeight, BassWeight, LeftRearWeight, RightRearWeight, LeftFrontAngle, RightFrontAngle, LeftRearAngle, RightRearAngle`。
- `SoundEffect3DSurroundParam` distance 0x6e–0x87（默认 0x7b）；`SoundEffect3DParam` distance+speed；`SoundEffectHIFIVenueParam` venue(small/medium/large)，sdkType 0x557(1367)/sdkId 0x29e(670)；`SoundEffectSuperBassParam` gain+freqCut 三预设（NATURAL_IMMERSION 60/16、ULTRA_LOW_SHOCK 80/18、VIRTUAL_SUBWOOFER 60/4）。
- predicate 判定：3D sdkType 1/sdkId 0x10；3DHRMAX 1/0x29f；51 1/0x327；SuperBass 1/0x1f5。
- 天空声道出声链：QQ 全景/定位单元开并给强度 → 原厂上混把信号分到高度声道 → 天空喇叭响（用户实测「全景声一开天空声道就响」）；改原厂 DSP 高度分频/电平/延时仍不可达。
- 资源包 `superSoundV3.zip`：car.json 车型库 modelEQ 全空（音效走远端 AEP）；custom.json 明文 10 段 EQ / 头模宽深 / HRTF 路径；custom_room.json 明文座位级方位角 + 每座 **4096 点 FIR**；IR 二进制（51IR、Live_Stage、Small_Plate、F_Superspace）；`.aep` 预设、`HiFiEffect*.bin` 加密不可读；核心算法在加固 `libSuperSound3.so` / `libAUDIOPROCESSOR.so` / `libmer.so`。
- 资源包结论：只借「干湿/反射/房间三层」「逐座位 FIR 是硬件标定天花板不伪造」「混响走外挂 IR」；不搬厂商系数/预设/商标。

### 1.4 三条注入路线与取舍

- **路线 A（当时主推、已验证一半）**：离线把自研链按「预设×车速×音量」格折成原生 10 段增益表 + 原生单元开关/强度，走反射桥推给 QQ。优点不碰 native；缺点 Q 值/动态/空间不可达。
- **路线 B（未验证重武器）**：hook SuperSound3/TPCore PCM 缓冲回调，把自研 DSP 编进 so 跑。加固/签名风险高；只有 A 听感不够才考虑。
- **路线 C**：替换 QQ 播放 sink——不可行，QQ 不开放。
- 后续实际结果：云屿自研底座（ExoPlayer float PCM）路线胜出，QQ 注入线不再作为主线；知识留档。

## 2. QQ 音乐车机版 3.18 vs 手机版（档位口径）

| 维度 | QQ 手机版（20.0 代） | QQ 车机版（3.18/上代） |
|---|---|---|
| 母带 | 臻品母带 4.0（约 4.6Mbps≈24bit/96k） | 臻品母带（未标 4.0；2024 口径 192kHz，按车型授权） |
| 全景声 | 臻品全景声 3.0（AI 三维轨迹 + 双耳/多通道，最高 9.1.6） | 臻品全景声 7.1.4 特调（上代；通道/渲染为上代） |
| DTS:X | 有（20.0 新增） | 无 |

结论：基线是手机版；车机版整体低一档，但实测车机口径的 5.1（Q001）才是真多声道可用源，手机版对象音频/双耳成品不接（会二次糊声像）。

## 3. 卡片线：为什么改包必死、桥接为什么活

### 3.1 三道门

1. **DTE 第一道门**：`com.tencent.qqmusiccar.third.DteMusicService`（exported，intent-filter 含 `com.huawei.dte.ForegroundNotification`、`com.huawei.intelligencehap.media.slient.launch`）在 `onCreate` 注册 `HwMediaCallback`；系统反向拉 `onGetMediaInfo/onGetPlayState/onPlay/...`。3.18 删了这个组件；补组件需同时有类与运行时库真身（`IntelligenceApiManager` 等在客户端是 `compileOnly` stub，事务码只在服务端 `HwIntelligenceServiceCar` 的 `IntelligenceApiService$Stub`）。
2. **carmediaui 签名白名单第二道门**：`CarMediaUI: AppWhiteConfigManager com.tencent.qqmusiccar is fake`；`o8/b.smali` 取 `GET_SIGNING_CERTIFICATES` → `Signature.toCharsString` → 与白名单官方腾讯证书比对；`isSysApp`（要 FLAG_SYSTEM）/`debug`（要 carmediaui 自身可调试）两个豁免都走不通；白名单受 signature 保护 Provider，shell 写不了。
3. **内容侧降级**：仅重签（resign_only）就会让每日推荐/听书空白，变量就是签名；与渠道号/dex/manifest 无关。

额外验证：VasDolly 渠道 ID `0x881155ff`（本例 10049404）apksigner 重签会丢，`ChannelWriter.addChannelByV2` 可补回且签名仍有效，但渠道不是门禁；native 证书校验在 `libmer.so` → `MerContextProvider`（反射替换 `mContext` 静态字段可改派生 key，但服务端/白名单仍是墙）。

### 3.2 路线 A 改包（V19）判死

已做到：3.18 官方包 + 注入层 classes7/8（新界面保留、云屿调音生效）；补 DTE 服务与回调，推送过第一道门 `DTE_MediaControlConfigManager: com.tencent.qqmusiccar has permission → notifyMediaInfoInner → updateMusicCardMap`；实测止步 `CarMediaUI ... is fake`。**非 root 下重签名改包永远上不了卡片。**

### 3.3 路线 B：官方 3.18 + 桥接 App `com.cloudisle.cardbridge`

- 思路：敲门的人（普通 App）和签名的人（车上官方 QQ）不必是同一个。
- 实现：NotificationListener 读官方 QQ 的 MediaSession；反射 `IntelligenceApiManager.notifyMediaInfo / notifyPlayState`，载荷 `bundleName` 写 `com.tencent.qqmusiccar`；第一道门按载荷包名判（不查签名）→ 过；第二道门查车上 QQ 是官方签名 → 过；黑盒式读取不侵入官方包，改包线的沉浸栏/闪屏 bug 自动不存在。
- 服务端取证（`06b_服务端取证/服务端uid校验结论.md`）：`notifyMediaInfo/notifyPlayState` **不校验调用方 uid 与所报包名的对应关系**，uid 只用算 userId(=12)；唯一门槛 `checkMediaVoicePermission(bundleName)` 纯字符串比对。
- 成品：`03_桥接方案/build/cardbridge.apk` 24,973B，sha256 `00ad4ba2593d926b…`；待装车跑 `install_cardbridge.ps1` 看四条判据：`has permission + notifyMediaInfoInner` 通 / `no permission` 云控没有 QQ / `SecurityException` Binder 另设权限。
- 备份：老包 3.0.1.57 没有新音效引擎与接口，云屿调音挂不上，且老包一动也要重签→回改包处境；不搬。

### 3.4 改包/重签通用工程招

- **三重对照法**：官方原包 vs 仅重签（resign_only）vs 自己的改包，同机同网同状态；resign_only 也坏 ⇒ 变量就是签名。
- **定位 native 证书校验**：`.so` 搜 `getPackageInfo` / `signatures` / `[Landroid/content/pm/Signature;` + `getPackageManager` / `getPackageName` / `getContext` + 内部桥类名（本例 `com/tencent/qqmusiccar/v2/net/cyclone/MerContextProvider`）；grep smali 确认桥梁类无人调；做 A/B 两个包比 MAC 输出确认 key 随证书变。
- **运行时替换 static Context**：反射 `Class.forName(桥类).getField("mContext").set(null, 假ContextWrapper)`（只覆盖 getPackageManager/getApplicationContext）；`Application.onCreate` 会覆盖回真值，需补偿线程盖回（本例 6×1.5s）。
- **抽象类编译绕法**：复制 `android.jar` 删 `android/content/pm/PackageManager*`，塞只声明所需方法的桩 `android_stub.jar`；该类单独 `-bootclasspath android_stub.jar` 编，其余用真 android.jar + `-classpath` 引用，最后 d8 合并。
- **沉浸栏/闪屏**：栏色只听前台窗口声明；`setStatusBarContrastEnforced(false)` + `setNavigationBarContrastEnforced(false)` 显式关（防 Android 12 自动灰黑 scrim）；闪屏病根是 `HIDE_NAVIGATION/FULLSCREEN`，只用 `LAYOUT_STABLE|LAYOUT_FULLSCREEN|LAYOUT_HIDE_NAVIGATION` 清掉 HIDE/IMMERSIVE/LIGHT 位；原车 Dock 层级 241000 vs 第三方 121000，毛玻璃做不到（层级墙）。
- 反抓包常识：QQ 自带网络栈绕过系统代理，`http_proxy`+`adb reverse` 零流量不是配错；要 iptables 透明重定向。
- 改动签名 keystore 仅用于普通 App（桥接等）；该证书已被 carmediaui 判 fake，不要再去签 QQ；不在仓库保存 keystore 或口令。

## 4. 装车与刷机口径（阿维塔 06）

- `adb install` / `pm install` 一律 `INSTALL_FAILED_ABORTED` → 只用 `CLASSPATH=/data/local/tmp/directinstallhdb.dex app_process /system/bin DirectInstallHdb5 <apk> 12`（直装器 dex 保留在 `/data/local/tmp/`）。
- 所有 `pm/am/settings` 带 `--user 12`（活跃用户不是 0）。
- 换签名先 `pm uninstall --user 12`；同 keystore 覆盖装可直装且保留登录态。
- 工具链：编译机用 ECJ 编译、d8、zipalign、apksigner、VaDolly/VasDolly 补渠道；可用 `smali-2.5.2.jar`。
- 验收末尾清理：本地 APK 与手机/设备临时包按偏好删除，只留 CDN 链接与哈希。
- QQ 卡片/沉浸线当时的未闭环尾巴：V6+ MusicAppCallback 未装车；onGetLyric 恒返 null；推荐/听书真车未验；证书伪造下限风险（服务端若另查白名单）。
