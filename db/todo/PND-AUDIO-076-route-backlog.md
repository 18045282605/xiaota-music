---
id: PND-AUDIO-076
title: 路线/签名/外部集成待办汇总（本版不承诺）
type: pending
status: todo
confidence: high
date: 2026-12-22
updated: 2026-12-22
vehicle: none
tags: [audio, route, signature, oem, system, integration, backlog, todo]
source: QA 测试与发布工程师梳理，基于仓库现状与 ISSUE-03 / CON-AUDIO-012 / docs/裁决_20261220.md
evidence: []
related: [
  CON-AUDIO-004, CON-AUDIO-012, CON-AUDIO-020, CON-AUDIO-021, CON-AUDIO-031, CON-AUDIO-033,
  PND-AUDIO-014, PND-AUDIO-017, PND-AUDIO-052, PND-AUDIO-053, PND-AUDIO-062, PND-AUDIO-066,
  PND-AUDIO-072, PND-APP-001, VEH-AUDIO-005
]
owner: 路线/签名阻塞项由 owner 拍板；engine-only 与 UI 集成项按仓库现有线划分
---

# 路线 / 签名 / 外部集成待办汇总（本版不承诺）

> **读者注意**：本条目是一个「汇总索引」，把仓库当前「做不了 / 被卡住 / 未排期」的事项集中列出，**避免散落在各处被误读为已支持**。每一项用一句话写清：状态、阻塞原因、解锁条件、下一步、责任线。
>
> 「本版」指 xiaota-music AURORA-06 0.2.x 及之前；**下列 8 项本版均不承诺**，不等于永久放弃。详细表格版见 `docs/路线待办_v1.md`。

---

## 1. 纯后台全局调音（全局 AudioEffect / AudioPolicy）

- **状态**：BLOCKED（本版不承诺）
- **阻塞原因**：普通 APK 无法全局截获 / 处理其他 App 的音频流；Android 9+ 限制后台 AudioEffect，车机无 root 也无 `android.permission.MODIFY_AUDIO_ROUTING` / `CAPTURE_AUDIO_OUTPUT`。
- **解锁条件**：成为 `system/priv-app`、改 `AudioPolicy` / HAL 层、或 OEM 签名白名单三选一。
- **下一步**：2 周 `AudioEffect` PoC——在本 App 进程内验证 session 级 effect 是否可用，再决定要不要找 OEM 谈 `priv-app`。PoC 结束前不投入人力。
- **责任线**：owner 决定（需对外协调）。

## 2. 系统级 AudioEffect / AudioPolicy 全局接管

- **状态**：DECIDED_NOT_TO_DO（本版 + 下一版均不承诺）
- **阻塞原因**：需要 OEM 签名 / 系统权限；属于座舱级改动，不是 App 层能解决的。
- **解锁条件**：座舱架构调整或 OEM 另起项目。
- **下一步**：暂不动。把本项目 HYBRID 策略（App 内 pin + restore）写清边界，见 `CON-AUDIO-004` / `PND-AUDIO-014`。
- **责任线**：owner 决定；引擎线守边界。

## 3. 原厂 SDK pin/restore + 16ch 集成

- **状态**：PARTIALLY_DONE（内核已落，主代码未接）
- **阻塞原因**：
  - `FactoryAudioControl.factorySdkAvailable=false` **硬编码**，无真实反射实现（`FactoryAudioControl.kt` / `FactoryPinController.kt` 仅占位）；
  - `src/engine/bus16/` 下 `EngineController` / `FactoryPinController` / `InputRouter` / `Watchdog` 等类在 `EngineImpl` / `M1cThreeDaOutputPort` 主路径中**无人引用**——16ch 内部母线是「离线内核」，12ch 主输出不走 pin/restore；
  - `EngineController` 构造依赖原厂 `AudioControlService`，反射失败直接返回空实现。
- **解锁条件**：原厂接口文档 + 实车 R3258H241597 验证反射调用链；见 `CON-AUDIO-020`（p22 子集可用）、`CON-AUDIO-034`（完整矩阵仍 unverified）、`PND-AUDIO-034`（12 个 ohos.rpc getter 矩阵待补）。
- **下一步**：按 `ISSUE-03` 的 B 路口径执行——**本版明确只做 engine-only 输出链**，16ch 内部母线离线内核作为可选增强，不把 pin/restore 写进 release 验收闸门；把集成边界写进 `docs/引擎契约_v1.md §8` / `PND-AUDIO-054`。
- **责任线**：引擎线（内核） + owner（集成拍板）。

## 4. 12ch / 3DA 实车 A/B + V1–V10 调音迭代

