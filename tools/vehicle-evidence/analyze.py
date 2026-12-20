#!/usr/bin/env python3
"""用途：分析实车取证包，对照 golden.json 金标准输出 PASS/FAIL/BLOCKED/INCONCLUSIVE 草稿。
输入：collect.sh 生成的取证目录（含 logcat / dumpsys / meta / measurement）。
输出：<run>/analysis/summary.md、metrics.json、db_draft.md；stdout 打印结论表。
用法：
  python3 tools/vehicle-evidence/analyze.py ~/vehicle-evidence-runs/<RUN_ID>
  python3 tools/vehicle-evidence/analyze.py <RUN_ID> --golden tools/vehicle-evidence/golden.json
退出码：0=PASS，1=FAIL，3=BLOCKED/INCONCLUSIVE，2=用法错误。

注意：本脚本只出草稿，最终结论必须由测试与发布角色复核后写回 db/。
"""

from __future__ import annotations

import argparse
import hashlib
import json
import re
import sys
from dataclasses import dataclass, field
from datetime import datetime
from pathlib import Path

PASS, FAIL, BLOCKED, INCONCLUSIVE = "PASS", "FAIL", "BLOCKED", "INCONCLUSIVE"
RANK = {PASS: 0, INCONCLUSIVE: 1, BLOCKED: 2, FAIL: 3}

SCENARIO_TITLES = {
    "cold_start": "冷启稳定性",
    "track_switch": "切歌回归",
    "incall": "通话态瞬态回退",
    "route_switch": "输出路由切换",
    "soak": "长时间稳定（soak）",
    "selftest150": "150 包启动自检",
    "capture12ch": "12 通道逐通道回采",
}

DEFAULT_GOLDEN = {
    "vehicle": {"api": 31, "user": 12, "id": "R3258H241597"},
    "device": {
        "address_substring": "bus10_3da_out",
        "sample_rate": 48000,
        "channels": 12,
        "hal_format": "0x3d000001",
        "packet_bytes": 44472,
        "packet_bytes_16ch": 52704,
    },
    "transport": {
        "underruns_max": 0,
        "short_writes_max": 0,
        "selftest_packets": 150,
        "soak_minutes": 30,
    },
    "loudness": {"lufs": -20.0, "tolerance_lu": 0.1},
    "channels": ["FL", "FR", "FC", "LFE", "BL", "BR", "SL", "SR", "TFL", "TFR", "TBL", "TBR"],
}


@dataclass
class Check:
    key: str
    item: str
    result: str
    evidence: str = ""
    note: str = ""


@dataclass
class Metrics:
    route_counts: dict = field(default_factory=dict)
    route_last: str = ""
    watchdog_hits: int = 0
    failed_this_boot: int = 0
    underruns_max: int | None = None
    total_writes: list = field(default_factory=list)
    frames_written: list = field(default_factory=list)
    lufs: list = field(default_factory=list)
    true_peak: list = field(default_factory=list)
    markers: int = 0
    duration_s: float | None = None
    attachments: int = 0
    hal: dict = field(default_factory=dict)


def read_text(path: Path, limit: int = 32 * 1024 * 1024) -> str:
    try:
        if path.stat().st_size > limit:
            with path.open("r", encoding="utf-8", errors="replace") as f:
                return f.read(limit)
        return path.read_text(encoding="utf-8", errors="replace")
    except OSError:
        return ""


def sha256_file(path: Path) -> str:
    h = hashlib.sha256()
    with path.open("rb") as f:
        for chunk in iter(lambda: f.read(1024 * 1024), b""):
            h.update(chunk)
    return h.hexdigest()


def load_json(path: Path) -> dict:
    try:
        return json.loads(path.read_text(encoding="utf-8"))
    except (OSError, json.JSONDecodeError):
        return {}


def merge_golden(base: dict, override: dict) -> dict:
    out = dict(base)
    for key, value in override.items():
        if isinstance(value, dict) and isinstance(out.get(key), dict):
            out[key] = merge_golden(out[key], value)
        else:
            out[key] = value
    return out


