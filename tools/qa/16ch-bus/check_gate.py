#!/usr/bin/env python3
"""16ch 内部母线测试 · 证据门限校验器（纯 Python 3 标准库）。

用途：
  读取 evidence/<run>/metrics.json，按《docs/测试_16ch内部母线_v1.md》的 PASS/FAIL 门限逐项复核，
  输出逐项判定与总闸门结论；用于防止“口头 PASS / 少字段 / 超门限仍放行”。

输入：--evidence <目录>（其下含 metrics.json）；metrics.json 结构见测试计划 §6。
输出：文本摘要 + 可选 --json 报告；退出码 0=PASS，1=FAIL，2=BLOCKED/输入错误。

用法：
  python3 tools/qa/16ch-bus/check_gate.py --evidence evidence/20261221-T16-001
  python3 tools/qa/16ch-bus/check_gate.py --evidence <dir> --gate release --json gate.json
"""
from __future__ import annotations

import argparse
import hashlib
import json
import sys
from pathlib import Path

REQUIRED_MERGE = ["T1", "T2", "T3", "T4", "T5", "T6", "T7", "T8", "T9", "T10", "T11", "T12"]
REQUIRED_RELEASE = REQUIRED_MERGE + [
    "T6-car", "T7-realcar", "T7-call", "CAP-150", "CAP-12CH",
]

T7_FAKE_CASES = [
    "T7-1-pin-success",
    "T7-1b-dirty-journal-startup-recovery",
    "T7-2-readback-mismatch-abort-restore",
    "T7-3-normal-stop-restore",
    "T7-4-force-kill-next-launch-recover",
    "T7-5-focus-loss-no-auto-resume",
    "T7-6-route-switch-reconfigure",
]


def get(m: dict, key: str, default=None):
    return m.get(key, default)


def check_t1(m: dict) -> list[str]:
    errs = []
    if get(m, "packet_bytes") != 44472:
        errs.append(f"packet_bytes={get(m, 'packet_bytes')} != 44472")
    max_lsb = get(m, "max_abs_lsb_diff")
    if max_lsb is None:
        errs.append("missing max_abs_lsb_diff")
    elif max_lsb > 1:
        errs.append(f"max_abs_lsb_diff={max_lsb} > 1")
    dither = get(m, "dither", "off")
    if dither == "off":
        if get(m, "byte_diff") not in (0, None):
            errs.append(f"dither off byte_diff={get(m, 'byte_diff')} != 0")
        if max_lsb not in (0, None):
            errs.append(f"dither off max_abs_lsb_diff={max_lsb} != 0")
    if get(m, "byte_diff") is None and max_lsb is None:
        errs.append("missing byte_diff/max_abs_lsb_diff")
    return errs


def check_t2(m: dict) -> list[str]:
    errs = []
    dither = get(m, "dither", "off")
    limit = 0 if dither == "off" else 1
    max_lsb = get(m, "max_abs_lsb")
    if max_lsb is None:
        errs.append("missing max_abs_lsb")
    elif max_lsb > limit:
        errs.append(f"max_abs_lsb={max_lsb} > {limit}")
    if dither == "off" and get(m, "nonzero_payload_samples") not in (0, None):
        errs.append(f"nonzero_payload_samples={get(m, 'nonzero_payload_samples')} != 0")
    return errs


def check_t3(m: dict) -> list[str]:
    errs = []
    for k, lim in [
        ("max_abs_lsb_diff", 1),
        ("superposition_max_abs_lsb_diff", 1),
        ("zero_paths_max_abs_lsb", 0),
    ]:
        v = get(m, k)
        if v is None:
            errs.append(f"missing {k}")
        elif v > lim:
            errs.append(f"{k}={v} > {lim}")
    if get(m, "cases_passed", 0) < 4:
        errs.append(f"cases_passed={get(m, 'cases_passed', 0)} < 4")
    return errs


def check_t4(m: dict) -> list[str]:
    errs = []
    limits = [
        ("gain_error_db", 0.01, "le"),
        ("peq_analytical_error_db", 1e-4, "le"),
        ("peq_time_domain_error_db", 0.1, "le"),
        ("fractional_centroid_err_samples", 0.1, "le"),
        ("fractional_energy_outside_window_db", -60.0, "le"),
        ("fractional_passband_ripple_db", 1.5, "le"),
        ("crosstalk_max_abs_lsb", 1, "le"),
        ("adjacent_crosstalk_db", -120.0, "le"),
    ]
    for k, lim, _ in limits:
        v = get(m, k)
        if v is None:
            errs.append(f"missing {k}")
        elif v > lim:
            errs.append(f"{k}={v} > {lim}")
    for k in ["polarity_bit_exact", "integer_delay_bit_exact"]:
        if get(m, k) is not True:
            errs.append(f"{k} must be true")
    return errs


