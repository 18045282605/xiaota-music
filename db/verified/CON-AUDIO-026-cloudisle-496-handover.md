---
id: CON-AUDIO-026
title: 云屿旧壳已到 496，AURORA-06 以新旧接力接替
type: conclusion
status: verified
confidence: high
date: 2026-12-20
updated: 2026-12-20
vehicle: none
tags: [audio, version, baseline, migration, conclusion]
source: knowledge/02-cloudisle-playbook.md
evidence: ["knowledge/02-cloudisle-playbook.md（§3 版本线：495 恢复人声平衡/AutoEQ 入口，496 AutoEQ 重启持久化；496 已装平板实测）", "knowledge/README.md（云屿最新 versionCode 496 / 1.9.8-own.496）", "docs/裁决_20261220.md（迁移基线口径）"]
related: [CON-AUDIO-012, PND-AUDIO-036, PND-AUDIO-014, MEA-20261220-03]
owner: 引擎线 / 项目线
---

# 结论

**云屿旧壳（`com.cloudisle.music`）版本线已走到 496（`1.9.8-own.496`）；新主体 AURORA-06 与它是「新旧接力」关系，不是另起炉灶。迁代码与已验证资产以 496 为准，即基线 = 「云屿 484 + 495/496 修补，以 496 为准」。**

- 484 是最后一次真车大测试（R3258H241597）的基线；485–496 在其上迭代，495/496 已从 CDN 装平板实测。
- 495 补回音效页入口：人声平衡（`#os-rider-btn` / VocalRider）与 AutoEQ 入口（`#os-autoeq-btn`）。483–484 音效页改版把旧 EQ 面板 CSS 隐藏，导致这两个入口消失。
- 496 在 `HomeShelfScreen.kt` 启动时按 `cloudisle.audio` 的 `eq_auto_on` / `eq_auto_name` 恢复 AutoEQ，实测「开启→重启仍在→关闭恢复」。
- 迁移口径：以 496 源码与参数为准；484 的真车结论与验收不撤销，但不得再把「云屿 484」当作最终迁移基线。
- 云屿工程为只读参考，不引入、不修改其源码；本仓库只保留结论与参数，不复制工程。

## 工程含义

- 迁移时按 496 的 `AvtrDspEngine` / `Avtr3daAudioSink` / `OriginalSound` / `VocalRider` / `AutoEq` 等实现对齐，避免把 484 旧音效页缺失（人声平衡、AutoEQ 入口）当成现状。
- 旧壳继续冻结，只做回退与参数来源；新功能只落 AURORA-06（见 PND-AUDIO-036）。