def find_all(pattern: str, text: str, flags: int = re.IGNORECASE) -> list[str]:
    return re.findall(pattern, text, flags)


def check_manifest(run: Path) -> Check:
    manifest = run / "manifest.sha256"
    if not manifest.is_file():
        return Check("manifest", "取证包 manifest", FAIL, "", "缺少 manifest.sha256")
    bad, missing, checked = [], [], 0
    for line in manifest.read_text(encoding="utf-8", errors="replace").splitlines():
        parts = line.strip().split(maxsplit=1)
        if len(parts) != 2:
            continue
        digest, rel = parts[0], parts[1].lstrip("*")
        path = run / rel
        if not path.is_file():
            missing.append(rel)
            continue
        if path.stat().st_size > 64 * 1024 * 1024:
            continue
        checked += 1
        if sha256_file(path) != digest:
            bad.append(rel)
    if bad or missing:
        detail = f"哈希不符 {len(bad)}、缺失 {len(missing)}"
        return Check("manifest", "取证包 manifest", FAIL, f"已校验 {checked} 个文件", detail)
    return Check("manifest", "取证包 manifest", PASS, f"已校验 {checked} 个文件", "")


def parse_markers(run: Path) -> tuple[list[dict], float | None]:
    path = run / "meta" / "markers.tsv"
    if not path.is_file():
        return [], None
    rows = []
    for line in path.read_text(encoding="utf-8", errors="replace").splitlines()[1:]:
        cols = line.split("\t")
        if len(cols) < 3:
            continue
        rows.append({"utc": cols[0], "phase": cols[1], "detail": cols[2]})
    duration = None
    if len(rows) >= 2:
        try:
            t0 = datetime.strptime(rows[0]["utc"], "%Y-%m-%dT%H:%M:%SZ")
            t1 = datetime.strptime(rows[-1]["utc"], "%Y-%m-%dT%H:%M:%SZ")
            duration = (t1 - t0).total_seconds()
        except ValueError:
            duration = None
    return rows, duration


def parse_attachments(run: Path) -> list[dict]:
    path = run / "meta" / "attachments.tsv"
    if not path.is_file():
        return []
    rows = []
    for line in path.read_text(encoding="utf-8", errors="replace").splitlines()[1:]:
        cols = line.split("\t")
        if len(cols) >= 7:
            rows.append({"kind": cols[1], "label": cols[2], "path": cols[4], "sha256": cols[6]})
    return rows


def parse_device(run: Path) -> dict:
    path = run / "meta" / "device.txt"
    info = {}
    if not path.is_file():
        return info
    for line in path.read_text(encoding="utf-8", errors="replace").splitlines():
        if "=" in line:
            key, value = line.split("=", 1)
            info[key.strip()] = value.strip()
    return info


def parse_flinger(run: Path) -> tuple[list[int], list[int], int | None, str, str]:
    """返回 (按时间排序的 Total writes, Frames written, 最大 underruns, underruns 证据, HAL 描述)。"""
    files = sorted((run / "dumpsys").glob("*flinger*.txt"), key=lambda p: p.stat().st_mtime)
    writes, frames = [], []
    underruns_max = None
    evidence = ""
    hal_desc = ""
    for path in files:
        text = read_text(path)
        # 只统计 3DA / 12ch 输出线程，避免被 2ch 线程的写计数污染
        blocks = re.split(r"(?=Output thread)", text)
        scope = "\n".join(
            b for b in blocks
            if re.search(r"3DA_16BIT|0x3d000001|\b12\s*ch", b, re.IGNORECASE)
        )
        if not scope:
            scope = text
        for value in find_all(r"Total writes\s*[:=]?\s*(\d+)", scope):
            writes.append(int(value))
        for value in find_all(r"Frames written\s*[:=]?\s*(\d+)", scope):
            frames.append(int(value))
        for value in find_all(r"underruns?\s*[:=]?\s*(\d+)", scope):
            n = int(value)
            if underruns_max is None or n > underruns_max:
                underruns_max = n
                evidence = path.name
        if not hal_desc:
            m = re.search(r"Output thread[^\n]*", scope)
            fmt = re.search(r"AUDIO_FORMAT_3DA_16BIT|0x3d000001", scope, re.IGNORECASE)
            ch = re.search(r"\b12\s*ch(?:annels)?\b", scope, re.IGNORECASE)
            if m and fmt:
                hal_desc = f"{m.group(0).strip()}；12ch={'是' if ch else '未见'}"
    return writes, frames, underruns_max, evidence, hal_desc


