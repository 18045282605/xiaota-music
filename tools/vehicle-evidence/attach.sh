#!/usr/bin/env bash
# 用途：把外部大文件（校准麦录音 / 录屏 / 追加截图）登记进取证包，计算 sha256 并刷新 manifest。
# 输入：--run 取证目录、--kind 类型、--src 源文件（可多次）
# 输出：文件复制到 <run>/<kind>/，记录追加到 meta/attachments.tsv，更新 manifest.sha256 与 meta/package.sha256
# 用法：
#   attach.sh --run ~/vehicle-evidence-runs/<RUN_ID> --kind measurement --label ch00 --src ~/rec/ch00.wav
#   attach.sh --run <RUN_ID> --kind screen --src ~/rec/route.mp4 --note "切路由爆音片段"

set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
# shellcheck source=lib/common.sh
source "$SCRIPT_DIR/lib/common.sh"
REPO_ROOT="$(cd "$SCRIPT_DIR/../.." && pwd)"

usage() {
  cat <<'EOF'
用法：attach.sh --run <取证目录> --kind <capture|measurement|screen|other> --src <文件> [选项]

选项：
  --run <dir>         取证目录（collect.sh 生成）
  --kind <type>       capture / measurement / screen / other
  --src <file>        源文件，可重复
  --label <name>      目标文件名（不含扩展名），如 ch00 / route_3da
  --note <text>       备注，写入 attachments.tsv
  --move              复制后删除源文件（默认只复制）
  -h, --help          显示帮助
EOF
}

RUN=""
KIND=""
LABEL=""
NOTE=""
MOVE=0
SRCS=()

while [[ $# -gt 0 ]]; do
  case "$1" in
    --run) RUN=${2:?--run 需要目录}; shift 2 ;;
    --kind) KIND=${2:?--kind 需要类型}; shift 2 ;;
    --src) SRCS+=("${2:?--src 需要文件}"); shift 2 ;;
    --label) LABEL=${2:?--label 需要名称}; shift 2 ;;
    --note) NOTE=${2:?--note 需要文本}; shift 2 ;;
    --move) MOVE=1; shift ;;
    -h|--help) usage; exit 0 ;;
    *) usage; ev_die "未知参数：$1" ;;
  esac
done

[[ -n "$RUN" ]] || { usage; ev_die "缺少 --run"; }
[[ -d "$RUN" ]] || ev_die "取证目录不存在：$RUN"
RUN="$(cd "$RUN" && pwd)"
case "$RUN/" in
  "$REPO_ROOT"/*) ev_die "取证目录不能位于仓库内：$RUN" ;;
esac
[[ -f "$RUN/manifest.sha256" ]] || ev_log "警告：该目录还没有 manifest.sha256（不是 collect.sh 生成？）"

case "$KIND" in
  capture|measurement|screen) DEST="$RUN/$KIND" ;;
  other) DEST="$RUN/meta/attachments" ;;
  *) usage; ev_die "--kind 只支持 capture / measurement / screen / other" ;;
esac
[[ ${#SRCS[@]} -gt 0 ]] || { usage; ev_die "至少给一个 --src"; }
mkdir -p "$DEST"

if [[ ! -f "$RUN/meta/attachments.tsv" ]]; then
  printf 'utc\tkind\tlabel\tsource_path\tstored_path\tbytes\tsha256\tnote\n' > "$RUN/meta/attachments.tsv"
fi

for src in "${SRCS[@]}"; do
  [[ -f "$src" ]] || ev_die "源文件不存在：$src"
  base=$(basename "$src")
  ext=""
  if [[ "$base" == *.* ]]; then ext=".${base##*.}"; fi
  if [[ -z "$LABEL" ]]; then
    name="$base"
  elif [[ "$LABEL" == *.* ]]; then
    name="$LABEL"
  else
    name="$LABEL$ext"
  fi
  target="$DEST/$name"
  if [[ -e "$target" ]]; then
    src_hash=$(sha256_file "$src")
    dst_hash=$(sha256_file "$target")
    if [[ "$src_hash" == "$dst_hash" ]]; then
      ev_log "已存在同内容文件，跳过：$target"
      continue
    fi
    n=2
    while [[ -e "$DEST/${name%.*}__$n$ext" ]]; do n=$((n + 1)); done
    name="${name%.*}__$n$ext"
    target="$DEST/$name"
  fi
  cp "$src" "$target"
  [[ "$MOVE" == "1" ]] && rm -f "$src"
  hash=$(sha256_file "$target")
  bytes=$(wc -c < "$target" | tr -d ' ')
  stored=${target#"$RUN"/}
  printf '%s\t%s\t%s\t%s\t%s\t%s\t%s\t%s\n' \
    "$(date -u '+%Y-%m-%dT%H:%M:%SZ')" "$KIND" "${LABEL:-}" "$src" "$stored" "$bytes" "$hash" "$NOTE" \
    >> "$RUN/meta/attachments.tsv"
  ev_log "已登记 $stored（$bytes B，sha256 ${hash:0:12}…）"
done

write_manifest
package_sha256 > "$RUN/meta/package.sha256"
ev_log "manifest 已刷新：$RUN/manifest.sha256"
