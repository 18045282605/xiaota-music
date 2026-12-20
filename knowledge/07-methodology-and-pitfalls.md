# 07 · 方法论、验收口径与踩坑速查

> 面向下一次开工：先读这页，再进各专题。原则来自 `cockpit/tables/principle.md`、`archive/audio-notes/`、技能 `avartr06-kb-governance` / `avartr06-build-verify` / `avartr06-hard-boundaries` / `github-remote`。

## 1. 十二条工程原则（P1–P12，全部有代价教训）

1. **P1 共享状态只有一个所有者**：层/可见性/相机 mask/门态/挡位视觉都是全局状态；允许谁改谁兜，最好不给第二所有者。
2. **P2 传标量不传坐标**：能换 0–1 比例/枚举/事件就别传绝对坐标；跨口径先声明基于整幅 2560 还是 3D 可视区 1420–2540，只转换一次。
3. **P3 刷新率是数据属性不是 UI 属性**：直改（≥10Hz 不补间）/短补间（1Hz 200ms）/慢补间（0.2Hz 400ms）/事件即推/预测类不跳。
4. **P4 变化藏在运动里**：换层/换材质/换 UI/换蒙版排在镜头运动 35–45% 处；镜头没动就直接换。
5. **P5 两条管线不打架**：发光/光晕/接触阴影/NOA 环/车道柔边走 unshaded 手写壳；车漆/内饰/真皮/木纹走 PBR。
6. **P6 降级三级不假装成功**：可用 / 降级可用且标注 / 不可用且不打扰；读不到显示 `--` 不显示 0，`-1` 是未知不是 0。
7. **P7 层级靠明度，边界靠 1px 内高光**：四级明度 `#06090d/#0d131b/#141c26/#1b2531`；圆角 24/16/12+胶囊；禁彩色描边/四层卡/渐变遮罩/逐浮层调圆角/blur 动画。
8. **P8 减法优先于加法**：任何「再加一层」先答砍什么。
9. **P9 没有灰度的性能优化没有退路**：每个重负载必须有开关。
10. **P10 结论要有两个数字**：一个真值一个噪声底，差值 ≤ 噪声底才算无损。
11. **P11 交付物即证据**：文件名 + 字节数 + SHA/版本号（aapt2 dump badging，不看文件名）+ 机位参数，少一件退回。
12. **P12「不做」也是裁决**：写下理由，否则半年后被重新提。

## 2. 取证与验收口径

- **先证伪再挖算法**：5 分钟对照实验能否掉 80% 假设（渠道/dex/manifest/账号/签名）；一个 A/B 胜过十小时静态读混淆代码。
- **三重建账**：官方原包 vs 仅重签 vs 改包；或 原厂态 vs 加 DSP vs 直通，同机同网同状态。
- **同响度 A/B**：电平匹配（±12dB 封顶）+ ΔLUFS 同屏 + True Peak；只调 EQ 也改响度；sample peak 可能比 true peak 低 3.11dB。
- **只看差分不看绝对值**：车内手机麦 >5k 个体差 ±5dB、20–100Hz 位置敏感 2–3dB；车机自测麦 >10kHz 截止；驻车关窗关空调 U 盘 WAV 音量 60% 头枕位，3 次均。
- **实车优先**：能用真机（RMX3551 等）或真车（R3258H241597 / 平板 0701205041A00540）就在真机验；平板能验项与真车项分开；车机麦/笔记本麦收录不到时换外接麦或手机录。
- **验收不许自判**：独立工程线复核；包文件名与内容错位是历史教训（`ComposeLab_7.7.0_256.apk` 实际 7.6.5）。
- **证据四件**：路径 + 字节数 + SHA256（MANIFEST 索引同时记 SHA1 前 8）+ 原始日志/截图。大文件不入库，记链接 + sha256。
- **拿到实测要写成数值+单位+来源+日期**；没做完的写 status（unverified / not_tested / todo），不猜不静默改写旧结论。

## 3. 知识库（db/）写法

