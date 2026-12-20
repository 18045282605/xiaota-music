---
id: VEH-AUDIO-005
title: 系统集成环境与装包通道（车机/平板、user 12、HDB 直装）
type: interface
status: unverified
confidence: medium
date: 2026-12-20
updated: 2026-12-20
vehicle: R3258H241597
tags: [audio, integration, install, environment]
source: docs/云屿496_移交说明_v1.md（项目负责人移交）；对话 2026-12-20 给原厂系统集成工程师的建议（未实测复核）
evidence: []
related: [CON-AUDIO-003, CON-AUDIO-005, CON-AUDIO-007, CON-AUDIO-020, CON-AUDIO-029, CON-AUDIO-030, CON-AUDIO-032, CON-AUDIO-033, MEA-20261220-03, MEA-20261220-08, PND-AUDIO-016, PND-AUDIO-043]
owner: 原厂系统集成工程师
---

# 系统集成环境与装包通道

## 两套环境

- **车机 `R3258H241597`**：Android 12 / API 31 / 活跃用户 **12** / 无 root / `installpolicy=4`（建议原文口径）。
  - 既有佐证：`docs/真车大测试_20261220.md` 记 R3258H241597 / Android 12 (API 31) / 活跃 user 12；`docs/裁决_20261220.md` 记无 root 与平板差异；`knowledge/01`、`knowledge/07` 记 `installpolicy=4`。`installpolicy=4` 目前只见于知识库笔记，db 内无原始命令回显。
- **平板 `0701205041A00540`**：没有 `com.huawei.hmsauto.audiocontrol`、没有 `bus10_3da_out`。
  - 既有佐证：`docs/裁决_20261220.md`、`docs/引擎_真车验收清单_v1.md` 已明确该差异；`MEA-20261220-08` 记录 477 在平板只能 2ch 回退。
  - 已装云屿 496 测试包（`docs/云屿496_移交说明_v1.md`：`com.cloudisle.music`，versionCode 496 / `1.9.8-own.496`，minSdk 26 / target 35，sha256 `01e0278c…c7037e03`，平板已装可看）。
- **要求**：App 在任何环境都要自动探测能力并降级 2ch，不能崩。`docs/裁决_20261220.md` 已把「平板无原厂 SDK / 无 3DA，自动降级 2ch」列为硬口径；《云屿496_移交说明_v1.md》的「必须带走的坑」再次明确「平板无原厂 SDK/3DA 要自动降级不能崩」。AURORA-06 新 App 尚未在平板/车机实测。

## user 12

- 所有 `pm/am/settings` 命令一律带 `--user 12`；活跃用户不是 0，启动服务、授权、清除数据时最容易漏（建议原文）。
- 既有佐证：`MEA-20261220-03` 记实车活跃 user 12；`VEH-AUDIO-002` 已记录音权限带 `--user 12`；`PND-AUDIO-017` 记 `pm enable --user 12`。

## 安装 / 更新通道

- **唯一装包通道**（建议原文，与 `knowledge/02`、`knowledge/07` 一致）：

  ```bash
  CLASSPATH=/data/local/tmp/directinstallhdb.dex app_process /system/bin DirectInstallHdb5 <apk> 12
  ```

- `adb install` / `pm install` 一律被拦为 `INSTALL_FAILED_ABORTED`（建议原文；`CON-AUDIO-005` 记 adb install 一直 `INSTALL_FAILED_ABORTED: User rejected permissions`；`knowledge/07` 记被 `installpolicy=4` 拦）。
- 直装器 `/data/local/tmp/directinstallhdb.dex` 不要删。
- 既有成功记录：`CON-AUDIO-005` 记 2026-12-20 12:48 用同一通道装入新版 `com.probe.audiosdk`（16881 B，`lastUpdateTime=2026-12-20 12:48:22`）；`MEA-20261220-03` 记 488（84,098,762 B，sha256 `a8d0dbe641ef08012893c6b61a900abe37b22e77cfee57843601ea98e9321c28`）HDB 直装 user 12 OK（11:09:18）。
- 同 keystore 覆盖装保留登录态；换签名前先 `pm uninstall --user 12`（建议原文，`knowledge/02` §5 同）。
- 装完用 `aapt2 dump badging` 核版本号，**不信文件名**；包传完 CDN、装完车机后按惯例删本地与设备临时 APK，只留链接和 sha256（建议原文，`knowledge/07` 同；`docs/roadmap.md` M6 也写清理临时 APK、保留 `directinstallhdb.dex`）。

## 明确判死的原厂路线（移交说明 v1）

- 《云屿496_移交说明_v1.md》明确“原厂死路别再试”：**`AudioEffect session0`、`AudioSystem.setParameters`、horizon、`/cust`、root**。
- 逐条机理与更多死路（`setSweetSpot(1)`、`setSmartVolumeMode(0)` 绕开、`ExciterEnable`、`AudioRecord UNPROCESSED`、共享 AudioTrack 跨线程 write 等）见 `CON-AUDIO-032`、`VEH-AUDIO-002`、`knowledge/03` §3.5；本条不重复展开。
- 移交说明的其它“必须带走的坑”：3DA dev id 29 不能写死（`PND-AUDIO-045` / `VEH-AUDIO-001`）、写失败 / 6 s 看门狗锁 2ch（`CON-AUDIO-013` / `PND-AUDIO-045`）。

## carmediaui 白名单

- 原车卡片 / 桌面的 `carmediaui` 白名单是签名墙（官方 QQ 也被判 fake），不归系统集成解决，也不要去试（建议原文）。
- 既有佐证：`knowledge/05` 记 `CarMediaUI: AppWhiteConfigManager com.tencent.qqmusiccar is fake`、非 root 重签名改包永远上不了卡片；`knowledge/03` §3.5、`knowledge/07` §9 列为已判死。
- 媒体键、蓝牙控制、通知栏由 MediaSession 正常提供即可（`docs/AURORA-06_总体方案_v1.0.md` 媒体会话口径；新 App 未实测）。

## 未确认点

- `installpolicy=4`、`aapt2` 校验、同 keystore 保留登录态 / 换签名先卸载，在 db 中均无本次原始 logcat / 命令回显。
- AURORA-06 新 App 在平板无 SDK / 无 3DA 环境下的自动降级尚未实机验收。
- 本条为建议口径入库；补齐原始日志 + sha256 后可再评估是否升级 `verified`（参照 `CON-AUDIO-005`、`MEA-20261220-03` 的取证方式）。
