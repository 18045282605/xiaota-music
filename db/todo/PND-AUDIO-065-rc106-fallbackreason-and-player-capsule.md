---
id: PND-AUDIO-065
title: TAB-10 / RC-106 diagnosticsJson 缺 fallbackReason + 播放页顶栏无路由胶囊 — 平板 0.2.4 阻塞项
type: pending
status: todo
confidence: high
date: 2026-12-21
updated: 2026-12-21
vehicle: none
tags: [audio, diagnostics, rc-106, ui, capsule, tablet, qa, todo]
source: docs/平板验收报告_0.2.4_be525a1.md
evidence:
  - docs/平板验收报告_0.2.4_be525a1.md §TAB-10（sha256 ca418296ccd66c94f83f8fda334b24c8b6259909318228e18187dfce6793c024 · 27671 B）
  - C:\Users\hjklu\carwork\_aurora_qa_024\evidence\TAB-10_RC-106_diagnostics.json
  - C:\Users\hjklu\carwork\_aurora_qa_024\evidence\TAB-10_RC-106_page-1..5.png
related: [PND-AUDIO-063, PND-AUDIO-056, CON-AUDIO-028]
owner: UI 线 / 诊断契约
---

# TAB-10 / RC-106 diagnosticsJson 缺 `fallbackReason` + 播放页顶栏无路由胶囊

## 现象（0.2.4 / be525a1，平板验收）

### 1. diagnosticsJson 缺 `fallbackReason`

设置页引擎诊断 JSON 原文：
```json
{"apiVersion":3,"route":"STEREO_2CH","routingMode":"AUTO","engineMode":"HYBRID","sampleRate":48000,"packetsWritten":0,"underruns":0,"shortWrites":0,"lufs":-120.0,"truePeakDb":-120.0,"factorySdkAvailable":false,"activePresetId":"flat","lastError":null}
```

**有**：route / packetsWritten / underruns / shortWrites / lufs / truePeak。
**缺**：`fallbackReason`。

降级原因只在 JSON 上方文字行 `降级原因：3DA output unavailable…` 与自检行可见，JSON 本身未暴露。

### 2. 播放页顶栏无路由胶囊

- 播放页顶栏只有 歌词|队列 与 驻车/行车 控件；**没有 `STEREO FALLBACK` 或 `12CH · 48K · 3DA` 胶囊**。
- 等价降级文案在播放页左栏（`degraded · STEREO FALLBACK` + `2ch 降级` + 原因）。
- 资料库 / 音源 / 调音 / 设置 四页顶栏均正确显示 `STEREO FALLBACK`。

## 判定

- **diagnosticsJson 缺 `fallbackReason`**：命中测试卡失败判据「诊断缺关键字段」→ FAIL。修复直接，把设置页那条降级原因字符串放进 JSON。
- **播放页顶栏无路由胶囊**：RC-106 口径要求「五页顶栏一致」，当前播放页让位给歌词/队列控件。二选一：补一枚顶栏胶囊；或在设计文档明确「播放页以左栏降级区为等价文案」并更新测试卡。

## 时间线（RC-106）

| 版本 | 状态 |
|---|---|
| 0.2.4（be525a1） | FAIL：diagnosticsJson 缺 `fallbackReason`，播放页顶栏无胶囊 |
| 0.2.5（修复包） | 已补 fallbackReason + 播放页胶囊（待核对具体 commit） |
| 0.2.6 | 复验 PASS 才能放行车机测试 |

## 验收标准（0.2.6 复验）

1. 设置页 diagnosticsJson 包含 `fallbackReason: "3DA output unavailable: …"`（或等效字符串）。
2. 播放页顶栏显示 `STEREO FALLBACK` 胶囊（或按新测试卡口径以左栏为等价文案，需 RC-106 文档同步）。
3. 五页顶栏路由状态一致（均为 `STEREO FALLBACK`，无 `12CH · 48K · 3DA` 绿灯成功态）。
4. diagnosticsJson 其余字段完整、无敏感信息。

## 复验方法

- JSON 字段：在设置页点诊断 → 复制原文 → 搜索 `fallbackReason` key 或解析 JSON 校验 schema。
- 播放页胶囊：打开播放页 → 顶栏截图 → OCR / 文本提取核对。

## 0.2.6 复验（80c8d6b）— 追加 2026-12-21

> 原文不动。完整记录见 `docs/平板复验报告_AURORA06-0.2.6_80c8d6b.md` §阻塞 2·3（sha256 79701637 · 23831 B）。

### TAB-10 diagnosticsJson 含 fallbackReason — **PASS**

```json
{"apiVersion":3,"route":"STEREO_2CH","routingMode":"AUTO","engineMode":"HYBRID","sampleRate":48000,"packetsWritten":0,"underruns":0,"shortWrites":0,"lufs":-120.0,"truePeakDb":-120.0,"factorySdkAvailable":false,"activePresetId":"flat","lastError":null,"fallbackReason":"3DA output unavailable: no output device with address containing bus10_3da_out or AudioTrack(ENC=1001, 48000, 12ch) open failed"}
```

- 14 字段齐全；`fallbackReason` 非空（127 字符），指向正确降级原因；无敏感信息。
- 证据：`TAB-RC106_diagnostics.json` · `rc106_p5.xml`

### RC-106 五页顶栏路由胶囊 — **PASS**

| 页 | 顶栏胶囊 | 证据 |
|---|---|---|
| 播放页 | `STEREO FALLBACK` [2124,205][2440,250]（**0.2.4 缺失，已补**） | TAB-RC106_page1-player.png |
| 资料库 | `STEREO FALLBACK` | TAB-RC106_page2-library.png |
| 音源 | `STEREO FALLBACK` | TAB-RC106_page3-sources.png |
| 调音 | `STEREO FALLBACK` | TAB-RC106_page4-tuning.png |
| 设置 | `STEREO FALLBACK` | TAB-RC106_page5-settings.png |

五页均无 `12CH · 48K · 3DA`。

### 时间线（追加）

- 0.2.6（80c8d6b）：TAB-10 / RC-106 复验 PASS，0.2.4 两处阻塞均确认修复。
