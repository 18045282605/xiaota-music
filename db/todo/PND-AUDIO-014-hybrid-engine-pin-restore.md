---
id: PND-AUDIO-014
title: HYBRID 引擎策略落地：启动 pin 后级 + 快照/恢复 + M1b 三规则进新 sink
type: pending
status: todo
confidence: high
date: 2026-12-20
updated: 2026-12-20
vehicle: none
tags: [audio, engine, hybrid, todo]
source: docs/裁决_20261220.md
evidence: []
related: [CON-AUDIO-004, CON-AUDIO-022, CON-AUDIO-023, MEA-20261220-06, MEA-20261220-07, CON-AUDIO-006, PND-AUDIO-011, PND-AUDIO-013, PND-AUDIO-007]
owner: 引擎线
---

# HYBRID 引擎策略落地（xiaota-music M1b/M1c）

- 目标：
  1. 启动显式 pin 原厂后级：9 段全 0 写入并读回 + 写定一个 surround 并读回 + 其余开关快照留底；**原厂不会自动恢复**（实测中断后 EQ 全 0、surround=3，需手动恢复），因此必须带 **dirty journal 启动恢复**；正常流程 **save → pin → 等 100–300 ms → 读回校验**；退出用 **try/finally + shutdown hook** 恢复原厂快照
  2. 把三条规则搬进新引擎 sink：看门狗只在 `playing==true` 计时（play/pause 清零）；显式切路由清 `failedThisBoot`；`setRoute()` 后当前 sink 不符由播放器侧 reconfigure/reload
  3. 原厂快照/恢复从可选升级为 M1 必做真车项
- **2026-12-20 13:00 修订输入（CON-AUDIO-022）**：`surround=2` 本身已屏蔽用户 9 段 EQ（五态 s2/s3/s5/s7 均屏蔽，仅 s1 激活；MEA-20261220-07/CON-AUDIO-023），启动 pin 的首要动作是读回/固定 s2；9 段写平作为切到 s1 时的必要保险。**s2 为候选、s5 不建议、s1 需写平并读回；最终默认值待 owner 拍板。** EQ 结论限 20–8000 Hz（s1 双路径等效 +0.02/0.12 dB；s2/3/5/7 屏蔽 ≤0.23 dB；b8 无数据；Advanced 无 A/B；>10 kHz 内置麦不可信）。
- 当前状态：**todo 未进行**——口径已改（docs/裁决_20261220.md、引擎_真车验收清单_v1.md、真车大测试_20261220.md 已更新并推送），代码未写
- 验收标准：真车 pin 生效（G2 同口径：写全 0 后 EQ 无染色）+ 恢复后读回原快照；新 sink 485 同款冷启/暂停/切歌/seek 不误判
