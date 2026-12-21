---
id: PND-AUDIO-063
title: 0.2.4 平板验收 NO-GO（be525a1）— 阻塞 P0-6 / TAB-10 / TAB-09，待 0.2.6 复验
type: pending
status: todo
confidence: high
date: 2026-12-21
updated: 2026-12-21
vehicle: none
tags: [audio, tablet, qa, acceptance, no-go, todo]
source: docs/平板验收报告_0.2.4_be525a1.md
evidence:
  - docs/平板验收报告_0.2.4_be525a1.md（sha256 ca418296ccd66c94f83f8fda334b24c8b6259909318228e18187dfce6793c024 · 27671 B）
  - 199 个证据文件在 Windows 本机 C:\Users\hjklu\carwork\_aurora_qa_024\evidence\（未入库，仅文件名索引）
related: [PND-AUDIO-064, PND-AUDIO-065, PND-AUDIO-066]
owner: QA / 测试与发布线
---

# 0.2.4 平板验收 NO-GO 总结

## 被测对象

| 字段 | 值 |
|---|---|
| APK | `AURORA06-0.2.4-be525a1.apk` |
| sha256 | `b56a71ca85ea6a80f4b241840e432c6205cd34bab139f96258c543d84f088200` |
| 字节数 | 14,287,918 B |
| 设备 | 小米平板 `0701205041A00540`（Android 17 / API 37） |
| 路由前提 | 全程 `STEREO FALLBACK`（无原厂 SDK、无 `bus10_3da_out`） |

## 六道闸门汇总

| 闸门 | 结果 | 依据 |
|---|---|---|
| P0-1 2ch 有声 | ✅ PASS | 6 个在线源直出 + 本地 2 首 + 多次跨源兜底 |
| P0-2 降级不崩 | ✅ PASS | logcat 34380 行 FATAL/ANR 0 |
| P0-3 降级原因展示正确 | ✅ PASS | `3DA output unavailable: …bus10_3da_out…` 四处可见 |
| P0-4 RC-106 五页胶囊一致 | ⚠️ 带缺陷 | 四页顶栏 ≡ STEREO FALLBACK；播放页顶栏无胶囊（左栏等价文案）；diagnosticsJson 缺 `fallbackReason` |
| P0-5 歌单重启保留 | ✅ PASS | 强杀冷启后 收藏 1 / 最近 3 / QA 自建测试 4 全在 |
| P0-6 ENDED 重播 | ❌ **FAIL** | TAB-06：3 次复现 ENDED 停在末尾 paused，不自动切下一首 |

## 放行结论：平板波 NO-GO —— 0.2.4 不放行上车

**阻塞项**：
1. **P0-6 FAIL**：ENDED 不自动切下一首（三次复现，见 PND-AUDIO-064）。
2. **TAB-10 字段缺失**：diagnosticsJson 缺 `fallbackReason` + 播放页顶栏无路由胶囊（见 PND-AUDIO-065）。
3. **TAB-09 BLOCKED**：无 QQ 凭据，登录后行为/过期 LOGIN_REQUIRED 无法验证（见 PND-AUDIO-066）。

**通过项（9/12）**：TAB-01/02/03/04/05/07/08/11/12。

## 时间线

- 0.2.4（be525a1）：平板验收 NO-GO，阻塞 P0-6 / TAB-10 / TAB-09。
- 0.2.5（修复包）：UI 线已补 P0-6 与 TAB-10 的 fallbackReason / 播放页胶囊（待核对具体 commit）。
- 0.2.6：**平板波是上车前门禁，必须平板 P0 全部通过后才能上车**。本条目（PND-AUDIO-063）作为平板波总表，待 0.2.6 复验 PASS 后关闭，再放行车机测试。

## 复验范围

见 `docs/平板复测卡_0.2.6.md`，必测四项（P0-6 / TAB-10 diagnosticsJson fallbackReason / 播放页路由胶囊 / TAB-09 扫码）+ 必要回归（安装/2ch 降级、七源抽测）。

## 0.2.6 复验（80c8d6b）— 追加 2026-12-21

> 原文 NO-GO 结论不动，此处追加 0.2.6 复验结果。完整记录见 `docs/平板复验报告_AURORA06-0.2.6_80c8d6b.md`（sha256 7970163771dfc3d4770719a25b99a1c76529c25ca02b14932771a9c22d0e358f · 23831 B）。

| 复测卡项 | 0.2.6 复验结果 | 备注 |
|---|---|---|
| P0-6 ENDED 自动切下一首 | 主项 **PASS**；子判据 FAIL → owner 裁定作废 | 三场景自动切歌全过；「ENDED 按播放=重播」与自动切歌互斥（源码 advancing → resolving 守卫吞播放键），owner 裁定「自动切歌取代 ENDED 静止态」是有意设计变更 |
| TAB-10 diagnosticsJson 含 fallbackReason | **PASS** | 14 字段齐全，fallbackReason 127 字符 |
| RC-106 五页顶栏路由胶囊 | **PASS** | 播放/资料库/音源/调音/设置 五页顶栏均 STEREO FALLBACK |
| TAB-09 QQ 扫码登录 | **BLOCKED** | 原生扫码链路正常（HTTP 200 / errcode=66）；无 QQ 凭据，登录后行为无法验证 |
| 回归 1 安装/2ch 降级 | **PASS** | logcat 36334 行 FATAL/ANR 0 |
| 回归 2 七源抽测 | **PASS（附观察）** | 七源都出声；哔哩哔哩一条长标题 NO_STREAM 显式报错（非静默、非卡死） |

### 0.2.6 平板波结论（追加）

**主项 PASS、TAB-09 BLOCKED**，不放行上车；车机波待 3DA 路由验证、原厂 SDK 与签名通路。

- 阻塞 P0-6 / TAB-10 已确认修复；P0-6 遗留子判据 owner 裁定作废，**不作为阻塞**。
- TAB-09 BLOCKED 未闭环（无 QQ 凭据），不计入 0.2.6 NO-GO 闸门但需 QA 下次人工扫码验证。
- 新发现 OBS-B（切源后 seek 用旧时长）、OBS-C（咪咕无时长）、OBS-D（首次启动弹 QQ 扫码 + EOFException）、OBS-F（一次 18.6s ENDED 窗口待观测）→ 见 PND-AUDIO-073/074/072/075。

### 时间线（追加）

- 0.2.6（80c8d6b）：平板复验完成，主项 PASS，TAB-09 BLOCKED；P0-6 子判据 owner 裁定作废。
- 0.2.7（fix/0.2.7-qq-authorize 已合入 origin/main 2bce758）：修复 OBS-D authorize 302 空体 + gzip EOFException（见 PND-AUDIO-072）。
- 车机波：待 3DA/原厂/签名通路就绪后启动。
