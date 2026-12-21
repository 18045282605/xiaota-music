---
id: PND-AUDIO-066
title: TAB-09 QQ 登录 BLOCKED（无 QQ 凭据）— 原生扫码 HTTP 200/errcode=66 正常，未见 104009
type: pending
status: todo
confidence: medium
date: 2026-12-21
updated: 2026-12-21
vehicle: none
tags: [audio, qq, login, qrcode, tablet, qa, blocked, source]
source: docs/平板验收报告_0.2.4_be525a1.md
evidence:
  - docs/平板验收报告_0.2.4_be525a1.md §TAB-09（sha256 ca418296ccd66c94f83f8fda334b24c8b6259909318228e18187dfce6793c024 · 27671 B）
  - C:\Users\hjklu\carwork\_aurora_qa_024\evidence\TAB-09_qq-login.png
  - C:\Users\hjklu\carwork\_aurora_qa_024\evidence\TAB-09_qq-login-diag.png
  - C:\Users\hjklu\carwork\_aurora_qa_024\evidence\TAB-09_qq-webview-fallback.png
related: [CON-AUDIO-008, PND-AUDIO-040, PND-AUDIO-063]
owner: QA / 测试与发布线
---

# TAB-09 QQ 登录 BLOCKED（无 QQ 凭据）

## 现象（0.2.4 / be525a1，平板验收）

- 原生扫码弹窗正常显示二维码，每 2s 轮询一次 `ptqrlogin`。
- `ptqrshow` → HTTP 200 363ms。
- `ptqrlogin` 每 2s → HTTP 200 / `errcode=66`（等待扫码）。
- **未出现 `104009 invalidq`**（与上一轮已知风控现象不同，本轮平板网络下原生扫码链路正常）。
- WebView 兜底页可正常打开（QQ「快捷登录」页）。

## BLOCKED 原因

自动化环境无 QQ 账号可扫码/确认，也无 Cookie 可贴 → 「登录成功后行为」「登录态过期 LOGIN_REQUIRED 显式」两项无法验证。

## 关键观察

原生扫码链路本身未挂（HTTP 200 / errcode=66），`CON-AUDIO-008` 记录的 104009 风控只在上一轮特定网络/设备触发；本轮平板环境下 QQ 原生扫码可工作，但因无凭据无法走完闭环。

## 复验条件

1. **人工介入**：用真实 QQ 手机账号扫一次码并在手机上确认登录。
2. 或**提供有效 Cookie**：可在 UI 里粘贴后验证登录态。
3. 登录成功后重跑 TAB-02 QQ 曲目（应有权益时能播放高码率）与 TAB-04 的 `LOGIN_REQUIRED`。

## 验收标准（0.2.6 复验）

- 扫码登录成功后头像/昵称显示在「设置 → 账号登录 → QQ」。
- 登录态下点 QQ VIP 曲目：不再触发 `LOGIN_REQUIRED`/`104003`，能正常播放高码率或全景声档位。
- 登出 / Cookie 过期后：错误显式（`LOGIN_REQUIRED`），App 不崩溃。

## 时间线

- 0.2.4（be525a1）：BLOCKED，原生扫码链路正常但无凭据。
- 0.2.6：需 QA 人工介入扫码，或开发提供贴 Cookie 入口。本条目不是 P0 阻塞（与 P0-6 / TAB-10 不同），不计入 NO-GO 放行闸门，但建议 0.2.6 一起复验闭环。
