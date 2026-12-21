# Runbook · 实车准入 0.2.1 · R3258H241597

> 适用：阿维塔 06（ICHU3200E16-ADV / HWICHU3200E16，Android 12 / API 31，无 root，活跃用户 12）上 `com.xiaota.aurora06` 0.2.1（versionCode 3）的 HDB 直装、取证口径、回退与清理。
> 全部命令在 Windows PowerShell 下用 `$adb = 'C:\Android\sdk\platform-tools\adb.exe'`，设备一律 `-s R3258H241597`。

## 1. 前置与备份

| 项 | 值 |
|---|---|
| 目标 APK | `AURORA06-0.2.1-c35a42f.apk`，13988918 B，sha256 `e0c14b80e669648c2daba83d983fb402833362031c38976ce1bfbf16ff5879d8` |
| 签名 | 仅 v2（无 v1）→ 只能 HDB 直装，`adb install` 会被拦 |
| 回退备份（非官方） | 宝宝机 `C:\Users\hjklu\carwork\_aurora_qa\AURORA06-final-973bb68-rebuild.apk`，sha256 `2e06bda4…45e64`（重建包，仅作配置回退用） |
| 官方 0.2.0 原件 | 973bb68 sha256 `f938ed22…3eeecb`，不在本机，如需回官方版请向负责人要 |
| 原厂快照基线 | `oem/initial_snapshot.json`（basic 18 键 / adv 9 键 / 10 个 EQ 预设，eq_mode=CUSTOMIZE）；原始文本 `oem/initial_snapshot_r1..r3.txt` |

**安装前**：跑一次原厂只读快照（`audioprobe2.dex eqdump`，见 §4），与 `oem/initial_snapshot.json` 对照——一致才继续。
**测试后**：`am force-stop --user 12 com.xiaota.aurora06` → 再跑一次快照 → 与 `oem/initial_snapshot_r1.txt` 去对象地址（`@[0-9a-f]+`）后逐行 diff（本次 245 行逐行一致）。

## 2. 安装（HDB 直装 user 12）

```powershell
& $adb -s R3258H241597 push .\AURORA06-0.2.1-c35a42f.apk /data/local/tmp/aurora06-0.2.1.apk
& $adb -s R3258H241597 push .\snippets\directinstallhdb.dex /data/local/tmp/directinstallhdb.dex
& $adb -s R3258H241597 shell "CLASSPATH=/data/local/tmp/directinstallhdb.dex app_process /system/bin DirectInstallHdb5 /data/local/tmp/aurora06-0.2.1.apk 12"
& $adb -s R3258H241597 shell "dumpsys package com.xiaota.aurora06 | grep -E 'versionName|versionCode|userId|lastUpdateTime'"
```
期望：versionName=0.2.1 / versionCode=3 / userId=10268；安装耗时日志 `session 1840298906, write 13988918 B`。

## 3. 冷启计时

```powershell
& $adb -s R3258H241597 shell "am force-stop --user 12 com.xiaota.aurora06"
& $adb -s R3258H241597 shell "logcat -c"
& $adb -s R3258H241597 logcat -v time -s ActivityTaskManager:I > coldstart.log   # 后台起
& $adb -s R3258H241597 shell "am start --user 12 -W -n com.xiaota.aurora06/com.xiaota.app.MainActivity"
```
取 `Status: ok / LaunchState: COLD / TotalTime: N ms`。本次 1687 / 1414 / 1368 ms。

## 4. 取证口径（可复用）

- **界面结构**：`uiautomator dump /data/local/tmp/ui.xml` → `adb pull`；偶发 null root，重试即可。坐标为 2560×1440 物理像素；左侧导航 x≈118，y：播放 381 / 资料库 551 / 音源 721 / 调音 891 / 设置 1061；调音页「引擎自检」点 (2369, 328)；播放页 上一首 (386,1227) / 播放 (735,1227) / 下一首 (1085,1227)。
- **焦点被抢**：操作前先看 `dumpsys window | grep mFocusedApp`；不是 `com.xiaota.aurora06` 就先：
  `am force-stop --user 12 com.avatar06.overlay` + `am start --user 12 -n com.xiaota.aurora06/com.xiaota.app.MainActivity`。
- **音频取证**：`dumpsys audio | grep -A2 "AudioPlaybackConfiguration.*4207\|piid"`、`dumpsys media.audio_flinger`（看 `AudioOut_43D` 3DA 线程：format 0x3d000001 / 48000 / 12ch / mask 0x2d63f / HAL buf 44472 B）。
- **原厂快照（只读）**：`audioprobe2.dex` 放 `/data/local/tmp/`，`eqdump` 输出全量 getter；`audioprobe2` 结束不自动退出，用 `timeout 20` 或 kill。
- **音量**：`cmd media_session volume --stream 3 --get/--set N`（范围 0..39）。
- **清理数据**：`am force-stop --user 12 com.xiaota.aurora06` → `pm clear --user 12 com.xiaota.aurora06` → 冷启应回资料库初始页（本次 COLD 1686 ms）。
- **崩溃**：`logcat -b crash -d`；本次唯一一条是 `com.huawei.ivcs.dvr:RecordService` FinalizerWatchdog（系统件，非被测包）。
- **录屏**：本车无 `screenrecord`，用 `screencap -p` 序列 + uiautomator dump 替代。

## 5. 回退/退出测试

```powershell
# 1) 停被测包
& $adb -s R3258H241597 shell "am force-stop --user 12 com.xiaota.aurora06"
# 2) 清数据（保留安装，登录态/缓存归零）
& $adb -s R3258H241597 shell "pm clear --user 12 com.xiaota.aurora06"
# 3) 如需回退到重建包（仅当负责人要求）
& $adb -s R3258H241597 push .\AURORA06-final-973bb68-rebuild.apk /data/local/tmp/aurora06-rebuild.apk
& $adb -s R3258H241597 shell "CLASSPATH=/data/local/tmp/directinstallhdb.dex app_process /system/bin DirectInstallHdb5 /data/local/tmp/aurora06-rebuild.apk 12"
# 4) 卸载（可选）
& $adb -s R3258H241597 shell "pm uninstall --user 12 com.xiaota.aurora06"
# 5) 原厂状态复核：快照与 oem/initial_snapshot_r1.txt 归一化后 diff 必须为空
# 6) 车机临时文件清理
& $adb -s R3258H241597 shell "rm -f /data/local/tmp/aurora06-0.2.1.apk /data/local/tmp/aurora06-rebuild.apk /data/local/tmp/RC-908_snapshot.txt /data/local/tmp/RC-908_snapshot.err"
```

**环境还原**：`com.avatar06.overlay` 已被 force-stop，如需恢复原厂浮层：
`am start --user 12 -n com.avatar06.overlay/.OverlayActivity`。
`com.huawei.music.auto` 曾被 force-stop，重开音乐应用即可恢复。
华为 Petal Maps 导航在测试中自动进入又被点「退出导航」退出，当前无导航在跑。

## 6. 本次验证边界

- 没有校准麦/声卡、没有会员账号、没有 U 盘、没有平板；蓝牙通话/语音唤醒/休眠依赖本人（HUM-01…08）。
- 0.2.1 未集成原厂 SDK、16ch 引擎未合入，原厂 HYBRID 与 16ch 相关的 40x/30x 用例无可测对象。
- 0.2.1 构建 commit `c35a42f` 在远端 GitHub 不存在（main=ceb0d58），源码锁定只到基线。