def check_t5(m: dict) -> list[str]:
    errs = []
    if get(m, "packet_bytes") != 44472:
        errs.append(f"packet_bytes={get(m, 'packet_bytes')} != 44472")
    if get(m, "packets_compared", 0) < 2:
        errs.append(f"packets_compared={get(m, 'packets_compared', 0)} < 2")
    max_lsb = get(m, "max_abs_lsb_diff")
    if max_lsb is None:
        errs.append("missing max_abs_lsb_diff")
    elif max_lsb > 1:
        errs.append(f"max_abs_lsb_diff={max_lsb} > 1")
    dither = get(m, "dither", "off")
    if dither == "off" and max_lsb not in (0, None):
        errs.append(f"dither off max_abs_lsb_diff={max_lsb} != 0")
    return errs


def check_t6(m: dict) -> list[str]:
    errs = []
    checks = [
        ("xrt", 50.0, "ge"),
        ("p99_block_ms", 2.6667, "le"),
        ("deadline_misses", 0, "eq"),
        ("alloc_bytes_steady_state", 0, "eq"),
        ("soak_blocks", 112500, "eq"),
        ("soak_packets", 28125, "eq"),
        ("soak_exceptions", 0, "eq"),
        ("nonfinite_samples", 0, "eq"),
        ("audio_thread_cpu_pct", 25.0, "le"),
        ("peak_dbfs", -1.0, "le"),
    ]
    for k, lim, op in checks:
        v = get(m, k)
        if v is None:
            errs.append(f"missing {k}")
            continue
        if op == "ge" and v < lim:
            errs.append(f"{k}={v} < {lim}")
        elif op == "le" and v > lim:
            errs.append(f"{k}={v} > {lim}")
        elif op == "eq" and v != lim:
            errs.append(f"{k}={v} != {lim}")
    ratio = get(m, "xrt_16ch_vs_12ch_ratio")
    if ratio is not None and ratio < 0.5:
        errs.append(f"xrt_16ch_vs_12ch_ratio={ratio} < 0.5")
    return errs


def check_t7(m: dict) -> list[str]:
    errs = []
    cases = get(m, "cases", [])
    if not isinstance(cases, list) or len(cases) < len(T7_FAKE_CASES):
        errs.append(
            f"cases must contain {len(T7_FAKE_CASES)} fake lifecycle cases, "
            f"got {len(cases) if isinstance(cases, list) else 'invalid'}"
        )
        return errs
    by_id = {c.get("id"): c for c in cases if isinstance(c, dict)}
    for cid in T7_FAKE_CASES:
        c = by_id.get(cid)
        if c is None:
            errs.append(f"missing case {cid}")
        elif c.get("status") != "PASS":
            errs.append(f"case {cid} status={c.get('status')}")
    return errs


def check_t8(m: dict) -> list[str]:
    errs = []
    if get(m, "packet_bytes") != 44472:
        errs.append(f"packet_bytes={get(m, 'packet_bytes')} != 44472")
    if get(m, "byte_diff") != 0:
        errs.append(f"byte_diff={get(m, 'byte_diff')} != 0")
    if get(m, "max_abs_lsb_diff") != 0:
        errs.append(f"max_abs_lsb_diff={get(m, 'max_abs_lsb_diff')} != 0")
    return errs


def check_t9(m: dict) -> list[str]:
    errs = []
    wd = get(m, "wet_dry_db")
    if wd is None:
        errs.append("missing wet_dry_db")
    elif not (-25.0 <= wd <= -15.0):
        errs.append(f"wet_dry_db={wd} not in [-25,-15]")
    s, e = get(m, "early_reflection_start_ms"), get(m, "early_reflection_end_ms")
    if s is None or e is None:
        errs.append("missing early_reflection_start_ms/end_ms")
    elif not (10.0 <= s <= 40.0 and 10.0 <= e <= 40.0 and s <= e):
        errs.append(f"early reflection window [{s},{e}] ms not within [10,40]")
    for k, lim in [
        ("early_reflection_pre_energy_db", -60.0),
        ("peak_dbfs", -1.0),
        ("true_peak_dbtp", -1.0),
        ("mono_below_120_side_to_mid_db", -20.0),
        ("mono_below_120_loss_db", 1.0),
    ]:
        v = get(m, k)
        if v is None:
            errs.append(f"missing {k}")
        elif v > lim:
            errs.append(f"{k}={v} > {lim}")
    if get(m, "mono_below_120_corr") is None or get(m, "mono_below_120_corr") < 0.98:
        errs.append(f"mono_below_120_corr={get(m, 'mono_below_120_corr')} < 0.98")
    click = get(m, "click_max_delta_factor")
    if click is None or click > 1.2:
        errs.append(f"click_max_delta_factor={click} > 1.2")
    if get(m, "clipped_samples", 0) != 0:
        errs.append(f"clipped_samples={get(m, 'clipped_samples')} != 0")
    return errs


