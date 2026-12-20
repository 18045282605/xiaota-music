#!/usr/bin/env python3
"""tools/tuning-solver 最小闭环求解器（AURORA-06 调音工作台）。

用途：读 evidence/20261220-R597/measurement/ 实测样本 → 按《调音数据模型 v1》解析/校验 →
      按目标曲线 + 主动集（越界冻结）+ 正则 λ=0.3 + 深谷提示 + 曲线域回缩 + 三道守卫求解 →
      输出可被 TuningPreset 加载的 JSON（含 preamp/limiter/autoEq/vocalRider 扩展字段）与求解报告。
输入：--input-dir（默认 evidence/20261220-R597/measurement）；--run-key 选测量 run；
      --amount 0..1（AutoEQ 比例，0=逐位等价旁路）；--out-preset / --out-report。
输出：preset JSON（schema 按 docs/引擎_TuningPreset扩展字段规格_v1.md）+ solver report JSON。
用法：python3 tools/tuning-solver/solve.py
"""
from __future__ import annotations

import argparse
import copy
import datetime as _dt
import json
import math
import sys
from pathlib import Path

HERE = Path(__file__).resolve().parent
ROOT = HERE.parent.parent
if str(HERE) not in sys.path:
    sys.path.insert(0, str(HERE))

import curve_guard as cg  # noqa: E402
from parse_measurements import parse_all, CABIN10_HZ, CHANNEL_NAMES, SAMPLE_15  # noqa: E402

TOOL_NAME = "tuning-solver"
TOOL_VERSION = "1.0"
DEFAULT_LAMBDA = 0.3
DEFAULT_MAX_BOOST_DB = 3.0
DEFAULT_MAX_CUT_DB = -6.0
DEEP_VALLEY_THRESHOLD_DB = 6.0
GUARD_CAPS = cg.GuardCfg(capCurveDb=8.0, capSideHardDb=2.5, capSideSoftDb=1.2, capModalDb=7.0)

# 逐通道基础预设：与 EngineModels.kt 默认通道一致
def default_channels():
    return [
        {"index": i, "gainDb": 0.0, "delayMs": 0.0, "polarity": 1, "mute": False, "peq": []}
        for i in range(12)
    ]


def default_preset_base():
    """按 8cff229 TuningPreset v1.2 声明顺序返回字段；默认值与 EngineModels.kt 一致。"""
    return {
        "schemaVersion": 1,
        "id": "default",
        "channels": default_channels(),
        "crossover": {"type": "LR24", "hpHz": 60.0, "lpHz": 120.0, "lfeLpHz": 120.0, "satellitesLpHz": None},
        "upmix": {"mode": "off", "widthDb": 0.0, "heightMode": "off"},
        "compensation": {"enable": False, "speedLevel": 0, "volumeCompEnabled": True},
        "guards": {
            "capCurveDb": GUARD_CAPS.capCurveDb,
            "capSideHardDb": GUARD_CAPS.capSideHardDb,
            "capSideSoftDb": GUARD_CAPS.capSideSoftDb,
            "capModalDb": GUARD_CAPS.capModalDb,
        },
        "preampDb": 0.0,
        "limiter": {"thresholdDb": -1.0},
        # 字段顺序与 EngineModels.kt AutoEqCfg 一致：enabled, strategy, name, bands, preampDb, amount
        "autoEq": {
            "enabled": False, "strategy": "natural", "name": "", "bands": [],
            "preampDb": 0.0, "amount": 1.0,
        },
        "vocalRider": {"enabled": False, "amount": 0.0},
        "meta": {
            "name": "", "source": "", "seat": "driver",
            "createdAt": "", "factoryBaselineHash": "",
        },
    }


def log_interp(xs, ys, hz):
    """log-frequency 线性插值；只在 [xs[0], xs[-1]] 内，不外推。"""
    if not xs or hz < xs[0] or hz > xs[-1]:
        return None
    for i in range(len(xs) - 1):
        f0, f1 = xs[i], xs[i + 1]
        if f0 <= hz <= f1:
            if f0 == f1:
                return ys[i]
            t = (math.log(hz) - math.log(f0)) / (math.log(f1) - math.log(f0))
            return ys[i] + (ys[i + 1] - ys[i]) * t
    return None


