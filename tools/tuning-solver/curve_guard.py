#!/usr/bin/env python3
"""RBJ/Biquad 响应与三道曲线守卫（Python 参考实现，对齐 :engine CurveGuard / PresetGuard）。

口径：
  - 采样率 48000；RBJ PK/LS/HS/HP/LP，公式逐位对齐 src/engine/.../Biquad.kt。
  - 守卫顺序固定：cap_curve 8.0 → cap_side 2.5（软 1.2）→ cap_modal 7.0（rel 口径）。
  - cap_modal rel：有效上限 = max(Guards.capModalDb, 基准曲线在 80-170 Hz 的峰 + 0.5)。
  - 曲线域回缩：对 AutoEQ 层有效增益整体等比二分，不逐段硬裁剪。
  - preamp / compensation 动态 / limiter / VocalRider 不参与静态曲线守卫。
"""
from __future__ import annotations

import math
from dataclasses import dataclass, field
from typing import Iterable, List, Optional, Sequence, Tuple

SAMPLE_RATE = 48000.0
DEFAULT_PEAK_Q = 1.4142135623730951
BUTTERWORTH_Q = 0.7071067811865476
CABIN10_HZ = [60.0, 90.3, 118.3, 149.1, 230.0, 480.0, 910.0, 2000.0, 3600.0, 14000.0]
MODAL_HZ = [90.3, 118.3, 149.1]

PROBE_HZ = [
    20.0, 31.5, 40.0, 50.0, 60.0, 70.0, 80.0, 85.0, 90.3, 95.0, 105.0, 118.3, 130.0,
    140.0, 149.1, 160.0, 170.0, 200.0, 230.0, 300.0, 400.0, 480.0, 600.0, 800.0,
    910.0, 1000.0, 1200.0, 1600.0, 2000.0, 2500.0, 3150.0, 3600.0, 4500.0, 6000.0,
    8000.0, 10000.0, 14000.0, 16000.0, 20000.0,
]
SIDE_HZ = [230.0, 480.0, 910.0, 2000.0, 3600.0, 14000.0]
MODAL_LO_HZ = 80.0
MODAL_HI_HZ = 170.0


@dataclass(frozen=True)
class PeqBand:
    type: str = "PK"
    fcHz: float = 1000.0
    gainDb: float = 0.0
    q: float = DEFAULT_PEAK_Q

    def as_dict(self):
        return {"type": self.type, "fcHz": self.fcHz, "gainDb": self.gainDb, "q": self.q}


@dataclass(frozen=True)
class GuardCfg:
    capCurveDb: float = 8.0
    capSideHardDb: float = 2.5
    capSideSoftDb: float = 1.2
    capModalDb: float = 7.0


def cabin10_bands(gains: Sequence[float], strategy: str = "exact") -> List[PeqBand]:
    """座舱 10 段增益 → PeqBand（0=LS 60、9=HS 14k、其余 PK；exact Q=1.414，natural Q=1.0，grid 5 段 Q=1）。"""
    if strategy == "grid":
        grid_hz = [60.0, 230.0, 910.0, 3600.0, 14000.0]
        grid_idx = [0, 4, 6, 8, 9]
        out = []
        for i, (hz, idx) in enumerate(zip(grid_hz, grid_idx)):
            g = gains[idx] if idx < len(gains) else 0.0
            typ = "LS" if i == 0 else ("HS" if i == len(grid_hz) - 1 else "PK")
            q = BUTTERWORTH_Q if typ in ("LS", "HS") else 1.0
            out.append(PeqBand(typ, hz, g, q))
        return out
    q_pk = 1.0 if strategy == "natural" else DEFAULT_PEAK_Q
    out = []
    for i, hz in enumerate(CABIN10_HZ):
        g = gains[i] if i < len(gains) else 0.0
        if i == 0:
            out.append(PeqBand("LS", hz, g, BUTTERWORTH_Q))
        elif i == len(CABIN10_HZ) - 1:
            out.append(PeqBand("HS", hz, g, BUTTERWORTH_Q))
        else:
            out.append(PeqBand("PK", hz, g, q_pk))
    return out


