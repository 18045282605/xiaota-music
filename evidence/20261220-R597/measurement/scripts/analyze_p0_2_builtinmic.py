import os, json, sys, hashlib
import numpy as np
from scipy.io import wavfile
sys.path.insert(0, r"<AVTR_MEASURE_DIR>")
import analyze_ess as A
d = r"<AVTR_MEASURE_DIR>\records\run_20261220\p0_2_builtinmic_1300"
names = ["p02_orig","p02_old3","p02_basic3","p02_s1_orig","p02_s1_old3","p02_basic3_s1"]
res = {}
for n in names:
    pcm = os.path.join(d, n + ".pcm")
    raw = np.fromfile(pcm, dtype="<i2")
    wav = os.path.join(d, n + ".wav")
    wavfile.write(wav, 48000, raw)
    res[n] = A.analyze(wav, verbose=False)
def diff(a,b):
    return [round(y-x,2) for x,y in zip(res[a]["db"], res[b]["db"])]
pairs = {
 "s2_old3_vs_s2_orig": ("p02_orig","p02_old3"),
 "s2_basic3_vs_s2_old3": ("p02_old3","p02_basic3"),
 "s1_orig_vs_s2_orig": ("p02_orig","p02_s1_orig"),
 "s1_old3_vs_s1_orig": ("p02_s1_orig","p02_s1_old3"),
 "s1_basic3_vs_s1_orig": ("p02_s1_orig","p02_basic3_s1"),
 "s1_basic3_vs_s1_old3": ("p02_s1_old3","p02_basic3_s1"),
}
cents = res[names[0]]["cents"]
mask = [(c>=20 and c<=8000) for c in cents]
out = {"note": "2026-12-20 13:00-13:06 built-in car mic ESS A/B; 20-8k reliable; >8k unreliable (high-band artifacts visible in one run)", "runs": {}, "diffs": {}}
for n in names:
    r = res[n]
    out["runs"][n] = {"rms_sig_dbfs": round(r["rms_sig"],2), "rms_pre_dbfs": round(r["rms_pre"],2), "rms_tail_dbfs": round(r["rms_tail"],2), "drift_ppm": round(r["drift_ppm"],2), "tau_ms": round((r["ir_peak_s"]-6.0)*1000,2), "cents": r["cents"], "db": [round(v,2) for v in r["db"]]}
for k,(a,b) in pairs.items():
    arr = diff(a,b)
    sub = [v for v,m in zip(arr,mask) if m]
    out["diffs"][k] = {"cents": cents, "db": arr, "mean_20_8k": round(float(np.mean(sub)),2), "maxabs_20_8k": round(float(np.max(np.abs(sub))),2)}
    print(k, "mean20-8k=%+.2f maxabs=%.2f" % (np.mean(sub), np.max(np.abs(sub))))
for c in [20,25,31.5,40,50,63,80,100,125,160,200,250,315,400,500,630,800,1000,2000,4000,8000,10000,16000,20000]:
    i = cents.index(c)
    print("%7.1f  s1_old-orig %+5.2f  s1_basic-orig %+5.2f  s1_basic-old %+5.2f  s2_old-orig %+5.2f  s2_basic-old %+5.2f" % (
        c, out["diffs"]["s1_old3_vs_s1_orig"]["db"][i], out["diffs"]["s1_basic3_vs_s1_orig"]["db"][i], out["diffs"]["s1_basic3_vs_s1_old3"]["db"][i], out["diffs"]["s2_old3_vs_s2_orig"]["db"][i], out["diffs"]["s2_basic3_vs_s2_old3"]["db"][i]))
json.dump(out, open(os.path.join(d,"p0_2_builtinmic_analysis.json"),"w"), indent=2, ensure_ascii=False)
for f in sorted(os.listdir(d)):
    p=os.path.join(d,f)
    if os.path.isfile(p) and (f.endswith(('.pcm','.wav','.json','.txt'))):
        h=hashlib.sha256(open(p,'rb').read()).hexdigest()
        print("SHA", f, os.path.getsize(p), h)
