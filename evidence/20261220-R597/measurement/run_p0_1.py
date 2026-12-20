#!/usr/bin/env python
# -*- coding: utf-8 -*-
"""P0 #1 12 通道→物理扬声器映射：先 ch0..ch11 各一段 ESS 扫频（录音解算），
随后 ch0..ch11 各一声短音（用户听音定位：1kHz，ch3=125Hz）。手机外层连续录一条 WAV。
输出：records/phone_p0_1/schedule.json、steps/*.txt
"""
import json, os, subprocess, sys, time
from datetime import datetime

HERE = os.path.dirname(os.path.abspath(__file__))
ADB = r"C:\AndroidDev\sdk\platform-tools\adb.exe"
SERIAL = "R3258H241597"
MEAS = "com.probe.meas/.MainActivity"
OUTDIR = os.path.join(HERE, "records", "phone_p0_1")
STEPS = os.path.join(OUTDIR, "steps")
LABELS = ["FL", "FR", "FC", "LFE", "BL", "BR", "SL", "SR", "TFL", "TFR", "TBL", "TBR"]


def adb(*args):
    cmd = [ADB, "-s", SERIAL] + list(args)
    return subprocess.run(cmd, capture_output=True, text=True, encoding="utf-8", errors="replace").stdout.strip()


def shell(cmd):
    return adb("shell", cmd)


def now_iso():
    return datetime.now().strftime("%Y-%m-%d %H:%M:%S.%f")[:-3]


def get_logs():
    return adb("logcat", "-d", "-v", "time", "-s", "AVTRMEAS:I")


def dump(idx, name, t0, t1, extra):
    logs = get_logs()
    p = os.path.join(STEPS, "%02d_%s.txt" % (idx, name))
    with open(p, "w", encoding="utf-8") as f:
        f.write("t0=%s t1=%s %s\n" % (t0, t1, extra))
        f.write(logs + "\n")
    has_done = "DONE" in logs
    print("  [%02d %s] %s -> %s  DONE=%s" % (idx, name, t0, t1, has_done), flush=True)


def main():
    os.makedirs(STEPS, exist_ok=True)
    adb("logcat", "-c")
    print("now:", now_iso(), flush=True)
    print("STREAM_MUSIC:", shell("dumpsys audio | grep -A 12 'STREAM_MUSIC:' | grep streamVolume"), flush=True)
    sched = []
    idx = 0
    # 1) 12 段扫频
    for ch in ([] if "--tones-only" in sys.argv else range(12)):
        t0 = now_iso()
        shell("am force-stop --user 12 com.probe.meas")
        time.sleep(0.25)
        shell("am start --user 12 -n %s --es mode sweep --ei ch %d --ei amp 24000 --ei T 6 --ei f0 20 --ei f1 20000" % (MEAS, ch))
        time.sleep(9.9)
        t1 = now_iso()
        dump(idx, "sweep_ch%02d" % ch, t0, t1, "ch=%d label=%s amp=24000 T=6" % (ch, LABELS[ch]))
        sched.append({"idx": idx, "kind": "sweep", "ch": ch, "label": LABELS[ch], "t0": t0, "t1": t1})
        idx += 1
        time.sleep(0.8)
    # 2) 12 声短音（听音定位）
    for ch in range(12):
        freq = 125.0 if ch == 3 else 1000.0
        dur = 1200 if ch == 3 else 1000
        t0 = now_iso()
        shell("am force-stop --user 12 com.probe.meas")
        time.sleep(0.25)
        shell("am start --user 12 -n %s --es mode tone --ei ch %d --ei amp 16000 --ei dur %d --ei freq %d" % (MEAS, ch, dur, (125 if ch == 3 else 1000)))
        time.sleep(dur / 1000.0 + 0.4 + 1.0)
        t1 = now_iso()
        dump(idx, "tone_ch%02d" % ch, t0, t1, "ch=%d label=%s freq=%g dur=%dms" % (ch, LABELS[ch], freq, dur))
        sched.append({"idx": idx, "kind": "tone", "ch": ch, "label": LABELS[ch], "freq": freq, "dur_ms": dur, "t0": t0, "t1": t1})
        idx += 1
        time.sleep(0.3)
    with open(os.path.join(OUTDIR, "schedule.json"), "w", encoding="utf-8") as f:
        json.dump({"labels": LABELS, "steps": sched}, f, ensure_ascii=False, indent=1)
    print("DONE", now_iso(), flush=True)


if __name__ == "__main__":
    main()