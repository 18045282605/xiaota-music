#!/usr/bin/env python3
"""解析 20261220-R597 测量样本为《调音数据模型 v1》规范化模型，并输出校验报告。

用途：tuning-solver 的输入层。只读 evidence/**，不修改源文件。
输入：--input-dir 默认 evidence/20261220-R597/measurement
输出：--out 校验报告 JSON（含 15 个文件 sha256、规范化摘要、issues、选中求解输入曲线）
用法：python3 parse_measurements.py --input-dir <measurement_dir> --out report.json
"""
from __future__ import annotations

import argparse
import csv
import hashlib
import json
import math
import os
import re
import sys
from pathlib import Path

SCHEMA_VERSION = 1
ADAPTER_ID = "tuning-solver/parse_measurements"
ADAPTER_VERSION = "1.0"

CHANNEL_NAMES = ["FL", "FR", "FC", "LFE", "BL", "BR", "SL", "SR", "TFL", "TFR", "TBL", "TBR"]
CABIN10_HZ = [60.0, 90.3, 118.3, 149.1, 230.0, 480.0, 910.0, 2000.0, 3600.0, 14000.0]
MODAL_HZ = [90.3, 118.3, 149.1]
STANDARD_31_HZ = [
    20, 25, 31.5, 40, 50, 63, 80, 100, 125, 160, 200, 250, 315, 400, 500, 630, 800,
    1000, 1250, 1600, 2000, 2500, 3150, 4000, 5000, 6300, 8000, 10000, 12500, 16000, 20000,
]
OVERLAY_23_HZ = [50, 63, 80, 100, 125, 160, 200, 250, 315, 400, 500, 630, 800, 1000,
                 1250, 1600, 2000, 2500, 3150, 4000, 5000, 6300, 8000]
SUBSET_10_HZ = [63, 125, 160, 250, 500, 1000, 2000, 4000, 8000, 10000]

SAMPLE_15 = [
    "avtr_speaker_layout.json",
    "ch12_baseline_full.csv",
    "ch12_baseline_meta.json",
    "ch12_baseline_U7Pro_center_ear_subset.csv",
    "ch12_results_full.json",
    "channel_delays.csv",
    "channel_frequency_response.csv",
    "measurement_metadata.json",
    "meta.json",
    "p0_2_builtinmic_analysis.json",
    "p0_2b_5modes_analysis.json",
    "p0_2_eq_overlay_results.json",
    "room_modes_provisional.json",
    "target_curve_cabin10_provisional.json",
    "tones_sheet.csv",
]

EQ_KEYS = ["bass0", "superbass", "bass", "bassmid", "mid", "midtre", "treble", "supertreble", "treble0"]


class Issues:
    def __init__(self):
        self.items = []

    def add(self, rule_id, level, file, location, expected, actual, message):
        self.items.append({
            "rule_id": rule_id,
            "level": level,
            "file": file,
            "location": location,
            "expected": expected,
            "actual": actual,
            "message": message,
        })

    def summary(self):
        errors = sum(1 for i in self.items if i["level"] == "error")
        warnings = sum(1 for i in self.items if i["level"] == "warning")
        return {"total": len(self.items), "errors": errors, "warnings": warnings}


def sha256_file(path: Path) -> str:
    h = hashlib.sha256()
    with open(path, "rb") as f:
        for chunk in iter(lambda: f.read(1 << 16), b""):
            h.update(chunk)
    return h.hexdigest()


def read_text_raw(path: Path):
    raw = path.read_bytes()
    has_bom = raw.startswith(b"\xef\xbb\xbf")
    text = raw.decode("utf-8-sig")
    return text, ("utf-8-bom" if has_bom else "utf-8")


def read_json(path: Path, issues: Issues):
    try:
        text, enc = read_text_raw(path)
        data = json.loads(text)
        return data, enc
    except Exception as e:  # noqa: BLE001
        issues.add("E_PARSE", "error", path.name, "$", "合法 JSON", str(e), "JSON 解析失败")
        return None, "utf-8"


def read_csv(path: Path, issues: Issues):
    try:
        text, enc = read_text_raw(path)
        reader = csv.DictReader(text.splitlines())
        rows = list(reader)
        return rows, reader.fieldnames or [], enc
    except Exception as e:  # noqa: BLE001
        issues.add("E_PARSE", "error", path.name, "$", "合法 CSV", str(e), "CSV 解析失败")
        return [], [], "utf-8"


def is_finite_number(x):
    return isinstance(x, (int, float)) and not isinstance(x, bool) and math.isfinite(x)


def to_float(s):
    if s is None:
        return None
    if isinstance(s, (int, float)) and not isinstance(s, bool):
        return float(s)
    t = str(s).strip()
    if t == "":
        return None
    try:
        v = float(t)
        return v if math.isfinite(v) else None
    except ValueError:
        return None


def to_int(s):
    v = to_float(s)
    if v is None or v != int(v):
        return None
    return int(v)


def check_31_grid(cents, file, loc, issues):
    if len(cents) != 31:
        issues.add("V-GEN-002", "error", file, loc, 31, len(cents), "频带数必须为 31")
        return False
    ok = True
    for i, (c, std) in enumerate(zip(cents, STANDARD_31_HZ)):
        if not is_finite_number(c):
            issues.add("V-GEN-003", "error", file, f"{loc}[{i}]", "finite", c, "频点非有限值")
            ok = False
            continue
        rel = abs(float(c) - std) / std
        if rel > 1e-4:
            issues.add("V-FR-001", "error", file, f"{loc}[{i}]", std, c, f"频点偏离标准 1/3 oct 网格 {rel:.5%}")
            ok = False
    return ok


def validate_curve_values(db, file, loc, issues):
    ok = True
    if not isinstance(db, list):
        issues.add("V-GEN-004", "error", file, loc, "list", type(db).__name__, "频响数组缺失")
        return False
    for i, v in enumerate(db):
        if not is_finite_number(v):
            issues.add("V-GEN-003", "error", file, f"{loc}[{i}]", "finite", v, "幅度非有限值")
            ok = False
        elif not (-200.0 <= float(v) <= 80.0):
            issues.add("V-FR-002", "error", file, f"{loc}[{i}]", "[-200,+80] dB", v, "幅度越界")
            ok = False
    return ok


def parse_eq_text(raw: str, prev_eq=None):
    eq = None
    m = re.search(r"eq=\[([^\]]*)\]", raw, re.I) or re.search(r"\bEQ(?:\s+CUSTOMIZE)?\s*\[([^\]]+)\]", raw, re.I)
    if m:
        vals = [to_int(x) for x in m.group(1).split(",")]
        if len(vals) == 9 and all(v is not None for v in vals):
            eq = dict(zip(EQ_KEYS, vals))
    elif re.search(r"\bEQ\s+all\s+0\b", raw, re.I) or re.search(r"\bEQ\s+flat\b", raw, re.I):
        eq = {k: 0 for k in EQ_KEYS}
    elif re.search(r"\bsame\s+EQ\b", raw, re.I) and prev_eq is not None:
        eq = dict(prev_eq)
    out = {"eq_mode": None, "eq_bands": eq, "raw_text": raw, "snapshot_hash": None,
           "readback_matches_write": None}
    for key, field in [
        ("eqMode", "eq_mode"), ("surround", "surround"), ("loudness", "loudness"),
        ("volAdaptive", "vol_adaptive"), ("headrest", "headrest"), ("smartVol", "smart_vol"),
        ("spatialEffect", "spatial_effect"), ("ssAdaptive", "ss_adaptive"),
        ("mediaFeature", "media_feature"), ("soundSim", "sound_sim"),
        ("specField", "spec_field"), ("sweetSpot", "sweet_spot"),
    ]:
        m = re.search(rf"\b{key}=([A-Za-z0-9_-]+)", raw)
        if m:
            val = m.group(1)
            out[field] = to_int(val) if re.fullmatch(r"-?\d+", val) else val
    return out