def _coeffs(typ: str, fs: float, f0: float, gain_db: float, q: float):
    typ = typ.upper()
    if typ in ("PK", "PEQ", "LS", "LSC", "LSQ", "HS", "HSC", "HSQ") and gain_db == 0.0:
        return None
    if typ in ("AP",) or f0 <= 0 or f0 >= fs / 2.0 or q <= 0:
        return None
    w0 = 2.0 * math.pi * f0 / fs
    cw, sw = math.cos(w0), math.sin(w0)
    if typ in ("PK", "PEQ"):
        big_a = 10.0 ** (gain_db / 40.0)
        alpha = sw / (2.0 * q)
        a0 = 1.0 + alpha / big_a
        b0 = (1.0 + alpha * big_a) / a0
        b1 = (-2.0 * cw) / a0
        b2 = (1.0 - alpha * big_a) / a0
        a1 = (-2.0 * cw) / a0
        a2 = (1.0 - alpha / big_a) / a0
    elif typ in ("LS", "LSC", "LSQ"):
        big_a = 10.0 ** (gain_db / 40.0)
        alpha = sw / (2.0 * q)
        two = 2.0 * math.sqrt(big_a) * alpha
        a0 = (big_a + 1) + (big_a - 1) * cw + two
        b0 = big_a * ((big_a + 1) - (big_a - 1) * cw + two) / a0
        b1 = 2 * big_a * ((big_a - 1) - (big_a + 1) * cw) / a0
        b2 = big_a * ((big_a + 1) - (big_a - 1) * cw - two) / a0
        a1 = -2 * ((big_a - 1) + (big_a + 1) * cw) / a0
        a2 = ((big_a + 1) + (big_a - 1) * cw - two) / a0
    elif typ in ("HS", "HSC", "HSQ"):
        big_a = 10.0 ** (gain_db / 40.0)
        alpha = sw / (2.0 * q)
        two = 2.0 * math.sqrt(big_a) * alpha
        a0 = (big_a + 1) - (big_a - 1) * cw + two
        b0 = big_a * ((big_a + 1) + (big_a - 1) * cw + two) / a0
        b1 = -2 * big_a * ((big_a - 1) + (big_a + 1) * cw) / a0
        b2 = big_a * ((big_a + 1) + (big_a - 1) * cw - two) / a0
        a1 = 2 * ((big_a - 1) - (big_a + 1) * cw) / a0
        a2 = ((big_a + 1) - (big_a - 1) * cw - two) / a0
    elif typ == "HP":
        alpha = sw / (2.0 * q)
        a0 = 1.0 + alpha
        b0 = (1.0 + cw) / 2.0 / a0
        b1 = -(1.0 + cw) / a0
        b2 = (1.0 + cw) / 2.0 / a0
        a1 = -2.0 * cw / a0
        a2 = (1.0 - alpha) / a0
    elif typ == "LP":
        alpha = sw / (2.0 * q)
        a0 = 1.0 + alpha
        b0 = (1.0 - cw) / 2.0 / a0
        b1 = (1.0 - cw) / a0
        b2 = (1.0 - cw) / 2.0 / a0
        a1 = -2.0 * cw / a0
        a2 = (1.0 - alpha) / a0
    else:
        return None
    return b0, b1, b2, a1, a2


def biquad_response_db(typ: str, fs: float, f0: float, gain_db: float, q: float, freq_hz: float) -> float:
    if typ.upper() in ("PK", "PEQ", "LS", "LSC", "LSQ", "HS", "HSC", "HSQ") and abs(gain_db) < 1e-12:
        return 0.0
    c = _coeffs(typ, fs, f0, gain_db, q)
    if c is None:
        return 0.0
    b0, b1, b2, a1, a2 = c
    w = 2.0 * math.pi * freq_hz / fs
    c1, s1 = math.cos(w), math.sin(w)
    c2, s2 = math.cos(2.0 * w), math.sin(2.0 * w)
    num_re = b0 + b1 * c1 + b2 * c2
    num_im = -(b1 * s1 + b2 * s2)
    den_re = 1.0 + a1 * c1 + a2 * c2
    den_im = -(a1 * s1 + a2 * s2)
    mag2 = (num_re * num_re + num_im * num_im) / (den_re * den_re + den_im * den_im)
    m = math.sqrt(max(mag2, 0.0))
    return 20.0 * math.log10(m) if m > 1e-12 else -240.0


