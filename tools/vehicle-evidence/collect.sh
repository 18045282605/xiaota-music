#!/usr/bin/env bash
# 用途：实车取证执行器。按场景启动流式 logcat、采集 dumpsys/截图/进程信息，按固定目录归档并生成 manifest。
# 输入：场景名 + 参数（见 --help）；设备通过 adb 或 hdb 连接（命令兼容）。
# 输出：$ROOT/<RUN_ID>/ 取证包（meta/logcat/dumpsys/screenshots/capture/measurement/screen/analysis + manifest.sha256）。
# 用法：
#   collect.sh cold_start --init --operator "张三"          # 只生成 runbook 骨架
#   collect.sh cold_start --operator "张三"                 # 执行取证
#   collect.sh soak --minutes 30 --operator "张三"
#   collect.sh selftest150 --trigger "am broadcast -a ..."
#   collect.sh capture12ch --tone-cmd "am broadcast -a ... --ei ch {ch}"
#   collect.sh --help

set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
# shellcheck source=lib/common.sh
source "$SCRIPT_DIR/lib/common.sh"

REPO_ROOT="$(cd "$SCRIPT_DIR/../.." && pwd)"
CHANNELS=(FL FR FC LFE BL BR SL SR TFL TFR TBL TBR)

usage() {
  cat <<'EOF'
实车取证执行器（AURORA-06）

用法：collect.sh <场景> [选项]

场景：
  cold_start      冷启：force-stop → 启动 → 稳定后采集
  track_switch    切歌：连续 KEYCODE_MEDIA_NEXT N 次
  incall          通话态：通话前 / 通话中 / 挂断后（交互提示）
  route_switch    切路由：AUTO / 3DA / 2CH / AUTO（交互提示）
  soak            长稳：连续播放并按间隔采样
  selftest150     150 包启动自检（需 --trigger 设备端触发命令）
  capture12ch     12 通道逐通道回采（需 --tone-cmd，{ch} 会替换为 0..11）

选项：
  --init              只生成取证目录与 meta/runbook.md，不连设备
  --run <dir>         复用 --init 生成的取证目录
  --root <dir>        取证根目录（默认 $AVTR_EVIDENCE_ROOT 或 ~/vehicle-evidence-runs）
  --operator <name>   执行者
  --pkg <name>        被测包名（默认 com.cloudisle.music；新 App 上线后覆盖）
  --vehicle <vin>     实车标识（默认 R3258H241597）
  --serial <sn>       多设备时指定序列号
  --adb <path>        adb / hdb 可执行文件路径（默认自动探测）
  --minutes <n>       soak 时长（默认 30）
  --interval <s>      soak 采样间隔（默认 60）
  --count <n>         track_switch 切歌次数（默认 10）
  --settle <s>        冷启后观察时长（默认 15）
  --tone-sec <s>      capture12ch 每通道放音时长（默认 2）
  --tone-cmd <cmd>    capture12ch 设备端放音命令，含 {ch} 占位
  --trigger <cmd>     selftest150 设备端自检命令
  --shots             capture12ch 每通道截图
  --note <text>       写入 session.json 的备注
  --dry-run           只打印计划，不连设备、不建目录
  --yes               跳过交互确认（incall / route_switch 仍需人工操作）
  -h, --help          显示帮助

约定：取证目录不得位于仓库内；大文件不入库，见 docs/实车测试协作规范_v1.md §7。
EOF
}

SCENARIO=""
INIT_ONLY=0
RUN_DIR_ARG=""
ROOT=${AVTR_EVIDENCE_ROOT:-$HOME/vehicle-evidence-runs}
OPERATOR=${USER:-}
PKG=com.cloudisle.music
VEHICLE=R3258H241597
SERIAL=${AVTR_SERIAL:-}
ADB_BIN_ARG=${ADB:-}
MINUTES=30
INTERVAL=60
COUNT=10
SETTLE=15
TONE_SEC=2
TONE_CMD=""
TRIGGER=""
SHOTS=0
NOTE=""
DRY_RUN=0
ASSUME_YES=0

