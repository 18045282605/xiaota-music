#!/usr/bin/env python3
"""tuning-solver 自测：amount=0 逐位旁路、主动集边界、深谷提示、守卫顺序/rel/回缩、校验器。

用途：验证最小闭环的行为契约；同时生成 synthetic 样例输入/输出到 samples/。
输入：无（R597 样本默认从 evidence/20261220-R597/measurement 读取）
输出：stdout JSON 自测结果；exit 0=全部通过。
用法：python3 tools/tuning-solver/selftest.py
"""
from __future__ import annotations

import copy
import json
import math
import sys
from pathlib import Path

HERE = Path(__file__).resolve().parent
ROOT = HERE.parent.parent
if str(HERE) not in sys.path:
    sys.path.insert(0, str(HERE))

import curve_guard as cg  # noqa: E402
from parse_measurements import parse_all, CABIN10_HZ  # noqa: E402
import solve as solver  # noqa: E402
import validate_preset as vp  # noqa: E402

SAMPLES = HERE / "samples"
MEASUREMENT_DIR = ROOT / "evidence/20261220-R597/measurement"


def make_synthetic_parsed():
    """合成样本：90.3/118.3/149.1 三模态抬升（各需 5.9 dB，不触发深谷）+ 910 Hz 8 dB 深谷 + 2000 Hz 强峰。

    - 60/90/118/149/230 需 >5 dB → 主动集撞 +3 上界并冻结，合成峰触发 cap_modal(rel) > 7.0 → 曲线域二分回缩；
    - 910 Hz 目标−实测=+8 dB >6 → 只提示不补（冻结 0）；
    - 2000 Hz 目标−实测=−15 dB → 主动集撞 -6 下界并冻结；
    - 14000 Hz 有测量支撑（与 R597 真实样本不同，仅用于自测）。
    """
    target_gains = [1.8, 1.37, 1.07, 0.71, 0.0, 0.0, 0.12, 0.0, -0.39, 0.22]
    deficits = [5.5, 5.9, 5.9, 5.9, 5.5, 0.0, 8.0, -15.0, 0.0, 0.0]  # err = target - measured
    measured = [t - e for t, e in zip(target_gains, deficits)]
    target = {
        "target_id": "synthetic-cabin10", "schema_version": 1,
        "provisional": False, "validity": "valid", "origin": "estimated",
        "source": "selftest synthetic fixture（仅行为自测，非实车结论）",
        "source_file": "synthetic_modal_notch_input.json", "source_sha256": "synthetic",
        "bands": [{"hz": h, "gain_db": g} for h, g in zip(CABIN10_HZ, target_gains)],
    }
    curve = {
        "source_file": "synthetic_modal_notch_input.json", "source_sha256": "synthetic",
        "run_id": "SYNTHETIC-SELFTEST", "variant": "flat_with_modal_and_notch",
        "channel_index": 0, "logical": "FL",
        "freq_hz": list(CABIN10_HZ), "magnitude_db": measured,
        "reference": "synthetic_relative_db", "absolute_spl_db": None,
        "valid_band": {"f_low_hz": 20.0, "f_high_hz": 20000.0, "reason": "synthetic 自测"},
        "provisional": False, "validity": "valid", "origin": "measured",
        "grid_type": "cabin10", "band_count": 10,
        "state": {"surround": 2, "eq": "flat"}, "state_source": "fixture",
        "state_confidence": "synthetic", "note": "行为自测样例（非实测数据）",
    }
    return {
        "schema_version": 1, "adapter_id": "tuning-solver/selftest", "adapter_version": "1.0",
        "source_dir": "synthetic", "sample_file_count": 1, "source_files": {},
        "manifest_verified_files": 0,
        "normalized": {
            "target_curve": target,
            "curves": {"synthetic_modal_notch_input.json::flat_with_modal_and_notch": curve},
            "missing_samples": [],
        },
        "issues": [], "issue_summary": {"total": 0, "errors": 0, "warnings": 0},
    }


