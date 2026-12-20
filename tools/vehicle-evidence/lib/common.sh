#!/usr/bin/env bash
# 用途：vehicle-evidence 取证脚本公共函数（adb/hdb 探测、取证目录、dump/截图、manifest）
# 输入：由 collect.sh / attach.sh / verify.sh source 引入
# 输出：无（仅定义函数）
# 用法：source "$SCRIPT_DIR/lib/common.sh"

# 哈希命令：优先 sha256sum，其次 shasum（macOS）
if command -v sha256sum >/dev/null 2>&1; then
  SHA_CMD=(sha256sum)
elif command -v shasum >/dev/null 2>&1; then
  SHA_CMD=(shasum -a 256)
else
  SHA_CMD=()
fi

sha256_file() {
  [[ ${#SHA_CMD[@]} -gt 0 ]] || ev_die "未找到 sha256sum / shasum"
  "${SHA_CMD[@]}" "$1" | awk '{print $1}'
}

# 日志一律写 stderr，避免污染 stdout 重定向
ev_log() { printf '[%s] %s\n' "$(date '+%H:%M:%S')" "$*" >&2; }
ev_die() { ev_log "错误：$*"; exit 2; }

# 探测调试通道：ADB 环境变量 > adb > hdb
detect_adb() {
  if [[ -n "${ADB:-}" ]]; then
    printf '%s' "$ADB"
    return 0
  fi
  local c
  for c in adb hdb; do
    if command -v "$c" >/dev/null 2>&1; then
      printf '%s' "$c"
      return 0
    fi
  done
  ev_die "未找到 adb / hdb，请安装或设置 ADB=/path/to/adb"
}

# 设备在线检查
adb_ready() {
  "${ADB_CMD[@]}" get-state >/dev/null 2>&1
}

device_pid() {
  "${ADB_CMD[@]}" shell pidof "$PKG" 2>/dev/null | tr -d '\r' | awk '{print $1}'
}

# 目录初始化（RUN 由调用方设置）
init_run_dirs() {
  mkdir -p "$RUN"/{meta,logcat,dumpsys,screenshots,capture,measurement,screen,analysis}
}

# 模板渲染：render_template <tpl> <out> KEY=VALUE...
render_template() {
  local tpl=$1 out=$2
  shift 2
  python3 - "$tpl" "$out" "$@" <<'PY'
import sys

tpl, out = sys.argv[1], sys.argv[2]
with open(tpl, encoding="utf-8") as f:
    text = f.read()
for pair in sys.argv[3:]:
    key, value = pair.split("=", 1)
    text = text.replace("{{" + key + "}}", value)
with open(out, "w", encoding="utf-8") as f:
    f.write(text)
PY
}

# 记录时间线：mark <阶段> <说明>
mark() {
  local phase=$1 detail=$2
  local utc pid route
  utc=$(date -u '+%Y-%m-%dT%H:%M:%SZ')
  pid=${CUR_PID:-}
  route=${CUR_ROUTE:-}
  if [[ -f "$RUN/logcat/main.log" ]]; then
    route=$(grep -o 'route=[A-Za-z0-9_]*' "$RUN/logcat/main.log" 2>/dev/null | tail -1 | cut -d= -f2 || true)
  fi
  printf '%s\t%s\t%s\t%s\t%s\n' "$utc" "$phase" "$detail" "$pid" "$route" >> "$RUN/meta/markers.tsv"
}

# dumpsys 落盘：dump <文件名> <服务名>
dump() {
  local name=$1 svc=$2
  if "${ADB_CMD[@]}" shell dumpsys "$svc" > "$RUN/dumpsys/$name.txt" 2>&1; then
    ev_log "dumpsys $svc -> dumpsys/$name.txt"
  else
    ev_log "警告：dumpsys $svc 失败（$name）"
  fi
}

# 截图落盘：shot <文件名>
shot() {
  local name=$1
  if "${ADB_CMD[@]}" exec-out screencap -p > "$RUN/screenshots/$name.png" 2>/dev/null; then
    ev_log "截图 -> screenshots/$name.png"
  else
    rm -f "$RUN/screenshots/$name.png"
    ev_log "警告：截图失败（$name）"
  fi
}

# /proc/<pid>/stat 采样
proc_snapshot() {
  local name=${1:-proc}
  local pid=${CUR_PID:-}
  [[ -n "$pid" ]] || return 0
  "${ADB_CMD[@]}" shell "cat /proc/$pid/stat" > "$RUN/dumpsys/${name}_${pid}.txt" 2>/dev/null || true
}

# 流式日志（关键：车机主缓冲仅 ~20 s，不能事后 -d）
start_logcat() {
  "${ADB_CMD[@]}" logcat -v threadtime -b all > "$RUN/logcat/main.log" 2>&1 &
  LOGCAT_PID=$!
  sleep 1
  if ! kill -0 "$LOGCAT_PID" 2>/dev/null; then
    ev_log "警告：logcat 启动后立即退出，请检查设备连接"
    LOGCAT_PID=""
  fi
}

stop_logcat() {
  [[ -n "${LOGCAT_PID:-}" ]] || return 0
  kill -INT "$LOGCAT_PID" 2>/dev/null || true
  local i
  for i in 1 2 3 4 5 6; do
    kill -0 "$LOGCAT_PID" 2>/dev/null || break
    sleep 0.5
  done
  kill -TERM "$LOGCAT_PID" 2>/dev/null || true
  wait "$LOGCAT_PID" 2>/dev/null || true
  LOGCAT_PID=""
}

# manifest 固定覆盖 RUN 下的采集产物；manifest 自身、派生文件 meta/package.sha256、后处理 analysis/ 除外
write_manifest() {
  [[ -d "$RUN" ]] || return 0
  (
    cd "$RUN" || exit 0
    find . -type f ! -name manifest.sha256 ! -path './meta/package.sha256' ! -path './analysis/*' -print0 \
      | sort -z \
      | while IFS= read -r -d '' f; do
          [[ ${#SHA_CMD[@]} -gt 0 ]] || exit 1
          "${SHA_CMD[@]}" "$f"
        done > manifest.sha256
  )
}

package_sha256() {
  sha256_file "$RUN/manifest.sha256" 2>/dev/null || true
}

# 设备信息落盘
write_device_info() {
  "${ADB_CMD[@]}" shell 'for p in ro.product.model ro.product.device ro.build.display.id ro.build.version.release ro.build.version.sdk ro.product.cpu.abi ro.serialno; do echo "$p=$(getprop $p)"; done; echo "current_user=$(am get-current-user 2>/dev/null)"' \
    > "$RUN/meta/device.txt" 2>&1 || ev_log "警告：读取设备信息失败"
}

# 交互确认；ASSUME_YES=1 时直接通过
confirm() {
  local msg=$1
  if [[ "${ASSUME_YES:-0}" == "1" ]]; then
    ev_log "[--yes] $msg"
    return 0
  fi
  printf '\a' >&2
  if ! read -r -p "$msg [回车继续 / Ctrl-C 中止] " _; then
    ev_log "非交互环境且未指定 --yes，已中止"
    return 1
  fi
}