while [[ $# -gt 0 ]]; do
  case "$1" in
    --init) INIT_ONLY=1; shift ;;
    --run) RUN_DIR_ARG=${2:?--run 需要目录}; shift 2 ;;
    --root) ROOT=${2:?--root 需要目录}; shift 2 ;;
    --operator) OPERATOR=${2:?--operator 需要姓名}; shift 2 ;;
    --pkg) PKG=${2:?--pkg 需要包名}; shift 2 ;;
    --vehicle) VEHICLE=${2:?--vehicle 需要标识}; shift 2 ;;
    --serial) SERIAL=${2:?--serial 需要序列号}; shift 2 ;;
    --adb) ADB_BIN_ARG=${2:?--adb 需要路径}; shift 2 ;;
    --minutes) MINUTES=${2:?--minutes 需要数字}; shift 2 ;;
    --interval) INTERVAL=${2:?--interval 需要秒数}; shift 2 ;;
    --count) COUNT=${2:?--count 需要数字}; shift 2 ;;
    --settle) SETTLE=${2:?--settle 需要秒数}; shift 2 ;;
    --tone-sec) TONE_SEC=${2:?--tone-sec 需要秒数}; shift 2 ;;
    --tone-cmd) TONE_CMD=${2:?--tone-cmd 需要命令}; shift 2 ;;
    --trigger) TRIGGER=${2:?--trigger 需要命令}; shift 2 ;;
    --shots) SHOTS=1; shift ;;
    --note) NOTE=${2:?--note 需要文本}; shift 2 ;;
    --dry-run) DRY_RUN=1; shift ;;
    --yes) ASSUME_YES=1; shift ;;
    -h|--help) usage; exit 0 ;;
    -*) usage; ev_die "未知选项：$1" ;;
    *)
      if [[ -z "$SCENARIO" ]]; then SCENARIO=$1; shift
      else usage; ev_die "多余参数：$1"; fi
      ;;
  esac
done

[[ -n "$SCENARIO" ]] || { usage; ev_die "缺少场景名"; }
case "$SCENARIO" in
  cold_start|track_switch|incall|route_switch|soak|selftest150|capture12ch) ;;
  *) usage; ev_die "不支持的场景：$SCENARIO" ;;
esac

scenario_title() {
  case "$SCENARIO" in
    cold_start) echo "冷启稳定性" ;;
    track_switch) echo "切歌回归" ;;
    incall) echo "通话态瞬态回退" ;;
    route_switch) echo "输出路由切换" ;;
    soak) echo "长时间稳定（soak）" ;;
    selftest150) echo "150 包启动自检" ;;
    capture12ch) echo "12 通道逐通道回采" ;;
  esac
}

scenario_steps() {
  case "$SCENARIO" in
    cold_start) cat <<'EOF'
| # | 操作 | 命令 | 预期现象 | 实际 |
|---|---|---|---|---|
| 1 | 记录前置状态 | `dumpsys audio` / `media.audio_flinger` / `telecom` | 无通话、无异常线程 | |
| 2 | 冷启 | `am force-stop <pkg>` → `monkey -p <pkg> -c LAUNCHER 1` | 应用拉起 | |
| 3 | 观察 15 s | 自动截图 5 s / 10 s / 结束 | `route=3DA`、无 `code=-101`、DIRECT 12ch 线程在 | |
| 4 | 收尾 | 自动 `dumpsys` + `/proc/<pid>/stat` | underruns=0 | |
EOF
      ;;
    track_switch) cat <<'EOF'
| # | 操作 | 命令 | 预期现象 | 实际 |
|---|---|---|---|---|
| 1 | 确认播放 | 车机界面起播（建议已 `route=3DA`） | 有声、无爆音 | |
| 2 | 连续切歌 | `input keyevent 87` × N（脚本自动） | 每次切歌后 `route=3DA` 不变 | |
| 3 | 收尾 | 自动 `dumpsys` + 截图 | 无 `-101`、`Total writes` 持续增长 | |
EOF
      ;;
    incall) cat <<'EOF'