def solve_linear_system(M, b):
    """高斯消元（部分主元），n<=10，用于带 λ 的正规方程组。"""
    n = len(b)
    A = [row[:] + [b[i]] for i, row in enumerate(M)]
    for col in range(n):
        piv = max(range(col, n), key=lambda r: abs(A[r][col]))
        if abs(A[piv][col]) < 1e-14:
            # λ 保证正定；极端情况下仍给出 0
            return [0.0] * n
        if piv != col:
            A[col], A[piv] = A[piv], A[col]
        d = A[col][col]
        for r in range(col + 1, n):
            f = A[r][col] / d
            if f == 0.0:
                continue
            for c in range(col, n + 1):
                A[r][c] -= f * A[col][c]
    x = [0.0] * n
    for r in range(n - 1, -1, -1):
        s = A[r][n] - sum(A[r][c] * x[c] for c in range(r + 1, n))
        x[r] = s / A[r][r]
    return x


def active_set_least_squares(A, err, lb, ub, lam, initial_freeze):
    """主动集：带 λ 正则的最小二乘；越界变量立即钉到最近边界并冻结，其余重解。

    A: rows=评分频点, cols=10 段 (单位增益 dB 响应基)
    err: target - measured（dB，评分唯一口径）
    initial_freeze: {col: (value, reason)}
    """
    n = len(lb)
    frozen = {j: v for j, (v, _r) in initial_freeze.items()}
    active_log = [{"band_index": j, "hz": CABIN10_HZ[j], "value": v, "reason": r}
                  for j, (v, r) in sorted(initial_freeze.items())]
    iterations = 0
    last_g = [frozen.get(j, 0.0) for j in range(n)]
    for _ in range(n + 5):
        free = [j for j in range(n) if j not in frozen]
        if not free:
            break
        iterations += 1
        # 冻结变量对残差的贡献
        r = list(err)
        for j, val in frozen.items():
            for i in range(len(err)):
                r[i] -= A[i][j] * val
        m = len(free)
        M = [[0.0] * m for _ in range(m)]
        rhs = [0.0] * m
        for a in range(m):
            ja = free[a]
            rhs[a] = sum(A[i][ja] * r[i] for i in range(len(err)))
            for b in range(m):
                jb = free[b]
                v = sum(A[i][ja] * A[i][jb] for i in range(len(err)))
                if a == b:
                    v += lam  # 正则 λ
                M[a][b] = v
        sol = solve_linear_system(M, rhs)
        g = [0.0] * n
        for j, val in frozen.items():
            g[j] = val
        for a, j in enumerate(free):
            g[j] = sol[a]
        last_g = g
        violated = []
        for j in free:
            if g[j] < lb[j] - 1e-9:
                violated.append((j, lb[j], "bound_low", g[j]))
            elif g[j] > ub[j] + 1e-9:
                violated.append((j, ub[j], "bound_high", g[j]))
        if not violated:
            break
        for j, bound, reason, raw in violated:
            frozen[j] = bound
            active_log.append({
                "band_index": j, "hz": CABIN10_HZ[j], "value": bound,
                "unconstrained_value_db": round(raw, 4), "reason": reason,
            })
        # 记录本轮未约束解但 continue 重解
    final_g = [frozen.get(j, last_g[j]) for j in range(n)]
    return {
        "gains": final_g,
        "frozen": frozen,
        "activeSet": active_log,
        "iterations": iterations,
    }


def select_curve(parsed, run_key):
    norm = parsed["normalized"]
    curves = norm["curves"]
    if run_key not in curves:
        raise KeyError(f"curve not found: {run_key}; available={sorted(curves)[:12]}...")
    return curves[run_key]


def target_interp(parsed, curve):
    """返回评分频点（受测量 valid_band 覆盖的目标点）与未支撑目标点。"""
    target = parsed["normalized"]["target_curve"]
    vb = curve["valid_band"]
    valid_points = [(f, m) for f, m, ok in zip(curve["freq_hz"], curve["magnitude_db"],
                                               [True] * len(curve["freq_hz"]))
                    if vb["f_low_hz"] <= f <= vb["f_high_hz"]]
    # 只取 20-8000 可信区（parser 已按 valid_band 标 validity）
    xs = [p[0] for p in valid_points]
    ys = [p[1] for p in valid_points]
    supported = []
    unsupported = []
    for b in target["bands"]:
        hz = b["hz"]
        m = log_interp(xs, ys, hz)
        if m is None:
            unsupported.append({
                "freq_hz": hz,
                "target_db": b["gain_db"],
                "reason": f"测量可信区 {vb['f_low_hz']:.0f}-{vb['f_high_hz']:.0f} Hz 之外，未支撑；"
                          f"该段增益冻结为 0，不补数",
            })
        else:
            supported.append({
                "freq_hz": hz,
                "target_db": b["gain_db"],
                "measured_db": m,
                "err_db": b["gain_db"] - m,
                "measurement_interpolated": True,
            })
    return supported, unsupported


