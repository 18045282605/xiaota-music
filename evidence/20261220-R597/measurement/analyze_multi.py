#!/usr/bin/env python
# -*- coding: utf-8 -*-
"""连续手机 WAV 多扫频解算：自动找全部双标记对，逐条调用 analyze_ess 并输出 A/B 差分。
用法: python analyze_multi.py <wav> [--names v0_current,v1_eqflat,...]
"""
import argparse, json, os, sys, tempfile
import numpy as np
from scipy.io import wavfile
from scipy import signal
from scipy.ndimage import uniform_filter1d

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
import analyze_ess

FS = 48000


def find_all_pairs(x, fs=FS, T=6.0):
    m = analyze_ess.make_marker()
    c = signal.fftconvolve(x, m[::-1], mode="valid")
    c /= (np.linalg.norm(m) + 1e-12)
    k = int(0.012 * fs) | 1
    env = uniform_filter1d(c ** 2, size=k, mode="constant")
    expected = (T + 1.0) * fs
    peaks, _ = signal.find_peaks(env, distance=int(0.4 * fs), height=0.02 * env.max())
    if len(peaks) < 2:
        raise RuntimeError("peaks不足: %d" % len(peaks))
    cand = []
    for i in range(len(peaks)):
        for j in range(i + 1, len(peaks)):
            a, b = int(peaks[i]), int(peaks[j])
            dist = b - a
            if abs(dist - expected) < 0.04 * expected:
                cand.append((env[a] + env[b], a, b))
    cand.sort(reverse=True)
    used = []
    chosen = []
    for score, a, b in cand:
        if any(abs(a - u) < 0.8 * fs or abs(b - u) < 0.8 * fs for u in used):
            continue
        used += [a, b]
        chosen.append((a, b, score))
    chosen.sort(key=lambda t: t[0])
    # 计算每对起始时间（相对该条首 marker 的 refined 位置）
    out = []
    for a, b, score in chosen:
        def refine(p):
            w = max(8, int(0.015 * fs))
            lo, hi = max(0, p - w), min(len(env), p + w)
            seg = env[lo:hi]
            return lo + float(np.sum(np.arange(len(seg)) * seg) / (np.sum(seg) + 1e-30))
        ra, rb = refine(a), refine(b)
        out.append({"a": a, "b": b, "ra": ra, "rb": rb, "score": float(score)})
    return out, env


def analyze_full(wav, names, max_pairs=0):
    fs, w = wavfile.read(wav)
    if w.ndim > 1:
        w = w[:, 0]
    if w.dtype.kind == "i":
        full = float(np.iinfo(w.dtype).max) + 1.0
        x = w.astype(np.float64) / full
    else:
        x = w.astype(np.float64)
    if fs != FS:
        raise RuntimeError("不是 48k: %d" % fs)
    pairs, env = find_all_pairs(x, fs)
    if max_pairs and len(pairs) > max_pairs:
        pairs = pairs[:max_pairs]
    print("WAV %s  dur=%.3fs  pairs=%d" % (os.path.basename(wav), len(x) / fs, len(pairs)), flush=True)
    for i, p in enumerate(pairs):
        print("  pair%d  t=%.3fs..%.3fs  sep=%.5fs  score=%.3f" % (i, p["ra"] / fs, p["rb"] / fs, (p["rb"] - p["ra"]) / fs, p["score"]), flush=True)
    if names and len(names) != len(pairs):
        print("警告: 名称数 %d != 扫频对数 %d" % (len(names), len(pairs)), flush=True)
    results = []
    tmpd = tempfile.mkdtemp(prefix="avtr_multi_")
    for i, p in enumerate(pairs):
        # 截取含两 marker 的一段写临时 WAV，交给既有 analyze_ess 做统一口径解算
        s = max(0, int(p["ra"] - 0.30 * fs))
        e = min(len(w), int(p["rb"] + 0.60 * fs))
        seg = w[s:e]
        tmp = os.path.join(tmpd, "seg%02d.wav" % i)
        wavfile.write(tmp, fs, seg)
        res = analyze_ess.analyze(tmp, T=6.0, f0=20.0, f1=20000.0, verbose=False)
        name = names[i] if names and i < len(names) else "run%02d" % i
        results.append({
            "name": name, "t_start_s": p["ra"] / fs, "sep_s": (p["rb"] - p["ra"]) / fs,
            "drift_ppm": res["drift_ppm"], "tau_ms": (res["ir_peak_s"] - 6.0) * 1000.0,
            "rms_sig": float(res["rms_sig"]), "rms_pre": float(res["rms_pre"]), "rms_tail": float(res["rms_tail"]),
            "cents": res["cents"], "db": res["db"],
        })
    return results


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("wav")
    ap.add_argument("--names", default="")
    ap.add_argument("--out", default="")
    ap.add_argument("--max-pairs", type=int, default=12)
    a = ap.parse_args()
    names = [s.strip() for s in a.names.split(",") if s.strip()] if a.names else []
    res = analyze_full(a.wav, names, max_pairs=a.max_pairs)
    for r in res:
        print("\n%-30s tau=%+.2fms drift=%+.1fppm rms=%.1fdBFS" % (r["name"], r["tau_ms"], r["drift_ppm"], r["rms_sig"]))
        row = []
        for c, d in zip(r["cents"], r["db"]):
            if 50 <= c <= 8000:
                row.append("%g:%+.1f" % (c, d))
        print("  rel:", " ".join(row))
    if len(res) >= 2:
        base = res[0]
        print("\n=== 相对 v0 的绝对频带变化 (dB = (rel_v+rms_v)-(rel_0+rms_0)) ===")
        for r in res[1:]:
            diffs = []
            for c, d0, d1 in zip(base["cents"], base["db"], r["db"]):
                if 50 <= c <= 8000:
                    diffs.append((c, (d1 + r["rms_sig"]) - (d0 + base["rms_sig"])))
            maxd = max(diffs, key=lambda t: abs(t[1]))
            print("%-30s drms=%+.2f dB  dtau=%+.2f ms  max|d|=%+.1f dB@%gHz" % (
                r["name"], r["rms_sig"] - base["rms_sig"], r["tau_ms"] - base["tau_ms"], maxd[1], maxd[0]))
            print("   ", " ".join("%g:%+.1f" % t for t in diffs))
    if a.out:
        json.dump({"wav": a.wav, "runs": res}, open(a.out, "w", encoding="utf-8"), ensure_ascii=False, indent=1)


if __name__ == "__main__":
    main()