| # | 操作 | 命令 | 预期现象 | 实际 |
|---|---|---|---|---|
| 1 | 通话前 | 自动 `dumpsys audio` / `telecom` | `MODE_NORMAL` | |
| 2 | 拨通蓝牙通话 | 手机拨打 / 接听（HFP） | 车机进入通话态 | |
| 3 | 通话中取证 | 自动 `dumpsys` + 截图 | `MODE_IN_CALL`；`direct output ... in call` | |
| 4 | （可选）通话中冷启 | `force-stop` → 启动 | `route=2CH`、`reason=in-call`，**不写** `failedThisBoot` | |
| 5 | 挂断 | 手机挂断 | `call ended -> allow 3DA retry` → `route=3DA` | |
| 6 | 收尾 | 自动 `dumpsys` + 截图 | 路由恢复 | |
EOF
      ;;
    route_switch) cat <<'EOF'
| # | 操作 | 命令 | 预期现象 | 实际 |
|---|---|---|---|---|
| 1 | 选择 AUTO | UI：Phase B / 诊断页路由点选 | 诊断行与 logcat 一致 | |
| 2 | 选择 THREE_DA | 同上 | `route=3DA`、12ch 重建 | |
| 3 | 选择 STEREO_2CH | 同上 | `route=2ch`、无爆音 | |
| 4 | 回到 AUTO | 同上 | 恢复 3DA（必要时 reload 当前曲） | |
EOF
      ;;
    soak) cat <<'EOF'
| # | 操作 | 命令 | 预期现象 | 实际 |
|---|---|---|---|---|
| 1 | 起播并固定音量 | 车机界面操作 | 有声、音量固定 | |
| 2 | 连续播放 | 脚本自动，每分钟采样 | `underruns=0`、无 `-101` | |
| 3 | 收尾 | 自动 `dumpsys` + 截图 + proc | `shortWrites=0`、CPU 无异常 | |
EOF
      ;;
    selftest150) cat <<'EOF'
| # | 操作 | 命令 | 预期现象 | 实际 |
|---|---|---|---|---|
| 1 | 记录自检前 | 自动 `dumpsys media.audio_flinger` | 记录 `Total writes` 基线 | |
| 2 | 触发自检 | `--trigger` 指定命令 | 连续写 150 包（3.13 s） | |
| 3 | 记录自检后 | 自动 `dumpsys` | `Total writes` 增量 ≥150、underruns=0、`passed=true` | |
EOF
      ;;
    capture12ch) cat <<'EOF'
| # | 操作 | 命令 | 预期现象 | 实际 |
|---|---|---|---|---|
| 1 | 摆位与校准 | 测量角色：校准麦 + 记录位置 | 校准文件版本已登记 | |
| 2 | 逐通道放音 | `--tone-cmd`（`{ch}` = 0..11） | 每通道 `440+c×80 Hz` 可辨 | |
| 3 | 逐通道录音 | 测量角色按 `/chNN.wav` 命名 | 12 个 WAV + `measurement/meta.json` | |
| 4 | 收尾 | `attach.sh` 登记 WAV + sha256 | 12/12 齐全、顺序与金标准一致 | |
EOF
      ;;
  esac
}

scenario_checklist() {
  cat <<'EOF'
- [ ] `logcat/main.log`（流式完整，非 `-d` 事后抓）
- [ ] `dumpsys/*.txt`（audio / media.audio_flinger / telecom，前后各一）
- [ ] `screenshots/*.png`（关键节点 + 诊断页）
- [ ] `meta/markers.tsv`（时间线可与日志对齐）
- [ ] `meta/device.txt`、`meta/session.json`
- [ ] `manifest.sha256` 与 `meta/package.sha256`
EOF
  case "$SCENARIO" in
    capture12ch) cat <<'EOF'