def auto_eq_preamp_from_bands(bands):
    """AutoEQ 层内 preampDb 基础值（amount=1 口径）：-max(0, max_j stored gainDb)。"""
    max_boost = max(0.0, max((b.gainDb for b in bands), default=0.0))
    v = -max_boost
    return 0.0 if abs(v) < 1e-12 else round(v, 2)


def auto_eq_name_for(curve):
    """AutoEQ 文件名（仅文件名，不承载档位；档位由 strategy 表达）。"""
    if curve.get("run_id") == "20261220-R597":
        return "r597-candidate-autoeq.json"
    return "candidate-autoeq.json"


def build_preset(parsed, solved_bands, effective_amount, global_preamp_db, auto_eq_preamp_db,
                 auto_eq_name, strategy, curve, run_key, created_at, guards_cfg):
    p = default_preset_base()
    p["id"] = "r597-candidate-autoeq" if curve.get("run_id") == "20261220-R597" else "candidate-autoeq"
    p["preampDb"] = global_preamp_db
    p["limiter"] = {"thresholdDb": -1.0}
    p["autoEq"] = {
        "enabled": bool(effective_amount > 0.0),
        "strategy": strategy,
        "name": auto_eq_name,
        "bands": [b.as_dict() for b in solved_bands],
        "preampDb": float(auto_eq_preamp_db),
        "amount": float(effective_amount),
    }
    # vocalRider 仅契约与 JSON 透传，不进实时链、不影响音频
    p["vocalRider"] = {
        "enabled": False, "amount": 0.0,
    }
    p["channels"] = default_channels()
    p["crossover"] = {"type": "LR24", "hpHz": 60.0, "lpHz": 120.0, "lfeLpHz": 120.0, "satellitesLpHz": None}
    p["upmix"] = {"mode": "off", "widthDb": 0.0, "heightMode": "off"}
    p["compensation"] = {"enable": False, "speedLevel": 0, "volumeCompEnabled": True}
    p["guards"] = {
        "capCurveDb": guards_cfg.capCurveDb,
        "capSideHardDb": guards_cfg.capSideHardDb,
        "capSideSoftDb": guards_cfg.capSideSoftDb,
        "capModalDb": guards_cfg.capModalDb,
    }
    p["meta"] = {
        "name": "R597 车舱 AutoEQ 候选（provisional）" if curve.get("run_id") == "20261220-R597" else "AutoEQ candidate",
        "source": f"solver:{TOOL_NAME}/{TOOL_VERSION};run={curve.get('run_id')};input={run_key};candidate;provisional",
        "seat": "cabin",
        "createdAt": created_at,
        "factoryBaselineHash": "",
    }
    return p