def band_gain_db(band: PeqBand, freq_hz: float, fs: float = SAMPLE_RATE) -> float:
    typ = band.type.upper()
    if typ in ("PK", "PEQ", "LS", "LSC", "LSQ", "HS", "HSC", "HSQ") and abs(band.gainDb) < 1e-9:
        return 0.0
    return biquad_response_db(typ, fs, band.fcHz, band.gainDb, band.q, freq_hz)


def profile_gain_db(bands: Iterable[PeqBand], freq_hz: float, fs: float = SAMPLE_RATE) -> float:
    return sum(band_gain_db(b, freq_hz, fs) for b in bands)


def combined_gain(main_gains: Sequence[float], extra: Sequence[PeqBand], hz: float,
                  comp_gains: Optional[Sequence[float]] = None, strategy: str = "exact") -> float:
    v = profile_gain_db(cabin10_bands(main_gains, strategy), hz)
    if extra:
        v += profile_gain_db(extra, hz)
    if comp_gains is not None and len(comp_gains) == len(CABIN10_HZ):
        v += profile_gain_db(cabin10_bands(comp_gains, "exact"), hz)
    return v


def modal_band_mask(band: PeqBand) -> bool:
    """保护点 ±0.35 oct（约 80–170 Hz）且为正增益的段。"""
    return band.gainDb > 0 and any(abs(math.log2(band.fcHz / m)) <= 0.35 for m in MODAL_HZ)


def _modal_peak(main_gains, comp_gains=None, strategy="exact"):
    """基准（不含 AutoEQ extra）在 80–170 Hz 的峰。"""
    if comp_gains is None:
        return max(combined_gain(main_gains, [], hz, None, strategy) for hz in PROBE_HZ if MODAL_LO_HZ <= hz <= MODAL_HI_HZ)
    return max(combined_gain(main_gains, [], hz, comp_gains, strategy) for hz in PROBE_HZ if MODAL_LO_HZ <= hz <= MODAL_HI_HZ)


def guard_report(main_gains: Sequence[float], extra: Sequence[PeqBand] = (),
                 comp_gains: Optional[Sequence[float]] = None,
                 caps: GuardCfg = GuardCfg(), strategy: str = "exact",
                 modal_pre_peak: Optional[float] = None) -> dict:
    peak = max(combined_gain(main_gains, extra, hz, comp_gains, strategy) for hz in PROBE_HZ)
    modal_max = max(combined_gain(main_gains, extra, hz, comp_gains, strategy)
                    for hz in PROBE_HZ if MODAL_LO_HZ <= hz <= MODAL_HI_HZ)
    base_modal = _modal_peak(main_gains, comp_gains, strategy) if modal_pre_peak is None else float(modal_pre_peak)
    rel_ceiling = max(caps.capModalDb, base_modal + 0.5)
    side_worst = 0.0
    side_hits = []
    soft_hits = []
    for hz in SIDE_HZ:
        g = combined_gain(main_gains, extra, hz, comp_gains, strategy)
        if g < side_worst:
            side_worst = g
        if g < -caps.capSideHardDb:
            side_hits.append(f"side_neg@{int(hz)}Hz={g:.1f}")
        elif g < -caps.capSideSoftDb:
            soft_hits.append(f"side_soft@{int(hz)}Hz={g:.1f}")
    hits = []
    # 顺序固定：cap_curve → cap_side → cap_modal
    if peak > caps.capCurveDb + 1e-6:
        hits.append(f"peak={peak:.2f}dB>{caps.capCurveDb}")
    hits.extend(side_hits)
    if modal_max > rel_ceiling + 1e-6:
        hits.append(f"modal_rel={modal_max:.2f}dB>{rel_ceiling:.2f}dB(base={base_modal:.2f})")
    checks = {
        "cap_curve": {"pass": peak <= caps.capCurveDb + 1e-6, "limit": caps.capCurveDb, "actual": round(peak, 4)},
        "cap_side": {"pass": len(side_hits) == 0, "limit": -caps.capSideHardDb,
                     "soft": -caps.capSideSoftDb, "actual": round(side_worst, 4)},
        "cap_modal_rel": {"pass": modal_max <= rel_ceiling + 1e-6, "limit": round(rel_ceiling, 4),
                          "basePeak": round(base_modal, 4), "actual": round(modal_max, 4)},
    }
    return {
        "ok": len(hits) == 0,
        "maxPeakDb": peak,
        "modalMaxDb": modal_max,
        "modalBasePeakDb": base_modal,
        "modalRelCeilingDb": rel_ceiling,
        "sideWorstDb": side_worst,
        "hits": hits,
        "softHits": soft_hits,
        "checks": checks,
    }