- [ ] `capture/ch00..ch11.marker.txt`（12 个）
- [ ] `measurement/chNN.wav` + `measurement/meta.json`（12 路）
EOF
      ;;
    incall) cat <<'EOF'
- [ ] 通话前 / 通话中 / 挂断后三段 `dumpsys telecom`
EOF
      ;;
    soak) cat <<'EOF'
- [ ] 每分钟 `dumpsys/flinger_t*.txt`、`dumpsys/audio_t*.txt`、`proc_*.txt`
EOF
      ;;
  esac
}

# 规划/初始化目录
if [[ -n "$RUN_DIR_ARG" ]]; then
  RUN_DIR_ARG=${RUN_DIR_ARG%/}
  [[ -d "$RUN_DIR_ARG" ]] || ev_die "--run 目录不存在：$RUN_DIR_ARG"
  RUN="$(cd "$RUN_DIR_ARG" && pwd)"
else
  ROOT_ABS=$(python3 -c 'import os,sys;print(os.path.abspath(os.path.expanduser(sys.argv[1])))' "$ROOT")
  BASE="$ROOT_ABS/$(date '+%Y%m%d-%H%M')_${SCENARIO}_${VEHICLE}"
  RUN=$BASE
  n=2
  while [[ -e "$RUN" ]]; do
    RUN=$(printf '%s-%02d' "$BASE" "$n")
    n=$((n + 1))
  done
  ROOT=$ROOT_ABS
fi

