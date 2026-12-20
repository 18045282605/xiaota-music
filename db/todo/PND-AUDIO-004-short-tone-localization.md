---
id: PND-AUDIO-004
title: P0 #1 短音定位 / 12 路→25 喇叭物理映射（阶段一已完成，待复核与映射闭环）
type: pending
status: todo
confidence: high
date: 2026-12-20
updated: 2026-12-20
vehicle: R3258H241597
tags: [audio, 3da, localization, pending, todo]
source: 交接回复_云屿调音_给AURORA06_20261220.md
evidence: ["evidence/20261220-R597-p01/measurement/comparison_3pos.json (sha256 33c2b6d46cebe7b1f6fa4ec115062332f6c2f473b96b0bb6934a527fca801e49)", "evidence/20261220-R597-p01/measurement/sweep_summary.csv (sha256 d331fbd74ca7767a2850f28fa0482b3cf56d0249e62f7c5fb6bbc6bfdd3c05dd)", "外部归档 https://aka.doubaocdn.com/s/XF8vcNIZa1 (含 sweep_results.json)"]
related: [MEA-20261220-08, PND-AUDIO-031, PND-AUDIO-002, MEA-20261219-02, CON-AUDIO-012]
owner: 云屿调音/测量线
---

# P0 #1 短音定位 / 12 路→25 喇叭物理映射

- 目标：12 路逐路短音定位 + 回填 `avtr_speaker_layout.json` 的 `physical` / `delay_ms`。
- **2026-12-20 阶段一完成**（`MEA-20261220-08`）：
  - U7Pro 三点位短音（主驾左耳 / 副驾右耳 / 后排中央）12 路全部有效，音量锁定 13；左侧偏强 ch4/6/8/11，右侧偏强 ch7/9/10，后部 ch4/5/6/7/10/11。
  - 后排中央 12 路 ESS（T=10 s）确认 ch4/5/6/7/10/11 为近端（后）、ch0/1/2/9 为远端（前）；ch3 LFE 额外约 +9.25 ms。
  - **ch10 副驾比主驾高 +8.59 dB、ch11 主驾比副驾高 -11.30 dB：强烈提示 ch10(TBL)/ch11(TBR) 左右对调**，待后排左耳/右耳复核升级。
- 仍待做：
  - 后排左耳/右耳复核 ch10/ch11 对调；
  - ch0/ch1 左右分离弱、ch2 主驾左耳低 17 dB、ch8 扫频 drift 异常、ch10 第二标记偏弱待复测；
  - 12 路→25 喇叭物理归属与 `delay_ms` 回填验收（`PND-AUDIO-031`）。
- 验收标准：12 路逐一可辨、方位有记录、physical 全回填、延时实测复核。