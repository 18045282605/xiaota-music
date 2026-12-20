#!/usr/bin/env python
"""ESS 扫频记录分析：双 1 kHz 触发对齐 + ppm 时钟漂移估计 + 逆滤波 + 频响/SNR。"""
import argparse, os, sys
import numpy as np
from scipy.io import wavfile
from scipy import signal

FS = 48000


def make_sweep(f0, f1, T, amp=1.0, fade=0.010, fs=FS):
    n = int(round(T * fs))
    t = np.arange(n) / fs
    L = T / np.log(f1 / f0)
    ph = 2 * np.pi * f0 * L * (np.exp(t / L) - 1.0)
    s = amp * np.sin(ph)
    nf = max(1, int(round(fade * fs)))
    g = np.ones(n)
    g[:nf] = np.arange(nf) / nf
    g[-nf:] = np.arange(nf)[::-1] / nf
    return s * g


def make_marker(dur=0.5, f0=200.0, f1=8000.0, amp=1.0, fade=0.012, fs=FS):
    """宽带扫频标记（200-8k，0.5s）：对 U7 Pro 的降噪/美声/AGC 比纯 1kHz 短音稳健。"""
    return make_sweep(f0, f1, dur, amp=amp, fade=fade, fs=fs)


def find_markers(x, fs=FS, T=6.0):
    m = make_marker()
    c = signal.fftconvolve(x, m[::-1], mode="valid")
    c /= (np.linalg.norm(m) + 1e-12)
    from scipy.ndimage import uniform_filter1d
    k = int(0.012 * fs) | 1
    env = uniform_filter1d(c ** 2, size=k, mode="constant")
    expected = (T + 1.0) * fs
    peaks, _ = signal.find_peaks(env, distance=int(0.4 * fs), height=0.06 * env.max())
    if len(peaks) < 2:
        peaks, _ = signal.find_peaks(env, distance=int(0.4 * fs), height=0.01 * env.max())
    order = peaks[np.argsort(env[peaks])[::-1]]
    top = order[:8]
    best = None
    for i in range(len(order)):
        for j in range(i + 1, len(order)):
            a, b = sorted((int(order[i]), int(order[j])))
            dist = b - a
            if abs(dist - expected) < 0.04 * expected:
                score = env[a] + env[b]
                if best is None or score > best[0]:
                    best = (score, a, b)
    if best is None:
        raise RuntimeError("未找到双触发标记；top peaks=%s env=%s" % (top[:6].tolist(), [float(env[p]) for p in top[:6]]))
    _, a, b = best
    def refine(p):
        w = max(8, int(0.015 * fs))
        lo, hi = max(0, p - w), min(len(env), p + w)
        seg = env[lo:hi]
        return lo + float(np.sum(np.arange(len(seg)) * seg) / (np.sum(seg) + 1e-30))
    ra, rb = refine(a), refine(b)
    return a, b, ra, rb, env, top[:6].tolist()


