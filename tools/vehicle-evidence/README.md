# tools/vehicle-evidence · 实车取证脚本

配合 [`docs/实车测试协作规范_v1.md`](../../docs/实车测试协作规范_v1.md) 使用：把「上车前 runbook → 车上取证 → 数据回传 → 分析闭环」落成可执行脚本。脚本只采证据、出草稿，**不判定发布闸门**。

## 依赖

- bash 4+（Linux / WSL；macOS 建议 `brew install coreutils`）
- `adb` 或 `hdb`（可用 `ADB=` / `--adb` 指定；命令兼容）
- Python 3.8+（仅标准库）

取证根目录默认 `~/vehicle-evidence-runs`，**不允许放在仓库内**（大文件不入库，见规范 §7）。

## 文件

| 文件 | 用途 |
|---|---|
| `collect.sh` | 按场景执行取证：流式 logcat、dumpsys、截图、进程采样，生成 manifest |
| `attach.sh` | 把外部录音 / 录屏 / 追加截图登记进取证包并算 sha256 |
| `verify.sh` | 结构完整性校验：manifest、场景必采文件、日志非空 |
| `analyze.py` | 对照 `golden.json` 出 `analysis/summary.md`、`metrics.json`、`db_draft.md` 草稿 |
| `golden.json` | 金标准可执行副本（44,472 B 包、−20.0±0.1 LUFS 等），与规范 §8.1 同步 |
| `runbook.md.tpl` | runbook 模板，`collect.sh --init` 渲染到 `meta/runbook.md` |
| `lib/common.sh` | 公共函数（adb 探测、目录、dump/截图、manifest） |

## 快速开始

```bash
# 1) 上车前：生成 runbook（不连设备）
tools/vehicle-evidence/collect.sh cold_start --init --operator "张三" --pkg com.cloudisle.music

# 2) 车上：执行（默认新建取证目录；--run 可复用 --init 目录）
tools/vehicle-evidence/collect.sh cold_start --operator "张三"
tools/vehicle-evidence/collect.sh soak --minutes 30 --operator "张三"
tools/vehicle-evidence/collect.sh selftest150 --trigger "am broadcast -a com.xiaota.engine.SELFTEST"
tools/vehicle-evidence/collect.sh capture12ch \
  --tone-cmd "am broadcast -a com.xiaota.engine.TONE --ei ch {ch}" --tone-sec 2

# 3) 回传前：完整性校验
tools/vehicle-evidence/verify.sh ~/vehicle-evidence-runs/<RUN_ID>

# 4) 云端：分析草稿
python3 tools/vehicle-evidence/analyze.py ~/vehicle-evidence-runs/<RUN_ID>
```

## 场景

| 场景 | 脚本参数 | 关键产物 |
|---|---|---|
| 冷启 | `cold_start` | logcat、audio/flinger/telecom、截图、pid |
| 切歌 | `track_switch --count 10` | 首末 flinger、时间线、截图 |
| 通话态 | `incall` | 通话前/中/挂断后 audio+telecom、截图 |
| 切路由 | `route_switch` | 每步 audio/flinger、诊断截图 |
| 30 min 长稳 | `soak --minutes 30` | 全量 logcat、每分钟 flinger/audio/proc |
| 150 包自检 | `selftest150 --trigger ...` | 自检前后 flinger、logcat |
| 12ch 回采 | `capture12ch --tone-cmd ...` | 12 个 marker、measurement WAV |

交互场景（`incall` / `route_switch` / `capture12ch` 无 `--tone-cmd`）会提示人工操作；`--yes` 只用于无人值守的被动采集。

## 目录与退出码

取证包结构、必采清单、脱敏要求见规范 §7。`analyze.py` 退出码：`0=PASS`、`1=FAIL`、`3=BLOCKED/INCONCLUSIVE`；结论只是草稿，写回 `db/` 前必须人工复核并同步 `db/index.json`。

## 边界

- 不改 `src/engine/**`、`src/app|core|ui|feature/**`。
- 不执行 `adb root` / `remount` / `pm disable`；不 `force-stop` 他人应用。
- 不引入 ffmpeg-kit 及 GPL/AGPL 代码；脚本仅依赖 bash、Python 标准库、adb/hdb。
- 日志中的账号 / token / 联系人必须先脱敏再回传。
