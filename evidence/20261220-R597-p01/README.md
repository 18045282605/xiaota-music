# 实车取证 · 20261220-R597-p01 · P0#1 12 路声学定位（阶段一，结论已撤回待复测）

> 归属：云屿测量线（声学测量 / 调音） · 日期：2026-12-20 14:05–14:35（UTC+8） · 勘误：2026-12-20 15:25
> 车辆：R597（车机 `R3258H241597`，Android 12 / API 31，active user 12）
> 状态：**定位结论已撤回 / unverified；PR 转 draft，受控复测前不合并**。原始读数保留，但不得用于回填 `avtr_speaker_layout.json` 或调音。

## 0. 重要勘误（先读）

- 2026-12-20 15:25 复核发现两个关键混杂：① 麦克风 **Loostone PureMic U7Pro-K 是心型指向动圈 K 歌麦**（标称 200 Hz–14.5 kHz），三轮均为用户手持、麦头朝向未固定，1 kHz 左右/前后差会被指向性放大或反转；② 采集期间**原厂声场/DSP 全开**（`surround=2 / spatialEffect=1 / soundSim=10 / specField=3 / sweetSpot=0`），原厂 25 扬声器 7.1.4 可能带座位均衡/声场补偿，12 路直灌 `bus10_3da_out` 是否绕过功放 DSP 未证实。
- 同日后续用户明确坐在**主驾后方左后排**，`rear_left_ear_v2`（本地保存，尚未归档）却测得右路通道更强，与三点位推断矛盾；不能反推用户坐错侧。
- 因此：**撤回 `ch10/ch11 左右对调` 结论**；左/右/后部通道归属全部降级为未验证；详见 `ERRATA.md`。

## 1. 窗口与场景

| 字段 | 值 |
|---|---|
| 场景 | 用户人在车内，手持 **Loostone PureMic U7Pro-K**（WASAPI index 9，48 kHz / 2ch float32，两路同源） |
| 播放 | `com.probe.meas` 12ch 3DA，设备 `bus10_3da_out`；`STREAM_MUSIC=13/15`，`Muted:false` 全程锁定 |
| 测项 A | 三点位 × 12 路短音（1 kHz / ch3 125 Hz，1200 ms，amp=32000）：主驾左耳外侧、副驾右耳外侧、后排中央（两后排头枕之间、人耳高度） |
| 测项 B | 后排中央 12 路 ESS 对数扫频（20–20 kHz，T=10 s，amp=28000，U7Pro 录 15.5 s） |
| 结论摘要 | **已撤回**：原“ch10 副驾比主驾 +8.6 dB、ch11 主驾比副驾 -11.3 dB → ch10/ch11 与 TBL/TBR 对调”不成立为结论。原始 dBFS / tau 读数仅作探索记录；不得当物理映射或调音依据 |
| 未闭环 | 受控复测（全向麦/固定姿态 + 原厂声场旁路 A/B + 左后/右后耳 + 人耳逐路听辨）；25 喇叭物理映射与延时验收（PND-AUDIO-031） |

## 2. 原始数据与归档

- 本目录 `measurement/` 收入核心摘要（4 文件）：`comparison_3pos.csv`、`comparison_3pos.json`、`sweep_summary.csv`、`raw_wav_sha256.txt`；原始读数未删除、未改写。
- 原始 WAV、逐通道详细 `sweep_results.json`、各点位 `summary.json/csv` 与 4 个采集/分析脚本副本保留在 DESKTOP-HMMEEES 本地测量目录，并随下方摘要包外链完整归档；逐文件 sha256 见 `measurement/raw_wav_sha256.txt`。
- 摘要包外链：https://aka.doubaocdn.com/s/XF8vcNIZa1 （`p01_archive_small.zip`，25682 B，sha256 `ea17b7ddf8c4907aa8bf306dd15ac21174a55bc6b5c11bdf5c27936cd2c383ae`）
- 探针 APK：`avtr_meas.apk`（`com.probe.meas`，sha256 `71cf95babb3243fa1b2518a9a170a7663e1f0d9d581fea6e239af4bd5310ec5f`，沿用 `evidence/20261220-R597/README.md`）
- 原厂音频快照：采集时保持原厂（`eqMode=CUSTOMIZE … surround=2 … spatialEffect=1 soundSim=10 specField=3 sweetSpot=0 …`，见 `MEA-20261220-07`）；该状态可能是座位声场补偿混杂，并非“直通”。

## 3. 本目录结构

```
evidence/20261220-R597-p01/
├─ ERRATA.md            ← 2026-12-20 15:25 勘误与降级，先读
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

- U7Pro-K 为心型指向 K 歌麦、未校准、手持朝向未控；短音 dBFS 只能做原始仪器读数，不能据此推断物理左右/前后，更不能回填 speaker layout。
- **ch10/ch11 对调已撤回**，不再作为“待升级强假设”；重新验证须按 `ERRATA.md` 第 4 节受控复测门槛执行。
- 扫频 tau 含固定标记对齐偏置（约 -3 ms 级），只看相对大小；ch10 第二标记相关峰偏弱（约第一段 1.8%–4.5%），已用放宽门限双标记配合解算；ch8 drift -646.8 ppm，tau 不作强结论。以上原始处理均保留，但归类结论降级为 provisional。