def solve(parsed, run_key="p0_2b_5modes_analysis.json::s2_flat", amount=1.0,
          lam=DEFAULT_LAMBDA, strategy="natural", strict_provisional=False):
    if not (0.0 <= amount <= 1.0):
        raise ValueError("amount 必须在 [0,1]")
    curve = select_curve(parsed, run_key)
    target = parsed["normalized"]["target_curve"]

    # --- 候选门禁：source provisional 字段不得当实测值使用 ---
    provisional_flags = {
        "curve_provisional": bool(curve.get("provisional")),
        "curve_validity": curve.get("validity"),
        "curve_origin": curve.get("origin"),
        "target_provisional": bool(target.get("provisional")),
        "target_origin": target.get("origin"),
    }
    # 仅把 origin=measured 的 R597 直接测量曲线作为候选输入；source provisional=true 的文件不作为实测输入
    if curve.get("origin") != "measured":
        raise ValueError(f"curve origin={curve.get('origin')} 不是 direct measurement，拒绝作为实测值求解")
    if strict_provisional and curve.get("validity") != "valid":
        # 无 valid 实测曲线时只输出平坦候选 + 原因
        effective_amount = 0.0
    else:
        effective_amount = amount

    supported, unsupported = target_interp(parsed, curve)
    if not supported:
        raise ValueError("没有受测量可信区覆盖的目标频点，无法求解")

    # --- 变量边界：抬谷 +3 / 削峰 -6 (2:1)；深谷>6 只提示不补；未支撑段冻结 0 ---
    unsupported_hz = {u["freq_hz"] for u in unsupported}
    deep_valleys = []
    for p in supported:
        if p["err_db"] > DEEP_VALLEY_THRESHOLD_DB:
            deep_valleys.append({
                "freq_hz": p["freq_hz"], "target_db": p["target_db"],
                "measured_db": round(p["measured_db"], 4),
                "deficit_db": round(p["err_db"], 4),
                "action": "hint_only_no_boost",
                "note": "深谷 >6 dB（多为相位抵消/未校准麦滚降）；只提示、不自动补偿",
            })
    deep_hz = [d["freq_hz"] for d in deep_valleys]

    n = len(CABIN10_HZ)
    lb = [DEFAULT_MAX_CUT_DB] * n
    ub = [DEFAULT_MAX_BOOST_DB] * n
    initial_freeze = {}
    for j, hz in enumerate(CABIN10_HZ):
        if hz in unsupported_hz:
            lb[j] = ub[j] = 0.0
            initial_freeze[j] = (0.0, "unsupported_band_no_measured_data")
        elif any(abs(math.log2(hz / dh)) <= 0.35 for dh in deep_hz):
            ub[j] = 0.0
            initial_freeze[j] = (0.0, "deep_valley_hint_only_no_boost")
    # 其余深谷段也允许负值但不会主动抬；上面冻结 0 表示"不补"。
    A = []
    err = []
    score_hz = []
    for p in supported:
        hz = p["freq_hz"]
        score_hz.append(hz)
        err.append(p["err_db"])
        row = []
        for j, bfc in enumerate(CABIN10_HZ):
            typ = "LS" if j == 0 else ("HS" if j == n - 1 else "PK")
            q = cg.BUTTERWORTH_Q if typ in ("LS", "HS") else (1.0 if strategy == "natural" else cg.DEFAULT_PEAK_Q)
            if j in initial_freeze:
                row.append(0.0)
            else:
                row.append(cg.biquad_response_db(typ, cg.SAMPLE_RATE, bfc, 1.0, q, hz))
        A.append(row)

    active = active_set_least_squares(A, err, lb, ub, lam, initial_freeze)
    base_gains = list(active["gains"])
    # 2 位小数落盘（0.01 dB 精度），0 保持精确 0.0
    base_rounded = [0.0 if abs(g) < 0.005 else round(g, 2) for g in base_gains]
    # 基础 bands 按 strategy 生成（exact=10 段 Q=1.414；natural=10 段 Q=1.0；grid=5 段 Q=1）
    def make_bands(gains):
        return cg.cabin10_bands(gains, strategy)

    global_preamp = 0.0  # 全局 preamp 由用户/基线层控制；求解器默认中性 0.0，AutoEQ 余量写入 autoEq.preampDb
    if effective_amount == 0.0:
        # amount=0：旁路。保留基础求解 bands 供恢复 amount 使用，但有效层严格为 0；
        # 层内 preamp 随 amount 一并归零（导出字段写 0.0）。
        stored_base = make_bands(base_rounded)
        effective_bands = [cg.PeqBand(b.type, b.fcHz, 0.0, b.q) for b in stored_base]
        guard_before_effective = cg.guard_report([0.0] * n, effective_bands, None, GUARD_CAPS, strategy)
        shrink = {
            "mainGains": [0.0] * n, "extraBands": effective_bands, "shrinkFactor": 1.0,
            "shrinkIterations": 0, "mainShrinkRounds": 0,
            "before": guard_before_effective, "after": guard_before_effective,
        }
        stored_final = stored_base
        effective_final = effective_bands
        auto_eq_preamp_base_derived = auto_eq_preamp_from_bands(stored_final)
        auto_eq_preamp_field = 0.0
        auto_eq_preamp_effective = 0.0
        bypass = True
    else:
        stored_base = make_bands(base_rounded)
        effective_req = [cg.PeqBand(b.type, b.fcHz, b.gainDb * effective_amount, b.q) for b in stored_base]
        shrink = cg.enforce_with_curve_shrink([0.0] * n, effective_req, None, GUARD_CAPS, strategy)
        s = shrink["shrinkFactor"]
        # 回缩因子作用于存储的基础增益（amount 仍由运行时按规格应用）
        stored_final = [cg.PeqBand(b.type, b.fcHz, round(b.gainDb * s, 4) if abs(b.gainDb * s) > 1e-12 else 0.0, b.q)
                        for b in stored_base]
        # 若舍入后守卫不过，保守再乘 0.99
        for _ in range(6):
            effective_final = [cg.PeqBand(b.type, b.fcHz, b.gainDb * effective_amount, b.q) for b in stored_final]
            rep_chk = cg.guard_report([0.0] * n, effective_final, None, GUARD_CAPS, strategy)
            if rep_chk["ok"]:
                break
            stored_final = [cg.PeqBand(b.type, b.fcHz, round(b.gainDb * 0.99, 4), b.q) for b in stored_final]
        effective_final = [cg.PeqBand(b.type, b.fcHz, b.gainDb * effective_amount, b.q) for b in stored_final]
        final_rep = cg.guard_report([0.0] * n, effective_final, None, GUARD_CAPS, strategy)
        shrink["after"] = final_rep
        shrink["effectiveShrinkFactor"] = s
        auto_eq_preamp_base_derived = auto_eq_preamp_from_bands(stored_final)
        auto_eq_preamp_field = auto_eq_preamp_base_derived
        auto_eq_preamp_effective = auto_eq_preamp_field * effective_amount
        if abs(auto_eq_preamp_effective) < 1e-12:
            auto_eq_preamp_effective = 0.0
        bypass = False
    auto_eq_name = auto_eq_name_for(curve)

    # --- 评分：只用 err = target - measured ---
    bands_score = []
    pre_errs, post_errs = [], []
    for p in supported:
        hz = p["freq_hz"]
        eq_resp = cg.profile_gain_db(effective_final, hz) if effective_final else 0.0
        if effective_amount == 0.0:
            eq_resp = 0.0
        post_err = p["target_db"] - (p["measured_db"] + eq_resp)
        pre_errs.append(p["err_db"])
        post_errs.append(post_err)
        bands_score.append({
            "freq_hz": hz,
            "target_db": p["target_db"],
            "measured_db": round(p["measured_db"], 4),
            "pre_err_db": round(p["err_db"], 4),
            "eq_response_db": round(eq_resp, 6),
            "post_err_db": round(post_err, 4),
        })

    def stats(vals):
        if not vals:
            return {"rmse_db": 0.0, "mae_db": 0.0, "max_abs_db": 0.0}
        return {
            "rmse_db": math.sqrt(sum(v * v for v in vals) / len(vals)),
            "mae_db": sum(abs(v) for v in vals) / len(vals),
            "max_abs_db": max(abs(v) for v in vals),
        }

    pre = stats(pre_errs)
    post = stats(post_errs)
    scoring = {
        "definition": "err = target - measured (dB); post_err = target - (measured + static_eq_response)",
        "compensation_or_vocal_rider_included": False,
        "score_frequency_count": len(supported),
        "score_hz": score_hz,
        "pre": {k: round(v, 6) for k, v in pre.items()},
        "post": {k: round(v, 6) for k, v in post.items()},
        "improvement_rmse_db": round(pre["rmse_db"] - post["rmse_db"], 6),
        "improvement_mae_db": round(pre["mae_db"] - post["mae_db"], 6),
        "bands": bands_score,
    }

    # --- 预设与报告 ---
    created_at = _dt.datetime.now(_dt.timezone(_dt.timedelta(hours=8))).isoformat(timespec="seconds")
    preset = build_preset(parsed, stored_final, effective_amount, global_preamp,
                          auto_eq_preamp_field, auto_eq_name, strategy,
                          curve, run_key, created_at, GUARD_CAPS)

    # 报告：列出被排除的 provisional/estimated 输入，避免它们被当实测值
    excluded = [
        {"file": "target_curve_cabin10_provisional.json", "origin": "estimated", "provisional": True,
         "usage": "只作为目标曲线（target），不作为实测值；不是已验证目标"},
        {"file": "room_modes_provisional.json", "origin": "estimated", "provisional": True,
         "usage": "未用于实测拟合；守卫模态频率用 EngineSpec.MODAL_HZ 常量（90.3/118.3/149.1），模态幅度/Q 缺失"},
        {"file": "avtr_speaker_layout.json", "origin": "derived", "provisional": True,
         "usage": "physical 全 TBD、polarity 未测；未写入通道延时/极性/物理映射"},
        {"file": "channel_delays.csv / ch12_*", "origin": "derived", "provisional": True,
         "usage": "provisional 延时表只用于解析器校验，未作为生产调音值；输出通道 delayMs=0"},
        {"file": "p0_2_eq_overlay_results.json", "origin": "derived", "provisional": True,
         "usage": "12-19 手机/中心耳位历史叠加；不同批次/麦克风，未与 R597 合并、未用于求解"},
        {"file": "tones_sheet.csv", "origin": "measured", "provisional": False,
         "usage": "12 行听感列全空（validity=missing），未推断物理映射"},
    ]
    gate_reasons = [
        "车机内置麦未校准（calibration_file/sha256=null），无绝对 SPL/校准曲线",
        "单次 trial（attempt/单次录音），无重复性与方差",
        "内置麦只有 20-8000 Hz 可信，>8 kHz 不可信；目标 14 kHz 段未支撑被排除",
        "物理喇叭映射/极性未闭环（physical=TBD、tones_sheet 全空、polarity 未测）",
        "目标曲线为方案 v1.0 cabin10 provisional 草案，非实车验证",
        "无相位/THD/响度数据；VocalRider 仅契约/JSON 透传（不进实时链、不影响音频），limiter 仅默认值",
    ]
    report = {
        "schema_version": "tuning-solver.report.v1",
        "tool": {"name": TOOL_NAME, "version": TOOL_VERSION, "adapter_id": parsed["adapter_id"],
                 "adapter_version": parsed["adapter_version"]},
        "contract_baseline": {
            "engine_commit": "8cff229",
            "api_version": 3,
            "preset_schema_version": 1,
            "autoEq_strategy_default": "natural",
            "autoEq_amount_default": 1.0,
            "autoEq_field_order": ["enabled", "strategy", "name", "bands", "preampDb", "amount"],
            "vocalRider_semantics": "JSON passthrough only; not in realtime chain; no audio effect",
        },
        "run_id": curve.get("run_id"),
        "candidate": True,
        "production_ready": False,
        "bypass_bitwise": bypass,
        "provisional_policy": (
            "source 中 provisional=true / origin=estimated 的记录均未当实测值使用；"
            "仅 R597 内置麦直接测量 run s2_flat（origin=measured, validity=provisional）作为候选输入；"
            "输出为候选 preset，未通过生产准入 6 项门禁"
        ),
        "gate_reasons": gate_reasons,
        "measured_input": {
            "source_file": curve.get("source_file"),
            "source_sha256": curve.get("source_sha256"),
            "run_key": run_key,
            "variant": curve.get("variant"),
            "run_id": curve.get("run_id"),
            "state": curve.get("state"),
            "state_source": curve.get("state_source"),
            "state_confidence": curve.get("state_confidence"),
            "origin": curve.get("origin"),
            "validity": curve.get("validity"),
            "provisional": curve.get("provisional"),
            "reference": curve.get("reference"),
            "absolute_spl_db": None,
            "valid_band": curve.get("valid_band"),
            "note": curve.get("note"),
            "provisional_flags": provisional_flags,
        },
        "target_curve": {
            "target_id": target.get("target_id"),
            "source": target.get("source"),
            "origin": target.get("origin"),
            "provisional": target.get("provisional"),
            "validity": target.get("validity"),
            "bands": target.get("bands"),
        },
        "coverage": {
            "measurement_valid_band_hz": [curve["valid_band"]["f_low_hz"], curve["valid_band"]["f_high_hz"]],
            "supported_target_hz": [p["freq_hz"] for p in supported],
            "unsupported_target_bands": unsupported,
            "notes": [
                "60/90.3/118.3/149.1/230/480/910/2000/3600 落在内置麦可信区，但 20-100 Hz 位置敏感且内置麦本身低频滚降明显",
                "14000 Hz 目标段超出 20-8000 Hz 可信区，无法由现有样本支撑，增益冻结为 0",
            ],
        },
        "excluded_provisional_or_estimated": excluded,
        "deep_valleys": deep_valleys,
        "solver": {
            "method": "active_set_regularized_least_squares_with_curve_domain_shrink",
            "lambda": lam,
            "bounds": {
                "maxBoostDb": DEFAULT_MAX_BOOST_DB,
                "maxCutDb": DEFAULT_MAX_CUT_DB,
                "ratio": "2:1（削峰 -6 / 抬谷 +3）",
                "deepValleyThresholdDb": DEEP_VALLEY_THRESHOLD_DB,
                "deepValleyAction": "hint_only_no_boost",
            },
            "strategy": strategy,
            "auto_eq_name": auto_eq_name,
            "amount": effective_amount,
            "active_set_iterations": active["iterations"],
            "active_set": active["activeSet"],
            "unconstrained_solution_db": {str(CABIN10_HZ[j]): round(base_gains[j], 4) for j in range(n)},
            "rounded_base_gains_db": {str(CABIN10_HZ[j]): base_rounded[j] for j in range(n)},
            "stored_autoEq_gains_db": {str(b.fcHz): b.gainDb for b in stored_final},
            "preamp_rule": (
                "全局 preampDb=0.0（中性）；autoEq.preampDb 基础值 = -max(0, max stored band gainDb)；"
                "层内有效 preampDb_eff = autoEq.preampDb * amount；amount=0 时层内 preamp 归零（导出字段写 0.0）"
            ),
            "preamp_db": global_preamp,
            "auto_eq_preamp_db_base": auto_eq_preamp_base_derived,
            "auto_eq_preamp_db_field": auto_eq_preamp_field,
            "auto_eq_preamp_db_effective": round(auto_eq_preamp_effective, 6),
            "total_preamp_db": round(global_preamp + auto_eq_preamp_effective, 6),
            "limiter_threshold_dbfs": -1.0,
            "vocal_rider": "enabled=false, amount=0.0；仅契约与 JSON 透传、不进实时链、不影响音频",
            "linearization_note": "主动集使用 A[i][j]=单段 +1 dB 的响应作为线性基；最终曲线/守卫/评分用精确 RBJ biquad 重算",
        },
        "scoring": scoring,
        "guards": {
            "order": ["cap_curve 8.0", "cap_side 2.5 (soft 1.2)", "cap_modal 80-170Hz 7.0 rel (ceiling=max(7.0, basePeak+0.5))"],
            "definitions": {
                "cap_curve": "合成曲线峰 <= 8.0 dB（只收正；preamp 不计入）",
                "cap_side": "230/480/910/2000/3600/14000 Hz 负偏差不低于 -2.5 dB；<-1.2 dB 软告警",
                "cap_modal_rel": "80-170 Hz 合成峰 <= max(7.0, 基准峰+0.5)；只收保护点 ±0.35 oct 内正增益",
                "shrink": "曲线域：对 AutoEQ 有效增益整体等比二分回缩，不逐段裁剪；主 PEQ 超限才按 PresetGuard 减半",
            },
            "before": shrink["before"],
            "after": shrink["after"],
            "shrinkFactor": round(shrink["shrinkFactor"], 6),
            "shrinkIterations": shrink["shrinkIterations"],
            "mainShrinkRounds": shrink["mainShrinkRounds"],
            "ok": shrink["after"]["ok"],
        },
        "parse_validation": {
            "sample_file_count": parsed["sample_file_count"],
            "manifest_verified_files": parsed["manifest_verified_files"],
            "issue_summary": parsed["issue_summary"],
            "issues_by_rule": _issues_by_rule(parsed["issues"]),
            "issues": parsed["issues"],
            "missing_samples": parsed["normalized"]["missing_samples"],
        },
    }
    return preset, report