def parse_all(measurement_dir: Path):
    issues = Issues()
    files = {}
    for name in SAMPLE_15:
        p = measurement_dir / name
        if not p.exists():
            issues.add("V-META-002", "error", name, "$", "文件存在", "missing", "样本文件缺失")
            files[name] = {"exists": False}
        else:
            text, enc = read_text_raw(p)
            files[name] = {
                "exists": True,
                "path": f"evidence/20261220-R597/measurement/{name}",
                "bytes": p.stat().st_size,
                "sha256": sha256_file(p),
                "source_encoding": enc,
            }

    # manifest.sha256 校验（若存在）
    manifest = measurement_dir.parent / "manifest.sha256"
    manifest_entries = {}
    if manifest.exists():
        for line in manifest.read_text(encoding="utf-8").splitlines():
            parts = line.strip().split()
            if len(parts) == 2:
                manifest_entries[parts[1]] = parts[0]
    manifest_base = measurement_dir.parent
    manifest_checked = 0
    for name in SAMPLE_15:
        if not files[name]["exists"]:
            continue
        key = f"measurement/{name}"
        if key in manifest_entries:
            manifest_checked += 1
            actual = files[name]["sha256"]
            if actual != manifest_entries[key]:
                issues.add("V-META-002", "error", name, "sha256", manifest_entries[key], actual,
                           "文件 sha256 与 manifest.sha256 不符")

    normalized = {
        "schema_version": SCHEMA_VERSION,
        "adapter_id": ADAPTER_ID,
        "adapter_version": ADAPTER_VERSION,
        "source_dir": str(measurement_dir),
        "source_files": files,
        "manifest_verified_files": manifest_checked,
        "measurement_runs": [],
        "measurement_points": [],
        "calibrations": [],
        "frequency_responses": [],   # 规范频响点（可能较大；仅内存/可选落盘）
        "curves": {},                # 求解器便捷索引
        "channel_alignments": [],
        "channel_definitions": [],
        "diff_results": [],
        "oem_eq_states": [],
        "target_curve": None,
        "room_modes": [],
        "tone_localization": [],
        "missing_samples": [],
    }

    # ---------------- meta.json ----------------
    meta_path = measurement_dir / "meta.json"
    if meta_path.exists():
        d, _ = read_json(meta_path, issues)
        if isinstance(d, dict):
            channels = d.get("channels")
            if channels != CHANNEL_NAMES:
                issues.add("V-META-001", "error", "meta.json", "channels", CHANNEL_NAMES, channels,
                           "meta.json channels 与 EngineSpec.CHANNEL_NAMES 不一致")
            mic = d.get("mic") or {}
            pos = d.get("position") or {}
            cap = d.get("capture") or {}
            test = d.get("test") or {}
            calibrated = bool(mic.get("calibration_file") and mic.get("calibration_sha256"))
            if not calibrated:
                issues.add("V-CAL-001", "warning", "meta.json", "mic.calibration_file",
                           "calibration_file+sha256", None, "未校准：不得产生绝对 SPL")
            point_id = "driver-center-ear" if "U7Pro" in str(pos.get("seat")) else "cabin-fixed-mic"
            normalized["measurement_runs"].append({
                "schema_version": 1,
                "run_id": d.get("run_id") or "unknown",
                "date": d.get("date"),
                "vehicle": d.get("vehicle"),
                "system": d.get("system"),
                "operator": d.get("operator"),
                "mic_id": None,
                "mic_model": mic.get("model"),
                "calibrated": calibrated,
                "position_id": point_id,
                "capture": {
                    "sample_rate_hz": cap.get("sample_rate"),
                    "channels": cap.get("channels"),
                    "format": cap.get("format"),
                    "duration_s": cap.get("duration_s"),
                    "raw_files": [cap.get("files")],
                },
                "signal": {"raw": test.get("signal"), "amp_dbfs": None, "level_dbfs": test.get("level_dbfs")},
                "provisional": True,
                "validity": "provisional",
                "origin": "measured",
                "note": "R597 本轮上下文；内置麦未校准、单次、原始 PCM 在外部归档",
                "source_files": ["meta.json"],
                "run_id_generated": False,
            })
            normalized["measurement_points"].append({
                "point_id": point_id, "run_id": d.get("run_id"), "seat": "cabin" if point_id.startswith("cabin") else "driver",
                "seat_raw": pos.get("seat"), "x_m": None, "y_m": None, "z_m": None,
                "height_cm": pos.get("height_cm"), "orientation": pos.get("orientation"),
                "mic_mount": "fixed_cabin_mic" if point_id.startswith("cabin") else "ear_reference",
                "reference_ear": None, "note": pos.get("note"),
                "provisional": True, "validity": "provisional",
            })
            normalized["calibrations"].append({
                "calibration_id": None, "mic_model": mic.get("model"),
                "calibration_file": mic.get("calibration_file"),
                "calibration_sha256": mic.get("calibration_sha256"),
                "sensitivity_db": None, "correction_curve": None,
                "note": mic.get("note"), "validity": "missing",
            })
            if cap.get("sample_rate") != 48000:
                issues.add("V-META-001", "error", "meta.json", "capture.sample_rate",
                           48000, cap.get("sample_rate"), "capture.sample_rate 须为 48000")
            if test.get("level_dbfs") is None:
                normalized["missing_samples"].append({
                    "field": "meta.json.test.level_dbfs / mic.calibration_*",
                    "impact": "无绝对 SPL、无校准曲线；只能做相对频响",
                })

    # ---------------- measurement_metadata.json ----------------
    mm_path = measurement_dir / "measurement_metadata.json"
    if mm_path.exists():
        d, _ = read_json(mm_path, issues)
        if isinstance(d, dict):
            h8 = files["measurement_metadata.json"]["sha256"][:8]
            run_id = f"legacy-{d.get('date')}-{h8}"
            snap = parse_eq_text(str((d.get("sdk") or {}).get("snapshot_before", "")))
            if snap["eq_bands"] is None:
                issues.add("V-GEN-004", "warning", "measurement_metadata.json", "sdk.snapshot_before",
                           "可解析 9 段 EQ", "raw only", "snapshot_before 未能解析 9 段，保留 raw")
            else:
                for k, v in snap["eq_bands"].items():
                    if not (-7 <= v <= 7):
                        issues.add("V-GEN-004", "error", "measurement_metadata.json",
                                   f"sdk.snapshot_before.eq_bands.{k}", "[-7,7]", v, "EQ 档位越界")
            snap["origin"] = "manual"
            snap["provisional"] = True
            snap["validity"] = "provisional"
            snap["source"] = "measurement_metadata.json:sdk.snapshot_before"
            normalized["oem_eq_states"].append(snap)
            normalized["measurement_runs"].append({
                "schema_version": 1, "run_id": run_id, "run_id_generated": True,
                "date": d.get("date"), "vehicle": "Avatr 06 / ICHU3200E16-ADV（12-19 旧批次）",
                "system": "Android 12 API31 / user 12",
                "operator": "云屿测量线（12-19）",
                "mic_model": (d.get("phone") or {}).get("model"),
                "calibrated": False, "position_id": "driver-center-ear",
                "env_raw": d.get("env"), "media_volume": d.get("media_volume"),
                "provisional": True, "validity": "provisional", "origin": "measured",
                "note": "12-19 旧批次，与 20261220-R597 不得合并",
                "source_files": ["measurement_metadata.json"],
            })
            normalized["measurement_points"].append({
                "point_id": "driver-center-ear", "run_id": run_id, "seat": "driver",
                "seat_raw": ((d.get("phone") or {}).get("position")),
                "x_m": None, "y_m": None, "z_m": None, "height_cm": None,
                "orientation": None, "mic_mount": "ear_reference", "reference_ear": None,
                "note": (d.get("phone") or {}).get("position"), "provisional": True, "validity": "provisional",
            })

    # ---------------- ch12_baseline_meta.json ----------------
    cbm_path = measurement_dir / "ch12_baseline_meta.json"
    if cbm_path.exists():
        d, _ = read_json(cbm_path, issues)
        if isinstance(d, dict):
            if "63" in str(d.get("note", "")) and "10k" in str(d.get("note", "")):
                issues.add("note_mismatch", "warning", "ch12_baseline_meta.json", "note",
                           "note 称 63-10k subset", "实际只有 10 个非连续频点（63/125/160/250/500/1k/2k/4k/8k/10k）",
                           "note 与实际频点数/网格不一致")
            normalized["measurement_runs"].append({
                "schema_version": 1, "run_id": "legacy-2026-12-19-u7pro-ch12", "run_id_generated": True,
                "date": d.get("date"), "vehicle": "R3258H241597（12-19 旧批次）",
                "mic_model": d.get("mic"), "calibrated": False, "position_id": "driver-center-ear",
                "provisional": True, "validity": "provisional", "origin": "measured",
                "note": d.get("note"), "source_ref": d.get("source"),
                "source_files": ["ch12_baseline_meta.json"],
            })
            normalized["missing_samples"].append({
                "field": "ch12_baseline_meta / ch4 / ch3(LFE)",
                "impact": "12 路 U7Pro 基线为单次 provisional；ch4 仅 1 次有效、ch3(LFE) 复测不一致，无重复性统计",
            })

    # ---------------- ch12_results_full.json ----------------
    full_path = measurement_dir / "ch12_results_full.json"
    full = {}
    if full_path.exists():
        d, _ = read_json(full_path, issues)
        if isinstance(d, dict):
            full = d
            keys = sorted(d.keys(), key=lambda x: int(x) if str(x).isdigit() else 999)
            if [str(i) for i in range(12)] != sorted(keys, key=int):
                issues.add("V-GEN-001", "error", "ch12_results_full.json", "$", "键 0..11", keys, "通道键不完整")
            for k in keys:
                ch = int(k)
                r = d[k]
                loc = f"{k}"
                if r.get("ch") != ch:
                    issues.add("V-GEN-001", "error", "ch12_results_full.json", f"{loc}.ch", ch, r.get("ch"), "ch 与键不一致")
                cents, db = r.get("cents"), r.get("db")
                if check_31_grid(cents, "ch12_results_full.json", f"{loc}.cents", issues) and isinstance(db, list):
                    if len(db) != len(cents):
                        issues.add("V-GEN-002", "error", "ch12_results_full.json", f"{loc}.db", len(cents), len(db), "db 长度不匹配")
                    validate_curve_values(db, "ch12_results_full.json", f"{loc}.db", issues)
                tau, ir = r.get("tau_ms"), r.get("ir_peak_s")
                if is_finite_number(tau) and is_finite_number(ir):
                    tau_calc = (float(ir) - 6.0) * 1000.0
                    if abs(tau_calc - float(tau)) > 0.001:
                        issues.add("V-TIME-001", "error", "ch12_results_full.json", f"{loc}.tau_ms",
                                   round(tau_calc, 6), tau, "tau_ms 与 (ir_peak_s-6.0)*1000 不一致")
                    if not (-200.0 <= float(tau) <= 800.0):
                        issues.add("V-TIME-002", "error", "ch12_results_full.json", f"{loc}.tau_ms", "[-200,800]", tau, "tau 越界")
                drift = r.get("drift_ppm")
                if is_finite_number(drift):
                    if abs(drift) >= 5000:
                        issues.add("V-TIME-006", "error", "ch12_results_full.json", f"{loc}.drift_ppm", "|drift|<5000", drift, "drift 硬拒绝")
                    elif abs(drift) > 500:
                        issues.add("V-TIME-006", "warning", "ch12_results_full.json", f"{loc}.drift_ppm", "|drift|<=500", drift, "drift 告警")
                rms = r.get("rms_sig")
                if is_finite_number(rms) and float(rms) <= -80.0:
                    issues.add("V-TIME-007", "error", "ch12_results_full.json", f"{loc}.rms_sig", ">-80 dBFS", rms, "rms_sig 低于硬阈值")
                markers = r.get("markers")
                if isinstance(markers, list) and len(markers) == 2 and all(is_finite_number(x) for x in markers):
                    sep_s = (float(markers[1]) - float(markers[0])) / 48000.0
                    if abs(sep_s - 7.0) > 0.04 * 7.0:
                        issues.add("V-TIME-008", "warning", "ch12_results_full.json", f"{loc}.markers", "7.0 s ±4%", round(sep_s, 4), "双标记间距异常")
                for fld in ("rms_pre", "rms_tail"):
                    if is_finite_number(rms) and is_finite_number(r.get(fld)) and float(r[fld]) > float(rms) + 6.0:
                        issues.add("V-TIME-008", "warning", "ch12_results_full.json", f"{loc}.{fld}",
                                   f"<= rms_sig+6 ({float(rms)+6:.1f})", r.get(fld), "背景/尾音高于信号 +6 dB")
                if cents and db:
                    for c, v in zip(cents, db):
                        normalized["frequency_responses"].append({
                            "run_id": "legacy-2026-12-19-u7pro-ch12", "point_id": "driver-center-ear",
                            "channel_index": ch, "logical": CHANNEL_NAMES[ch], "variant": "ch12_baseline",
                            "freq_hz": float(c), "magnitude_db": float(v),
                            "reference": "band_avg_700_1400hz", "absolute_spl_db": None,
                            "valid_band": {"f_low_hz": 20.0, "f_high_hz": 20000.0, "reason": "U7Pro 中心耳位单次 provisional"},
                            "provisional": True, "validity": "provisional", "origin": "measured",
                            "note": "12-19 U7Pro 中心耳位 31 带基线（单次、未校准）",
                            "source_file": "ch12_results_full.json",
                        })
                    normalized["curves"][f"ch12_results_full.json::ch{ch}"] = {
                        "source_file": "ch12_results_full.json", "variant": f"ch{ch}",
                        "channel_index": ch, "logical": CHANNEL_NAMES[ch],
                        "freq_hz": [float(c) for c in cents], "magnitude_db": [float(v) for v in db],
                        "reference": "band_avg_700_1400hz", "absolute_spl_db": None,
                        "valid_band": {"f_low_hz": 20.0, "f_high_hz": 20000.0,
                                       "reason": "U7Pro 中心耳位单次 provisional；ch4 仅 1 次、ch3(LFE) 复测不一致"},
                        "provisional": True, "validity": "provisional", "origin": "measured",
                        "grid_type": "third_oct_31", "band_count": 31,
                        "state": None, "state_source": "not_available",
                    }
                normalized["channel_alignments"].append({
                    "run_id": "legacy-2026-12-19-u7pro-ch12", "point_id": "driver-center-ear",
                    "ch": ch, "logical": CHANNEL_NAMES[ch], "seat": "driver_center_ear",
                    "tau_ms": tau, "ir_peak_s": ir, "drift_ppm": drift,
                    "rms_sig_dbfs": rms, "rms_pre_dbfs": r.get("rms_pre"),
                    "rms_tail_dbfs": r.get("rms_tail"), "attempt": r.get("attempt", 1),
                    "wav": r.get("wav"), "provisional": True, "validity": "provisional", "origin": "measured",
                    "source_file": "ch12_results_full.json",
                })
            if all((d[k].get("attempt") == 1) for k in d):
                issues.add("V-GEN-005", "warning", "ch12_results_full.json", "attempt", "重复 trial", "all attempt=1",
                           "全部通道仅 1 次 trial，无重复性统计")

    # ---------------- ch12_baseline_full.csv ----------------
    bf_path = measurement_dir / "ch12_baseline_full.csv"
    if bf_path.exists():
        rows, fields, enc = read_csv(bf_path, issues)
        if enc != "utf-8-bom":
            issues.add("W_ENCODING", "warning", "ch12_baseline_full.csv", "$", "UTF-8 BOM", enc, "预期 UTF-8 BOM")
        freq_cols = [f for f in fields if f.endswith("Hz")]
        if len(rows) != 12 or len(freq_cols) != 31:
            issues.add("V-GEN-002", "error", "ch12_baseline_full.csv", "$", "12 行 × 31 频带", f"{len(rows)} 行 × {len(freq_cols)} 带", "行数/频带数不符")
        seen = set()
        for ri, row in enumerate(rows):
            ch = to_int(row.get("ch"))
            if ch is None or not (0 <= ch < 12) or ch in seen:
                issues.add("V-GEN-001", "error", "ch12_baseline_full.csv", f"row{ri+2}.ch", "唯一 0..11", row.get("ch"), "通道号非法/重复")
                continue
            seen.add(ch)
            if row.get("name") != CHANNEL_NAMES[ch]:
                issues.add("V-GEN-001", "error", "ch12_baseline_full.csv", f"row{ri+2}.name", CHANNEL_NAMES[ch], row.get("name"), "logical 不匹配")
            tau = to_float(row.get("tau_ms"))
            r = full.get(str(ch))
            if r and tau is not None:
                if abs(tau - float(r["tau_ms"])) > 0.006:
                    issues.add("V-TIME-004", "error", "ch12_baseline_full.csv", f"row{ri+2}.tau_ms", r["tau_ms"], tau, "tau_ms 与 JSON 差 >0.006 ms")
            drift = to_float(row.get("drift_ppm"))
            if r and drift is not None and abs(drift - float(r["drift_ppm"])) > 0.06:
                issues.add("V-TIME-004", "error", "ch12_baseline_full.csv", f"row{ri+2}.drift_ppm", r["drift_ppm"], drift, "drift 与 JSON 差 >0.06 ppm")
            rms = to_float(row.get("rms_sig_dbfs"))
            if r and rms is not None:
                if abs(rms - float(r["rms_sig"])) > 0.051:
                    issues.add("V-TIME-007", "error", "ch12_baseline_full.csv", f"row{ri+2}.rms_sig_dbfs", r["rms_sig"], rms, "rms_sig 与 JSON 差 >0.051 dB")
                if rms <= -80.0:
                    issues.add("V-TIME-007", "error", "ch12_baseline_full.csv", f"row{ri+2}.rms_sig_dbfs", ">-80", rms, "rms_sig 低于硬阈值")
            delta = to_float(row.get("delta_vs_ch0_ms"))
            tau0 = to_float(rows[0].get("tau_ms")) if rows else None
            if delta is not None and tau is not None and tau0 is not None:
                if abs(delta - (tau - tau0)) > 0.011:
                    issues.add("V-TIME-003", "error", "ch12_baseline_full.csv", f"row{ri+2}.delta_vs_ch0_ms",
                               round(tau - tau0, 4), delta, "delta_vs_ch0 与 tau 差不一致")
            vals = []
            for f in freq_cols:
                v = to_float(row.get(f))
                hz = to_float(f[:-2])
                if v is None or hz is None:
                    issues.add("V-GEN-003", "error", "ch12_baseline_full.csv", f"row{ri+2}.{f}", "number", row.get(f), "频带值非法")
                    vals.append(None)
                    continue
                vals.append(v)
                if r:
                    idx = None
                    for i, c in enumerate(r["cents"]):
                        if abs(float(c) - hz) < 0.01:
                            idx = i
                            break
                    if idx is not None and abs(v - float(r["db"][idx])) > 0.051:
                        issues.add("V-FR-003", "error", "ch12_baseline_full.csv", f"row{ri+2}.{f}",
                                   "≤0.051 dB vs ch12_results_full", round(abs(v - float(r["db"][idx])), 4), "基线 CSV 与全精度 JSON 不一致")
            if all(v is not None for v in vals):
                normalized["curves"][f"ch12_baseline_full.csv::ch{ch}"] = {
                    "source_file": "ch12_baseline_full.csv", "variant": f"ch{ch}",
                    "channel_index": ch, "logical": CHANNEL_NAMES[ch],
                    "freq_hz": [float(f[:-2]) for f in freq_cols], "magnitude_db": vals,
                    "reference": "band_avg_700_1400hz", "absolute_spl_db": None,
                    "valid_band": {"f_low_hz": 20.0, "f_high_hz": 20000.0, "reason": "12-19 U7Pro 单次 provisional"},
                    "provisional": True, "validity": "provisional", "origin": "measured",
                    "grid_type": "third_oct_31", "band_count": 31,
                    "state": None, "state_source": "not_available",
                }

    # ---------------- subset CSV ----------------
    sub_path = measurement_dir / "ch12_baseline_U7Pro_center_ear_subset.csv"
    if sub_path.exists():
        rows, fields, enc = read_csv(sub_path, issues)
        freq_cols = [f for f in fields if f.endswith("Hz")]
        if len(rows) != 12 or len(freq_cols) != 10:
            issues.add("V-GEN-002", "error", "ch12_baseline_U7Pro_center_ear_subset.csv", "$", "12 行 × 10 频点",
                       f"{len(rows)} 行 × {len(freq_cols)} 频点", "稀疏子集行数/频点数不符")
        actual_hz = [to_float(f[:-2]) for f in freq_cols]
        if actual_hz != [float(x) for x in SUBSET_10_HZ]:
            issues.add("V-GEN-003", "warning", "ch12_baseline_U7Pro_center_ear_subset.csv", "header",
                       SUBSET_10_HZ, actual_hz, "10 频点集合与预期不符")
        for ri, row in enumerate(rows):
            ch = to_int(row.get("ch"))
            if ch is None or not (0 <= ch < 12):
                issues.add("V-GEN-001", "error", "ch12_baseline_U7Pro_center_ear_subset.csv", f"row{ri+2}.ch", "0..11", row.get("ch"), "通道号非法")
                continue
            if row.get("name") != CHANNEL_NAMES[ch]:
                issues.add("V-GEN-001", "error", "ch12_baseline_U7Pro_center_ear_subset.csv", f"row{ri+2}.name", CHANNEL_NAMES[ch], row.get("name"), "logical 不匹配")
            r = full.get(str(ch))
            drift = to_float(row.get("drift_ppm"))
            if r and drift is not None and abs(drift - float(r["drift_ppm"])) > 0.51:
                issues.add("V-TIME-005", "error", "ch12_baseline_U7Pro_center_ear_subset.csv", f"row{ri+2}.drift_ppm", r["drift_ppm"], drift, "整数 drift 与 JSON 差 >0.51 ppm")
            for f in freq_cols:
                hz = to_float(f[:-2])
                v = to_float(row.get(f))
                if r and hz is not None and v is not None:
                    idx = next((i for i, c in enumerate(r["cents"]) if abs(float(c) - hz) < 0.01), None)
                    if idx is not None and abs(v - float(r["db"][idx])) > 0.051:
                        issues.add("V-FR-004", "error", "ch12_baseline_U7Pro_center_ear_subset.csv", f"row{ri+2}.{f}", "≤0.051 dB", round(abs(v - float(r["db"][idx])), 4), "稀疏子集与全精度 JSON 不一致")
            if all(to_float(row.get(f)) is not None for f in freq_cols):
                normalized["curves"][f"ch12_baseline_U7Pro_center_ear_subset.csv::ch{ch}"] = {
                    "source_file": "ch12_baseline_U7Pro_center_ear_subset.csv", "variant": f"ch{ch}",
                    "channel_index": ch, "logical": CHANNEL_NAMES[ch],
                    "freq_hz": [float(f[:-2]) for f in freq_cols],
                    "magnitude_db": [to_float(row.get(f)) for f in freq_cols],
                    "reference": "band_avg_700_1400hz", "absolute_spl_db": None,
                    "valid_band": {"f_low_hz": 63.0, "f_high_hz": 10000.0, "reason": "稀疏 10 频点；非完整 1/3 oct"},
                    "provisional": True, "validity": "provisional", "origin": "measured",
                    "grid_type": "sparse", "band_count": 10,
                    "state": None, "state_source": "not_available",
                }

    # ---------------- channel_delays.csv ----------------
    dl_path = measurement_dir / "channel_delays.csv"
    delay_rows = []
    if dl_path.exists():
        rows, fields, enc = read_csv(dl_path, issues)
        delay_rows = rows
        seen = set()
        taus = []
        for ri, row in enumerate(rows):
            m = re.fullmatch(r"ch(\d+)", str(row.get("channel", "")))
            ch = int(m.group(1)) if m else None
            if ch is None or not (0 <= ch < 12) or ch in seen:
                issues.add("V-GEN-001", "error", "channel_delays.csv", f"row{ri+2}.channel", "唯一 ch0..ch11", row.get("channel"), "通道非法/重复")
                continue
            seen.add(ch)
            if row.get("logical") != CHANNEL_NAMES[ch]:
                issues.add("V-GEN-001", "error", "channel_delays.csv", f"row{ri+2}.logical", CHANNEL_NAMES[ch], row.get("logical"), "logical 不匹配")
            tau = to_float(row.get("tau_ms"))
            taus.append((ch, tau))
            arrival = to_float(row.get("arrival_delta_vs_ch0_ms"))
            delay_ms = to_float(row.get("delay_ms"))
            samples = to_int(row.get("delay_samples_48k"))
            drift = to_float(row.get("drift_ppm"))
            rms = to_float(row.get("rms_sig_dbfs"))
            ir = to_float(row.get("ir_peak_s"))
            provisional = str(row.get("provisional", "")).strip().lower() == "true"
            if provisional is not True:
                issues.add("V-GEN-005", "warning", "channel_delays.csv", f"row{ri+2}.provisional", True, row.get("provisional"), "provisional 字段应为 true")
            if delay_ms is not None and samples is not None and samples != round(delay_ms * 48):
                issues.add("V-DLY-001", "error", "channel_delays.csv", f"row{ri+2}.delay_samples_48k",
                           round(delay_ms * 48), samples, "delay_samples_48k != round(delay_ms*48)")
            if delay_ms is not None and not (0.0 <= delay_ms <= 20.0):
                issues.add("V-DLY-004", "error", "channel_delays.csv", f"row{ri+2}.delay_ms", "[0,20]", delay_ms, "delay_ms 越界")
            r = full.get(str(ch))
            if r and tau is not None and abs(tau - float(r["tau_ms"])) > 0.006:
                issues.add("V-TIME-004", "error", "channel_delays.csv", f"row{ri+2}.tau_ms", r["tau_ms"], tau, "tau_ms 与 JSON 差 >0.006")
            if r and drift is not None and abs(drift - float(r["drift_ppm"])) > 0.06:
                issues.add("V-TIME-004", "error", "channel_delays.csv", f"row{ri+2}.drift_ppm", r["drift_ppm"], drift, "drift 与 JSON 差 >0.06")
            if r and rms is not None and abs(rms - float(r["rms_sig"])) > 0.051:
                issues.add("V-TIME-007", "error", "channel_delays.csv", f"row{ri+2}.rms_sig_dbfs", r["rms_sig"], rms, "rms_sig 与 JSON 差 >0.051")
            if r and ir is not None and tau is not None:
                if abs(((ir - 6.0) * 1000.0) - tau) > 0.006:
                    issues.add("V-TIME-001", "error", "channel_delays.csv", f"row{ri+2}.ir_peak_s", round((ir - 6.0) * 1000.0, 4), tau, "tau 与 ir_peak 不一致")
            normalized["channel_alignments"].append({
                "run_id": "legacy-2026-12-19-u7pro-ch12", "point_id": "driver-center-ear",
                "ch": ch, "logical": CHANNEL_NAMES[ch], "seat": row.get("seat"),
                "tau_ms": tau, "arrival_delta_vs_ch0_ms": arrival, "delay_ms": delay_ms,
                "delay_samples_48k": samples, "drift_ppm": drift, "rms_sig_dbfs": rms,
                "ir_peak_s": ir, "ref_channel": row.get("ref_channel"),
                "provisional": True, "validity": "provisional", "origin": "derived",
                "source_file": "channel_delays.csv", "note": "provisional 派生延时，不是最终调音值",
            })
        # 派生校验：arrival_delta = tau - tau_ch0
        if taus:
            tau0 = dict(taus).get(0)
            if tau0 is not None:
                for ri, row in enumerate(rows):
                    arr = to_float(row.get("arrival_delta_vs_ch0_ms"))
                    tau = to_float(row.get("tau_ms"))
                    if arr is not None and tau is not None and abs(arr - (tau - tau0)) > 0.0015:
                        issues.add("V-TIME-003", "error", "channel_delays.csv", f"row{ri+2}.arrival_delta_vs_ch0_ms",
                                   round(tau - tau0, 4), arr, "arrival_delta != tau - tau_ch0")
                non_lfe = [tau - tau0 for ch, tau in taus if ch != 3 and tau is not None]
                target = max(non_lfe) if non_lfe else 0.0
                for ri, row in enumerate(rows):
                    m = re.fullmatch(r"ch(\d+)", str(row.get("channel", "")))
                    ch = int(m.group(1)) if m else None
                    tau = to_float(row.get("tau_ms"))
                    delay_ms = to_float(row.get("delay_ms"))
                    if ch is not None and tau is not None and delay_ms is not None:
                        pred = max(0.0, target - (tau - tau0))
                        if abs(pred - delay_ms) > 0.011:
                            issues.add("V-DLY-002", "error", "channel_delays.csv", f"row{ri+2}.delay_ms",
                                       round(pred, 4), delay_ms, "delay_ms 派生公式复核超差（provisional 规则待确认）")
        if any("V-DLY-002" not in i["rule_id"] for i in issues.items):
            pass

    # ---------------- channel_frequency_response.csv ----------------
    cfr_path = measurement_dir / "channel_frequency_response.csv"
    if cfr_path.exists():
        rows, fields, enc = read_csv(cfr_path, issues)
        if len(rows) != 372:
            issues.add("V-GEN-002", "error", "channel_frequency_response.csv", "$", 372, len(rows), "行数应为 12×31=372")
        issues.add("V-FR-006", "warning", "channel_frequency_response.csv", "spl_db",
                   "relative dB (band_avg_700_1400hz)", "列名 spl_db 实为相对 dB",
                   "旧列名易误认为绝对 SPL；absolute_spl_db 必须为 null")
        seen = set()
        last_hz = {}
        for ri, row in enumerate(rows):
            m = re.fullmatch(r"ch(\d+)", str(row.get("channel", "")))
            ch = int(m.group(1)) if m else None
            hz = to_float(row.get("freq_hz"))
            v = to_float(row.get("spl_db"))
            if ch is None or not (0 <= ch < 12):
                issues.add("V-GEN-001", "error", "channel_frequency_response.csv", f"row{ri+2}.channel", "ch0..ch11", row.get("channel"), "通道非法")
                continue
            if row.get("logical") != CHANNEL_NAMES[ch]:
                issues.add("V-GEN-001", "error", "channel_frequency_response.csv", f"row{ri+2}.logical", CHANNEL_NAMES[ch], row.get("logical"), "logical 不匹配")
            if hz is None or v is None:
                issues.add("V-GEN-003", "error", "channel_frequency_response.csv", f"row{ri+2}", "finite", f"{row.get('freq_hz')},{row.get('spl_db')}", "数值非法")
                continue
            if (ch, hz) in seen:
                issues.add("V-GEN-003", "error", "channel_frequency_response.csv", f"row{ri+2}", "唯一 (通道,频点)", (ch, hz), "重复记录")
            seen.add((ch, hz))
            if ch in last_hz and hz <= last_hz[ch]:
                issues.add("V-GEN-003", "error", "channel_frequency_response.csv", f"row{ri+2}.freq_hz", "> 上一频点", hz, "频点非递增")
            last_hz[ch] = hz
            if not (-200.0 <= v <= 80.0):
                issues.add("V-FR-002", "error", "channel_frequency_response.csv", f"row{ri+2}.spl_db", "[-200,80]", v, "幅度越界")
            r = full.get(str(ch))
            if r:
                idx = next((i for i, c in enumerate(r["cents"]) if abs(float(c) - hz) < 0.01), None)
                if idx is not None and abs(v - float(r["db"][idx])) > 0.0006:
                    issues.add("V-FR-005", "error", "channel_frequency_response.csv", f"row{ri+2}.spl_db",
                               "≤0.0006 dB vs ch12_results_full", round(abs(v - float(r["db"][idx])), 5), "长表与全精度 JSON 不一致")
            normalized["frequency_responses"].append({
                "run_id": "legacy-2026-12-19-u7pro-ch12", "point_id": "driver-center-ear",
                "channel_index": ch, "logical": CHANNEL_NAMES[ch], "variant": "ch12_baseline",
                "freq_hz": hz, "magnitude_db": v, "reference": "band_avg_700_1400hz",
                "absolute_spl_db": None,
                "valid_band": {"f_low_hz": 20.0, "f_high_hz": 20000.0, "reason": "U7Pro 中心耳位单次 provisional"},
                "provisional": True, "validity": "provisional", "origin": "measured",
                "note": row.get("note"), "source_file": "channel_frequency_response.csv",
            })
        # 汇总成 12×31 曲线（按 seat 不区分，只有一个 seat）
        by_ch = {}
        for rec in normalized["frequency_responses"]:
            if rec["source_file"] != "channel_frequency_response.csv":
                continue
            by_ch.setdefault(rec["channel_index"], []).append((rec["freq_hz"], rec["magnitude_db"]))
        for ch, pts in by_ch.items():
            pts.sort()
            normalized["curves"][f"channel_frequency_response.csv::ch{ch}"] = {
                "source_file": "channel_frequency_response.csv", "variant": f"ch{ch}",
                "channel_index": ch, "logical": CHANNEL_NAMES[ch],
                "freq_hz": [p[0] for p in pts], "magnitude_db": [p[1] for p in pts],
                "reference": "band_avg_700_1400hz", "absolute_spl_db": None,
                "valid_band": {"f_low_hz": 20.0, "f_high_hz": 20000.0, "reason": "provisional single-run"},
                "provisional": True, "validity": "provisional", "origin": "measured",
                "grid_type": "third_oct_31", "band_count": len(pts),
                "state": None, "state_source": "not_available",
            }

    # ---------------- avtr_speaker_layout.json ----------------
    layout_path = measurement_dir / "avtr_speaker_layout.json"
    if layout_path.exists():
        d, _ = read_json(layout_path, issues)
        if isinstance(d, dict):
            if d.get("provisional") is not True:
                issues.add("V-GEN-005", "warning", "avtr_speaker_layout.json", "provisional", True, d.get("provisional"), "布局应为 provisional=true")
            bm = d.get("bass_management") or {}
            chans = d.get("channels") or []
            if len(chans) != 12:
                issues.add("V-GEN-001", "error", "avtr_speaker_layout.json", "channels", 12, len(chans), "通道数不为 12")
            for i, c in enumerate(chans):
                ch = c.get("ch")
                if ch != i:
                    issues.add("V-GEN-001", "error", "avtr_speaker_layout.json", f"channels[{i}].ch", i, ch, "ch 顺序不连续")
                logical = c.get("logical")
                if logical != CHANNEL_NAMES[i] or c.get("name") != CHANNEL_NAMES[i]:
                    issues.add("V-GEN-001", "error", "avtr_speaker_layout.json", f"channels[{i}].logical", CHANNEL_NAMES[i], f"{logical}/{c.get('name')}", "logical/name 不一致")
                physical_raw = c.get("physical")
                physical_id = None if physical_raw in (None, "", "TBD") else physical_raw
                if physical_id is None:
                    issues.add("W_MAPPING_TBD", "warning", "avtr_speaker_layout.json", f"channels[{i}].physical", "physical speaker id", "TBD", "物理喇叭映射未闭环")
                trim = c.get("trim_db")
                delay = c.get("delay_ms")
                pol = c.get("polarity")
                if trim is not None and not (-12.0 <= float(trim) <= 6.0):
                    issues.add("V-DLY-004", "error", "avtr_speaker_layout.json", f"channels[{i}].trim_db", "[-12,+6]", trim, "trim_db 越界")
                if delay is not None and not (0.0 <= float(delay) <= 20.0):
                    issues.add("V-DLY-004", "error", "avtr_speaker_layout.json", f"channels[{i}].delay_ms", "[0,20]", delay, "delay_ms 越界")
                if pol not in (1, -1):
                    issues.add("V-DLY-004", "error", "avtr_speaker_layout.json", f"channels[{i}].polarity", "+1/-1", pol, "polarity 非法")
                # 与 channel_delays.csv 复核（若已有）
                dl = next((r for r in delay_rows if str(r.get("channel")) == f"ch{i}"), None)
                if dl is not None and delay is not None:
                    dms = to_float(dl.get("delay_ms"))
                    if dms is not None and abs(float(delay) - dms) > 0.06:
                        issues.add("V-DLY-003", "error", "avtr_speaker_layout.json", f"channels[{i}].delay_ms",
                                   dms, delay, "布局 0.1 精度延时与 channel_delays 差 >0.06 ms")
                normalized["channel_definitions"].append({
                    "run_id": "legacy-2026-12-19-u7pro-ch12", "ch": i, "logical": CHANNEL_NAMES[i],
                    "name": c.get("name"), "physical_raw": physical_raw,
                    "physical_speaker_id": physical_id, "trim_db": trim, "delay_ms": delay,
                    "polarity": pol, "hpf_hz": c.get("hpf_hz"), "lpf_hz": c.get("lpf_hz"),
                    "bass_management": bm, "provisional": True, "validity": "provisional",
                    "origin": "derived", "note": d.get("_note"), "source": d.get("source"),
                })
            issues.add("W_LAYOUT_PROVISIONAL", "warning", "avtr_speaker_layout.json", "$",
                       "非 provisional 布局", "provisional=true / physical=TBD / polarity 未测",
                       "布局延时/极性/物理映射均不得作为生产调音值")

    # ---------------- p0_2 / p0_2b analysis ----------------
    def parse_builtin_analysis(filename, run_key_map, diff_keys):
        p = measurement_dir / filename
        if not p.exists():
            return
        d, _ = read_json(p, issues)
        if not isinstance(d, dict):
            return
        runs = d.get("runs") or {}
        diffs = d.get("diffs") or {}
        note = d.get("note")
        if not note:
            issues.add("V-GEN-004", "error", filename, "note", "non-empty", None, "缺少 note")
        for k, state_info in run_key_map.items():
            if k not in runs:
                issues.add("V-GEN-004", "error", filename, f"runs.{k}", "present", "missing", "run 缺失")
        for k, r in runs.items():
            loc = f"runs.{k}"
            cents = r.get("cents")
            db = r.get("db")
            if check_31_grid(cents, filename, f"{loc}.cents", issues):
                if not isinstance(db, list) or len(db) != 31:
                    issues.add("V-GEN-002", "error", filename, f"{loc}.db", 31, None if not isinstance(db, list) else len(db), "db 长度不为 31")
                else:
                    validate_curve_values(db, filename, f"{loc}.db", issues)
            for fld in ("rms_sig_dbfs", "rms_pre_dbfs", "rms_tail_dbfs", "drift_ppm", "tau_ms"):
                if not is_finite_number(r.get(fld)):
                    issues.add("V-GEN-004", "error", filename, f"{loc}.{fld}", "finite", r.get(fld), "字段缺失/非数值")
            drift = r.get("drift_ppm")
            if is_finite_number(drift) and abs(drift) >= 5000:
                issues.add("V-TIME-006", "error", filename, f"{loc}.drift_ppm", "|drift|<5000", drift, "drift 硬拒绝")
            rms = r.get("rms_sig_dbfs")
            if is_finite_number(rms) and rms <= -80.0:
                issues.add("V-TIME-007", "error", filename, f"{loc}.rms_sig_dbfs", ">-80", rms, "rms_sig 低于硬阈值")
            if not isinstance(cents, list) or not isinstance(db, list):
                continue
            st, src = run_key_map.get(k, (None, "unresolved"))
            if st is None:
                issues.add("W_STATE_UNRESOLVED", "warning", filename, loc, "已确认 run 键约定", "unresolved", "状态无法解析，不用于门控结论")
            prov, valid, origin = True, "provisional", "measured"
            valid_band = {"f_low_hz": 20.0, "f_high_hz": 8000.0,
                          "reason": "车机内置麦未校准、单次；20-8000 Hz 可信，>8 kHz 不可信"}
            for c, v in zip(cents, db):
                normalized["frequency_responses"].append({
                    "run_id": "20261220-R597", "point_id": "cabin-fixed-mic",
                    "channel_index": 0, "logical": "FL", "variant": k,
                    "freq_hz": float(c), "magnitude_db": float(v),
                    "reference": "band_avg_700_1400hz", "absolute_spl_db": None,
                    "valid_band": valid_band,
                    "provisional": True,
                    "validity": "provisional" if float(c) <= 8000.0 else "invalid",
                    "origin": origin, "note": note,
                    "source_file": filename,
                })
            normalized["curves"][f"{filename}::{k}"] = {
                "source_file": filename, "source_sha256": files[filename]["sha256"],
                "run_id": "20261220-R597", "variant": k, "channel_index": 0, "logical": "FL",
                "freq_hz": [float(c) for c in cents], "magnitude_db": [float(v) for v in db],
                "reference": "band_avg_700_1400hz", "absolute_spl_db": None,
                "valid_band": valid_band, "provisional": True, "validity": valid,
                "origin": origin, "grid_type": "third_oct_31", "band_count": 31,
                "state": st, "state_source": "run_key_convention" if st else None,
                "state_confidence": "legacy" if st else None,
                "note": note,
                "rms_sig_dbfs": r.get("rms_sig_dbfs"),
                "rms_pre_dbfs": r.get("rms_pre_dbfs"),
                "rms_tail_dbfs": r.get("rms_tail_dbfs"),
                "drift_ppm": r.get("drift_ppm"), "tau_ms": r.get("tau_ms"),
            }
        for k, dv in diffs.items():
            loc = f"diffs.{k}"
            if "_vs_" not in k:
                issues.add("V-DIFF-001", "error", filename, loc, "A_vs_B", k, "diff 键名无法解析方向")
                continue
            va, vb = k.split("_vs_", 1)
            cents = dv.get("cents")
            dbv = dv.get("db")
            if not isinstance(cents, list) or not isinstance(dbv, list) or len(cents) != 31 or len(dbv) != 31:
                issues.add("V-GEN-002", "error", filename, loc, "31 bands", f"{len(cents) if isinstance(cents, list) else None}/{len(dbv) if isinstance(dbv, list) else None}", "diff 频带数不符")
                continue
            # 对内置麦 diffs，用键名映射到 runs 验证 A-B（允许别名）
            alias = diff_keys.get(k)
            if alias is None:
                ra, rb = runs.get(va), runs.get(vb)
            else:
                ra, rb = runs.get(alias[0]), runs.get(alias[1])
            if ra is not None and rb is not None:
                # 文档语义：diff = variant_a - variant_b（A_vs_B = A − B）
                rebuilt = [round(float(x) - float(y), 2) for x, y in zip(ra["db"], rb["db"])]
                bad = max(abs(a - b) for a, b in zip(rebuilt, dbv))
                if bad > 0.11:
                    issues.add("V-DIFF-001", "error", filename, loc,
                               "diff = variant_a - variant_b (±0.1+舍入)", round(bad, 4), "diff 重建不一致/方向错误")
                if k.endswith("_vs_s2_flat") and va == "s2_flat" and vb == "s2_flat":
                    if max(abs(x) for x in dbv) > 0.01:
                        issues.add("V-DIFF-001", "error", filename, loc, "自差全 0 ±0.01", max(abs(x) for x in dbv), "自差非 0")
            sub = [x for c, x in zip(cents, dbv) if 20.0 <= float(c) <= 8000.0]
            mean_calc = sum(sub) / len(sub)
            maxabs_calc = max(abs(x) for x in sub)
            if abs(mean_calc - float(dv.get("mean_20_8k", 1e9))) > 0.02:
                issues.add("V-DIFF-002", "error", filename, loc, "mean_20_8k 重算 ±0.02", round(mean_calc, 4), dv.get("mean_20_8k"), "mean 重算不一致")
            if abs(maxabs_calc - float(dv.get("maxabs_20_8k", 1e9))) > 0.02:
                issues.add("V-DIFF-002", "error", filename, loc, "maxabs_20_8k 重算 ±0.02", round(maxabs_calc, 4), dv.get("maxabs_20_8k"), "maxabs 重算不一致")
            normalized["diff_results"].append({
                "run_id": "20261220-R597", "diff_id": k, "variant_a": va, "variant_b": vb,
                "band_grid": "third_oct_31", "freq_hz": [float(c) for c in cents],
                "diff_db": [float(x) for x in dbv],
                "mean_20_8k_db": dv.get("mean_20_8k"),
                "max_abs_20_8k_db": dv.get("maxabs_20_8k"),
                "provisional": True, "validity": "provisional", "origin": "derived",
                "source_file": filename,
            })

    map_p02 = {
        "p02_orig": ({"surround": 2, "eq": "original"}, "legacy"),
        "p02_old3": ({"surround": 2, "eq": [3, 0, 0, 0, 0, 0, 0, 0, 0], "eq_path": "old"}, "legacy"),
        "p02_basic3": ({"surround": 2, "eq": [3, 0, 0, 0, 0, 0, 0, 0, 0], "eq_path": "basic"}, "legacy"),
        "p02_s1_orig": ({"surround": 1, "eq": "original"}, "legacy"),
        "p02_s1_old3": ({"surround": 1, "eq": [3, 0, 0, 0, 0, 0, 0, 0, 0], "eq_path": "old"}, "legacy"),
        "p02_basic3_s1": ({"surround": 1, "eq": [3, 0, 0, 0, 0, 0, 0, 0, 0], "eq_path": "basic"}, "legacy"),
    }
    diff_alias_p02 = {
        "s2_old3_vs_s2_orig": ("p02_old3", "p02_orig"),
        "s2_basic3_vs_s2_old3": ("p02_basic3", "p02_old3"),
        "s1_orig_vs_s2_orig": ("p02_s1_orig", "p02_orig"),
        "s1_old3_vs_s1_orig": ("p02_s1_old3", "p02_s1_orig"),
        "s1_basic3_vs_s1_orig": ("p02_basic3_s1", "p02_s1_orig"),
        "s1_basic3_vs_s1_old3": ("p02_basic3_s1", "p02_s1_old3"),
    }
    parse_builtin_analysis("p0_2_builtinmic_analysis.json", map_p02, diff_alias_p02)

    def state_for_5mode(key):
        m = re.fullmatch(r"s(1|2|3|5|7)_(flat|eq3|old3)", key)
        if not m:
            return None
        s, mode = int(m.group(1)), m.group(2)
        if mode == "flat":
            return {"surround": s, "eq": "flat"}
        if mode == "eq3":
            return {"surround": s, "eq": [3, 0, 0, 0, 0, 0, 0, 0, 0], "eq_path": "basic"}
        return {"surround": s, "eq": [3, 0, 0, 0, 0, 0, 0, 0, 0], "eq_path": "old"}

    map_p02b = {k: (state_for_5mode(k), "legacy") for k in [
        "s1_flat", "s2_flat", "s3_flat", "s5_flat", "s7_flat",
        "s1_eq3", "s2_eq3", "s3_eq3", "s5_eq3", "s7_eq3",
        "s3_old3", "s5_old3", "s7_old3",
    ]}
    parse_builtin_analysis("p0_2b_5modes_analysis.json", map_p02b, {})

    # ---------------- p0_2_eq_overlay_results.json ----------------
    ov_path = measurement_dir / "p0_2_eq_overlay_results.json"
    if ov_path.exists():
        d, _ = read_json(ov_path, issues)
        if isinstance(d, dict):
            bands = d.get("bands_hz")
            if bands != OVERLAY_23_HZ:
                issues.add("V-GEN-002", "error", "p0_2_eq_overlay_results.json", "bands_hz", OVERLAY_23_HZ, bands, "23 带网格不一致")
            variants = d.get("variants") or {}
            for vk, v in variants.items():
                loc = f"variants.{vk}"
                rel = v.get("rel") or []
                br = v.get("band_rel_db") or {}
                if len(rel) != 23:
                    issues.add("V-GEN-002", "error", "p0_2_eq_overlay_results.json", f"{loc}.rel", 23, len(rel), "rel 长度不符")
                if len(rel) == 23 and isinstance(bands, list):
                    for i, hz in enumerate(bands):
                        key = str(int(hz))
                        if key in br and abs(float(rel[i]) - float(br[key])) > 1e-9:
                            issues.add("V-DIFF-003", "error", "p0_2_eq_overlay_results.json", f"{loc}.band_rel_db[{key}]", rel[i], br[key], "rel 与 band_rel_db 不一致")
                if "diff_vs_v0" in v:
                    df = v["diff_vs_v0"]
                    locd = f"{loc}.diff_vs_v0"
                    dv = df.get("d") or []
                    bd = df.get("band_diff_db") or {}
                    if len(dv) == 23 and isinstance(bands, list):
                        for i, hz in enumerate(bands):
                            key = str(int(hz))
                            if key in bd and abs(float(dv[i]) - float(bd[key])) > 1e-9:
                                issues.add("V-DIFF-003", "error", "p0_2_eq_overlay_results.json", f"{locd}.band_diff_db[{key}]", dv[i], bd[key], "d 与 band_diff_db 不一致")
                        peak = dv[max(range(23), key=lambda i: abs(float(dv[i])))]
                        signed = dv[max(range(23), key=lambda i: abs(float(dv[i])))]
                        if abs(float(df.get("maxabs", 1e9)) - float(peak)) > 1e-9:
                            issues.add("V-DIFF-003", "error", "p0_2_eq_overlay_results.json", f"{locd}.maxabs", peak, df.get("maxabs"), "maxabs 不是带符号峰值")
                        peak_hz = bands[max(range(23), key=lambda i: abs(float(dv[i])))]
                        if abs(float(df.get("maxband", -1)) - float(peak_hz)) > 1e-9:
                            issues.add("V-DIFF-003", "error", "p0_2_eq_overlay_results.json", f"{locd}.maxband", peak_hz, df.get("maxband"), "maxband 与 argmax(|d|) 不对应")
                    v0 = variants.get("v0_current")
                    if v0:
                        drms = float(v.get("rms_dbfs", 0)) - float(v0.get("rms_dbfs", 0))
                        if abs(drms - float(df.get("drms", 1e9))) > 0.11:
                            issues.add("V-DIFF-004", "error", "p0_2_eq_overlay_results.json", f"{locd}.drms", round(drms, 4), df.get("drms"), "drms 重算不一致")
                        dtau = float(v.get("tau_ms", 0)) - float(v0.get("tau_ms", 0))
                        if abs(dtau - float(df.get("dtau_ms", 1e9))) > 0.02:
                            issues.add("V-DIFF-004", "error", "p0_2_eq_overlay_results.json", f"{locd}.dtau_ms", round(dtau, 4), df.get("dtau_ms"), "dtau 重算不一致")
                        if len(rel) == 23 and len(v0.get("rel", [])) == 23:
                            calc = [round((float(v["rel"][i]) + float(v["rms_dbfs"])) - (float(v0["rel"][i]) + float(v0["rms_dbfs"])), 2) for i in range(23)]
                            bad_i = max(range(23), key=lambda i: abs(calc[i] - float(dv[i])))
                            bad = abs(calc[bad_i] - float(dv[bad_i]))
                            if bad > 0.15:
                                issues.add("V-DIFF-005", "error", "p0_2_eq_overlay_results.json", f"{locd}.d[{bad_i}]",
                                           "±0.15 dB vs (rel+rms)_v-(rel+rms)_v0", round(bad, 3),
                                           "公式重算超差（0.1 dB 舍入导致，源文件保留不改）")
                    normalized["diff_results"].append({
                        "run_id": "legacy-2026-12-19-phone-overlay", "diff_id": f"{vk}_vs_v0_current",
                        "variant_a": vk, "variant_b": "v0_current", "band_grid": "overlay_23",
                        "freq_hz": [float(x) for x in bands] if isinstance(bands, list) else [],
                        "diff_db": [float(x) for x in dv],
                        "peak_signed_db": df.get("maxabs"),
                        "max_abs_db": max((abs(float(x)) for x in dv), default=None),
                        "peak_band_hz": df.get("maxband"),
                        "delta_rms_db": df.get("drms"), "delta_tau_ms": df.get("dtau_ms"),
                        "formula_note": "diff = (rel+rms)_v - (rel+rms)_v0",
                        "provisional": True, "validity": "provisional", "origin": "derived",
                        "source_file": "p0_2_eq_overlay_results.json",
                    })
            states = d.get("states") or {}
            last_eq = None
            for sk, sv in states.items():
                snap = parse_eq_text(str(sv), last_eq)
                if snap["eq_bands"] is not None:
                    last_eq = snap["eq_bands"]
                snap["raw_text"] = str(sv)
                snap["origin"] = "manual"
                snap["provisional"] = True
                snap["validity"] = "provisional"
                snap["source"] = f"p0_2_eq_overlay_results.json:states.{sk}"
                normalized["oem_eq_states"].append(snap)
                if snap["eq_bands"] is None:
                    issues.add("W_STATE_UNRESOLVED", "warning", "p0_2_eq_overlay_results.json", f"states.{sk}",
                               "可解析 EQ/surround", "raw only", "states 自由文本未能完整解析，保留 raw_state")
            normalized["measurement_runs"].append({
                "schema_version": 1, "run_id": "legacy-2026-12-19-phone-overlay", "run_id_generated": True,
                "date": d.get("date"), "vehicle": "12-19 手机/中心耳位旧批次", "mic_model": d.get("wav"),
                "calibrated": False, "position_id": "driver-center-ear",
                "provisional": True, "validity": "provisional", "origin": "measured",
                "note": "23 带历史叠加；与 R597 不得合并", "source_files": ["p0_2_eq_overlay_results.json"],
            })

    # ---------------- room_modes_provisional.json ----------------
    rm_path = measurement_dir / "room_modes_provisional.json"
    if rm_path.exists():
        d, _ = read_json(rm_path, issues)
        if isinstance(d, dict):
            if d.get("provisional") is not True:
                issues.add("V-GEN-005", "error", "room_modes_provisional.json", "provisional", True, d.get("provisional"), "必须保留 provisional=true")
            modes = d.get("modes") or []
            hzs = [m.get("hz") for m in modes]
            if hzs != sorted(hzs) or any(not is_finite_number(x) or x <= 0 for x in hzs):
                issues.add("V-MODE-001", "error", "room_modes_provisional.json", "modes", "递增正数", hzs, "模态频率非法")
            if not d.get("source"):
                issues.add("V-MODE-001", "error", "room_modes_provisional.json", "source", "non-empty", d.get("source"), "provisional 必须有 source")
            for i, m in enumerate(modes):
                normalized["room_modes"].append({
                    "run_id": "legacy-2026-12-19-u7pro-ch12", "mode_id": f"mode-{i+1}",
                    "hz": float(m.get("hz")), "amplitude_db": None, "q": None,
                    "provisional": True, "validity": "provisional", "origin": "estimated",
                    "source": d.get("source"), "note": d.get("note"),
                })

    # ---------------- target_curve_cabin10_provisional.json ----------------
    tc_path = measurement_dir / "target_curve_cabin10_provisional.json"
    if tc_path.exists():
        d, _ = read_json(tc_path, issues)
        if isinstance(d, dict):
            bands = d.get("bands") or []
            if len(bands) != 10:
                issues.add("V-TGT-001", "error", "target_curve_cabin10_provisional.json", "bands", 10, len(bands), "目标曲线必须 10 带")
            for i, b in enumerate(bands):
                hz = b.get("hz")
                gain = b.get("gain_db")
                if not is_finite_number(hz) or abs(float(hz) - CABIN10_HZ[i]) > 0.01:
                    issues.add("V-TGT-001", "error", "target_curve_cabin10_provisional.json", f"bands[{i}].hz", CABIN10_HZ[i], hz, "hz 与 CABIN10_HZ 不一致")
                if not is_finite_number(gain) or not (-12.0 <= float(gain) <= 12.0):
                    issues.add("V-TGT-001", "error", "target_curve_cabin10_provisional.json", f"bands[{i}].gain_db", "[-12,+12]", gain, "gain_db 越界")
            if d.get("provisional") is not True:
                issues.add("V-GEN-005", "error", "target_curve_cabin10_provisional.json", "provisional", True, d.get("provisional"), "必须保留 provisional=true")
            if not d.get("source"):
                issues.add("V-TGT-001", "error", "target_curve_cabin10_provisional.json", "source", "non-empty", None, "source 必填")
            normalized["target_curve"] = {
                "target_id": "cabin10-provisional-v1", "schema_version": 1,
                "provisional": True, "validity": "provisional", "origin": "estimated",
                "source": d.get("source"),
                "source_file": "target_curve_cabin10_provisional.json",
                "source_sha256": files["target_curve_cabin10_provisional.json"]["sha256"],
                "bands": [{"hz": float(b.get("hz")), "gain_db": float(b.get("gain_db"))} for b in bands],
            }

    # ---------------- tones_sheet.csv ----------------
    ts_path = measurement_dir / "tones_sheet.csv"
    if ts_path.exists():
        rows, fields, enc = read_csv(ts_path, issues)
        if len(rows) != 12:
            issues.add("V-TONE-001", "error", "tones_sheet.csv", "$", 12, len(rows), "行数应为 12")
        seen = set()
        for ri, row in enumerate(rows):
            step = to_int(row.get("step"))
            ch = to_int(row.get("ch"))
            loc = f"row{ri+2}"
            if step is None or ch is None or not (0 <= step < 12) or not (0 <= ch < 12) or step in seen:
                issues.add("V-TONE-001", "error", "tones_sheet.csv", loc, "step/ch 0..11 唯一", f"{step}/{ch}", "step/ch 非法")
                continue
            seen.add(step)
            if row.get("logical_expected") != CHANNEL_NAMES[ch]:
                issues.add("V-TONE-001", "error", "tones_sheet.csv", f"{loc}.logical_expected", CHANNEL_NAMES[ch], row.get("logical_expected"), "logical 不匹配")
            freq = to_float(row.get("freq_hz"))
            dur = to_float(row.get("dur_ms"))
            if freq is None or freq <= 0 or dur is None or dur <= 0:
                issues.add("V-TONE-001", "error", "tones_sheet.csv", loc, "freq>0,dur>0", f"{freq}/{dur}", "频率/时长非法")
            if ch == 3 and (freq != 125.0 or dur != 1200.0):
                issues.add("V-TONE-001", "error", "tones_sheet.csv", loc, "ch3=125Hz/1200ms", f"{freq}/{dur}", "LFE 短音参数不符")
            conf = to_int(row.get("confidence_1to5"))
            if conf is not None and not (1 <= conf <= 5):
                issues.add("V-TONE-001", "error", "tones_sheet.csv", f"{loc}.confidence_1to5", "1..5", conf, "置信度越界")
            heard_pos = (row.get("heard_position") or "").strip() or None
            heard_side = (row.get("heard_side") or "").strip() or None
            notes = (row.get("notes") or "").strip() or None
            missing = heard_pos is None or heard_side is None or conf is None
            normalized["tone_localization"].append({
                "run_id": "20261220-R597", "step": step, "ch": ch,
                "logical_expected": CHANNEL_NAMES[ch], "freq_hz": freq, "dur_ms": dur,
                "heard_position": heard_pos, "heard_side": heard_side,
                "confidence_1to5": conf, "notes": notes,
                "validity": "missing" if missing else "provisional", "origin": "measured",
                "source_file": "tones_sheet.csv",
            })
        if all(t["validity"] == "missing" for t in normalized["tone_localization"]) and normalized["tone_localization"]:
            issues.add("V-TONE-002", "warning", "tones_sheet.csv", "$", "听感列已填", "12 行全空",
                       "听感列全空 → 整表 missing，不得推断物理映射")
            normalized["missing_samples"].append({
                "field": "tones_sheet.csv.heard_position/heard_side/confidence_1to5/notes",
                "impact": "12 行全空，物理喇叭映射不可闭环；不得用 layout logical 反推",
            })

    # ---------------- missing categories summary ----------------
    normalized["missing_samples"].extend([
        {"field": "FrequencyResponse.coherence/snr_db", "impact": "15 个样本无逐带质量字段；>8k 内置麦不可信"},
        {"field": "PhaseResponse / ThdMeasurement / SoundLevel / LoudnessMeasurement",
         "impact": "15 个 CSV/JSON 无相位/群延时/极性实测、无 THD、无绝对 SPL、无 LUFS/真峰值"},
        {"field": "Calibration", "impact": "meta.json 校准文件与 sha256 均 null，无法换算绝对 SPL"},
        {"field": "Repeatability", "impact": "全部 attempt=1 或单次，无重复性方差/作废记录"},
    ])

    return {
        "schema_version": SCHEMA_VERSION,
        "adapter_id": ADAPTER_ID,
        "adapter_version": ADAPTER_VERSION,
        "generated_by": "tuning-solver parse_measurements",
        "source_dir": str(measurement_dir),
        "sample_file_count": sum(1 for v in files.values() if v.get("exists")),
        "source_files": files,
        "manifest_verified_files": manifest_checked,
        "normalized": normalized,
        "issues": issues.items,
        "issue_summary": issues.summary(),
    }