# 仓库边界：取证包禁止落在仓库内（先判定再建目录）
case "$RUN/" in
  "$REPO_ROOT"/*) ev_die "取证目录不能位于仓库内：$RUN（大文件不入库，见规范 §7）" ;;
esac

ROOT=$(dirname "$RUN")
RUN_ID=$(basename "$RUN")

if [[ "$DRY_RUN" == "1" ]]; then
  cat <<EOF
[dry-run] 场景：$SCENARIO（$(scenario_title)）
[计划] 取证目录：$RUN
[计划] 包名：$PKG　实车：$VEHICLE　执行者：$OPERATOR
[计划] 参数：minutes=$MINUTES interval=$INTERVAL count=$COUNT settle=$SETTLE tone_sec=$TONE_SEC shots=$SHOTS
[计划] 触发：trigger=${TRIGGER:-<未提供>} tone_cmd=${TONE_CMD:-<未提供>}
[计划] 步骤：
$(scenario_steps)
[提示] 实际执行会：起流式 logcat → 按步骤采集 → 写 manifest → 验证 verify.sh / analyze.py
EOF
  exit 0
fi

# 初始化模式
if [[ "$INIT_ONLY" == "1" ]]; then
  init_run_dirs
  SESSION_MODE=init SESSION_RUN_ID="$RUN_ID" SESSION_SCENARIO="$SCENARIO" \
  SESSION_TITLE="$(scenario_title)" SESSION_OPERATOR="$OPERATOR" SESSION_PKG="$PKG" \
  SESSION_VEHICLE="$VEHICLE" SESSION_ROOT="$ROOT" SESSION_NOTE="$NOTE" \
  SESSION_MINUTES="$MINUTES" SESSION_INTERVAL="$INTERVAL" SESSION_COUNT="$COUNT" \
  SESSION_SETTLE="$SETTLE" SESSION_TONE_SEC="$TONE_SEC" SESSION_TONE_CMD="$TONE_CMD" \
  SESSION_TRIGGER="$TRIGGER" python3 - "$RUN/meta/session.json" <<'PY'
import datetime, json, os, sys

out = sys.argv[1]
now = datetime.datetime.now(datetime.timezone.utc).replace(microsecond=0).isoformat()
data = {
    "schema": 1,
    "run_id": os.environ["SESSION_RUN_ID"],
    "scenario": os.environ["SESSION_SCENARIO"],
    "scenario_title": os.environ["SESSION_TITLE"],
    "mode": os.environ["SESSION_MODE"],
    "operator": os.environ["SESSION_OPERATOR"],
    "pkg": os.environ["SESSION_PKG"],
    "vehicle": os.environ["SESSION_VEHICLE"],
    "root": os.environ["SESSION_ROOT"],
    "note": os.environ["SESSION_NOTE"],
    "created_utc": now,
    "args": {
        "minutes": int(os.environ["SESSION_MINUTES"]),
        "interval": int(os.environ["SESSION_INTERVAL"]),
        "count": int(os.environ["SESSION_COUNT"]),
        "settle": int(os.environ["SESSION_SETTLE"]),
        "tone_sec": int(os.environ["SESSION_TONE_SEC"]),
        "tone_cmd": os.environ["SESSION_TONE_CMD"],
        "trigger": os.environ["SESSION_TRIGGER"],
    },
}
with open(out, "w", encoding="utf-8") as f:
    json.dump(data, f, ensure_ascii=False, indent=2)
    f.write("\n")
PY
  render_template "$SCRIPT_DIR/runbook.md.tpl" "$RUN/meta/runbook.md" \
    "RUN_ID=$RUN_ID" "SCENARIO=$SCENARIO" "SCENARIO_TITLE=$(scenario_title)" \
    "OPERATOR=$OPERATOR" "PKG=$PKG" "VEHICLE=$VEHICLE" "DATE=$(date '+%Y-%m-%d')" \
    "EVIDENCE_ROOT=$ROOT" "STEPS=$(scenario_steps)" "CHECKLIST=$(scenario_checklist)"
  STATUS_RESULT=INITIALIZED STATUS_EXIT=0 STATUS_PKG_SHA="" \
  python3 - "$RUN/meta/status.json" <<'PY'
import datetime, json, os, sys

now = datetime.datetime.now(datetime.timezone.utc).replace(microsecond=0).isoformat()
data = {
    "result": os.environ["STATUS_RESULT"],
    "exit_code": int(os.environ["STATUS_EXIT"]),
    "end_utc": now,
    "package_sha256_file": "meta/package.sha256",
}
with open(sys.argv[1], "w", encoding="utf-8") as f:
    json.dump(data, f, ensure_ascii=False, indent=2)
    f.write("\n")
PY
  write_manifest
  package_sha256 > "$RUN/meta/package.sha256"
  ev_log "runbook 已生成：$RUN/meta/runbook.md"
  printf '%s\n' "$RUN"
  exit 0
fi

# ---------- 实际执行 ----------
ADB_BIN=$(detect_adb)
[[ -n "$ADB_BIN_ARG" ]] && ADB_BIN=$ADB_BIN_ARG
ADB_CMD=("$ADB_BIN")
[[ -n "$SERIAL" ]] && ADB_CMD+=(-s "$SERIAL")

init_run_dirs
: > "$RUN/meta/markers.tsv"
printf 'utc\tphase\tdetail\tpid\troute\n' >> "$RUN/meta/markers.tsv"

adb_ready || ev_die "设备不在线（$ADB_BIN ${SERIAL:+ -s $SERIAL}）；先检查 HDB/adb 连接"

write_device_info

ADB_VERSION=$("$ADB_BIN" version 2>/dev/null | head -1 || true)
REPO_COMMIT=$(git -C "$REPO_ROOT" rev-parse --short HEAD 2>/dev/null || true)
REPO_DIRTY="false"
[[ -n "$(git -C "$REPO_ROOT" status --porcelain 2>/dev/null | head -1 || true)" ]] && REPO_DIRTY="true"

SESSION_MODE=run SESSION_RUN_ID="$RUN_ID" SESSION_SCENARIO="$SCENARIO" \
SESSION_TITLE="$(scenario_title)" SESSION_OPERATOR="$OPERATOR" SESSION_PKG="$PKG" \
SESSION_VEHICLE="$VEHICLE" SESSION_ROOT="$ROOT" SESSION_NOTE="$NOTE" \
SESSION_MINUTES="$MINUTES" SESSION_INTERVAL="$INTERVAL" SESSION_COUNT="$COUNT" \
SESSION_SETTLE="$SETTLE" SESSION_TONE_SEC="$TONE_SEC" SESSION_TONE_CMD="$TONE_CMD" \
SESSION_TRIGGER="$TRIGGER" SESSION_ADB="$ADB_BIN" SESSION_ADB_VERSION="$ADB_VERSION" \
SESSION_COMMIT="$REPO_COMMIT" SESSION_DIRTY="$REPO_DIRTY" SESSION_SHOTS="$SHOTS" \
python3 - "$RUN/meta/session.json" <<'PY'
import datetime, json, os, sys

now = datetime.datetime.now(datetime.timezone.utc).replace(microsecond=0).isoformat()
data = {
    "schema": 1,
    "run_id": os.environ["SESSION_RUN_ID"],
    "scenario": os.environ["SESSION_SCENARIO"],
    "scenario_title": os.environ["SESSION_TITLE"],
    "mode": os.environ["SESSION_MODE"],
    "operator": os.environ["SESSION_OPERATOR"],
    "pkg": os.environ["SESSION_PKG"],
    "vehicle": os.environ["SESSION_VEHICLE"],
    "root": os.environ["SESSION_ROOT"],
    "note": os.environ["SESSION_NOTE"],
    "created_utc": now,
    "adb": {
        "bin": os.environ["SESSION_ADB"],
        "version": os.environ["SESSION_ADB_VERSION"],
    },
    "repo": {
        "commit": os.environ["SESSION_COMMIT"],
        "dirty": os.environ["SESSION_DIRTY"] == "true",
    },
    "args": {
        "minutes": int(os.environ["SESSION_MINUTES"]),
        "interval": int(os.environ["SESSION_INTERVAL"]),
        "count": int(os.environ["SESSION_COUNT"]),
        "settle": int(os.environ["SESSION_SETTLE"]),
        "tone_sec": int(os.environ["SESSION_TONE_SEC"]),
        "tone_cmd": os.environ["SESSION_TONE_CMD"],
        "trigger": os.environ["SESSION_TRIGGER"],
        "shots": os.environ["SESSION_SHOTS"] == "1",
    },
}
with open(sys.argv[1], "w", encoding="utf-8") as f:
    json.dump(data, f, ensure_ascii=False, indent=2)
    f.write("\n")
PY

if [[ ! -f "$RUN/meta/runbook.md" ]]; then
  render_template "$SCRIPT_DIR/runbook.md.tpl" "$RUN/meta/runbook.md" \
    "RUN_ID=$RUN_ID" "SCENARIO=$SCENARIO" "SCENARIO_TITLE=$(scenario_title)" \
    "OPERATOR=$OPERATOR" "PKG=$PKG" "VEHICLE=$VEHICLE" "DATE=$(date '+%Y-%m-%d')" \
    "EVIDENCE_ROOT=$ROOT" "STEPS=$(scenario_steps)" "CHECKLIST=$(scenario_checklist)"
else
  ev_log "沿用已有 runbook（保留现场填写）：$RUN/meta/runbook.md"
fi

LOGCAT_PID=""
CUR_PID=""

finalize() {
  local rc=$?
  trap - EXIT INT TERM
  stop_logcat || true
  local result=COLLECTED
  (( rc == 0 )) || result=ABORTED
  STATUS_RESULT=$result STATUS_EXIT="$rc" \
  python3 - "$RUN/meta/status.json" <<'PY'
import datetime, json, os, sys

now = datetime.datetime.now(datetime.timezone.utc).replace(microsecond=0).isoformat()
data = {
    "result": os.environ["STATUS_RESULT"],
    "exit_code": int(os.environ["STATUS_EXIT"]),
    "end_utc": now,
    "package_sha256_file": "meta/package.sha256",
}
with open(sys.argv[1], "w", encoding="utf-8") as f:
    json.dump(data, f, ensure_ascii=False, indent=2)
    f.write("\n")
PY
  write_manifest || true
  package_sha256 > "$RUN/meta/package.sha256" 2>/dev/null || true
  ev_log "取证结束（rc=$rc）：$RUN"
  ev_log "下一步：tools/vehicle-evidence/verify.sh \"$RUN\" && python3 tools/vehicle-evidence/analyze.py \"$RUN\""
  exit "$rc"
}
trap finalize EXIT INT TERM

start_logcat
ev_log "开始场景 $SCENARIO（$RUN_ID），logcat 流式落盘"

mark start "scenario=$SCENARIO pkg=$PKG"
CUR_PID=$(device_pid)

case "$SCENARIO" in
  cold_start)
    dump audio_pre audio
    dump flinger_pre media.audio_flinger
    dump telecom_pre telecom
    shot 00_pre
    "${ADB_CMD[@]}" shell am force-stop "$PKG" || ev_log "警告：force-stop 失败"
    mark force_stop "$PKG"
    sleep 2
    "${ADB_CMD[@]}" shell monkey -p "$PKG" -c android.intent.category.LAUNCHER 1 >/dev/null 2>&1 \
      || ev_log "警告：启动失败，请手动点开应用"
    mark launch "monkey -p $PKG"
    sleep 5
    CUR_PID=$(device_pid)
    shot 05_launch
    sleep 5
    shot 10_stable
    if (( SETTLE > 10 )); then sleep $((SETTLE - 10)); fi
    shot 99_settled
    dump audio_post audio
    dump flinger_post media.audio_flinger
    dump telecom_post telecom
    proc_snapshot proc_post
    ;;

  track_switch)
    dump audio_pre audio
    dump flinger_pre media.audio_flinger
    dump media_session_pre media_session
    if [[ -z "$CUR_PID" ]]; then
      "${ADB_CMD[@]}" shell monkey -p "$PKG" -c android.intent.category.LAUNCHER 1 >/dev/null 2>&1 || true
      sleep 5
      CUR_PID=$(device_pid)
    fi
    confirm "请确认车机正在播放（建议 route=3DA），然后回车开始连续切歌" || exit 2
    for ((i = 1; i <= COUNT; i++)); do
      "${ADB_CMD[@]}" shell input keyevent 87 || ev_log "警告：切歌按键失败（#$i）"
      mark "next#$i" "keyevent 87"
      ev_log "切歌 $i/$COUNT"
      sleep 4
      if (( i % 5 == 0 )); then shot "switch_$(printf '%02d' "$i")"; fi
    done
    dump audio_post audio
    dump flinger_post media.audio_flinger
    shot 99_after
    ;;

  incall)
    dump audio_pre audio
    dump telecom_pre telecom
    dump flinger_pre media.audio_flinger
    shot 00_pre
    confirm "请用手机拨通/接听车载蓝牙通话，保持通话中，然后回车" || exit 2
    mark incall_start "HFP call active"
    sleep 5
    dump audio_incall audio
    dump telecom_incall telecom
    dump flinger_incall media.audio_flinger
    shot 10_incall
    confirm "（可选）通话中冷启：现在 force-stop 并启动应用，稳定后回车；不做可直接回车" || exit 2
    "${ADB_CMD[@]}" shell am force-stop "$PKG" >/dev/null 2>&1 || true
    sleep 2
    "${ADB_CMD[@]}" shell monkey -p "$PKG" -c android.intent.category.LAUNCHER 1 >/dev/null 2>&1 || true
    mark incall_cold_start "$PKG"
    sleep 12
    CUR_PID=$(device_pid)
    dump audio_incall_cold audio
    dump flinger_incall_cold media.audio_flinger
    shot 20_incall_cold
    confirm "请挂断蓝牙通话，等待界面恢复后回车" || exit 2
    mark incall_end "HFP call ended"
    sleep 15
    dump audio_post audio
    dump telecom_post telecom
    dump flinger_post media.audio_flinger
    shot 99_after
    ;;

  route_switch)
    dump audio_pre audio
    dump flinger_pre media.audio_flinger
    shot 00_pre
    for mode in AUTO THREE_DA STEREO_2CH AUTO; do
      confirm "请在诊断页 / Phase B 选择路由 $mode，确认后回车" || exit 2
      mark "route_$mode" "user selects $mode"
      sleep 5
      dump "audio_$mode" audio
      dump "flinger_$mode" media.audio_flinger
      dump "media_session_$mode" media_session
      shot "10_$mode"
    done
    shot 99_after
    ;;

  soak)
    confirm "请确认车机正在播放且音量固定，然后回车开始 $MINUTES 分钟长稳" || exit 2
    dump audio_pre audio
    dump flinger_pre media.audio_flinger
    proc_snapshot proc_pre
    samples=$((MINUTES * 60 / INTERVAL))
    (( samples > 0 )) || samples=1
    for ((i = 1; i <= samples; i++)); do
      sleep "$INTERVAL"
      CUR_PID=$(device_pid)
      dump "flinger_t$(printf '%03d' "$i")" media.audio_flinger
      dump "audio_t$(printf '%03d' "$i")" audio
      proc_snapshot "proc_t$(printf '%03d' "$i")"
      mark "soak_sample#$i" "interval=${INTERVAL}s"
      ev_log "长稳采样 $i/$samples"
      if (( i % 5 == 0 )); then shot "soak_$(printf '%03d' "$i")"; fi
    done
    dump audio_post audio
    dump flinger_post media.audio_flinger
    proc_snapshot proc_post
    shot 99_after
    ;;

  selftest150)
    dump flinger_pre media.audio_flinger
    dump audio_pre audio
    shot 00_pre
    if [[ -n "$TRIGGER" ]]; then
      mark selftest_trigger "$TRIGGER"
      ev_log "触发自检：$TRIGGER"
      "${ADB_CMD[@]}" shell "$TRIGGER" || ev_log "警告：自检触发命令失败"
    else
      mark selftest_trigger_missing "no --trigger"
      ev_log "警告：未提供 --trigger，本次只采现场，分析会判 BLOCKED"
    fi
    sleep 8
    dump flinger_post media.audio_flinger
    dump audio_post audio
    shot 99_after
    ;;

  capture12ch)
    mkdir -p "$RUN/capture"
    confirm "请测量角色完成校准麦摆位并开始录音，然后回车开始逐通道放音" || exit 2
    for ch in "${!CHANNELS[@]}"; do
      name=${CHANNELS[$ch]}
      idx=$(printf '%02d' "$ch")
      cmd=""
      mark "ch$idx" "$name"
      if [[ -n "$TONE_CMD" ]]; then
        cmd=${TONE_CMD//\{ch\}/$ch}
        ev_log "通道 ch$idx $name：$cmd"
        "${ADB_CMD[@]}" shell "$cmd" || ev_log "警告：通道 $ch 放音命令失败"
      else
        confirm "请手动触发 ch$idx（$name）测试音，回车继续" || exit 2
      fi
      sleep "$TONE_SEC"
      {
        echo "utc=$(date -u '+%Y-%m-%dT%H:%M:%SZ')"
        echo "channel=$ch"
        echo "name=$name"
        echo "tone_sec=$TONE_SEC"
        echo "command=$cmd"
      } > "$RUN/capture/ch$idx.marker.txt"
      if [[ "$SHOTS" == "1" ]]; then shot "ch${idx}_$name"; fi
    done
    ev_log "12 通道放音完成；请把测量 WAV 命名为 measurement/chNN.wav 后运行 attach.sh"
    ;;

esac

mark end "scenario=$SCENARIO"
CUR_PID=$(device_pid)
proc_snapshot proc_end
ev_log "场景执行完成：$RUN"
