# Runbook · 20261220-R597（P0 #2 双路径 EQ A/B + P0 #2b 五态 surround 门控）

> 回填版：按 2026-12-20 12:48–13:18 实际执行顺序整理；因仓库当时无 `tools/vehicle-evidence/collect.sh`，本轮为人工 adb/HDB 探针流程，原始产物由外部归档 + 本目录摘要补齐。

## 0. 窗口与对象

- 车辆 `R597`，Android 12 / API 31，active user `12`；桌面端 adb 走 USB/HDB。
- 探针：`com.probe.meas`（ESS 12ch 3DA 播放，sha256 `71cf95…`）、`com.probe.audiosdk`（OEM SDK 反射写入，sha256 `62bb08…`）、`com.probe.micrec`（内置麦录音，sha256 `ce6020…`）。sha256 全值见 `README.md`。
- 分析：`measurement/scripts/analyze_ess.py`（1/3-oct，20–8 kHz 为可信区）。

## 1. 前置条件与安全检查

1. 车停稳、点火/媒体上电，确认无人在车（本窗口不做听音项）。
2. `adb devices` 能识别设备；确认 active user：`adb shell am get-current-user` 应为 `12`。
3. 记录原厂音效快照（测试前必做）：
   - 通过 `com.probe.audiosdk` 执行 `snapshot`，抓 `AUDIOSDK:I` 日志，确认与 12-19 基线一致：
     `eqMode=CUSTOMIZE eqPara=[bass0=1,superbass=-1,bass=-1,bassmid=1,mid=1,midtre=1,treble=0,supertreble=0,treble0=0] surround=2 loudness=1 volAdaptive=0 headrest=0 spatialEffect=1 soundSim=10 specField=3 sweetSpot=0 ssAdaptive=1 smartVol=1 mediaFeature=1`。
4. 探针 APK 走 HDB 静默直装（无人在车时 `adb install`/`pm install` 会被拒）：
   - 将 `audiosdk.apk` / `micrec.apk` 推至 `/data/local/tmp/`（本轮使用既有 `/data/local/tmp/directinstallhdb.dex`）。
   - `adb shell "CLASSPATH=/data/local/tmp/directinstallhdb.dex app_process /system/bin DirectInstallHdb5 /data/local/tmp/<apk> 12"`。
   - 复核安装结果（包名、`--user 12`、`lastUpdateTime`）。
5. 安装后确认无遗留调试文件干扰：清掉 `micrec` 文件目录下旧 `mic_t*.pcm`（可选）。

## 2. 采集协议

### 2.1 P0 #2 双路径 EQ A/B（13:00–13:06，6 条）

统一激励：`com.probe.meas` `--es mode sweep --ei ch 0 --ei amp 24000 --ei T 6 --ei f0 20 --ei f1 20000`（ch0 ESS，20–20 kHz，6 s）。
统一录音：`com.probe.micrec` `--es secs 13 --es name <name>.pcm`，48 kHz mono PCM16，每条约 13 s（含播放前 1.5 s 与尾音）。
写入值：`[bass0=3, superbass=0, bass=0, bassmid=0, mid=0, midtre=0, treble=0, supertreble=0, treble0=0]`。

| 序 | 录音名 | surround | 前置操作 | 写入路径 / 值 |
|---:|---|---:|---|---|
| 1 | `p02_orig` | 2 | 无（原厂） | 无 |
| 2 | `p02_old3` | 2 | 无 | 旧 `EqualizerManager`（`seteq`）写 `[3,0…]`，日志 `ret=true`，读回 bass0=3 |
| 3 | `p02_basic3` | 2 | 保持旧3 | `AudioControlManagerBasic`（`seteqbasic`）同值，读回同值 |
| 4 | `p02_s1_orig` | 1 | 切 `surround=1`；basic 恢复原厂 EQ | 无 |
| 5 | `p02_s1_old3` | 1 | 保持 s1 原厂 EQ | 旧路径写 `[3,0…]`，读回 bass0=3 |
| 6 | `p02_basic3_s1` | 1 | 保持 s1 | basic 写同值，读回同值（此条 10–20 kHz 有异常，20–8 kHz 正常） |

每步后由 `audiosdk` 读回快照并记入 `protocol.txt` / `logcat_audiosdk_roundtrip.txt`；拉回 PCM：`adb exec-out content read --uri content://com.probe.micrec.files/<name>.pcm --user 12 > <name>.pcm`（二进制重定向；在 PowerShell 下注意选用字节安全的重定向方式）。分析：`python analyze_p0_2_builtinmic.py` → `measurement/p0_2_builtinmic_analysis.json`。

