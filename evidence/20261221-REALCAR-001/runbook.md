# 复现与取证手册（Runbook）· 20261221-REALCAR-001

环境：adb `-s R3258H241597`（Win: `C:\Android\sdk\platform-tools\adb.exe`），被测包 `com.xiaota.aurora06`，user 12。以下命令均 `adb -s R3258H241597 shell ...` 开头（简写为 `$`）。

## 0. 前置：停噪声、查焦点

```powershell
am force-stop --user 12 com.avatar06.overlay
am force-stop --user 12 com.huawei.music.auto
dumpsys window | grep -E 'mCurrentFocus|mFocusedApp'
```

> `com.avatar06.overlay` 被停后会自己复活抢焦点（09:43 实测）；每次 tap 前都要再查一次 `mFocusedApp`。`com.avatr.ivi.pet` 每 5 s 播 `piid:991`，停不掉，忽略。

## 1. 安装（HDB 直装，user 12）

车机 `adb install` 被系统策略拦（`INSTALL_FAILED_...`）；用车内已有的 `directinstallhdb.dex` 直装（本包 v2-only 签名）：

```powershell
adb -s R3258H241597 push AURORA06-0.2.1-c35a42f.apk /data/local/tmp/aurora06-0.2.1.apk
adb -s R3258H241597 shell "CLASSPATH=/data/local/tmp/directinstallhdb.dex app_process / DirectInstallHdb /data/local/tmp/aurora06-0.2.1.apk 12"
```

（`directinstallhdb.dex` 与 `audioprobe*.dex` 位于证据包 `snippets/`。）

## 2. 冷启计时（RC-005 / RC-905）

```powershell
am force-stop --user 12 com.xiaota.aurora06
$t0 = Get-Date; am start -W --user 12 -n com.xiaota.aurora06/.MainActivity | Select-String 'Status|TotalTime|WaitTime'; ((Get-Date) - $t0).TotalMilliseconds
```

实测：1687 / 1414 / 1368 ms（RC-005）；`pm clear` 后 1686 ms（RC-905）。

## 3. 3DA 建轨 / 自检 / 播放取证

```powershell
# 建轨参数（RC-101/102）
logcat -d -t 3000 | Select-String 'Avtr3DA|requestMask|halMaskKnown'
# -1003 原始行（ISSUE-01）
logcat -d -t 3000 | Select-String 'onAudioException|Buffer_Timeout|errorCallbackFromNative|restoreTrack_l|AT::remove'
# 引擎自检 3 次（RC-201）：先点「引擎自检」按钮，再抓：
logcat -d -t 4000 | Select-String 'Avtr3DA|12ch 3DA16|Skipped'
# 播放时 AudioFlinger 3DA DIRECT 线程（RC-506）
dumpsys audioflinger | Select-String '3DA|AudioOut_43D|0x3d000001'
# 播放状态（piid / started / deviceId 29）
dumpsys audio | Select-String 'xiaota|piid:2207|started'
```

UI 点击用 `input tap`；页面结构用 `uiautomator dump /sdcard/window_dump.xml && adb pull`（见 `snippets/ui_*.xml` 坐标）。

## 4. 原厂快照（RC-003 / RC-908）

```powershell
# 只读探针 audioprobe2.dex 读原厂 117 项 getter → stdout 快照
adb -s R3258H241597 shell "CLASSPATH=/data/local/tmp/audioprobe2.dex app_process / Audioprobe2" > oem/initial_snapshot_r1.txt
# 重复 3 次去 @hex 地址归一化后 diff（应 0 差）
```

解析脚本：`oem/parse_snapshot.py`；前/后对比：`oem/initial_snapshot.json` vs `oem/final_snapshot_raw.txt`（245 行一致）。

## 5. 音量（RC-904）

```powershell
cmd media_session volume --stream 3 --set 0  ; cmd media_session volume --stream 3 --get
cmd media_session volume --stream 3 --set 39 ; cmd media_session volume --stream 3 --get
cmd media_session volume --stream 3 --set 15 ; cmd media_session volume --stream 3 --get
```

## 6. 清理 / 恢复

```powershell
# 被测包：force-stop + 清数据（保留安装）
am force-stop --user 12 com.xiaota.aurora06
pm clear --user 12 com.xiaota.aurora06
# 删除车机临时快照
rm -f /data/local/tmp/RC-908_snapshot.txt /data/local/tmp/RC-908_snapshot.err
# 如需恢复 overlay：
am start --user 12 -n com.avatar06.overlay/.OverlayActivity
# 华为音乐恢复：设置→应用 或 am start --user 12 -n com.huawei.music.auto/.MainActivity
```

## 7. 证据打包校验

```bash
unzip 20261221-REALCAR-001_full.zip -d .
cd 20261221-REALCAR-001
sha256sum -c manifest.sha256   # 113 项，0 错
```

> 说明：全量包 `manifest.sha256` 113 行（除 manifest 自身外全部文件）；`attachments.tsv` 登记 34 个 ≥100 KB 文件；`metrics.json` schema `realcar.v1` 103 条。仓库小文件树 zip（78 文件）用的是 77 行精简 manifest（剔除了 3 个被 `.gitignore` 的探针 dex 与 2 张小 PNG）。