def scale_extra(extra: Sequence[PeqBand], factor: float) -> List[PeqBand]:
    if factor == 0.0:
        return [PeqBand(b.type, b.fcHz, 0.0, b.q) for b in extra]
    return [PeqBand(b.type, b.fcHz, b.gainDb * factor, b.q) for b in extra]


def enforce_with_curve_shrink(main_gains: Sequence[float], extra: Sequence[PeqBand] = (),
                              comp_gains: Optional[Sequence[float]] = None,
                              caps: GuardCfg = GuardCfg(), strategy: str = "exact") -> dict:
    """跑三道守卫；超限时对 AutoEQ 层做曲线域等比二分回缩（不逐段裁剪）。

    若主 PEQ 自身已超限，先按现有 PresetGuard 逻辑把主 PEQ 增益逐轮减半（最多 8 轮）。
    返回最终 main/extra、before/after 报告、缩放因子与迭代次数。
    """
    main = list(main_gains)
    extra = list(extra)
    before = guard_report(main, extra, comp_gains, caps, strategy)

    def main_alone_ok(m):
        r = guard_report(m, [], comp_gains, caps, strategy)
        return r["ok"], r

    main_ok, main_rep = main_alone_ok(main)
    main_rounds = 0
    if not main_ok:
        for _ in range(8):
            main = [g * 0.5 if abs(g) > 1e-12 else g for g in main]
            main_rounds += 1
            main_ok, main_rep = main_alone_ok(main)
            if main_ok:
                break
        if not main_ok:
            main = [0.0 for _ in main]
            main_rounds += 1
            main_ok, main_rep = main_alone_ok(main)

    if before["ok"]:
        return {
            "mainGains": main, "extraBands": extra, "shrinkFactor": 1.0,
            "shrinkIterations": 0, "mainShrinkRounds": main_rounds,
            "before": before, "after": before,
        }

    # 权重/形状在 s 上单调（缩放正负增益整体趋于 0），二分最大可行 s
    lo, hi = 0.0, 1.0
    best_bands = scale_extra(extra, 0.0)
    best_rep = guard_report(main, [], comp_gains, caps, strategy)
    if not best_rep["ok"]:
        # 理论上主 PEQ 已清零，flat 必过；兜底
        return {
            "mainGains": main, "extraBands": scale_extra(extra, 0.0), "shrinkFactor": 0.0,
            "shrinkIterations": 0, "mainShrinkRounds": main_rounds,
            "before": before, "after": best_rep,
        }
    iterations = 0
    for _ in range(40):
        mid = (lo + hi) / 2.0
        bands = scale_extra(extra, mid)
        rep = guard_report(main, bands, comp_gains, caps, strategy)
        iterations += 1
        if rep["ok"]:
            lo = mid
            best_bands, best_rep = bands, rep
        else:
            hi = mid
        if hi - lo < 1e-4:
            break
    return {
        "mainGains": main, "extraBands": best_bands, "shrinkFactor": lo,
        "shrinkIterations": iterations, "mainShrinkRounds": main_rounds,
        "before": before, "after": best_rep,
    }
