# 实车 runbook · {{RUN_ID}}

> 由 `tools/vehicle-evidence/collect.sh --init` 生成，执行前请补齐「实际」列与现场信息；规范见 `docs/实车测试协作规范_v1.md`。

## 1. 窗口信息

- 场景：`{{SCENARIO}}` · {{SCENARIO_TITLE}}
- 实车 / 系统：{{VEHICLE}} / Android 12 (API 31) / user 12
- 执行者：{{OPERATOR}}　现场指挥：____
- 日期：{{DATE}}　取证根目录：`{{EVIDENCE_ROOT}}`
- 排他确认（逐项打勾并附证据行）：
  - [ ] 前台只有目标应用（`dumpsys activity activities | grep mResumedActivity`）
  - [ ] 无其他会话 `force-stop` / `pm disable`（logcat grep）
  - [ ] 已通知探针 / 信号调试会话暂停

## 2. 被测对象

- APK：____________________　sha256：____________________　versionCode：______
- 包名：`{{PKG}}`
- 引擎 commit：__________　preset / 测量配置 sha256：__________
- 原厂快照：`meta/oem_snapshot.json`（未生成则先由原厂系统集成角色留底）

## 3. 前置检查

| 检查 | 命令 | 预期 | 实际 |
|---|---|---|---|
| 连通 | `adb devices -l`（或 `hdb`） | 设备在线 | |
| API | `adb shell getprop ro.build.version.sdk` | 31 | |
| 用户 | `adb shell am get-current-user` | 12 | |
| 已安装 | `adb shell pm path {{PKG}}` | 有路径 | |
| 通话空闲 | `adb shell dumpsys telecom` | 无 ACTIVE 通话 | |
| 原厂快照 | `cat meta/oem_snapshot.json` | 已留底 | |
| 驻车 | 车辆 P 挡、驻车 | 是 | |

## 4. 执行步骤

{{STEPS}}

## 5. 取证清单

{{CHECKLIST}}

## 6. 中止与回滚

- 立即中止：AudioFlinger / HAL 崩溃刷屏、连续 FATAL、原厂快照状态不明、抢屏或被 kill。
- 中止后：先保全现场（不 force-stop），记录时间点，再按顺序回滚：
  1. 恢复原厂快照（pin/restore 角色）；
  2. 回滚 APK 到上一版并核对 sha256；
  3. 重启应用，`dumpsys audio` 复核路由；
  4. 在 `meta/status.json` 标注 `result=VOID` 与原因。
