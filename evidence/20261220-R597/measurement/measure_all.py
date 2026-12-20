#!/usr/bin/env python
"""12 声道全量 ESS 扫频测量：USB 麦录音 + ADB 触发 com.probe.meas，带并发冲突检测与逐声道分析。"""
import argparse, json, os, subprocess, sys, threading, time
import numpy as np
import sounddevice as sd
from scipy.io import wavfile

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
import analyze_ess

ADB = r"C:\AndroidDev\sdk\platform-tools\adb.exe"
PKG = "com.probe.meas"
ACT = "com.probe.meas/.MainActivity"
FS = 48000


def find_mic():
    devs = sd.query_devices()
    cands = []
    for i, d in enumerate(devs):
        if d["max_input_channels"] <= 0:
            continue
        name = d["name"]
        if ("U7Pro" in name or "PureMic" in name or "Loostone" in name):
            try:
                ha = sd.query_hostapis(d["hostapi"])["name"]
            except Exception:
                ha = ""
            cands.append((0 if "WASAPI" in ha else 1, i, name, ha, d["default_samplerate"]))
    if not cands:
        raise RuntimeError("找不到 U7Pro/PureMic 输入设备；设备表：" + str([(i, d["name"]) for i, d in enumerate(devs) if d["max_input_channels"] > 0]))
    cands.sort()
    return cands[0][1], cands[0][2], cands[0][3]


class LogWatcher:
    """录音期间实时抓 SDKPROBE / AVTRMEAS 日志，用于发现另一对话的 probe 抢音频。"""
    def __init__(self):
        self.lines = []
        self.proc = None
        self._lock = threading.Lock()

    def start(self):
        subprocess.run([ADB, "logcat", "-c"], capture_output=True)
        self.proc = subprocess.Popen([ADB, "logcat", "-v", "time", "-s", "SDKPROBE:I", "AVTRMEAS:I"],
                                     stdout=subprocess.PIPE, stderr=subprocess.STDOUT, text=True,
                                     encoding="utf-8", errors="replace", bufsize=1)
        threading.Thread(target=self._reader, daemon=True).start()

    def _reader(self):
        for line in self.proc.stdout:
            with self._lock:
                self.lines.append(line.rstrip("\n"))

    def stop(self):
        if self.proc:
            try:
                self.proc.terminate()
                self.proc.wait(timeout=2)
            except Exception:
                try: self.proc.kill()
                except Exception: pass
        time.sleep(0.25)
        with self._lock:
            return list(self.lines)


def record_sweep(out, ch, amp, T, secs, delay, mic_dev, f0=20, f1=20000):
    os.makedirs(os.path.dirname(out), exist_ok=True)
    lw = LogWatcher()
    lw.start()
    n = int(round(secs * FS))
    buf = np.zeros((n, 2), dtype=np.float32)
    st = sd.InputStream(device=mic_dev, channels=2, samplerate=FS, dtype="float32", blocksize=1024)
    st.start()
    pos = 0
    t0 = time.time()
    launched = False
    launch_t = None
    while pos < n:
        chunk, _ = st.read(min(2048, n - pos))
        got = len(chunk)
        buf[pos:pos + got] = chunk
        pos += got
        if not launched and (time.time() - t0) >= delay:
            subprocess.run([ADB, "shell", "am", "force-stop", "--user", "12", PKG], capture_output=True)
            cmd = [ADB, "shell", "am", "start", "--user", "12", "-n", ACT,
                   "--es", "mode", "sweep", "--ei", "ch", str(ch), "--ei", "amp", str(amp),
                   "--ei", "T", str(int(T)), "--ei", "f0", str(int(f0)), "--ei", "f1", str(int(f1))]
            r = subprocess.run(cmd, capture_output=True, text=True)
            launch_t = time.time() - t0
            print("  ch%02d launch t=%.2fs %s" % (ch, launch_t, (r.stdout or r.stderr).strip()[:80]), flush=True)
            launched = True
    st.stop(); st.close()
    wavfile.write(out, FS, buf)
    time.sleep(0.5)
    lines = lw.stop()
    open(os.path.splitext(out)[0] + "_logcat.txt", "w", encoding="utf-8").write("\n".join(lines) + "\n")
    return buf, lines, launch_t


def record_quiet(out, secs, mic_dev):
    os.makedirs(os.path.dirname(out), exist_ok=True)
    n = int(round(secs * FS))
    buf = np.zeros((n, 2), dtype=np.float32)
    st = sd.InputStream(device=mic_dev, channels=2, samplerate=FS, dtype="float32", blocksize=1024)
    st.start()
    pos = 0
    while pos < n:
        chunk, _ = st.read(min(2048, n - pos))
        buf[pos:pos + len(chunk)] = chunk
        pos += len(chunk)
    st.stop(); st.close()
    wavfile.write(out, FS, buf)
    return buf