def analyze(path, T=6.0, f0=20.0, f1=20000.0, verbose=True):
    fs, wav = wavfile.read(path)
    if wav.dtype.kind == "i":
        full = float(np.iinfo(wav.dtype).max) + 1.0
        x = wav.astype(np.float64) / full
    elif wav.dtype.kind == "u":
        full = float(np.iinfo(wav.dtype).max) + 1.0
        x = (wav.astype(np.float64) - full / 2.0) / (full / 2.0)
    else:
        x = wav.astype(np.float64)
    if x.ndim > 1:
        x = x[:, 0]
    if fs != FS:
        raise RuntimeError("采样率不是 48k: %d" % fs)
    a, b, ra, rb, env, top = find_markers(x, fs, T)
    expected = (T + 1.0) * fs
    drift_ppm = ((rb - ra) / expected - 1.0) * 1e6
    delta = (rb - ra) / expected - 1.0  # recording clock scale relative to play clock
    scale = 1.0 + delta
    # 新时序：marker1 起始 0.50s，sweep 起始 1.25s（+0.75s），marker2 起始 7.50s，sweep 结束 7.25s（-0.25s）。
    # 相关峰索引 = 模板起始样本。
    s0 = ra + 0.750 * scale * fs
    s1 = rb - 0.250 * scale * fs
    i0, i1 = int(round(s0)), int(round(s1))
    y = x[i0:i1]
    # 重采样到标称 T*FS 样本（补偿时钟漂移）
    n_nom = int(round(T * fs))
    t_old = np.arange(len(y)) / fs
    t_new = np.arange(n_nom) / fs
    y_res = np.interp(t_new, t_old, y)
    ref = make_sweep(f0, f1, T, amp=1.0)
    ref = ref / np.max(np.abs(ref))
    raw_rms = 20 * np.log10(np.sqrt(np.mean(y_res ** 2)) + 1e-20)
    y_res = y_res / (np.max(np.abs(y_res)) + 1e-20)
    # Farina 逆滤波: g(t) = s(T-t) * exp(-t/L)
    L = T / np.log(f1 / f0)
    nref = len(ref)
    g = ref[::-1] * np.exp(-np.arange(nref) / fs / L)
    g = g / (np.sum(ref * ref[::-1] * np.exp(-np.arange(nref) / fs / L)) + 1e-30)
    nfft = 1 << int(np.ceil(np.log2(len(y_res) + len(g))))
    Y = np.fft.rfft(y_res, nfft)
    G = np.fft.rfft(g, nfft)
    ir = np.fft.irfft(Y * G, nfft)
    # 因果卷积 y*g 的主峰位于 T+τ（τ=声学/无线/DSP 总延迟），在 T±窗口内找峰
    lo_pk = int((T - 0.2) * fs)
    hi_pk = min(nfft, int((T + 0.8) * fs))
    pk = lo_pk + int(np.argmax(np.abs(ir[lo_pk:hi_pk])))
    tau = (pk / fs) - T
    # 以主峰为起点取 1.2s（前留 30ms 预振铃），首尾 10ms 余弦淡出；保留直达声+混响
    win_len = int(1.2 * fs)
    start = max(0, pk - int(0.03 * fs))
    seg = np.zeros(nfft)
    chunk = ir[start:start + win_len].copy()
    nfade = int(0.010 * fs)
    chunk[:nfade] *= 0.5 * (1 - np.cos(np.linspace(0, np.pi, nfade)))
    chunk[-nfade:] *= 0.5 * (1 + np.cos(np.linspace(0, np.pi, nfade)))
    seg[start:start + len(chunk)] = chunk
    H = np.fft.rfft(seg, nfft)
    freqs = np.fft.rfftfreq(nfft, 1.0 / fs)
    mag = np.abs(H)
    # 1/6 oct 平滑后再归一
    def smooth_log(freqs, mag, frac=1.0 / 6.0, npts=None):
        fc = np.geomspace(20, 20000, 240)
        out = np.zeros(len(fc))
        for i, c in enumerate(fc):
            lo, hi = c * 2 ** (-frac / 2), c * 2 ** (frac / 2)
            m = (freqs >= lo) & (freqs < hi)
            if np.any(m):
                out[i] = np.sqrt(np.mean(mag[m] ** 2))
            else:
                out[i] = np.nan
        return fc, out
    fc, sm = smooth_log(freqs, mag)
    refidx = (fc >= 700) & (fc <= 1400)
    ref_level = np.sqrt(np.mean(sm[refidx] ** 2))
    db = 20 * np.log10(sm / ref_level + 1e-20)
    # 1/3 oct 表
    centers = [20, 25, 31.5, 40, 50, 63, 80, 100, 125, 160, 200, 250, 315, 400, 500, 630, 800, 1000, 1250, 1600, 2000, 2500, 3150, 4000, 5000, 6300, 8000, 10000, 12500, 16000, 20000]
    rows = []
    for c in centers:
        lo, hi = c * 2 ** (-1 / 6), c * 2 ** (1 / 6)
        m = (fc >= lo) & (fc < hi)
        val = np.sqrt(np.nanmean(sm[m] ** 2)) if np.any(m) else np.nan
        rows.append((c, 20 * np.log10(val / ref_level + 1e-20)))
    # 噪声/底噪：记录开头（触发前）段 RMS & 尾部；以及 sweep 频带内信号 RMS
    pre = x[: max(1, int(0.5 * fs))]
    tail = x[-int(0.5 * fs):]
    rms_pre = 20 * np.log10(np.sqrt(np.mean(pre ** 2)) + 1e-20)
    rms_tail = 20 * np.log10(np.sqrt(np.mean(tail ** 2)) + 1e-20)
    rms_sig = raw_rms
    peak_ir = float(np.max(np.abs(ir[lo_pk:hi_pk])))
    if verbose:
        print("FILE", os.path.basename(path))
        print("markers raw idx %d %d refined %.1f %.1f  sep=%.5fs (expect %.3fs)  drift=%.1f ppm  scale=%.6f" % (a, b, ra, rb, (rb - ra) / fs, T + 1.0, drift_ppm, scale))
        print("top peaks:", top)
        print("sweep slice idx %d..%d len=%.3fs  rms_sig=%.1f dBFS  pre=%.1f tail=%.1f dBFS" % (i0, i1, len(y) / fs, rms_sig, rms_pre, rms_tail))
        print("IR peak at %.4fs (T+tau; tau=%.2f ms) abs=%.4g" % (pk / fs, tau * 1000, peak_ir))
        print("1/3-oct magnitude (dB rel 0.7-1.4k):")
        for c, v in rows:
            bar = "#" * int(max(0, min(40, (v + 45) / 1.5))) if np.isfinite(v) else ""
            print("  %7.1f Hz  %6.1f dB  %s" % (c, v, bar))
    out = {"path": path, "drift_ppm": drift_ppm, "scale": scale, "markers": (float(ra), float(rb)), "cents": [r[0] for r in rows], "db": [float(r[1]) for r in rows], "rms_sig": rms_sig, "rms_pre": rms_pre, "rms_tail": rms_tail, "ir_peak_s": pk / fs, "fc": fc, "sm_db": db}
    return out


if __name__ == "__main__":
    ap = argparse.ArgumentParser()
    ap.add_argument("wav")
    ap.add_argument("--T", type=float, default=6.0)
    a = ap.parse_args()
    analyze(a.wav, T=a.T)