def summarize_report(parsed):
    norm = parsed["normalized"]
    return {
        "schema_version": parsed["schema_version"],
        "adapter_id": parsed["adapter_id"],
        "adapter_version": parsed["adapter_version"],
        "source_dir": parsed["source_dir"],
        "sample_file_count": parsed["sample_file_count"],
        "manifest_verified_files": parsed["manifest_verified_files"],
        "source_files": parsed["source_files"],
        "issue_summary": parsed["issue_summary"],
        "issues": parsed["issues"],
        "counts": {
            "measurement_runs": len(norm["measurement_runs"]),
            "measurement_points": len(norm["measurement_points"]),
            "frequency_response_points": len(norm["frequency_responses"]),
            "curves": len(norm["curves"]),
            "channel_alignments": len(norm["channel_alignments"]),
            "channel_definitions": len(norm["channel_definitions"]),
            "diff_results": len(norm["diff_results"]),
            "oem_eq_states": len(norm["oem_eq_states"]),
            "room_modes": len(norm["room_modes"]),
            "tone_localization": len(norm["tone_localization"]),
        },
        "target_curve": norm["target_curve"],
        "room_modes": norm["room_modes"],
        "missing_samples": norm["missing_samples"],
        "curve_index": sorted(norm["curves"].keys()),
    }


def main(argv=None):
    ap = argparse.ArgumentParser(description="解析调音测量样本并输出校验报告")
    ap.add_argument("--input-dir", default="evidence/20261220-R597/measurement")
    ap.add_argument("--out", default="")
    args = ap.parse_args(argv)
    p = Path(args.input_dir)
    if not p.exists():
        print(f"input dir not found: {p}", file=sys.stderr)
        return 2
    parsed = parse_all(p)
    summary = summarize_report(parsed)
    text = json.dumps(summary, ensure_ascii=False, indent=2)
    if args.out:
        Path(args.out).parent.mkdir(parents=True, exist_ok=True)
        Path(args.out).write_text(text + "\n", encoding="utf-8")
        print(f"wrote {args.out} (files={summary['sample_file_count']}, issues={summary['issue_summary']})")
    else:
        print(text)
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
