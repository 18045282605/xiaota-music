---
id: PND-AUDIO-004
title: P0 #1 短音定位 / 12 路→25 喇叭物理映射（阶段一结论已撤回，待受控复测）
type: pending
status: todo
confidence: high
date: 2026-12-20
updated: 2026-12-20
vehicle: R3258H241597
tags: [audio, 3da, localization, pending, todo]
source: 交接回复_云屿调音_给AURORA06_20261220.md
evidence: ["evidence/20261220-R597-p01/ERRATA.md", "evidence/20261220-R597-p01/measurement/comparison_3pos.json (sha256 33c2b6d46cebe7b1f6fa4ec115062332f6c2f473b96b0bb6934a527fca801e49)", "evidence/20261220-R597-p01/measurement/sweep_summary.csv (sha256 d331fbd74ca7767a2850f28fa0482b3cf56d0249e62f7c5fb6bbc6bfdd3c05dd)", "外部归档 https://aka.doubaocdn.com/s/XF8vcNIZa1 (含 sweep_results.json)"]
related: [MEA-20261220-08, PND-AUDIO-031, PND-AUDIO-002, MEA-20261219-02, CON-AUDIO-012]
owner: 云屿调音/测量线
---

# P0 #1 短音定位 / 12 路→25 喇叭物理映射

- 目标：12 路逐路短音定位 + 回填 `avtr_speaker_layout.json` 的 `physical` / `delay_ms`。
- **2026-12-20 15:25 状态回退**：`MEA-20261220-08` 阶段一原始读数保留，但定位结论全部降级为未验证，`ch10/ch11 左右对调` 撤回。原因：U7Pro-K 为心型指向 K 歌麦、手持朝向未控；原厂声场/DSP 未旁路（可能按座位补偿）；同日左后排复测右路更强，与推断矛盾。详见 `evidence/20261220-R597-p01/ERRATA.md`。
- 当前状态：**todo**——不得用阶段一材料回填 physical / delay_ms；不得引用“ch4/6/8/11 左、ch7/9/10 右、ch10/ch11 对调”等表述作为结论。
- 复测门槛（全部完成才可升级）：
  - 全向测量麦优先；手机方案须固定支架、固定朝向、关闭降噪/增强处理，仅做相对差分；若仍用 U7Pro 至少麦头竖直朝上并记录，禁止手持偏向一侧；
  - 原厂声场开启/关闭（或拉平）A/B，前后记录并恢复原厂快照；
  - 左后耳、右后耳、后排中央同姿态复测；
  - ch10/ch11 及 ch4/5、ch6/7、ch8/9 逐路人耳听辨并独立记录；
  - ch0/ch1 左右分离弱、ch2 主驾左耳偏低、ch8 扫频 drift 异常、ch10 第二标记偏弱一并复测。
- 验收标准：12 路逐一可辨、方位有记录、physical 全回填、延时实测复核；完整 25 喇叭映射与延时验收见 `PND-AUDIO-031`。