def _issues_by_rule(issues):
    out = {}
    for i in issues:
        key = f"{i['rule_id']}:{i['level']}"
        out[key] = out.get(key, 0) + 1
    return dict(sorted(out.items()))


def build_solver_input(parsed, run_key, amount, lam, strategy):
    """样例输入：从 15 个样本解析出的实际求解输入（含血缘/可信区/目标曲线/约束）。"""
    curve = select_curve(parsed, run_key)
    target = parsed["normalized"]["target_curve"]
    supported, unsupported = target_interp(parsed, curve)
    return {
        "schema": "tuning-solver.input.v1",
        "engine_contract": {
            "commit": "8cff229", "api_version": 3, "preset_schema_version": 1,
            "autoEq_strategy_default": "natural", "autoEq_amount_default": 1.0,
        },
        "run_id": curve.get("run_id"),
        "note": "由 evidence/20261220-R597/measurement 解析得到的候选输入；R597 内置麦未校准/单次，仅 20-8000 Hz 可信",
        "measured_curve": {
            "source_file": curve.get("source_file"),
            "source_sha256": curve.get("source_sha256"),
            "run_key": run_key,
            "state": curve.get("state"),
            "state_source": curve.get("state_source"),
            "origin": curve.get("origin"),
            "validity": curve.get("validity"),
            "provisional": curve.get("provisional"),
            "reference": curve.get("reference"),
            "absolute_spl_db": None,
            "valid_band": curve.get("valid_band"),
            "freq_hz": curve.get("freq_hz"),
            "magnitude_db": curve.get("magnitude_db"),
            "note": curve.get("note"),
        },
        "target_curve": target,
        "target_vs_measured": {"supported": supported, "unsupported": unsupported},
        "solver_config": {
            "amount": amount,
            "lambda": lam,
            "strategy": strategy,
            "auto_eq_name": auto_eq_name_for(curve),
            "preamp_link": "autoEq.preampDb_eff = autoEq.preampDb * amount；amount=0 → 0.0（层内 preamp 一并归零）",
            "bounds": {"maxBoostDb": DEFAULT_MAX_BOOST_DB, "maxCutDb": DEFAULT_MAX_CUT_DB, "ratio": "2:1"},
            "deepValleyThresholdDb": DEEP_VALLEY_THRESHOLD_DB,
            "deepValleyAction": "hint_only_no_boost",
            "guards": {
                "capCurveDb": GUARD_CAPS.capCurveDb,
                "capSideHardDb": GUARD_CAPS.capSideHardDb,
                "capSideSoftDb": GUARD_CAPS.capSideSoftDb,
                "capModalDb": GUARD_CAPS.capModalDb,
                "capModalSemantics": "rel: ceiling=max(capModalDb, basePeak+0.5), protection points 90.3/118.3/149.1 ±0.35 oct",
            },
        },
        "excluded_provisional_or_estimated": [
            "target_curve_cabin10_provisional.json（provisional=true，仅作 target，不作 measured）",
            "room_modes_provisional.json（estimated，仅 hz，无幅度/Q）",
            "avtr_speaker_layout.json / channel_delays.csv / ch12_*（provisional/derived，未写入预设延时/极性/物理映射）",
            "p0_2_eq_overlay_results.json（12-19 手机旧批次，未合并）",
            "tones_sheet.csv（听感列全空，validity=missing）",
        ],
    }


