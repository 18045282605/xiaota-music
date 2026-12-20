import os, json, sys, hashlib
import numpy as np
from scipy.io import wavfile
sys.path.insert(0, r"<AVTR_MEASURE_DIR>")
import analyze_ess as A

d = r"<AVTR_MEASURE_DIR>\records\run_20261220\p0_2b_5modes_builtinmic_1320"
modes = [1, 2, 3, 5, 7]
names = ["s%d_flat" % s for s in modes] + ["s%d_eq3" % s for s in modes] + ["s%d_old3" % s for s in [3,5,7]]
res = {}
for n in names:
    pcm = os.path.join(d, n + ".pcm")
    raw = np.fromfile(pcm, dtype="<i2")
    wav = os.path.join(d, n + ".wav")
    wavfile.write(wav, 48000, raw)
    res[n] = A.analyze(wav, verbose=False)

cents = res[names[0]]["cents"]
mask = [(c >= 20 and c <= 8000) for c in cents]
out = {"note": "2026-12-20 P0#2b built-in car mic, ESS sweep ch0, flat EQ vs bass0=3 via AudioControlManagerBasic, surround=1/2/3/5/7; 20-8k reliable; >8k unreliable", "runs": {}, "diffs": {}}
for n in names:
    r = res[n]
    out["runs"][n] = {"rms_sig_dbfs": round(r["rms_sig"], 2), "rms_pre_dbfs": round(r["rms_pre"], 2), "rms_tail_dbfs": round(r["rms_tail"], 2), "drift_ppm": round(r["drift_ppm"], 2), "tau_ms": round((r["ir_peak_s"] - 6.0) * 1000, 2), "cents": r["cents"], "db": [round(v, 2) for v in r["db"]]}

def diff(a, b):
    return [round(y - x, 2) for x, y in zip(res[a]["db"], res[b]["db"])]

pairs = {}
for s in modes:
    pairs["s%d_flat_vs_s2_flat" % s] = ("s2_flat", "s%d_flat" % s)
for s in modes:
    pairs["s%d_eq3_vs_s%d_flat" % (s, s)] = ("s%d_flat" % s, "s%d_eq3" % s)
for s in [3,5,7]:
    pairs["s%d_old3_vs_s%d_flat" % (s, s)] = ("s%d_flat" % s, "s%d_old3" % s)
for k, (a, b) in pairs.items():
    arr = diff(a, b)
    sub = [v for v, m in zip(arr, mask) if m]
    out["diffs"][k] = {"cents": cents, "db": arr, "mean_20_8k": round(float(np.mean(sub)), 2), "maxabs_20_8k": round(float(np.max(np.abs(sub))), 2)}
    print("%-22s mean20-8k=%+.2f maxabs=%.2f" % (k, np.mean(sub), np.max(np.abs(sub))))

freqs = [20, 25, 31.5, 40, 50, 63, 80, 100, 125, 160, 200, 250, 315, 400, 500, 630, 800, 1000, 2000, 4000, 8000]
print("\nSurround fingerprint vs s2_flat:")
for c in freqs:
    i = cents.index(c)
    print("%7.1f  s1 %+5.2f  s3 %+5.2f  s5 %+5.2f  s7 %+5.2f" % (c, out["diffs"]["s1_flat_vs_s2_flat"]["db"][i], out["diffs"]["s3_flat_vs_s2_flat"]["db"][i], out["diffs"]["s5_flat_vs_s2_flat"]["db"][i], out["diffs"]["s7_flat_vs_s2_flat"]["db"][i]))
print("\nEQ bass0=+3 response within each mode:")
for c in [20, 31.5, 40, 63, 100, 160, 250, 400, 500, 800, 1000, 4000, 8000]:
    i = cents.index(c)
    print("%7.1f  s1 %+5.2f  s2 %+5.2f  s3 %+5.2f  s5 %+5.2f  s7 %+5.2f" % (c, out["diffs"]["s1_eq3_vs_s1_flat"]["db"][i], out["diffs"]["s2_eq3_vs_s2_flat"]["db"][i], out["diffs"]["s3_eq3_vs_s3_flat"]["db"][i], out["diffs"]["s5_eq3_vs_s5_flat"]["db"][i], out["diffs"]["s7_eq3_vs_s7_flat"]["db"][i]))

jf = os.path.join(d, "p0_2b_5modes_analysis.json")
json.dump(out, open(jf, "w"), indent=2, ensure_ascii=False)
for f in sorted(os.listdir(d)):
    p = os.path.join(d, f)
    if os.path.isfile(p) and f.endswith((".pcm", ".wav", ".json", ".txt")):
        h = hashlib.sha256(open(p, "rb").read()).hexdigest()
        print("SHA", f, os.path.getsize(p), h)