def analyze(run: Path, golden: dict) -> tuple[list[Check], Metrics, dict]:
    session = load_json(run / "meta" / "session.json")
    scenario = session.get("scenario") or ""
    if not scenario and "_" in run.name:
        parts = run.name.split("_")
        scenario = parts[1] if len(parts) > 1 else ""
    args = session.get("args", {}) or {}
    gold = golden
    logcat_path = run / "logcat" / "main.log"
    log_text = read_text(logcat_path)
    dumps = sorted((run / "dumpsys").glob("*.txt"), key=lambda p: p.stat().st_mtime)
    dumps_text = "\n".join(read_text(p) for p in dumps)
    all_text = log_text + "\n" + dumps_text

    markers, duration = parse_markers(run)
    attachments = parse_attachments(run)
    device = parse_device(run)
    writes, frames, underruns_max, under_evidence, hal_desc = parse_flinger(run)

    routes = [r.upper() for r in find_all(r"route=([A-Za-z0-9_]+)", log_text)]
    route_counts = {r: routes.count(r) for r in sorted(set(routes))}
    route_last = routes[-1] if routes else ""
    watchdog_hits = len(find_all(r"(?:code=|failure code=)-101", log_text))
    failed_lock = len(find_all(r"failedThisBoot", log_text))
    lufs = [float(v) for v in find_all(r"\blufs\s*=\s*(-?\d+(?:\.\d+)?)", all_text)]
    tp = [float(v) for v in find_all(r"\btp\s*=\s*(-?\d+(?:\.\d+)?)\s*dBTP", all_text)]

    metrics = Metrics(
        route_counts=route_counts,
        route_last=route_last,
        watchdog_hits=watchdog_hits,
        failed_this_boot=failed_lock,
        underruns_max=underruns_max,
        total_writes=writes,
        frames_written=frames,
        lufs=lufs,
        true_peak=tp,
        markers=len(markers),
        duration_s=duration,
        attachments=len(attachments),
        hal={
            "format_seen": bool(re.search(r"0x3d000001|AUDIO_FORMAT_3DA_16BIT", all_text, re.I)),
            "channels_12_seen": bool(re.search(r"out=48000/12ch|\b12\s*ch(?:annels)?\b", all_text, re.I)),
            "packet_44472_seen": bool(re.search(r"44[,.]?472", all_text)),
            "packet_52704_seen": bool(re.search(r"52[,.]?704", all_text)),
            "description": hal_desc,
        },
    )

    checks: list[Check] = []
    add = checks.append

    # ---- 通用 ----
    add(check_manifest(run))

    api = device.get("ro.build.version.sdk", "")
    if api:
        result = PASS if api == str(gold["vehicle"]["api"]) else FAIL
        add(Check("device_api", "系统 API 版本", result, f"sdk={api}", "" if result == PASS else "期望 31"))
    else:
        add(Check("device_api", "系统 API 版本", INCONCLUSIVE, "", "meta/device.txt 无 sdk"))

    if logcat_path.is_file() and logcat_path.stat().st_size > 1024:
        add(Check("logcat", "流式 logcat", PASS, f"{logcat_path.stat().st_size} B", ""))
    else:
        add(Check("logcat", "流式 logcat", FAIL, "", "日志缺失或过小（车机缓冲仅 ~20 s，必须流式）"))

    add(
        Check(
            "markers",
            "时间线 markers",
            PASS if metrics.markers >= 2 else FAIL,
            f"{metrics.markers} 条",
            "" if metrics.markers >= 2 else "无法与日志对齐",
        )
    )

    is_incall = scenario == "incall"
    if re.search(re.escape(gold["device"]["address_substring"]), all_text):
        add(Check("device_3da", "3DA 设备按地址发现", PASS, gold["device"]["address_substring"], ""))
    else:
        add(
            Check(
                "device_3da",
                "3DA 设备按地址发现",
                INCONCLUSIVE if is_incall else FAIL,
                "",
                "通话态可能全程拒绝 direct 输出",
            )
        )

    if metrics.hal["channels_12_seen"] and str(gold["device"]["sample_rate"]) in all_text:
        add(Check("track_12ch", "12ch / 48k 输出", PASS, "out=48000/12ch 或 12 ch @48000"))
    else:
        add(Check("track_12ch", "12ch / 48k 输出", INCONCLUSIVE if is_incall else FAIL, hal_desc, "未见 12ch/48k 证据"))

    if metrics.hal["format_seen"]:
        add(Check("hal_format", "3DA HAL 格式", PASS, gold["device"]["hal_format"]))
    else:
        add(Check("hal_format", "3DA HAL 格式", INCONCLUSIVE if is_incall else FAIL, "", "未见 AUDIO_FORMAT_3DA_16BIT"))

    add(
        Check(
            "packet_bytes",
            "44,472 B 包 / HAL 缓冲",
            PASS if metrics.hal["packet_44472_seen"] else INCONCLUSIVE,
            "日志出现 44472" if metrics.hal["packet_44472_seen"] else "",
            "" if metrics.hal["packet_44472_seen"] else "不是所有版本都会打印包长",
        )
    )

    if underruns_max is None:
        add(Check("underruns", "underruns", INCONCLUSIVE, "", "未解析到 underruns 字段"))
    elif underruns_max <= gold["transport"]["underruns_max"]:
        add(Check("underruns", "underruns", PASS, f"max={underruns_max}（{under_evidence}）"))
    else:
        add(Check("underruns", "underruns", FAIL, f"max={underruns_max}（{under_evidence}）", "期望 0"))

    if is_incall:
        if watchdog_hits == 0:
            add(Check("watchdog", "看门狗 −101", PASS, "0 次"))
        else:
            add(Check("watchdog", "看门狗 −101", INCONCLUSIVE, f"{watchdog_hits} 次", "通话态拒绝 direct 属预期，需看是否瞬态"))
    else:
        add(
            Check(
                "watchdog",
                "看门狗 −101",
                PASS if watchdog_hits == 0 else FAIL,
                f"{watchdog_hits} 次" + (f"；failedThisBoot {failed_lock} 次" if failed_lock else ""),
                "" if watchdog_hits == 0 else "出现运行期失败回退",
            )
        )

    # ---- 场景 ----
    if scenario == "cold_start":
        if not routes:
            add(Check("route_cold", "冷启路由", FAIL, "", "日志无 route= 记录"))
        elif route_last == "3DA":
            add(Check("route_cold", "冷启路由", PASS, f"counts={route_counts} last={route_last}"))
        else:
            add(Check("route_cold", "冷启路由", FAIL, f"counts={route_counts} last={route_last}", "期望稳定在 3DA"))

    elif scenario == "track_switch":
        expected = int(args.get("count", 10) or 10)
        done = sum(1 for m in markers if m["phase"].startswith("next#"))
        add(
            Check(
                "switch_count",
                "切歌次数",
                PASS if done >= expected else INCONCLUSIVE,
                f"{done}/{expected}",
                "" if done >= expected else "与 runbook 次数不符",
            )
        )
        delta = writes[-1] - writes[0] if len(writes) >= 2 else None
        add(
            Check(
                "writes_growth",
                "写入持续增长",
                PASS if delta is not None and delta > 0 else INCONCLUSIVE,
                f"Total writes {writes[0] if writes else '?'} → {writes[-1] if writes else '?'}",
                "" if delta and delta > 0 else "采样不足",
            )
        )
        add(
            Check(
                "route_hold",
                "切歌期间保持 3DA",
                PASS if route_last == "3DA" else FAIL,
                f"counts={route_counts} last={route_last or '无'}",
            )
        )

    elif scenario == "incall":
        in_call = bool(re.search(r"MODE_IN_CALL|in-call|in call", all_text, re.I))
        add(Check("incall_mode", "通话态证据", PASS if in_call else BLOCKED, "MODE_IN_CALL / in-call", "" if in_call else "未捕获通话态"))
        refused = bool(
            re.search(r"direct output can not be supported when in call|in-call\(direct-out-refused\)|reason=in-call", all_text, re.I)
        )
        add(
            Check(
                "incall_refusal",
                "通话中 direct 被拒",
                PASS if refused else INCONCLUSIVE,
                "AudioPolicy 拒绝 direct 输出" if refused else "",
                "" if refused else "可能未在通话中冷启",
            )
        )
        if failed_lock == 0:
            add(Check("incall_no_lock", "不写 failedThisBoot", PASS, "未出现 failedThisBoot"))
        elif re.search(r"clear failedThisBoot|allow 3DA retry", all_text, re.I):
            add(Check("incall_no_lock", "不写 failedThisBoot", PASS, "出现清除/重试记录"))
        else:
            add(Check("incall_no_lock", "不写 failedThisBoot", FAIL, f"{failed_lock} 次", "通话瞬态不应锁死整进程"))
        recovered = bool(re.search(r"call ended -> allow 3DA retry|route reallowed|route=3DA", all_text, re.I))
        add(
            Check(
                "incall_recover",
                "挂断后恢复 3DA",
                PASS if recovered and route_last == "3DA" else INCONCLUSIVE,
                f"last={route_last or '无'}",
                "" if recovered else "未见挂断恢复记录",
            )
        )

    elif scenario == "route_switch":
        add(
            Check(
                "route_modes",
                "路由模式覆盖",
                PASS if len(route_counts) >= 2 else FAIL,
                f"counts={route_counts}",
                "至少应看到 2ch 与 3DA 两种",
            )
        )
        add(Check("route_no_fallback", "切换无 −101", PASS if watchdog_hits == 0 else FAIL, f"{watchdog_hits} 次"))
        live = bool(re.search(r"reconfigure|reload idx|configure entry", log_text, re.I))
        add(
            Check(
                "route_live",
                "切换即时生效",
                PASS if live else INCONCLUSIVE,
                "存在 reconfigure / reload 记录" if live else "",
                "" if live else "routeSet 可能只改偏好，需 reload 或重建 sink（见 PND-AUDIO-013）",
            )
        )

    elif scenario == "soak":
        need = int(args.get("minutes", gold["transport"].get("soak_minutes", 30)) or 30) * 60
        dur = metrics.duration_s
        add(
            Check(
                "soak_duration",
                "长稳时长",
                PASS if dur is not None and dur >= need * 0.9 else FAIL,
                f"{int(dur) if dur else 0} s / 目标 {need} s",
            )
        )
        samples = len(list((run / "dumpsys").glob("flinger_t*.txt")))
        interval = int(args.get("interval", 60) or 60)
        expect_samples = max(1, need // interval)
        add(
            Check(
                "soak_samples",
                "周期采样",
                PASS if samples >= expect_samples * 0.9 else INCONCLUSIVE,
                f"{samples}/{expect_samples}",
                "" if samples >= expect_samples * 0.9 else "采样缺失，无法判断漂移",
            )
        )
        delta = writes[-1] - writes[0] if len(writes) >= 2 else None
        add(
            Check(
                "writes_growth",
                "写入持续增长",
                PASS if delta is not None and delta > 0 else INCONCLUSIVE,
                f"Total writes {writes[0] if writes else '?'} → {writes[-1] if writes else '?'}",
            )
        )

    elif scenario == "selftest150":
        trigger = (args.get("trigger") or "").strip()
        triggered = bool(trigger) or any(m["phase"] == "selftest_trigger" for m in markers)
        add(
            Check(
                "selftest_trigger",
                "自检触发入口",
                PASS if triggered else BLOCKED,
                trigger or "无 --trigger",
                "" if triggered else "未提供设备端触发命令，无法执行 150 包自检",
            )
        )
        delta = writes[-1] - writes[0] if len(writes) >= 2 else None
        need_packets = int(gold["transport"]["selftest_packets"])
        passed = bool(re.search(r"passed\s*=\s*true", all_text, re.I))
        if delta is not None and delta >= need_packets:
            add(Check("selftest_packets", "150 包写入", PASS, f"Total writes 增量 {delta}≥{need_packets}"))
        elif passed:
            add(Check("selftest_packets", "150 包写入", PASS, "selfTest passed=true"))
        elif not triggered:
            add(Check("selftest_packets", "150 包写入", BLOCKED, "", "未触发"))
        else:
            add(
                Check(
                    "selftest_packets",
                    "150 包写入",
                    INCONCLUSIVE,
                    f"Total writes 增量 {delta if delta is not None else '无采样'}",
                    "未解析到 ≥150 包增量或 passed=true",
                )
            )
        add(
            Check(
                "selftest_status",
                "自检结论",
                PASS if passed else INCONCLUSIVE,
                "passed=true" if passed else "",
                "" if passed else "日志未打印 selfTest 结论，需诊断页截图佐证",
            )
        )

    elif scenario == "capture12ch":
        names = [m["detail"] for m in markers if re.fullmatch(r"ch\d{2}", m["phase"])]
        add(
            Check(
                "capture_markers",
                "12 通道 marker",
                PASS if len(names) == 12 else FAIL,
                f"{len(names)}/12",
            )
        )
        wavs = {
            p
            for p in list((run / "measurement").glob("ch*.wav")) + list((run / "measurement").glob("ch*.WAV"))
        }
        labels = {a["label"] for a in attachments if a["kind"] == "measurement"}
        add(
            Check(
                "capture_wavs",
                "12 路回采 WAV",
                PASS if len(wavs) >= 12 else (BLOCKED if not wavs else FAIL),
                f"{len(wavs)} 个 WAV / {len(labels)} 条登记",
                "" if len(wavs) >= 12 else "测量角色未交付回采文件",
            )
        )
        expected = gold["channels"]
        if len(names) == 12:
            add(
                Check(
                    "channel_order",
                    "通道顺序",
                    PASS if names == expected else FAIL,
                    " → ".join(names),
                    "" if names == expected else "期望 " + " → ".join(expected),
                )
            )

    # ---- 响度（有参考文件才判定） ----
    loud = load_json(run / "measurement" / "loudness.json")
    if loud and isinstance(loud.get("lufs"), (int, float)):
        target = float(gold["loudness"]["lufs"])
        tol = float(gold["loudness"]["tolerance_lu"])
        diff = abs(float(loud["lufs"]) - target)
        add(
            Check(
                "loudness",
                "响度参考对照",
                PASS if diff <= tol else FAIL,
                f"lufs={loud['lufs']} target={target} diff={diff:.3f}",
                f"容差 ±{tol} LUFS",
            )
        )
    elif lufs:
        add(
            Check(
                "loudness",
                "响度参考对照",
                INCONCLUSIVE,
                "log lufs=" + ", ".join(str(v) for v in lufs[:5]),
                "有读数但未附 measurement/loudness.json 参考对照",
            )
        )
    # 无读数时不纳入本场景判定（响度专项单独排窗口取证）

    # ---- 原厂快照（pin/restore 场景） ----
    if scenario in ("cold_start", "route_switch"):
        snap = run / "meta" / "oem_snapshot.json"
        add(
            Check(
                "oem_snapshot",
                "原厂状态快照",
                PASS if snap.is_file() else INCONCLUSIVE,
                "meta/oem_snapshot.json" if snap.is_file() else "",
                "" if snap.is_file() else "引擎 pin/restore 场景应附快照",
            )
        )

    overall = max((c.result for c in checks), key=lambda r: RANK[r])
    return checks, metrics, {"run_id": run.name, "scenario": scenario, "overall": overall, "session": session}


def render_summary(run: Path, checks: list[Check], metrics: Metrics, meta: dict) -> str:
    lines = [
        f"# 取证分析草稿 · {meta['run_id']}",
        "",
        f"- 场景：`{meta['scenario']}`（{SCENARIO_TITLES.get(meta['scenario'], '未知')}）",
        f"- 执行者：{meta['session'].get('operator', '')}",
        f"- 结论草稿：**{meta['overall']}**（需测试与发布角色复核）",
        f"- 取证目录：`{run}`",
        "",
        "## 1. 检查项",
        "",
        "| # | 检查项 | 结果 | 证据 / 说明 |",
        "|---|---|---|---|",
    ]
    for i, c in enumerate(checks, 1):
        detail = "；".join(x for x in (c.evidence, c.note) if x)
        lines.append(f"| {i} | {c.item} | {c.result} | {detail} |")
    lines += [
        "",
        "## 2. 关键读数",
        "",
        "| 项 | 值 |",
        "|---|---|",
        f"| 路由计数 | {metrics.route_counts or '无'} |",
        f"| 最后路由 | {metrics.route_last or '无'} |",
        f"| underruns 最大值 | {metrics.underruns_max if metrics.underruns_max is not None else '未解析'} |",
        f"| Total writes | {metrics.total_writes or '无'} |",
        f"| Frames written | {metrics.frames_written or '无'} |",
        f"| LUFS 读数 | {metrics.lufs or '无'} |",
        f"| 真峰值读数 | {metrics.true_peak or '无'} |",
        f"| −101 次数 | {metrics.watchdog_hits} |",
        f"| failedThisBoot | {metrics.failed_this_boot} |",
        f"| markers / 时长 | {metrics.markers} / {int(metrics.duration_s) if metrics.duration_s else '?'} s |",
        f"| 附件登记 | {metrics.attachments} |",
        f"| HAL | {metrics.hal.get('description') or '未解析'} |",
        "",
        "## 3. 人工复核清单",
        "",
        "- [ ] 日志时间线是否与 `meta/markers.tsv` 对得上",
        "- [ ] PASS 项是否只依赖单条日志 / 单次观察",
        "- [ ] 是否存在抢屏、`force-stop`、非目标版本（否则判 VOID）",
        "- [ ] 原厂快照是否已恢复、APK sha256 是否与 runbook 一致",
        "- [ ] 结论写回 `db/` 后再更新 `db/index.json`",
        "",
        "## 4. 下一步",
        "",
    ]
    bad = [c for c in checks if c.result in (FAIL, BLOCKED, INCONCLUSIVE)]
    if not bad:
        lines.append("- 全部检查通过，按 `db/templates/measurement.md` 写 MEA 条目并同步索引。")
    else:
        for c in bad:
            lines.append(f"- {c.result} · {c.item}：{c.note or '补证后再判'}")
    lines.append("")
    return "\n".join(lines)


def render_db_draft(run: Path, checks: list[Check], metrics: Metrics, meta: dict) -> str:
    date = meta["run_id"][:8]
    iso = f"{date[:4]}-{date[4:6]}-{date[6:8]}"
    scenario = meta["scenario"]
    pkg_sha_path = run / "meta" / "package.sha256"
    pkg_sha = pkg_sha_path.read_text(encoding="utf-8").strip() if pkg_sha_path.is_file() else "<缺失>"
    log_path = run / "logcat" / "main.log"
    log_sha = sha256_file(log_path) if log_path.is_file() else "<缺失>"
    rows = "\n".join(
        f"| {c.item} | {c.result} | {c.evidence or c.note or '-'} |" for c in checks
    )
    return f"""---
id: MEA-{date}-NN
title: {SCENARIO_TITLES.get(scenario, scenario)}实车取证（{meta['overall']}）
type: measurement
status: unverified
confidence: medium
date: {iso}
updated: {iso}
vehicle: {meta['session'].get('vehicle', 'R3258H241597')}
tags: [audio, 3da, {scenario.replace('_', '-')}]
source: docs/实车测试协作规范_v1.md
evidence:
  - "外部: {meta['run_id']}（manifest.sha256 {pkg_sha}）"
  - "外部: {meta['run_id']}/logcat/main.log（sha256 {log_sha}）"
related: []
owner: 测试与发布
---

# {SCENARIO_TITLES.get(scenario, scenario)} · {iso}

- 被测对象：{meta['session'].get('pkg', '')}
- 实车 / 系统：{meta['session'].get('vehicle', '')} / Android 12 (API 31) / user 12
- 执行者：{meta['session'].get('operator', '')}
- 取证方式：logcat 流式落盘 + dumpsys + 截图（见取证包）
- 结论：**{meta['overall']}**（`analyze.py` 草稿，待人工复核）

## 结果

| 检查项 | 结果 | 证据 |
|---|---|---|
{rows}

## 关键读数

- 路由：{metrics.route_counts or '无'}；最后 {metrics.route_last or '无'}
- underruns：{metrics.underruns_max if metrics.underruns_max is not None else '未解析'}
- Total writes：{metrics.total_writes or '无'}
- LUFS：{metrics.lufs or '无'}

## 备注

- 本文件由 `analyze.py` 生成草稿，**status 固定 unverified**；复核通过后按 `db/schema.md` 升级并移动目录。
- 写回后必须同步 `db/index.json`（`entries` + `counts`），提交信息 `db: 新增 MEA-{date}-NN <标题>`。
"""


def main() -> int:
    parser = argparse.ArgumentParser(description="实车取证包分析（草稿）")
    parser.add_argument("run", help="取证目录")
    parser.add_argument("--golden", default=str(Path(__file__).with_name("golden.json")))
    parser.add_argument("--out", default="", help="输出目录（默认 <run>/analysis）")
    parser.add_argument("--quiet", action="store_true")
    ns = parser.parse_args()

    run = Path(ns.run).expanduser().resolve()
    if not run.is_dir():
        print(f"错误：目录不存在：{run}", file=sys.stderr)
        return 2

    golden = merge_golden(DEFAULT_GOLDEN, load_json(Path(ns.golden)))
    checks, metrics, meta = analyze(run, golden)

    out = Path(ns.out).expanduser() if ns.out else run / "analysis"
    out.mkdir(parents=True, exist_ok=True)
    (out / "metrics.json").write_text(
        json.dumps({"meta": meta, "metrics": metrics.__dict__, "checks": [c.__dict__ for c in checks]},
                   ensure_ascii=False, indent=2) + "\n",
        encoding="utf-8",
    )
    (out / "summary.md").write_text(render_summary(run, checks, metrics, meta), encoding="utf-8")
    (out / "db_draft.md").write_text(render_db_draft(run, checks, metrics, meta), encoding="utf-8")

    if not ns.quiet:
        print(f"取证包：{run}")
        print(f"场景：{meta['scenario'] or '未知'}　结论草稿：{meta['overall']}")
        print("")
        for c in checks:
            detail = c.evidence or c.note
            print(f"{c.result:<12} {c.item}" + (f"　{detail}" if detail else ""))
        print("")
        print(f"输出：{out/'summary.md'} / {out/'metrics.json'} / {out/'db_draft.md'}")

    return 0 if meta["overall"] == PASS else (1 if meta["overall"] == FAIL else 3)


if __name__ == "__main__":
    sys.exit(main())
