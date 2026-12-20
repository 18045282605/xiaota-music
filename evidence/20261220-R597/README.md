# 实车取证窗口 · 20261220-R597

> 归属：云屿测量线（声学测量 / 调音）· 证据类型：实测数据 + 结论
> 依据《实车测试协作规范 v1》（2026-12-20，测试与发布 QA/Release）
> 本目录（evidence/20261220-R597/）随 PR 入库；原始大文件只存外部归档。

## 1. 窗口

| 字段 | 值 |
|---|---|
| 窗口编号 | `20261220-R597` |
| 车辆 | `R597`（短号；完整车号不入库） |
| 日期时间 | 2026-12-20 12:48–13:18（本地时间，UTC+8） |
| 车机 | Android 12 / API 31，active user `12` |
| 角色 | 声学测量 / 调音（云屿测量线，Agent 远程执行，用户授权） |
| 场景 | 车停稳、无人在车；车机内置麦相对频响 A/B；`com.probe.meas` 12ch 3DA ch0 ESS 20–20 kHz / T=6 s / amp=24000；`com.probe.micrec` 内置麦录 13 s（48 kHz mono PCM16） |
| 测试项 | P0 #2 双路径 EQ A/B（13:00–13:06）；P0 #2b 五态 surround 指纹 + 逐态 EQ 门控（13:12–13:18） |
| 结论摘要 | 用户 9 段 EQ **仅在 `surround=1` 生效**；`s2/s3/s5/s7` 全部屏蔽用户 EQ（旧 `EqualizerManager` 与 `AudioControlManagerBasic` 两条 SDK 路径均如此，写入 `ret=true` 且读回已变但无声学响应）；`s2` 不是「旧路径是 UI 镜像」，而是 surround 门控。s1 下两路径声学等效（20–8 kHz max 0.12 dB）。 |
| 未闭环 | P0 #1 12 路短音定位（`PND-AUDIO-004`，需人在车内听音回填 `tones_sheet.csv`）；校准麦复核（`PND-AUDIO-005`）；>10 kHz 外部麦（`PND-AUDIO-023`）；12 路→25 喇叭物理映射 / 延时对齐（`PND-AUDIO-031`） |

## 2. 被测对象（按 sha256 锁定，不以名字/版本号为准）

| 对象 | 字节 | sha256 | 外部位置 |
|---|---:|---|---|
| `com.probe.audiosdk`（新版，`seteq`/`seteqbasic`/`snapshot`/`surround`） | 16881 | `62bb0852d7dd2db57f140840894ffdbd4d39626075f83ab94aa9710c65549121` | `20261220-R597_raw.zip` → `apk/audiosdk.apk` |
| `com.probe.micrec`（内置麦录音探针） | 12785 | `ce6020acf0efbf2a0ef5070ee472ca0ecdfe7ff43297fd3cfa36e0139cc48934` | `20261220-R597_raw.zip` → `apk/micrec.apk` |
| `com.probe.meas`（12ch 3DA ESS 播放探针） | 16881 | `71cf95babb3243fa1b2518a9a170a7663e1f0d9d581fea6e239af4bd5310ec5f` | https://aka.doubaocdn.com/s/UHLM9nDRhO （`avtr_meas.apk`） |
| 原厂音效状态 | — | — | 测试前后 `snapshot` 读回一致：`eqMode=CUSTOMIZE eqPara=[bass0=1,superbass=-1,bass=-1,bassmid=1,mid=1,midtre=1,treble=0,supertreble=0,treble0=0] surround=2 loudness=1 volAdaptive=0 headrest=0 spatialEffect=1 soundSim=10 specField=3 sweetSpot=0 ssAdaptive=1 smartVol=1 mediaFeature=1` |

分析脚本（均在本目录 `measurement/scripts/`）：`analyze_ess.py`、`capture.py`、`analyze_p0_2_builtinmic.py`、`run_p0_2b_5modes_builtinmic.py`、`analyze_p0_2b_5modes_builtinmic.py`。

## 3. 原始证据外部位置

| 包 | 内容 | 字节 | sha256 | 外部位置 |
|---|---|---:|---|---|
| `20261220-R597_raw.zip` | 两轮全部 PCM（6 + 13 条，48 kHz mono PCM16，1248000 B/13 s）、analysis JSON、原始 logcat/protocol、`audiosdk.apk`、`micrec.apk`（共 31 文件） | 16472232 | `c95cebb0d72435e95cd6bcb31e04ce35d4345b7a2f4b0f3db48a1c22aca209f1` | https://aka.doubaocdn.com/s/WCKHhqt1cF |
| `avtrrec_20261219_200642.wav` | 12-19 手机（Xiaomi 15，U7Pro/中心耳位）历史 P0 #2 原始录音，89.216 s | 3321900 | `a17ed3cc8bb4a1a4dfd711505ea0794f6442bbc2b7fc9c0c6a43607c4980825f` | https://aka.doubaocdn.com/s/abrvYSLHDD |
| `avtrrec_20261219_201721.wav` | 12-19 手机历史 P0 #2 原始录音 | 8564780 | `62aad2ebcde9cf10c477785772d34db655e36891a9c64f24e501bcf60904299f` | https://aka.doubaocdn.com/s/Vhe62DPi1e |
| `avtr_meas.apk` | `com.probe.meas` 播放探针 | 16881 | `71cf95babb3243fa1b2518a9a170a7663e1f0d9d581fea6e239af4bd5310ec5f` | https://aka.doubaocdn.com/s/UHLM9nDRhO |

