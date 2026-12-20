---
id: PND-AUDIO-036
title: M1b 新引擎 12 路完整 DSP 链实车落地与验收
type: pending
status: todo
confidence: high
date: 2026-12-20
updated: 2026-12-20
vehicle: R3258H241597
tags: [audio, engine, dsp, m1b, todo]
source: docs/roadmap.md；docs/引擎_真车验收清单_v1.md；对话 2026-12-20
evidence: []
related: [PND-AUDIO-007, PND-AUDIO-014, PND-AUDIO-033, PND-AUDIO-028, PND-AUDIO-001]
owner: AURORA-06 引擎线
---

# M1b 新引擎 12 路完整 DSP 链实车落地与验收

- 目标：把 M1b 剩余部分（3DA 12ch / 12 路 DSP 链 / 原厂 pin-restore）推进到实车验收：`Avtr3daAudioSink`、12 路完整 DSP 链（增益/极性/PEQ/延时/LR24 120 Hz 低音管理/上混开关）、原厂反射封装与自检诊断，接 Media3 ≤8ch PCM 输入；16ch 内部母线含 SpatialPreset→AUX/矩阵映射，仍只出 12ch。
- 当前状态：**todo**（M1b-2ch 已完成，3DA 12ch / 12 路 DSP 链代码已落、仅 JVM 验证未实机）——`docs/roadmap.md`（2026-12-20 main `ee007cb`）记录：M1a 完成；M1b-2ch 落地（AudioTrack 2ch 直出 + Media3 `EngineAudioSink`/`EngineRenderersFactory` + 自检按路由判定，`:engine` 76 项单测，JVM 验证未实机）；原厂 pin/restore 与 M1c 未开始；实车 12ch 仅有 66 包/122,298 帧/2.55 s/underruns=0 旁证，随后 −101，无合法包样本/sha；150 包与 12ch 回采未完成；EngineLabRunner 仍只写 12ch/单通道测试音；未上车。
- 前置条件 / 阻塞：PND-AUDIO-017 车机独占窗口；PND-AUDIO-014/032 的 pin+restore 与 surround 默认值拍板；PND-AUDIO-033 Media3 接入；PND-AUDIO-028 UI 暴露 16ch/SpatialPreset（驻车可编辑、行车只读/锁定）。
- 验收标准（`docs/引擎_真车验收清单_v1.md` 8 组硬门槛全部有实车证据）：
  - 150 包启动自检（约 3.13 s，underrun=0/shortWrites=0/selfTest passed）；
  - 12 路逐通道回采（FL FR FC LFE BL BR SL SR TFL TFR TBL TBR）；
  - 30 分钟长稳；长播 ≥10 min、暂停 15 s、seek ≥10 次、切歌 ≥10 次、手动 3DA↔2ch、通话瞬态回退；
  - 12 路 DSP 逐项（增益/极性/PEQ/延时/LR24 120 Hz）+ 上混 off/safe A/B；
  - 响度参考对照（1 kHz −20 dBFS 误差 <0.1 LUFS）+ 0/60/100 km/h 三档随速；
  - 16ch 内部母线：`SpatialRenderer` 4 预设（DIRECT/CONCERT/CINEMA/AMBIENT）映射到 AUX/矩阵预设，不新增输出路径；AUX1–4 对应前/后/顶棚/低频填充，默认静音；仍只出 12ch；
  - 原厂 12 个 getter 矩阵 + pin/restore 三退出场景（正常退出/强杀/崩溃）。
