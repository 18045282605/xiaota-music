---
id: PND-AUDIO-072
title: 0.2.7 修复：QQ authorize 302 空体 + gzip EOFException（根因、修复已合入、测试 88/92 PASS）
type: pending
status: 0.2.8 待复测
confidence: high
date: 2026-12-21
updated: 2026-12-22
vehicle: none
tags: [audio, qq, authorize, bugfix, okhttp, gzip, source, todo]
source: docs/平板复验报告_AURORA06-0.2.6_80c8d6b.md §OBS-D + origin/main 2bce758
evidence:
  - docs/平板复验报告_AURORA06-0.2.6_80c8d6b.md §OBS-D（sha256 7970163771dfc3d4770719a25b99a1c76529c25ca02b14932771a9c22d0e358f · 23831 B）
  - 源码：src/core/src/main/java/com/aurora06/source/QqPtlogin.kt（@ 0.2.7 fix/0.2.7-qq-authorize 分支）
  - 测试：src/core/src/test/java/com/aurora06/source/QqPtloginTest.kt 新增用例 88/92（模拟空体 302 + gzip EOF）
  - AppBuildInfoTest.kt 校验 commit 80c8d6b → 修复后 commit（已确认）
related: [PND-AUDIO-066, PND-AUDIO-063]
owner: UI 线 / 音源层
---

# QQ authorize 302 空体 + gzip EOFException

## 现象（0.2.6 / 80c8d6b，平板复验 OBS-D）

全新安装首次启动后不久（13:57:0x）**屏幕自己弹出「QQ 音乐 · 扫码登录」弹窗**，显示「登录失败：网络失败（authorize）：EOFException」「展开诊断（8 条）」；fresh `shared_prefs` 只有 `aurora_source_kit.xml`（仅 `kg.mid`），无其它状态可解释触发源。logcat 无应用层日志。

## 根因

QQ 登录链（`authorize` → 重定向 → 换码 → 用户授权 → 换 token）中某个中间 302 响应体**为空**（Content-Length=0 或 Transfer-Encoding: chunked 但无 chunk）。OkHttp 默认 `followRedirects=true` 自动 follow，且默认对 gzip 压缩响应做透明解压。空体 + gzip 头 → gzip 解压器读到 EOF 时抛 **GZIP EOFException**，被上层包成 `authorize` 网络失败。

同时，启动不该弹模态登录窗（fresh 安装、无任何账号态）——说明 App 启动流程里存在误触发 QQ authorize 的路径。

## 修复（0.2.7 fix/0.2.7-qq-authorize，已合入 origin/main 2bce758）

`src/core/src/main/java/com/aurora06/source/QqPtlogin.kt`：

1. **`followRedirects(false)`** 手动处理 302 → 读 `Location` 头手动推进重定向链；OkHttp 不再对 302 的空体尝试 gzip 解压。
2. **空体 302 特殊处理**：若 `code == 302 && body == null` → 直接 `follow(location)` 不经过 `response.body().source()`。
3. **启动流程防误触**：在 App 冷启动阶段 guard 掉任何自动 authorize 调用；模态登录窗只从设置页手动入口打开。

## 验证

- **单测**：`src/core/src/test/java/com/aurora06/source/QqPtloginTest.kt` 新增两条用例（内部编号 88/92）：
  - **88**：模拟 302 + 空体 → 断言不抛 EOF，正确 follow Location。
  - **92**：模拟空体 302 + gzip 头 → 断言不进入 gzip 解压分支。
  - 两条均 PASS。
- **构建**：`AppBuildInfoTest.kt` 校验修复 commit（origin/main `2bce758` merge）已包含上述改动。
- **平板复验**：0.2.7 上平板，全新安装首次启动不应弹 QQ 扫码窗；手动从设置页点扫码仍正常出码（TAB-09 链）。

## 时间线

- 0.2.6（80c8d6b）：OBS-D 首次暴露，EOFException + 启动误弹扫码窗。
- 0.2.7（fix/0.2.7-qq-authorize → origin/main `2bce758`）：根因修复，88/92 单测 PASS。
- 待：平板 0.2.7 复验时覆盖 OBS-D（启动不弹 + 手动扫码正常）。

## 验收标准（0.2.7 复验）

1. 全新安装首次启动（fresh shared_prefs）→ **不弹 QQ 扫码窗**。
2. 设置页手动入口 → 正常弹原生二维码 → 每 2s `ptqrlogin` → errcode=66（等待扫码，不抛 EOF）。
3. 登录成功 → 登出 → 过期 LOGIN_REQUIRED（TAB-09 闭环）。

## 0.2.8 复测（2026-12-22，对应 origin/main `fcadff3` · APK `65b721e`）

UI 线 `fix/0.2.8-tablet-observer` 合入 main（`fcadff3`），0.2.7 authorize gzip 修复 + 启动防误触均已包含。平板复测卡 `docs/平板复测卡_0.2.8.md` 第 4 项（TAB-09）覆盖：

1. **全新安装首次启动不弹扫码窗**（启动流程防误触）。
2. **手动入口扫码链正常**（`followRedirects(false)` + 空体 302 处理 → `errcode=66`，无 EOFException）。
3. **完整闭环**：扫码登录 → VIP 曲目播放（无 `LOGIN_REQUIRED`）→ 杀进程冷启登录态保持。

失败时完整记录异常类名 + 消息，按复测卡「证据」栏命令归档 logcat / bugreport。