- 规范 `db/schema.md`：front matter 必填 `id / title / type / status / confidence / date / updated / tags / source / evidence`。
- ID：`<VEH|MEA|CON|PND>-<AUDIO|DISPLAY|SYS|SIG|APP|UI|PLAY|DSP|MISC>-序号`；实测 `MEA-YYYYMMDD-NN`。
- 状态目录：`verified/`、`unverified/`、`not_tested/`、`todo/`；`vehicle/` 原车接口，`measured/` 实测；状态升级要移文件并改 `index.json` 的 path 与 counts（同 commit）。
- 一结论一条目；ID 终身不变；被推翻保留旧条目并在正文顶部写「已被 <ID> 推翻（日期）」；不写密钥/token/账号/手机号。
- `db/index.json` 的条目数组键是 `entries`；当前 72 条（37 verified / 4 unverified / 13 not_tested / 18 todo）。
- 旧通用库 `cockpit/阿维塔座舱知识库.db` 是另一套（39 表）——知识归档用，不替代 `db/`。

## 4. 车机（阿维塔 06，Android 12 / API 31 / user 12 / 无 root）

- 设备：车机 `R3258H241597`（另有 4S 等机器）；活跃用户 **12**；所有 pm/am/settings 带 `--user 12`。
- 装包唯一通道：`CLASSPATH=/data/local/tmp/directinstallhdb.dex app_process /system/bin DirectInstallHdb5 <apk> 12`；`adb install`/`pm install` 被 `installpolicy=4` 拦。直装器 dex 不要删。
- **adb root/su/remount/setprop 不可用**（Enforcing，ro.debuggable=0）；不要再用。
- 投副屏：`am start --display 1` 被 DisplayControlPolicy 拦（102）→ `am display move-stack <rootTaskId> 1` 搬任务；浮窗：宿主先起、`setLaunchDisplayId(1)+NEW_TASK` 或进程内 `addView type 2038` + 换 WM 上下文取 window 写回 `f.d`；`remotescreen` 当前 disable-user，恢复 `pm enable --user 12 com.avatr.ivi.remotescreen` + `am start --user 12 --display 1 -n .../.RemoteScreenActivity`。
- 日志：`logcat -c` 清 main 缓冲会报 failed，别依赖；用 `logcat -s CloudIsleTune:*`、`logcat -s AvtrEQ` 精准抓；QQ 原生音效静默，logcat 看不到。
- 无障碍：`input tap` 仅 shell；控车走原车 Dock 入口 + 坐标点按（`control` 表 119 条），不是产品级注入。
- 车控死路：无 car_service；8 个车控 Provider not exported；`hwcarcontrol` 352 组件 exported=0；`hosauto` 全 stub；座椅/方向盘加热等读不到；无车外温度/IMU/增程器/油量/能耗；`/proc/stat` 不可读；Filament 车模黑屏；华为 SR 感知在智驾私有域。完整 21 条见 `cockpit/tables/sealed.md`。
- 导航：百度 22.2.1.64 改包被 Sagittarius v6 加固判死；高德 b6/百度改包属另一条线，打包装完/传 CDN 后删本地 APK 与手机临时包。

## 5. WebView / CDP / 截帧取证坑（云屿 H5 车机）

- CDP 的 abstract socket 随 WebView 主进程轮换：**每次连前重查 `devtools_remote` pid 并 remove/add `adb forward`**；页面内等待用 `setTimeout`，不要「嵌套箭头 Promise + requestAnimationFrame」（该 WebView 报 SyntaxError）。
- `flyTo` / 相机直改 `ms=0` 会短路只改变量不画帧；必须 `ms>0` 飞行为落位触发渲染，否则 `screencap` 是冻结旧姿态。
- WebGL `readPixels` 必须用物理坐标（CSS 坐标 × canvas 物理尺寸/CSS 尺寸）；Surface 失同步时 `render` 后立即 `toDataURL` 从 GL 缓冲直出帧（或 `screencap` 前强制重绘）。
- MANIFEST 索引：SHA256 与 SHA1 前 8 双记。
- H5 是当前云屿界面主战场：改界面改 `assets/home/{index.html,home.js}`，原生 Compose 屏基本不挂载；桥接命令别猜，先看 `AndroidShelf` / `home.js` 现有桥。

## 6. 音频实测踩坑（本轮新增）