def check_t10(m: dict) -> list[str]:
    errs = []
    tr = get(m, "transition_ms")
    if tr is None:
        errs.append("missing transition_ms")
    elif not (150.0 <= tr <= 300.0):
        errs.append(f"transition_ms={tr} not in [150,300]")
    for k, lim in [("lufs_diff_lu", 1.0), ("peak_dbfs", -1.0), ("zero_run_ms", 1.0)]:
        v = get(m, k)
        if v is None:
            errs.append(f"missing {k}")
        elif v > lim:
            errs.append(f"{k}={v} > {lim}")
    click = get(m, "click_max_delta_factor")
    if click is None or click > 1.2:
        errs.append(f"click_max_delta_factor={click} > 1.2")
    return errs


def check_t11(m: dict) -> list[str]:
    errs = []
    if get(m, "ceiling_dbfs") != -1.0:
        errs.append(f"ceiling_dbfs={get(m, 'ceiling_dbfs')} != -1.0")
    for k, lim in [
        ("max_sample_peak_dbfs", -1.0),
        ("true_peak_dbtp", -1.0),
        ("overshoot_db", 0.0),
        ("dc_offset", 0.01),
    ]:
        v = get(m, k)
        if v is None:
            errs.append(f"missing {k}")
        elif v > lim:
            errs.append(f"{k}={v} > {lim}")
    for k in ["samples_over_ceiling", "nonfinite_samples"]:
        if get(m, k) != 0:
            errs.append(f"{k}={get(m, k)} != 0")
    if get(m, "overload_db") is not None and get(m, "overload_db") < 6.0:
        errs.append(f"overload_db={get(m, 'overload_db')} < 6.0")
    return errs


def check_t12(m: dict) -> list[str]:
    errs = []
    for k, lim in [
        ("pop_violations", 0),
        ("exceptions", 0),
        ("nonfinite_samples", 0),
        ("packets", 28125),
        ("duration_s", 600),
    ]:
        if get(m, k) != lim:
            errs.append(f"{k}={get(m, k)} != {lim}")
    drift = get(m, "delay_drift_samples")
    if drift is None:
        errs.append("missing delay_drift_samples")
    elif drift > 1:
        errs.append(f"delay_drift_samples={drift} > 1")
    peak = get(m, "peak_dbfs")
    if peak is None or peak > -1.0:
        errs.append(f"peak_dbfs={peak} > -1.0")
    return errs


def check_t6_car(m: dict) -> list[str]:
    errs = []
    for k, lim, op in [
        ("audio_thread_cpu_pct", 15.0, "le"),
        ("process_cpu_pct", 30.0, "le"),
        ("underruns", 0, "eq"),
        ("short_writes", 0, "eq"),
        ("xrt", 20.0, "ge"),
    ]:
        v = get(m, k)
        if v is None:
            errs.append(f"missing {k}")
        elif (op == "le" and v > lim) or (op == "ge" and v < lim) or (op == "eq" and v != lim):
            errs.append(f"{k}={v} fails {op} {lim}")
    return errs


def check_t7_realcar(m: dict) -> list[str]:
    errs = []
    for k in [
        "pin_readback_match",
        "restore_after_stop",
        "recover_after_kill",
        "dirty_journal_recovered",
        "no_auto_resume_after_focus",
        "route_switch_reconfigured",
        "eq_judgment_20_8000hz",
        "surround_policy_ok",
    ]:
        if get(m, k) is not True:
            errs.append(f"{k} must be true")
    return errs


def check_t7_call(m: dict) -> list[str]:
    errs = []
    if get(m, "in_call_transient_fallback") is not True:
        errs.append("in_call_transient_fallback must be true")
    if get(m, "no_failed_this_boot_lock") is not True:
        errs.append("no_failed_this_boot_lock must be true")
    if get(m, "call_end_reload_3da") is not True:
        errs.append("call_end_reload_3da must be true")
    return errs


def check_cap_150(m: dict) -> list[str]:
    errs = []
    if get(m, "packets", 0) < 150:
        errs.append(f"packets={get(m, 'packets', 0)} < 150")
    if get(m, "underruns") != 0:
        errs.append(f"underruns={get(m, 'underruns')} != 0")
    if get(m, "short_writes", 0) != 0:
        errs.append(f"short_writes={get(m, 'short_writes', 0)} != 0")
    sha = get(m, "sample_sha256")
    if not isinstance(sha, str) or len(sha) < 32:
        errs.append("missing legal sample_sha256")
    return errs


