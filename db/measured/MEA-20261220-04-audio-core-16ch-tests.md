---
id: MEA-20261220-04
title: AURORA-06 audio-core 16→12 渲染与 16ch 单测/构建记录
type: measurement
status: verified
confidence: high
date: 2026-12-20
updated: 2026-12-20
vehicle: none
tags: [audio, 16ch, unit-test, build]
source: aurora06/HANDOFF.md
evidence: ["外部: /home/user/Doubao/chats/38461143341889794/aurora06/audio-core/src/main/kotlin/com/aurora06/audio/", "外部: /home/user/Doubao/chats/38461143341889794/aurora06/audio-core/build/test-results/", "外部: /home/user/Doubao/chats/38461143341889794/aurora06/app/build/outputs/apk/debug/app-debug.apk"]
related: [CON-DSP-001, CON-AUDIO-010, PND-AUDIO-019, PND-AUDIO-020]
owner: AURORA-06 引擎线
---

# 实测/构建记录 · 2026-12-20 audio-core 16→12

- 测试命令：`JAVA_HOME=/home/user/tools/jdk17 ./gradlew :audio-core:test --no-daemon --max-workers=2 --offline`
- 结果：**41/41 通过**（AuroraAudioEngineTest 14、BiquadTest 6、SafeUpmixTest 4、SpatialRendererTest 6、ThreeDa16ProtocolTest 4、ThreeDaPacketAssemblerTest 5、ThreeDaProtocolTest 2）
- 构建：`:app:assembleDebug` 成功；APK `app/build/outputs/apk/debug/app-debug.apk`（约 31 MB）
- 范围：仅 JVM 单测与构建，未装车、未做 16ch/SpatialPreset 实车 A/B（见 PND-AUDIO-019）
