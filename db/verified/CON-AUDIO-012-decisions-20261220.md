---
id: CON-AUDIO-012
title: 12-20 技术裁决与两线当前口径（ffmpeg-kit 不带 / 16ch 仅内部母线 / pin+restore）
type: conclusion
status: verified
confidence: high
date: 2026-12-20
updated: 2026-12-20
vehicle: none
tags: [audio, decision, architecture, scope, conclusion]
source: docs/裁决_20261220.md
evidence: ["docs/裁决_20261220.md", "docs/引擎契约_v1.md", "docs/引擎_真车验收清单_v1.md", "外部: 交接回复_云屿调音_给AURORA06_20261220.md"]
related: [CON-AUDIO-004, CON-AUDIO-010, CON-AUDIO-011, PND-AUDIO-014, PND-AUDIO-015]
owner: 引擎线
---

# 结论（当前口径 / 已拍板）

- **方案 v1.0 通过评审**，两线并行在 xiaota-music 合并：声学引擎线负责 `src/engine/**`、`tools/tuning-solver/**`、`docs/引擎*.md`、`docs/裁决_*.md`；UI/播放核心线负责 `src/app/**`、`src/core/**`、`src/ui/**`、`src/feature/**`。依赖单向 `app/core/feature/ui → engine`；接口以 `docs/引擎契约_v1.md` 为准
- **5 处修订**：① M1 先 Kotlin 基线（C++ 性能替换保留）；② ffmpeg-kit 默认不带（GPLv3、84 MB；Q003 留云屿 484）；③ AudioTrack dev id=29 不写死，按 `AudioDeviceInfo.address` 含 `bus10_3da_out` 查找；④ 引擎输入 ≤8ch PCM（CON-AUDIO-010）；⑤ 真车项拆到 `docs/引擎_真车验收清单_v1.md`，平板无原厂 SDK / 无 3DA 设备
- **原厂叠加 = HYBRID / FACTORY_IN_CHAIN**（CON-AUDIO-004）：启动显式 pin 后级（9 段全 0 写回读 + 写定 surround 写回读 + 其余开关快照）+ 退出/崩溃恢复原厂快照；原厂快照/恢复从可选升 M1 必做真车项
- **16ch 口径两线一致**：对方 16ch 只做内部母线，主输出始终 12ch；我方不用 16ch 输出、暂不接入 16ch 实验协议
- **provisional 数据只做解析器测试输入**，不做调音值：avtr_speaker_layout.json（延时来自 U7 Pro 中心耳位换算，physical 全 TBD）、target_curve_cabin10_provisional.json、room_modes_provisional.json（90.3/118.3/149.1 Hz 几何估算）
- **分工**：P0 #1 12 路 ESS + 短音定位、12→25 喇叭映射、P0 #2b surround 复测归测量/云屿线；G0 残留「写 CUSTOMIZE → 立即测」归 AURORA-06 线（p22）；pin/snapshot/restore 进引擎归引擎线；16ch / SpatialRenderer 实车 A/B、Media3 接入归对方
- **踩坑清单（已实测）**：12ch Vorbis→1ch 静音；12ch WAV ExoPlayer `Invalid audio buffer size`；`cloudisle://track/...` 无 VIEW intent-filter，不能 adb 深链点歌；车机 logcat 主缓冲仅 ~20 s，必须 PC 端 `adb logcat -v time > file` 流式抓；同机探针/shell 会抢前台、force-stop、disable-user，UI 自动化须独占时间窗