- **状态**：WAITING_FOR_WINDOW
- **阻塞原因**：实车窗口与 probe18 资源被云屿 484/485/488 占用；见 `PND-AUDIO-017`（车机独占时间窗）、`PND-AUDIO-062`（真车验收矩阵）、`VEH-AUDIO-005`（实车环境）。
- **解锁条件**：协调 probe18 停机 ≥2 小时，同车同曲同音量完成 A/B；需外部校准麦（见 `PND-AUDIO-035`）。
- **下一步**：完成后同车同曲同音量对比三组——原厂 2ch 直通 / 我们 3DA flat / 我们 2ch flat，做盲听评分 + 麦克风测量，确认是否能绕开原厂 DSP（HYBRID 还是 Bypass）。
- **责任线**：引擎线（A/B 设计） + 测量线（实车执行） + QA（验收闭环）。

## 5. 需登录 / 许可的外部音源

- **状态**：DECIDED_NOT_TO_DO（无授权链路）
- **阻塞原因**：汽水需登录；Apple Music / Spotify 无公开 API / 许可条款可走；不做逆向。
- **解锁条件**：版权方主动提供合作链路。
- **下一步**：不做；在 UI 层明确这些源「暂不支持」。维持现有 7 源（网易云 / QQ / 酷狗 / 酷我 / 咪咕 / 哔哩哔哩 / 本地）。
- **责任线**：UI 线（源列表展示） + 法务口径（owner 决定）。

## 6. QQ 扫码登录（0.2.8 回归）

- **状态**：BLOCKED_ON_DEVICE
- **阻塞原因**：0.2.7 已修 authorize 302 gzip EOF（`PND-AUDIO-072`），但 0.2.8 真机上扫码链路待复验；平板自动化环境无 QQ 账号（见 `PND-AUDIO-066`）。
- **解锁条件**：QA 在真机上扫码一次闭环；或 owner 给一个测试账号。
- **下一步**：先做 0.2.8 真机复验；若仍失败，转 WebView 自动抓取登录态（不要求用户手动粘贴 Cookie），并把 QQ 源降级为「可选增强」。
- **责任线**：UI 线（扫码 / WebView） + QA（复验） + 音源线（登录态持久化）。

## 7. 正式签名（Android Debug 证书）

- **状态**：BLOCKED_ON_OWNER
- **阻塞原因**：当前 APK 仍是 Android Debug 签名（见 `APK预检_最终版_973bb68_20261220.md`）；无 `keystore.properties`、无生产 keystore。
- **解锁条件**：owner 提供 keystore / 决定签名策略；`keystore.properties` 不得入库，只走 `local.properties` 或环境变量。
- **下一步**：先把 release 构建流程准备好（build.gradle.kts 加 `signingConfig` 占位，读 `local.properties`）；owner 给 keystore 后一轮切换。
- **责任线**：owner（keystore 提供） + 引擎线（构建配置）。

## 8. LX 脚本导入（QuickJS via JNI/NDK）

- **状态**：PLANNED_BUT_UNSCHEDULED
- **阻塞原因**：工作量大——QuickJS 嵌入、JNI 桥、沙箱隔离、Provider 映射、默认关闭交互、release 风险说明；见 `PND-APP-001` / `docs/LX音源脚本_技术方案_v1.md`。
- **解锁条件**：排期 + 六条边界实现（默认关闭 / 二次确认 / 隔离运行时 / 校验与自动禁用 / 一键清除 / 风险说明）。
- **下一步**：不排入 0.2.x；Owner 拍板 0.3 排期时再启动。
- **责任线**：UI 线（Provider / 交互） + 引擎线（JNI 桥 / 沙箱） + QA（边界回归）。

---

## 汇总口径

| # | 项 | 状态 | 本版承诺 | 责任线 |
|---|---|---|---|---|
| 1 | 纯后台全局调音 | BLOCKED | ✗ | owner |
| 2 | 系统级 AudioEffect/AudioPolicy | DECIDED_NOT_TO_DO | ✗ | owner |
| 3 | 原厂 SDK pin/restore + 16ch | PARTIALLY_DONE（内核已落，未接主路径） | ✗（engine-only） | 引擎 + owner |
| 4 | 12ch/3DA 实车 A/B + V1–V10 | WAITING_FOR_WINDOW | ✗ | 引擎 + 测量 + QA |
| 5 | 需登录/许可的源 | DECIDED_NOT_TO_DO | ✗ | UI + owner |
| 6 | QQ 扫码 | BLOCKED_ON_DEVICE | 可修但未闭环 | UI + QA + 音源 |
| 7 | 正式签名 | BLOCKED_ON_OWNER | ✗ | owner + 引擎 |
| 8 | LX 脚本导入 | PLANNED_BUT_UNSCHEDULED | ✗ | UI + 引擎 + QA |

**一句话总结**：8 项里 6 项 BLOCKED / 明确 DECIDED_NOT_TO_DO，2 项有内核但未接主路径或未排期；**本版 0.2.x 不承诺任何一项完成**，对外口径维持「engine-only HYBRID 输出 + 原厂 SDK App 进程内反射子集 + 7 源 + Android Debug 签名」。