def main(argv=None):
    ap = argparse.ArgumentParser(description="AURORA-06 tuning-solver 最小闭环")
    ap.add_argument("--input-dir", default=str(ROOT / "evidence/20261220-R597/measurement"))
    ap.add_argument("--run-key", default="p0_2b_5modes_analysis.json::s2_flat")
    ap.add_argument("--amount", type=float, default=1.0)
    ap.add_argument("--lambda", dest="lam", type=float, default=DEFAULT_LAMBDA)
    ap.add_argument("--strategy", default="natural", choices=["exact", "natural", "grid"],
                    help="AutoEQ 策略档位（默认 natural，对齐 8cff229 EngineModels.AutoEqCfg）")
    ap.add_argument("--strict-provisional", action="store_true",
                    help="仅 valid 实测曲线才求解；当前样本全 provisional，会输出旁路候选")
    ap.add_argument("--out-preset", default=str(HERE / "samples" / "r597_candidate_preset.json"))
    ap.add_argument("--out-report", default=str(HERE / "samples" / "r597_solver_report.json"))
    ap.add_argument("--out-input", default=str(HERE / "samples" / "r597_solver_input.json"))
    ap.add_argument("--no-write", action="store_true")
    args = ap.parse_args(argv)
    p = Path(args.input_dir)
    if not p.exists():
        print(f"input dir not found: {p}", file=sys.stderr)
        return 2
    parsed = parse_all(p)
    preset, report = solve(parsed, args.run_key, args.amount, args.lam, args.strategy, args.strict_provisional)
    preset_text = json.dumps(preset, ensure_ascii=False, indent=2) + "\n"
    report_text = json.dumps(report, ensure_ascii=False, indent=2) + "\n"
    input_text = json.dumps(build_solver_input(parsed, args.run_key, args.amount, args.lam, args.strategy),
                            ensure_ascii=False, indent=2) + "\n"
    if not args.no_write:
        Path(args.out_preset).parent.mkdir(parents=True, exist_ok=True)
        Path(args.out_preset).write_text(preset_text, encoding="utf-8")
        Path(args.out_report).parent.mkdir(parents=True, exist_ok=True)
        Path(args.out_report).write_text(report_text, encoding="utf-8")
        Path(args.out_input).parent.mkdir(parents=True, exist_ok=True)
        Path(args.out_input).write_text(input_text, encoding="utf-8")
        print(f"wrote {args.out_preset}")
        print(f"wrote {args.out_report}")
        print(f"wrote {args.out_input}")
    # 简明 stdout 摘要
    print(json.dumps({
        "run_id": report["run_id"],
        "candidate": report["candidate"],
        "production_ready": report["production_ready"],
        "bypass_bitwise": report["bypass_bitwise"],
        "amount": preview_amount(preset),
        "preampDb": preset["preampDb"],
        "autoEqPreampDb": preset["autoEq"]["preampDb"],
        "autoEqPreampDbEffective": report["solver"]["auto_eq_preamp_db_effective"],
        "autoEqStrategy": preset["autoEq"]["strategy"],
        "deep_valleys": [d["freq_hz"] for d in report["deep_valleys"]],
        "unsupported_target_hz": [u["freq_hz"] for u in report["coverage"]["unsupported_target_bands"]],
        "score_pre_rmse_db": report["scoring"]["pre"]["rmse_db"],
        "score_post_rmse_db": report["scoring"]["post"]["rmse_db"],
        "guard_before_ok": report["guards"]["before"]["ok"],
        "guard_after_ok": report["guards"]["after"]["ok"],
        "shrinkFactor": report["guards"]["shrinkFactor"],
        "active_set_size": len(report["solver"]["active_set"]),
        "issues": report["parse_validation"]["issue_summary"],
    }, ensure_ascii=False, indent=2))
    return 0


def preview_amount(preset):
    return preset.get("autoEq", {}).get("amount")


if __name__ == "__main__":
    raise SystemExit(main())