**预期 / 实际**：
- 预期（旧假设）：旧路径是 UI 镜像，`basic3` 才有响应。实际：s2 下两路径均无响应（old3−orig max 0.23 dB；basic3−old3 max 0.18 dB）；s1 下两路径等效（max 0.12 dB），old3−s1 orig max 3.86 dB。判定 PASS（相对 20–8 kHz）。
- 恢复：13:06:08 `seteqbasic [1,-1,-1,1,1,1,0,0,0]` + `surround=2`，`snapshot` 复核与原厂一致。

### 2.2 P0 #2b 五态指纹与逐态 EQ 门控（13:12–13:18，13 条）

1. 先将 9 段 EQ 写平；依次设置 `surround=1/2/3/5/7`，每态录 `s<s>_flat`（5 条）。
2. 每态用 `AudioControlManagerBasic` 写 `[bass0=3,其余0]` 录 `s<s>_eq3`（5 条）；写后读回并记 logcat；随后 `eqflatbasic` 复原。
3. 对 `s3/s5/s7` 再用旧 `EqualizerManager` 写同值录 `s<s>_old3`（3 条）；写后读回并复原。
4. `protocol.txt` 记录五态顺序；每步写 `ret=true` 并抓 `SNAP[after_eq_basic_write]` 读回（`logcat_eq_gate_s3s5s7.txt`）与旧路径 `EQ_WRITE BASS0(3)`（`logcat_oldpath_s3s5s7.txt`、`logcat_oldpath_s5_recheck.txt`）。
5. 分析：`python analyze_p0_2b_5modes_builtinmic.py` → `measurement/p0_2b_5modes_analysis.json`。

**预期 / 实际**：
- 预期：s2 屏蔽、其余模式（s1/s3/s5/s7）可能都激活 EQ。实际：**仅 s1 激活**；s2/s3/s5/s7 basic max 分别 0.16/0.08/0.07/0.14 dB；旧路径 s3/s5/s7 max 0.13/0.15/0.16 dB；对应 logcat 均 `ret=true` 且读回 `bass0=3`。判定 PASS（相对 20–8 kHz；单次 trial）。
- 恢复：13:16:04 / 13:18:10 两次 `snapshot` 均为原厂快照（`surround=2`、原厂 9 段值），确认已复位。

## 3. 证据落盘

- 每轮 PCM、analysis JSON、原始 logcat / protocol：保存于测量 PC 原始目录，并整体打包为 `20261220-R597_raw.zip`（31 文件，16,472,232 B，sha256 `c95cebb0…`；外部 URL 见 `README.md`）。
- 仓库内只保留小体积摘要：`measurement/`（JSON / CSV / 脚本副本）、`measurement/logs/`（关键 logcat）、`attachments.tsv`、`manifest.sha256`。
- 原始包解压校验：`sha256sum -c meta/package.sha256`（在包所在目录）。

## 4. 回滚 / 中止条件

- 出现异常声响、探针崩溃、`surround` 写入失败、快照无法恢复原厂：立即停止采集，执行第 2.1 节末尾的恢复序列并复核 `snapshot`，记录失败现象；不得在未恢复原厂状态下离车。
- 本轮结束已复核恢复原厂；若后续复测读到 `eqmode/eqPara/surround` 任一与基线不一致，先恢复再重跑，原数据不可用于对比。

## 5. 已知偏差与限制

- 内置麦未校准：只做相对频响，绝对值不可用于调音；`p02_basic3_s1`  >10 kHz 有 +5~+6 dB 异常，`p02_old3` 16–20 kHz 有 −1.4~−2.3 dB 漂移，因此结论严格限于 20–8000 Hz。
- 单次 trial/态，未做重复性；`PND-AUDIO-005` 待每态 2–3 次 + U7Pro 校准麦复核。
- `run_p0_2.py`（12-19 五态脚本）写于 s2 门控发现前，未包含 s3/s5/s7 EQ 门控；本窗口新写 `run_p0_2b_5modes_builtinmic.py` 补齐，旧脚本需按 s2 屏蔽结论改造后再用于正式五态。
- 未执行 `tools/vehicle-evidence/collect.sh`（仓库当时无该脚本）；如需完全按规范自动化，下一窗口补脚本化采集 + 截图/录屏（如涉及 UI）。
