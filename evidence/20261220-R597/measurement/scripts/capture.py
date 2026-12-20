#!/usr/bin/env python
"""阿维塔06 座舱声学测量：笔记本 USB 麦录音 + ADB 触发车机 AvtrMeasure 播放。

用法：
  python capture.py --mode sweep --ch 0 --secs 14 --out records/ch0_sweep.wav
  python capture.py --mode tone --ch 0 --freq 1000 --dur 3000 --secs 10 --out records/tone_ch0.wav
  python capture.py --mode silence --dur 5000 --secs 10 --out records/ambient.wav
记录为 48 kHz / 双声道 float32 WAV（U7 Pro 两路同源）。
"""
import argparse, os, subprocess, sys, time
import numpy as np
import sounddevice as sd
from scipy.io import wavfile

ADB = r"C:\AndroidDev\sdk\platform-tools\adb.exe"
PKG = "com.probe.meas"
ACT = "com.probe.meas/.MainActivity"
MIC_DEV = 9
FS = 48000


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--mode", default="sweep", choices=["tone", "sweep", "silence"])
    ap.add_argument("--ch", type=int, default=0)
    ap.add_argument("--amp", type=int, default=24000)
    ap.add_argument("--freq", type=int, default=1000)
    ap.add_argument("--dur", type=int, default=3000)
    ap.add_argument("--T", type=int, default=6)
    ap.add_argument("--f0", type=int, default=20)
    ap.add_argument("--f1", type=int, default=20000)
    ap.add_argument("--secs", type=float, default=14.0)
    ap.add_argument("--delay", type=float, default=1.5)
    ap.add_argument("--out", required=True)
    args = ap.parse_args()
    out = os.path.abspath(args.out)
    os.makedirs(os.path.dirname(out), exist_ok=True)
    subprocess.run([ADB, "logcat", "-c"], capture_output=True)
    n = int(args.secs * FS)
    buf = np.zeros((n, 2), dtype=np.float32)
    st = sd.InputStream(device=MIC_DEV, channels=2, samplerate=FS, dtype="float32", blocksize=1024)
    st.start()
    pos = 0
    t0 = time.time()
    launched = False
    while pos < n:
        chunk, _ = st.read(min(2048, n - pos))
        buf[pos:pos + len(chunk)] = chunk
        pos += len(chunk)
        if not launched and (time.time() - t0) >= args.delay:
            subprocess.run([ADB, "shell", "am", "force-stop", "--user", "12", PKG])
            cmd = [ADB, "shell", "am", "start", "--user", "12", "-n", ACT,
                   "--es", "mode", args.mode, "--ei", "ch", str(args.ch), "--ei", "amp", str(args.amp)]
            if args.mode == "tone":
                cmd += ["--ei", "freq", str(args.freq), "--ei", "dur", str(args.dur)]
            elif args.mode == "sweep":
                cmd += ["--ei", "T", str(args.T), "--ei", "f0", str(args.f0), "--ei", "f1", str(args.f1)]
            elif args.mode == "silence":
                cmd += ["--ei", "dur", str(args.dur)]
            r = subprocess.run(cmd, capture_output=True, text=True)
            print("launch t=%.2f: %s %s" % (time.time() - t0, r.stdout.strip(), r.stderr.strip()), flush=True)
            launched = True
    st.stop(); st.close()
    wavfile.write(out, FS, buf)
    time.sleep(0.7)
    lg = subprocess.run([ADB, "logcat", "-d", "-s", "AVTRMEAS:I"], capture_output=True, text=True).stdout
    open(os.path.splitext(out)[0] + "_logcat.txt", "w", encoding="utf-8").write(lg)
    pk = 20 * np.log10(np.max(np.abs(buf)) + 1e-12)
    rms = 20 * np.log10(np.sqrt(np.mean(buf.astype(np.float64) ** 2)) + 1e-12)
    print("saved %s  %.1fs  peak %.1f dBFS  rms %.1f dBFS" % (out, len(buf) / FS, pk, rms))
    for line in lg.splitlines():
        if "MEAS" in line:
            print("  " + line)


if __name__ == "__main__":
    main()