def write_synthetic_samples(parsed, preset, report):
    key = "synthetic_modal_notch_input.json::flat_with_modal_and_notch"
    inp = solver.build_solver_input(parsed, key, 1.0, solver.DEFAULT_LAMBDA, "exact")
    inp["note"] = "合成行为自测输入（非实测数据）：三模态 + 910Hz 8dB 深谷 + 2000Hz 峰"
    SAMPLES.mkdir(parents=True, exist_ok=True)
    (SAMPLES / "synthetic_modal_notch_input.json").write_text(
        json.dumps(inp, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
    (SAMPLES / "synthetic_modal_notch_preset.json").write_text(
        json.dumps(preset, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
    (SAMPLES / "synthetic_modal_notch_report.json").write_text(
        json.dumps(report, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")


def run_tests():
    results = {}

    def check(name, cond, detail=None):
        results[name] = {"passed": bool(cond), "detail": detail}
        if not cond:
            raise AssertionError(f"{name} failed: {detail}")

    # ---------- 1. 解析与校验 ----------
    parsed = parse_all(MEASUREMENT_DIR)
    check("parse_15_files", parsed["sample_file_count"] == 15, parsed["sample_file_count"])
    check("parse_manifest", parsed["manifest_verified_files"] == 15, parsed["manifest_verified_files"])
    check("parse_errors_only_documented", parsed["issue_summary"]["errors"] == 1
          and any(i["rule_id"] == "V-DIFF-005" for i in parsed["issues"]),
          parsed["issue_summary"])
    norm = parsed["normalized"]
    check("provisional_preserved",
          norm["target_curve"]["provisional"] is True
          and all(m["provisional"] for m in norm["room_modes"])
          and norm["curves"]["p0_2b_5modes_analysis.json::s2_flat"]["validity"] == "provisional",
          "target/room modes/curve validity")

    # ---------- 2. R597 求解（默认档位必须是 natural，对齐 8cff229 AutoEqCfg） ----------
    preset, report = solver.solve(parsed, "p0_2b_5modes_analysis.json::s2_flat", 1.0, 0.3)
    check("r597_candidate_flag", report["candidate"] and not report["production_ready"])
    check("r597_default_strategy_natural",
          preset["autoEq"]["strategy"] == "natural" and report["solver"]["strategy"] == "natural"
          and report["contract_baseline"]["api_version"] == 3
          and report["contract_baseline"]["preset_schema_version"] == 1
          and report["contract_baseline"]["autoEq_strategy_default"] == "natural"
          and report["contract_baseline"]["autoEq_amount_default"] == 1.0,
          {"preset": preset["autoEq"]["strategy"], "report": report["solver"]["strategy"]})
    check("r597_natural_score_and_guards",
          abs(report["scoring"]["post"]["rmse_db"] - 10.798115) < 1e-6
          and abs(report["guards"]["after"]["maxPeakDb"] - 3.3058285) < 1e-6
          and abs(report["guards"]["after"]["modalMaxDb"] - 2.3287183) < 1e-6
          and report["guards"]["after"]["ok"] is True,
          {"post": report["scoring"]["post"], "maxPeak": report["guards"]["after"]["maxPeakDb"],
           "modal": report["guards"]["after"]["modalMaxDb"]})
    check("r597_deep_valleys", [d["freq_hz"] for d in report["deep_valleys"]] == [60.0, 90.3, 118.3, 149.1],
          report["deep_valleys"])
    check("r597_unsupported_14k", [u["freq_hz"] for u in report["coverage"]["unsupported_target_bands"]] == [14000.0])
    check("r597_active_bound_230", any(a["band_index"] == 4 and a["reason"] == "bound_high" and a["value"] == 3.0
                                       for a in report["solver"]["active_set"]), report["solver"]["active_set"])
    check("r597_guard_ok", report["guards"]["before"]["ok"] and report["guards"]["after"]["ok"])
    check("r597_lambda", report["solver"]["lambda"] == 0.3)
    check("r597_score_definition", "target - measured" in report["scoring"]["definition"])
    check("r597_autoEq_contract",
          preset["autoEq"]["enabled"] is True
          and preset["autoEq"]["name"] == "r597-candidate-autoeq.json"
          and preset["autoEq"]["name"] not in ("exact", "natural", "grid")
          and preset["autoEq"]["strategy"] == "natural"
          and preset["autoEq"]["preampDb"] == -3.0
          and preset["preampDb"] == 0.0
          and preset["autoEq"]["amount"] == 1.0
          and report["solver"]["auto_eq_preamp_db_effective"] == -3.0,
          {k: preset["autoEq"].get(k) for k in ("enabled", "name", "strategy", "amount", "preampDb")})
    check("r597_vocalRider_passthrough",
          preset["vocalRider"] == {"enabled": False, "amount": 0.0},
          preset["vocalRider"])
    v_r597 = vp.validate_preset(preset)
    check("r597_validator", v_r597.checks["summary"]["passed"] is True and not v_r597.errors,
          v_r597.errors)
    check("r597_contract_loadability",
          v_r597.checks["contract_loadability"]["passed"] is True
          and all(v_r597.checks["contract_alignment"][k]["passed"]
                  for k in ("strategy_match", "name", "preampDb_linkage", "vocalRider_passthrough"))
          and v_r597.checks["contract_loadability"]["checks"]["auto_eq_defaults_match"] is True
          and v_r597.checks["contract_loadability"]["checks"]["no_serial_name_annotations"] is True,
          v_r597.checks["contract_loadability"].get("checks"))

    # 三档 strategy 均写入输出并可校验（exact/natural/grid）
    for strat in ("exact", "natural", "grid"):
        ps_s, _ = solver.solve(parsed, "p0_2b_5modes_analysis.json::s2_flat", 1.0, 0.3, strat)
        pv = vp.validate_preset(ps_s)
        check(f"strategy_{strat}_output", ps_s["autoEq"]["strategy"] == strat
              and pv.checks["summary"]["passed"] is True,
              {"strategy": ps_s["autoEq"]["strategy"], "bands": len(ps_s["autoEq"]["bands"]),
               "errors": pv.errors})

    # ---------- 3. amount=0 逐位等价旁路（默认 natural 档） ----------
    p0, r0 = solver.solve(parsed, "p0_2b_5modes_analysis.json::s2_flat", 0.0, 0.3)
    check("amount0_report_flag", r0["bypass_bitwise"] is True)
    check("amount0_preset_bypass", p0["autoEq"]["enabled"] is False and p0["autoEq"]["amount"] == 0.0
          and p0["autoEq"]["strategy"] == "natural"
          and p0["preampDb"] == 0.0 and p0["autoEq"]["preampDb"] == 0.0
          and r0["solver"]["auto_eq_preamp_db_effective"] == 0.0, p0["autoEq"])
    eff0 = [cg.PeqBand(b["type"], b["fcHz"], b["gainDb"] * p0["autoEq"]["amount"], b["q"])
            for b in p0["autoEq"]["bands"]]
    zero_resp = all(cg.profile_gain_db(eff0, hz) == 0.0 for hz in cg.PROBE_HZ)
    check("amount0_exact_zero_response", zero_resp)
    check("amount0_score_identical",
          all(a["pre_err_db"] == b["post_err_db"] and b["eq_response_db"] == 0.0
              for a, b in zip(r0["scoring"]["bands"], r0["scoring"]["bands"]))
          and r0["scoring"]["pre"] == r0["scoring"]["post"],
          {"pre": r0["scoring"]["pre"], "post": r0["scoring"]["post"]})
    check("amount0_validator", vp.validate_preset(p0).checks["summary"]["passed"] is True,
          vp.validate_preset(p0).errors)
    # 0.5 有效增益检查（规格 gainDb_eff = gainDb * amount；RBJ 响应在 dB 上对 gain 近似线性，非逐位线性）
    p_half, r_half = solver.solve(parsed, "p0_2b_5modes_analysis.json::s2_flat", 0.5, 0.3)
    eff_half = [cg.PeqBand(b["type"], b["fcHz"], b["gainDb"] * p_half["autoEq"]["amount"], b["q"])
                for b in p_half["autoEq"]["bands"]]
    base_full = [cg.PeqBand(b["type"], b["fcHz"], b["gainDb"], b["q"]) for b in p_half["autoEq"]["bands"]]
    max_gain_scale_err = max(abs(a.gainDb - 0.5 * b.gainDb) for a, b in zip(eff_half, base_full))
    max_resp_err = max(abs(cg.profile_gain_db(eff_half, hz) - 0.5 * cg.profile_gain_db(base_full, hz))
                       for hz in cg.PROBE_HZ)
    check("amount_half_scaling", max_gain_scale_err < 1e-12 and max_resp_err < 0.01,
          {"gain_scale_err": max_gain_scale_err, "response_linearity_err_db": max_resp_err})
    preamp_base_half = p_half["autoEq"]["preampDb"]
    preamp_eff_half = r_half["solver"]["auto_eq_preamp_db_effective"]
    max_pos_half = max((b.gainDb for b in base_full if b.gainDb > 0), default=0.0)
    check("autoEq_preamp_amount_linkage",
          preamp_base_half == -3.0 and abs(preamp_eff_half - preamp_base_half * 0.5) < 1e-9
          and abs(preamp_eff_half - (-0.5 * max_pos_half)) < 0.011,
          {"base": preamp_base_half, "effective": preamp_eff_half})

    # ---------- 4. strict-provisional 门禁 ----------
    ps, rs = solver.solve(parsed, "p0_2b_5modes_analysis.json::s2_flat", 1.0, 0.3, strict_provisional=True)
    check("strict_provisional_bypass", rs["bypass_bitwise"] is True and ps["autoEq"]["amount"] == 0.0
          and ps["autoEq"]["enabled"] is False and ps["autoEq"]["preampDb"] == 0.0
          and ps["autoEq"]["name"] == "r597-candidate-autoeq.json" and ps["autoEq"]["strategy"] == "natural")

    # ---------- 5. 合成样本：主动集 + 深谷 + cap_modal rel 回缩 ----------
    syn = make_synthetic_parsed()
    sp, sr = solver.solve(syn, "synthetic_modal_notch_input.json::flat_with_modal_and_notch", 1.0, 0.3, "exact")
    check("synthetic_deep_valley_910", any(d["freq_hz"] == 910.0 for d in sr["deep_valleys"])
          and sr["solver"]["stored_autoEq_gains_db"]["910.0"] == 0.0,
          sr["solver"]["stored_autoEq_gains_db"])
    check("synthetic_active_bound_low", any(a["reason"] == "bound_low" and a["value"] == -6.0
                                            for a in sr["solver"]["active_set"]), sr["solver"]["active_set"])
    check("synthetic_guard_shrink",
          sr["guards"]["before"]["ok"] is False
          and len(sr["guards"]["before"]["hits"]) > 0
          and sr["guards"]["after"]["ok"] is True
          and 0.0 < sr["guards"]["shrinkFactor"] < 1.0,
          {"before": sr["guards"]["before"]["hits"], "factor": sr["guards"]["shrinkFactor"]})
    # 合成样本验收：主动集同时出现上界 (+3) 与下界 (-6) 冻结
    check("synthetic_bound_high_low",
          any(a["reason"] == "bound_high" and a["value"] == 3.0 for a in sr["solver"]["active_set"])
          and any(a["reason"] == "bound_low" and a["value"] == -6.0 for a in sr["solver"]["active_set"]))
    check("synthetic_improves_rmse", sr["scoring"]["post"]["rmse_db"] < sr["scoring"]["pre"]["rmse_db"],
          {"pre": sr["scoring"]["pre"], "post": sr["scoring"]["post"]})
    check("synthetic_validator", vp.validate_preset(sp).checks["summary"]["passed"] is True,
          vp.validate_preset(sp).errors)
    check("synthetic_validator_with_report", (lambda v: (vp.validate_report(sr, sp, v), len(v.errors) == 0)[1])(
        vp.Validator()))
    write_synthetic_samples(syn, sp, sr)

    # ---------- 6. 守卫顺序 / rel 口径 / 负向校验 ----------
    caps = cg.GuardCfg()
    extra = cg.cabin10_bands([3, 3, 3, 3, 3, 3, 3, 3, 3, 3]) + [
        cg.PeqBand("PK", 230.0, 2.0, cg.DEFAULT_PEAK_Q),
        cg.PeqBand("PK", 910.0, -12.0, cg.DEFAULT_PEAK_Q),
    ]
    rep = cg.guard_report([0.0] * 10, extra, None, caps)
    hits = rep["hits"]
    check("guard_order_peak_side_modal",
          hits and hits[0].startswith("peak") and any(h.startswith("side_neg") for h in hits)
          and any(h.startswith("modal_rel") for h in hits)
          and max(i for i, h in enumerate(hits) if h.startswith("side_neg"))
          < min(i for i, h in enumerate(hits) if h.startswith("modal_rel")), hits)
    base_modal = [3, 3, 3, 3, 3, 0, 0, 0, 0, 0]
    rep_rel = cg.guard_report(base_modal, [], None, caps)
    check("cap_modal_rel_ceiling",
          abs(rep_rel["modalRelCeilingDb"] - max(7.0, rep_rel["modalBasePeakDb"] + 0.5)) < 1e-9
          and rep_rel["modalBasePeakDb"] > 7.0 and rep_rel["ok"] is True,
          {"ceiling": rep_rel["modalRelCeilingDb"], "base": rep_rel["modalBasePeakDb"], "ok": rep_rel["ok"]})

    bad = copy.deepcopy(preset)
    bad["preampDb"] = 99.0
    bad_v = vp.validate_preset(bad)
    check("validator_rejects_out_of_range", bad_v.errors and any("preampDb" in e["path"] for e in bad_v.errors),
          bad_v.errors)
    bad_vr = copy.deepcopy(preset)
    bad_vr["vocalRider"]["targetLiftDb"] = 0.0
    bad_vr_v = vp.validate_preset(bad_vr)
    check("validator_rejects_old_vocalRider_fields",
          any("vocalRider" in e["path"] for e in bad_vr_v.errors), bad_vr_v.errors)
    bad_name = copy.deepcopy(preset)
    bad_name["autoEq"]["name"] = "exact"
    bad_name_v = vp.validate_preset(bad_name)
    check("validator_rejects_name_as_tier",
          any("autoEq.name" in e["path"] for e in bad_name_v.errors), bad_name_v.errors)
    bad_amt0 = copy.deepcopy(p0)
    bad_amt0["autoEq"]["preampDb"] = -3.0
    bad_amt0_v = vp.validate_preset(bad_amt0)
    check("validator_rejects_amount0_nonzero_ae_preamp",
          any("autoEq.preampDb" in e["path"] for e in bad_amt0_v.errors), bad_amt0_v.errors)

    return results


def main():
    try:
        res = run_tests()
    except AssertionError as e:
        print(json.dumps({"passed": False, "error": str(e)}, ensure_ascii=False, indent=2))
        return 1
    out = {"passed": all(v["passed"] for v in res.values()), "tests": res}
    print(json.dumps(out, ensure_ascii=False, indent=2))
    return 0 if out["passed"] else 1


if __name__ == "__main__":
    raise SystemExit(main())
