#!/usr/bin/env bash
# 用途：取证包结构完整性校验（manifest、场景必采文件、日志非空），不判定金标准。
# 输入：取证目录（collect.sh 生成）
# 输出：stdout 校验表；退出码 0=通过（可能有警告）/1=有失败
# 用法：
#   verify.sh ~/vehicle-evidence-runs/<RUN_ID>
#   verify.sh --run ~/vehicle-evidence-runs/<RUN_ID>

set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
# shellcheck source=lib/common.sh
source "$SCRIPT_DIR/lib/common.sh"

usage() {
  cat <<'EOF'
用法：verify.sh <取证目录> | verify.sh --run <取证目录>

校验项：meta/session.json、manifest.sha256 哈希、logcat 非空、场景必采 dumpsys/截图、status.json。
EOF
}

RUN=""
if [[ $# -gt 0 && "$1" != -* ]]; then
  RUN=$1
  shift
fi
while [[ $# -gt 0 ]]; do
  case "$1" in
    --run) RUN=${2:?--run 需要目录}; shift 2 ;;
    -h|--help) usage; exit 0 ;;
    *) usage; ev_die "未知参数：$1" ;;
  esac
done
[[ -n "$RUN" ]] || { usage; ev_die "缺少取证目录"; }
[[ -d "$RUN" ]] || ev_die "目录不存在：$RUN"
RUN="$(cd "$RUN" && pwd)"

FAILS=0
WARNS=0
pass() { printf 'PASS  %s\n' "$*"; }
warn() { printf 'WARN  %s\n' "$*"; WARNS=$((WARNS + 1)); }
fail() { printf 'FAIL  %s\n' "$*"; FAILS=$((FAILS + 1)); }

need_file() {
  local rel=$1 min=${2:-1}
  if [[ ! -f "$RUN/$rel" ]]; then
    fail "缺少文件：$rel"
    return 1
  fi
  local size
  size=$(wc -c < "$RUN/$rel" | tr -d ' ')
  if (( size < min )); then
    fail "文件过小（${size} B）：$rel"
    return 1
  fi
  pass "$rel（${size} B）"
  return 0
}

echo "取证包：$RUN"

# 1. 元数据
if [[ -f "$RUN/meta/session.json" ]]; then
  SCENARIO=$(python3 -c 'import json,sys;print(json.load(open(sys.argv[1],encoding="utf-8")).get("scenario",""))' "$RUN/meta/session.json")
  MODE=$(python3 -c 'import json,sys;d=json.load(open(sys.argv[1],encoding="utf-8"));print(d.get("mode",""))' "$RUN/meta/session.json")
  pass "meta/session.json（scenario=$SCENARIO mode=$MODE）"
else
  fail "缺少 meta/session.json"
  SCENARIO=""
  MODE=""
fi
need_file meta/device.txt 1 || true

# 2. manifest 哈希
if [[ -f "$RUN/manifest.sha256" ]]; then
  if (cd "$RUN" && "${SHA_CMD[@]}" -c manifest.sha256 >/dev/null 2>&1); then
    n=$(wc -l < "$RUN/manifest.sha256" | tr -d ' ')
    pass "manifest.sha256 校验通过（$n 个文件）"
  else
    fail "manifest.sha256 校验失败：文件被修改或缺失"
  fi
  if [[ -f "$RUN/meta/package.sha256" ]]; then
    expect=$(sha256_file "$RUN/manifest.sha256")
    actual=$(tr -d ' \r\n' < "$RUN/meta/package.sha256")
    if [[ "$expect" == "$actual" ]]; then
      pass "meta/package.sha256 与当前 manifest 一致"
    else
      fail "meta/package.sha256 与当前 manifest 不一致"
    fi
  else
    warn "缺少 meta/package.sha256"
  fi
else
  fail "缺少 manifest.sha256"
fi

# 3. 日志与时间线
need_file logcat/main.log 1024 || true
need_file meta/markers.tsv 16 || true
if [[ -s "$RUN/logcat/main.log" ]]; then
  first=$(head -1 "$RUN/logcat/main.log" | cut -c1-19)
  last=$(tail -1 "$RUN/logcat/main.log" | cut -c1-19)
  pass "logcat 时间范围：$first → $last"
fi

# 4. 场景必采
case "$SCENARIO" in
  cold_start)
    need_file dumpsys/audio_post.txt 100 || true
    need_file dumpsys/flinger_post.txt 100 || true
    ;;
  track_switch)
    need_file dumpsys/flinger_pre.txt 100 || true
    need_file dumpsys/flinger_post.txt 100 || true
    ;;
  incall)
    need_file dumpsys/audio_incall.txt 100 || true
    need_file dumpsys/telecom_incall.txt 100 || true
    need_file dumpsys/audio_post.txt 100 || true
    ;;
  route_switch)
    need_file dumpsys/audio_post.txt 100 || true
    if compgen -G "$RUN/dumpsys/audio_*.txt" >/dev/null; then
      pass "路由采样文件：$(find "$RUN/dumpsys" -maxdepth 1 -name 'audio_*.txt' | wc -l | tr -d ' ') 份"
    else
      fail "缺少路由采样 dumpsys/audio_*.txt"
    fi
    ;;
  soak)
    need_file dumpsys/flinger_post.txt 100 || true
    if compgen -G "$RUN/dumpsys/flinger_t*.txt" >/dev/null; then
      pass "长稳采样文件：$(find "$RUN/dumpsys" -maxdepth 1 -name 'flinger_t*.txt' | wc -l | tr -d ' ') 份"
    else
      fail "缺少长稳采样 dumpsys/flinger_t*.txt"
    fi
    ;;
  selftest150)
    need_file dumpsys/flinger_pre.txt 100 || true
    need_file dumpsys/flinger_post.txt 100 || true
    ;;
  capture12ch)
    markers=$(find "$RUN/capture" -maxdepth 1 -name 'ch*.marker.txt' 2>/dev/null | wc -l | tr -d ' ')
    if [[ "$markers" == "12" ]]; then
      pass "12 通道 marker 齐全"
    else
      fail "通道 marker 数量为 $markers（期望 12）"
    fi
    wavs=$(find "$RUN/measurement" -maxdepth 1 -iname 'ch*.wav' 2>/dev/null | wc -l | tr -d ' ')
    if [[ "$wavs" == "12" ]]; then
      pass "12 路回采 WAV 齐全"
    else
      warn "回采 WAV 目前 $wavs/12（未交付则分析判 BLOCKED）"
    fi
    ;;
  *)
    warn "未知场景：${SCENARIO:-<空>}，仅做通用校验"
    ;;
esac

# 5. 截图（允许失败，因为车机可能拒绝 screencap）
shots=$(find "$RUN/screenshots" -maxdepth 1 -name '*.png' 2>/dev/null | wc -l | tr -d ' ')
if (( shots > 0 )); then pass "截图 $shots 张"; else warn "无截图"; fi

# 6. status
if [[ -f "$RUN/meta/status.json" ]]; then
  result=$(python3 -c 'import json,sys;print(json.load(open(sys.argv[1],encoding="utf-8")).get("result",""))' "$RUN/meta/status.json")
  pass "meta/status.json（result=$result）"
else
  warn "缺少 meta/status.json"
fi

echo "----"
echo "结果：FAIL=$FAILS WARN=$WARNS"
if (( FAILS > 0 )); then
  echo "结论：未通过，补齐缺失文件后重跑 verify.sh"
  exit 1
fi
echo "结论：通过（警告项请人工确认）"
exit 0