- 整包校验：`meta/package.sha256`（对 `20261220-R597_raw.zip` 的 sha256）。
- 逐文件哈希：`attachments.tsv`；本目录小文件的哈希见 `manifest.sha256`。
- 脱敏说明：`measurement/scripts/` 与 `ch12_baseline_meta.json` 的仓库副本已把本机用户名路径替换为 `<AVTR_MEASURE_DIR>` / `<measurement-raw>` 占位符，逐条原始哈希见 `attachments.tsv`（归档内原件）。
- 12-19 的 U7Pro/手机原始采集目录未重打包，其分析摘要与 CSV 在 `measurement/`（`analyze_multi.py`、`avtr_speaker_layout.json`、`ch12_*`、`channel_*`、`measurement_metadata.json`、`p0_2_eq_overlay_results.json`、`run_p0_1.py`、`run_p0_2.py`、`measure_*.py`、`tones_sheet.csv`、`room_modes_provisional.json`、`target_curve_cabin10_provisional.json`）；旧手机 WAV 已在表中单列。

## 4. 被裁剪 / 未上传

| 文件 | 原因 |
|---|---|
| `p0_2_builtinmic_1300/*.wav`、`p0_2b_5modes_builtinmic_1320/*.wav` | WAV 与已归档的 48 kHz mono PCM16 同数据（仅 WAV 头差异），不重复入库；需要时可从 PCM 重导 |
| 采集时被系统清空的 AUDIOSDK/MICREC logcat | 未能留存原始缓冲；`logcat_audiosdk_roundtrip.txt` 为采集后的回放日志，采集时 `DONE samples=624000` 见 `MEA-20261220-06` / 原始终端记录 |
| `mic_t4.pcm` 等调试残留 | 测试中间产物，未纳入归档 |
| 截图 / dumpsys / 录屏 | 本轮无 UI 观测项，未采集（`screenshots/` 为空；不以截图作证据） |
| 响度（LUFS）、150 包自检、12ch 回采、长稳测试 | 本轮未做，不在本次证据范围；对应待办仍在 `db/` 的 `todo` / `not-tested` |
| 完整 logcat 缓冲 | 仅保留关键 `AUDIOSDK:I` / `EQ_WRITE` 片段（`measurement/logs/`） |

## 5. 本目录结构

```
evidence/20261220-R597/
├─ README.md                 本文件
├─ runbook.md                测试方案与实跑回填（含命令、预期、实际）
├─ summary.md                结论摘要（可脱离 DB 阅读）
├─ metrics.json              机读指标（PASS/FAIL/BLOCKED 等）
├─ db_draft.md               对应 db 条目与变更建议
├─ attachments.tsv           外部附件清单（名称/位置/sha256/字节）
├─ manifest.sha256           本目录全部入库文件哈希
├─ meta/package.sha256       原始整包 sha256
├─ measurement/              分析 JSON、CSV、脚本副本、关键日志
│  ├─ scripts/               5 个采集/分析脚本
│  └─ logs/                  5 份关键 logcat + protocol.txt
└─ screenshots/              空（本轮无截图）
```

## 6. 判定口径

- 测量型证据，不替代发布验收；`PASS` 仅指「达到该测量题设的判定条件」，不表示原厂/整车验收通过。
- 本轮只采信内置麦 20 Hz–8 kHz 的相对差值；内置麦未校准、单次 trial、>10 kHz 有异常跳变（见 `summary.md`），绝对调音值仍待 U7Pro 校准麦复核。
- 12-19 的 `p0_2_eq_overlay_results.json` 与 `ch12_*` 为 provisional / 历史基线：12-19 P0#2 的 +0.18 dB 已由本次 `surround=2` 门控解释；provisional 延时表只能当解析器测试输入，不能当最终调音值。

## 7. 复现入口

- 步骤与命令：`runbook.md`
- 结论与表：`summary.md`
- DB 条目：`db/measured/MEA-20261220-06-builtinmic-eq-ab.md`、`db/measured/MEA-20261220-07-surround-5modes-builtinmic.md`、`db/verified/CON-AUDIO-022-surround-gates-eq.md`、`db/verified/CON-AUDIO-023-eq-active-only-s1.md`