- 笔记本/内置麦收音差：左后座（主驾后侧）测 1k 校准音收不到/很小，先查系统音量（360 等会把音量自动调小，恢复到 13 后仍怀疑 1k 收不到）；摆位用户确定在主驾后左后，不要弄反。最终改手机/外接麦测试。
- 车舱左右响度差：右侧更大可能是原厂 DSP/EPS 优化保证双耳听感，也可能是摆位/麦克风指向；别直接归因单个原因，需要受控复测。
- 旧样本可复用：平板 QQ 登录 104009 invalidq 时，用保存的 `q003_12ch_30s.wav` / FLAC 样本离线复核（ffprobe/ffmpeg/SVD/声道相关）。
- 多声道真伪判据：逐样本声道差（max abs diff）、SVD 秩、单声道电平 dBFS、L/R 相关、响度差（LUFS）；标签不等于真。
- 换档/换源测试：平板与真车风控不同；测 QQ 档位要在车机或换出口；切档后看实际命中档、回落提示与标签是否跟随。

## 7. 构建与交付

- 云屿编译：Windows 宝宝机走物理路径 `E:\车机工程\carwork\caroverview` + `gradle --no-daemon`（`caroverview/sdk` 是 Mount Point，C: junction 下 AGP 删中间文件失败）。
- 出包：`versionCode` 每改必升，`versionName = 1.9.8-own.<code>`；装完自检版本号（aapt2 badging）；CDN 传完留 URL + sha256；本地 APK、设备/手机临时包用完删（偏好）。
- GitHub：仓库 `18045282605/xiaota-music` 公开；本机 git remote 可推；`gh` 未登录、api rate-limit 满时用 git；绝不把 cookie/token/keystore/手机号推上去；推送前 `git ls-remote` 与远端核对；p01 等证据分支先看远端是否已有同结论再决定推不推。
- 文档语言中文、命令/路径保留 ASCII；`docs/README.md` 新增文档要补一行索引。

## 8. 常用命令卡片

```bash
# 知识库/索引现状
python3 - <<'PY'
import json;d=json.load(open('db/index.json'));print(len(d['entries']),d['counts'])
PY

# 通用座舱库统计（cockpit）
python3 - <<'PY'
import sqlite3
c=sqlite3.connect('knowledge/cockpit/阿维塔座舱知识库.db')
for (t,) in c.execute("select name from sqlite_master where type='table' and name not like 'sqlite_%' order by name"):
    print(t, c.execute(f'select count(*) from "{t}"').fetchone()[0])
PY

# 车机直装（user 12）
# adb shell "CLASSPATH=/data/local/tmp/directinstallhdb.dex app_process /system/bin DirectInstallHdb5 /data/local/tmp/app.apk 12"
# 直装前推送：adb push app.apk /data/local/tmp/app.apk

# 云屿 DSP 自检（无登录态也可）
# adb shell am startservice -n com.cloudisle.music/.playback.PlaybackService -a com.cloudisle.music.SELFTEST

# 云屿注入包广播（历史 QQ 改包线）
# am broadcast -a com.cloudisle.tune.CMD --es cmd status
# am broadcast -a com.cloudisle.tune.CMD --es cmd gains --efa gains 0,0,0,0,0,0,0,0,0,0
```

## 9. 死路/不要再试清单（摘要）

- 音频：`AudioEffect` session0 no-op；`AudioSystem.setParameters` 无效；horizon 普通 App 写不进；`/cust` 只读；`/dev`、`/proc/asound` EACCES；无 root；Exciter/SoundSweetSpot(1)/SmartVolume(0) 返回 false；第三方白名单签名绕过不做。
- 音质：追 Q003 假 7.1.4；ffmpeg GPL 软解 12ch；Q005/DT03/D101/D009/D005 404/104003；酷狗 DSD 流媒体。
- 空间：假 7.1.4 对象渲染、HRTF、逐座 FIR、长混响、LR Haas、FIR 逆、≥6.3k 抬高频。
- 卡片/改包：非 root 重签改包上 carmediaui 白名单；V1 漏洞/假 PM/isSysApp/debug 豁免；老包 3.0.1.57 搬调音；root 动 bootloader。
- 车控/导航：`startActivity` 原车车控页；ContentProvider/hwcarcontrol；百度 22.2.1.64 改包；Presentation/`startActivity --display 1`/`wm size -d 1`；Filament 车模；华为 SR 取感知。
- 完整清单：`cockpit/tables/sealed.md`（21 条）+ `cockpit/tables/pitfall.md`（392 条）。
