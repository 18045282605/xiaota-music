---
id: PND-AUDIO-004
title: P0 #1 短音定位 / 12 路→25 喇叭物理映射未做
type: pending
status: not_tested
confidence: high
date: 2026-12-20
updated: 2026-12-20
vehicle: none
tags: [audio, 3da, localization, pending]
source: 交接回复_云屿调音_给AURORA06_20261220.md
evidence: []
related: [MEA-20261219-02, CON-AUDIO-012, PND-AUDIO-015]
owner: 云屿调音/测量线
---

# P0 #1 短音定位 / 12 路→25 喇叭物理映射

- 目标：12 路逐路短音定位（听辨/记录方位）+ 回填 `avtr_speaker_layout.json` 的 `physical` / `delay_ms`
- 当前状态：**not_tested 未实测**——12-19 晚 `run_p0_1.py` 已写好但 ADB 掉线没跑；12-20 车时被通话态/抢屏/看门狗占用
- 现有 provisional 延时表（只可当解析器测试输入，**不可当调音值**）：FL 5.8 / FR 5.0 / FC 5.5 / LFE 0 / BL 2.9 / BR 1.1 / SL 4.9 / SR 0.9 / TFL 3.6 / TFR 0 / TBL 1.4 / TBR 0 ms；上声道 hpf 200 Hz、分频 120 Hz LR24；physical 全 TBD
- 前置条件：车机 R3258H241597 在线 + 安静时段；脚本在离线机 DESKTOP-HMMEEES `C:\\Users\\Administrator\\Doubao\\chats\\2026-12-19\\new-chat-10\\avtr_measure\\`
- 2026-12-20 离线准备完成：`run_p0_1.py` 已修 `--ei freq`（ch3 125 Hz、其余 1000 Hz；此前 `--es` 传 String 会回落默认 1000 Hz）并新增 `--tones-only` 跳过 12 段扫频；听音记录表已生成 `records/phone_p0_1/tones_sheet.csv`（12 行，含 ch/逻辑名/频率/时长/听辨位置/置信度/备注）。脚本 sha256 `d47e768d34bce52e880eb459f2295cbd302e9b771f260fb2d1638a6dd5fa9968`。
- 上车只需：`python run_p0_1.py --tones-only`（约 30 s，脚本只调度不录音），按顺序记下 12 声短音从哪个方位/喇叭出来，回填 `tones_sheet.csv` 即可。
- 验收标准：12 路逐一可辨、方位有记录、physical 全回填、延时实测复核
