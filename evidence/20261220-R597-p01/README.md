# 实车取证 · 20261220-R597-p01 · P0#1 12 路声学定位（阶段一）

> 归属：云屿测量线（声学测量 / 调音） · 日期：2026-12-20 14:05–14:35（UTC+8）
> 车辆：R597（车机 `R3258H241597`，Android 12 / API 31，active user 12）
> 状态：**阶段一已归档**；后排左右耳复核与 25 喇叭物理映射仍待做

## 1. 窗口与场景

| 字段 | 值 |
|---|---|
| 场景 | 用户人在车内，手持 **Loostone PureMic U7Pro-K**（WASAPI index 9，48 kHz / 2ch float32，两路同源） |
| 播放 | `com.probe.meas` 12ch 3DA，设备 `bus10_3da_out`；`STREAM_MUSIC=13/15`，`Muted:false` 全程锁定 |
| 测项 A | 三点位 × 12 路短音（1 kHz / ch3 125 Hz，1200 ms，amp=32000）：主驾左耳外侧、副驾右耳外侧、后排中央（两后排头枕之间、人耳高度） |
| 测项 B | 后排中央 12 路 ESS 对数扫频（20–20 kHz，T=10 s，amp=28000，U7Pro 录 15.5 s） |
| 结论摘要 | 三点位短音把 12 路分成左/右/后部；**ch10 在副驾右耳比主驾高 +8.6 dB，ch11 在主驾比副驾高 -11.3 dB，提示 ch10/ch11 与标准 TBL/TBR 标签左右对调**；后排中央扫频独立确认 ch4–ch7/ch10/ch11 六路为近端（后部），ch0/ch1/ch2/ch9 为远端（前部） |
| 未闭环 | 后排左耳/右耳复核 ch10/ch11 对调；ch0/ch1 左右分离弱、ch2 主驾左耳偏低原因；ch8 扫频 drift 异常；25 喇叭物理映射与延时验收（PND-AUDIO-031） |

## 2. 原始数据与归档

- 本目录 `measurement/` 收入核心摘要（4 文件）：`comparison_3pos.csv`、`comparison_3pos.json`、`sweep_summary.csv`、`raw_wav_sha256.txt`。
- 原始 WAV、逐通道详细 `sweep_results.json`、各点位 `summary.json/csv` 与 4 个采集/分析脚本副本保留在 DESKTOP-HMMEEES 本地测量目录，并随下方摘要包外链完整归档；逐文件 sha256 见 `measurement/raw_wav_sha256.txt`。
- 摘要包外链：https://aka.doubaocdn.com/s/XF8vcNIZa1 （`p01_archive_small.zip`，25682 B，sha256 `ea17b7ddf8c4907aa8bf306dd15ac21174a55bc6b5c11bdf5c27936cd2c383ae`）
- 探针 APK：`avtr_meas.apk`（`com.probe.meas`，sha256 `71cf95babb3243fa1b2518a9a170a7663e1f0d9d581fea6e239af4bd5310ec5f`，沿用 `evidence/20261220-R597/README.md`）
- 原厂音频快照：本轮未改 EQ/声场，保持原厂快照（`eqMode=CUSTOMIZE … surround=2 …`，见 `MEA-20261220-07`）。

## 3. 本目录结构

```
evidence/20261220-R597-p01/
├─ README.md
├─ summary.md
├─ metrics.json
├─ db_draft.md
├─ manifest.sha256
└─ measurement/
   ├─ comparison_3pos.json / csv
   ├─ sweep_summary.csv
   └─ raw_wav_sha256.txt
```

## 4. 判定口径

- 单只 U7Pro 未校准、手持点位、每路单次有效；短音 dBFS 只能做同点位/同音量下的相对比较，不作绝对声压/调音值。
- 短音三点位只给左右/前后相对证据；**ch10/ch11 对调目前是强假设，待后排左耳/右耳复核后才升级为 verified**。
- 扫频 tau 含固定标记对齐偏置（约 -3 ms 级），只看相对大小；ch10 第二标记相关峰偏弱（约第一段 1.8%–4.5%），已用放宽门限双标记配合解算，结论可用但需复测确认；ch8 drift -646.8 ppm，tau 不作强结论。