def check_cap_12ch(m: dict) -> list[str]:
    errs = []
    if get(m, "existence_verified") is not True:
        errs.append("existence_verified must be true")
    if get(m, "channels_audible") != 12:
        errs.append(f"channels_audible={get(m, 'channels_audible')} != 12")
    if get(m, "packet_bytes") != 44472:
        errs.append(f"packet_bytes={get(m, 'packet_bytes')} != 44472")
    if get(m, "capture_done") is not True:
        errs.append("capture_done must be true (存在性已验 != 回采完成)")
    if get(m, "channels_captured") != 12:
        errs.append(f"channels_captured={get(m, 'channels_captured')} != 12")
    if get(m, "judgment_hz") != [20, 8000]:
        errs.append(f"judgment_hz={get(m, 'judgment_hz')} != [20, 8000]")
    if get(m, "order_matches_7_1_4") is not True:
        errs.append("order_matches_7_1_4 must be true")
    return errs


CHECKERS = {
    "T1": check_t1, "T2": check_t2, "T3": check_t3, "T4": check_t4,
    "T5": check_t5, "T6": check_t6, "T7": check_t7, "T8": check_t8,
    "T9": check_t9, "T10": check_t10, "T11": check_t11, "T12": check_t12,
    "T6-car": check_t6_car, "T7-realcar": check_t7_realcar, "T7-call": check_t7_call,
    "CAP-150": check_cap_150, "CAP-12CH": check_cap_12ch,
}


def verify_artifacts(entry: dict, evidence_dir: Path) -> list[str]:
    errs = []
    for art in entry.get("artifacts", []) or []:
        if art.get("external"):
            continue
        p = art.get("path")
        if not p:
            errs.append(f"{entry.get('id')}: artifact missing path")
            continue
        fp = evidence_dir / p
        if not fp.exists():
            errs.append(f"{entry.get('id')}: artifact not found: {p}")
            continue
        want = art.get("sha256")
        if want:
            got = hashlib.sha256(fp.read_bytes()).hexdigest()
            if got != want:
                errs.append(f"{entry.get('id')}: artifact sha256 mismatch: {p}")
    return errs


def main() -> int:
    ap = argparse.ArgumentParser(description="Check 16ch internal-bus evidence metrics against QA gates")
    ap.add_argument("--evidence", required=True, help="evidence directory containing metrics.json")
    ap.add_argument("--gate", choices=["merge", "release"], default="merge")
    ap.add_argument("--json")
    args = ap.parse_args()

    ev = Path(args.evidence)
    mf = ev / "metrics.json"
    if not mf.exists():
        print(f"BLOCKED: {mf} not found", file=sys.stderr)
        return 2
    try:
        doc = json.loads(mf.read_text(encoding="utf-8"))
    except Exception as e:
        print(f"BLOCKED: invalid metrics.json: {e}", file=sys.stderr)
        return 2

    tests = {t.get("id"): t for t in doc.get("tests", []) if isinstance(t, dict)}
    required = REQUIRED_RELEASE if args.gate == "release" else REQUIRED_MERGE
    results = []
    any_fail = False
    any_blocked = False
    for tid in required:
        entry = tests.get(tid)
        if entry is None:
            results.append({"id": tid, "status": "BLOCKED", "reasons": ["missing test entry"]})
            any_blocked = True
            continue
        status = entry.get("status")
        reasons = []
        pending_statuses = {
            "BLOCKED",
            "NOT_RUN",
            "QUALIFIED_PENDING_REPRO",
            "EXISTENCE_VERIFIED_CAPTURE_PENDING",
        }
        if status in pending_statuses or status is None:
            results.append({"id": tid, "status": status or "NOT_RUN", "reasons": ["not fully verified / pending"]})
            any_blocked = True
            continue
        if status != "PASS":
            results.append({"id": tid, "status": status, "reasons": ["reported non-PASS"]})
            any_fail = True
            continue
        measured = entry.get("measured", {}) or {}
        reasons = CHECKERS[tid](measured)
        reasons += verify_artifacts(entry, ev)
        if reasons:
            any_fail = True
            results.append({"id": tid, "status": "FAIL", "reasons": reasons})
        else:
            results.append({"id": tid, "status": "PASS", "reasons": []})

    if any_fail:
        gate = "FAIL"
    elif any_blocked:
        gate = "BLOCKED"
    else:
        gate = "PASS"
    report = {
        "schema": "qa.16ch-bus.gate.v1",
        "evidence": str(ev),
        "gate_mode": args.gate,
        "branch": doc.get("branch"),
        "commit": doc.get("commit"),
        "gate_status": gate,
        "tests": results,
    }
    print(f"gate={gate} mode={args.gate}")
    for r in results:
        line = f"  {r['id']}: {r['status']}"
        if r["reasons"]:
            line += " — " + "; ".join(r["reasons"])
        print(line)
    if args.json:
        Path(args.json).write_text(json.dumps(report, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
    if gate == "FAIL":
        return 1
    if gate == "BLOCKED":
        return 2
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