def check_logs(lines, ch):
    """返回 (ok, collide, notes)。"""
    join = "\n".join(lines)
    our = [l for l in lines if "AVTRMEAS" in l or "MEAS]" in l]
    other = [l for l in lines if "SDKPROBE" in l or "[P2" in l or "P20" in l or "P19" in l]
    notes = []
    collide = len(other) > 0
    if collide:
        notes.append("检测到另一对话 probe 日志 %d 行，例如：%s" % (len(other), other[-1][:160]))
    has_play = any("MEAS] PLAY" in l for l in our)
    has_written = any("MEAS] WRITTEN" in l for l in our)
    has_begin = any("MEAS] BEGIN" in l and ("ch=%d " % ch) in l for l in our)
    if not has_begin: notes.append("日志缺 BEGIN ch=%d" % ch)
    if not has_play: notes.append("日志缺 PLAY")
    if not has_written: notes.append("日志缺 WRITTEN")
    ok = has_begin and has_play and has_written and not collide
    for l in our:
        if "MEAS] DONE" in l or "underrun" in l.lower():
            notes.append(l.split("AVTRMEAS:")[-1].strip()[:140])
    return ok, collide, notes


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--outdir", default=os.path.join(HERE, "records", "ch12_center_ear"))
    ap.add_argument("--channels", default="0-11")
    ap.add_argument("--amp", type=int, default=24000)
    ap.add_argument("--T", type=float, default=6.0)
    ap.add_argument("--secs", type=float, default=14.0)
    ap.add_argument("--delay", type=float, default=1.5)
    ap.add_argument("--retries", type=int, default=3)
    ap.add_argument("--ambient", action="store_true")
    args = ap.parse_args()

    if "-" in args.channels:
        a, b = args.channels.split("-"); chs = list(range(int(a), int(b) + 1))
    else:
        chs = [int(x) for x in args.channels.split(",") if x.strip() != ""]
    mic_dev, mic_name, mic_ha = find_mic()
    print("MIC dev=%d  %s  [%s]" % (mic_dev, mic_name, mic_ha), flush=True)
    os.makedirs(args.outdir, exist_ok=True)

    if args.ambient:
        amb_path = os.path.join(args.outdir, "ambient_quiet.wav")
        amb = record_quiet(amb_path, 8.0, mic_dev)
        pk = 20 * np.log10(np.max(np.abs(amb)) + 1e-12)
        rms = 20 * np.log10(np.sqrt(np.mean(amb.astype(np.float64) ** 2)) + 1e-12)
        print("ambient saved %s  peak %.1f dBFS rms %.1f dBFS" % (amb_path, pk, rms), flush=True)

    summary_path = os.path.join(args.outdir, "results.json")
    summary = {}
    if os.path.exists(summary_path):
        try: summary = json.load(open(summary_path, encoding="utf-8"))
        except Exception: summary = {}

    for ch in chs:
        done = False
        for attempt in range(1, args.retries + 1):
            base = os.path.join(args.outdir, "ch%02d_run%d" % (ch, attempt))
            wavp = base + ".wav"
            print("\n=== ch%02d attempt %d ===" % (ch, attempt), flush=True)
            buf, lines, _ = record_sweep(wavp, ch, args.amp, args.T, args.secs, args.delay, mic_dev)
            pk = 20 * np.log10(np.max(np.abs(buf)) + 1e-12)
            rms = 20 * np.log10(np.sqrt(np.mean(buf.astype(np.float64) ** 2)) + 1e-12)
            print("  saved %s  peak %.1f dBFS rms %.1f dBFS" % (os.path.basename(wavp), pk, rms), flush=True)
            ok_log, collide, notes = check_logs(lines, ch)
            for n in notes: print("  LOG:", n, flush=True)
            try:
                res = analyze_ess.analyze(wavp, T=args.T, f0=20.0, f1=20000.0, verbose=False)
            except Exception as e:
                print("  ANALYZE FAIL: %s" % e)
                if collide:
                    time.sleep(2.0)
                continue
            # sanity checks
            sane = abs(res["drift_ppm"]) < 5000 and res["rms_sig"] > -80
            print("  markers=%.2f,%.2f sep=%.4fs drift=%+.1f ppm  tau=%.2f ms  rms_sig=%.1f pre=%.1f tail=%.1f  ok_log=%s collide=%s sane=%s" % (
                res["markers"][0], res["markers"][1], (res["markers"][1] - res["markers"][0]) / FS,
                res["drift_ppm"], (res["ir_peak_s"] - args.T) * 1000, res["rms_sig"], res["rms_pre"], res["rms_tail"],
                ok_log, collide, sane), flush=True)
            if ok_log and not collide and sane:
                summary[str(ch)] = {
                    "ch": ch, "attempt": attempt, "wav": os.path.basename(wavp),
                    "drift_ppm": float(res["drift_ppm"]), "tau_ms": float((res["ir_peak_s"] - args.T) * 1000.0),
                    "markers": [float(v) for v in res["markers"]], "cents": [float(c) for c in res["cents"]],
                    "db": [float(d) for d in res["db"]], "rms_sig": float(res["rms_sig"]),
                    "rms_pre": float(res["rms_pre"]), "rms_tail": float(res["rms_tail"]),
                    "ir_peak_s": float(res["ir_peak_s"]),
                }
                json.dump(summary, open(summary_path, "w", encoding="utf-8"), ensure_ascii=False, indent=1)
                done = True
                break
            else:
                print("  -> 本次作废，重试", flush=True)
                if collide:
                    time.sleep(3.0)
        if not done:
            print("  !!! ch%02d 未能取得干净结果" % ch, flush=True)
            summary[str(ch)] = {"ch": ch, "failed": True}
            json.dump(summary, open(summary_path, "w", encoding="utf-8"), ensure_ascii=False, indent=1)
    print("\nDONE batch channels=%s" % chs, flush=True)


if __name__ == "__main__":
    main()