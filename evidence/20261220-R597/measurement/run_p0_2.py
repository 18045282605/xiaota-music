#!/usr/bin/env python
# -*- coding: utf-8 -*-
"""P0 #2 原厂染色叠加验证（AudioControlManagerBasic 路径）：ch0 单通道扫频，在 5 个原厂状态下顺序播放。
手机端只需在外层连续录一条 WAV，本脚本只负责车机播放和 SDK 状态切换。
前置：车机需已安装含 eqflatbasic / seteqbasic 的新版 audiosdk.apk。
输出到带时间戳的新目录，避免覆盖 12-19 的旧证据：records/phone_p0_2_basic_<YYYYMMDD_HHMMSS>/
"""
import argparse, json, os, re, subprocess, sys, time
from datetime import datetime

HERE = os.path.dirname(os.path.abspath(__file__))
ADB = r"C:\AndroidDev\sdk\platform-tools\adb.exe"
SERIAL = "R3258H241597"
MEAS = "com.probe.meas/.MainActivity"
SDK = "com.probe.audiosdk/.MainActivity"
AMP = 24000
T = 6
EQ_KEYS = ["bass0", "superbass", "bass", "bassmid", "mid", "midtre", "treble", "supertreble", "treble0"]


def adb(*args, check=False):
    cmd = [ADB, "-s", SERIAL] + list(args)
    r = subprocess.run(cmd, capture_output=True, text=True, encoding="utf-8", errors="replace")
    if check and r.returncode != 0:
        raise RuntimeError("adb failed: %s\n%s\n%s" % (cmd, r.stdout, r.stderr))
    return r


def shell(cmd):
    return adb("shell", cmd).stdout.strip()


def now_iso():
    return datetime.now().strftime("%Y-%m-%d %H:%M:%S.%f")[:-3]


def get_logs():
    r = adb("logcat", "-d", "-v", "time", "-s", "AUDIOSDK:I", "AVTRMEAS:I")
    return r.stdout


def ctl(op, **extras):
    args = ["am", "start", "--user", "12", "-n", SDK, "--es", "op", op]
    for k, v in extras.items():
        if k == "val":
            args += ["--ei", "val", str(v)]
        else:
            args += ["--es", k, str(v)]
    shell(" ".join(args))
    time.sleep(1.4)
    logs = get_logs()
    snaps = [l for l in logs.splitlines() if "SNAP[" in l]
    print("  [ctl %s] %s" % (op, snaps[-3:] if snaps else "no snap"), flush=True)
    return logs


def read_snapshot():
    """触发 snapshot 并从 logcat 解析当前原厂状态；返回 dict。"""
    logs = ctl("snapshot")
    eq = {}
    state = {}
    for line in logs.splitlines():
        m = re.search(r"eqPara=Equalizer\{([^}]*)\}", line)
        if m:
            for kv in m.group(1).split(";"):
                if "=" in kv:
                    k, v = kv.strip().split("=", 1)
                    try:
                        eq[k.strip()] = int(v.strip())
                    except ValueError:
                        pass
        for key in ("surround", "loudness", "volAdaptive", "headrest", "spatialEffect", "soundSim"):
            mm = re.search(r"\b%s=(-?\d+)" % key, line)
            if mm:
                state[key] = int(mm.group(1))
    vals = [eq.get(k) for k in EQ_KEYS]
    if any(v is None for v in vals):
        raise RuntimeError("快照解析失败：eqPara 缺键，得到 %r" % (eq,))
    state["eq_vals"] = vals
    state["eq_raw"] = eq
    return state


def play_sweep(name):
    t0 = now_iso()
    shell("am force-stop --user 12 com.probe.meas")
    time.sleep(0.25)
    shell("am start --user 12 -n %s --es mode sweep --ei ch 0 --ei amp %d --ei T %d --ei f0 20 --ei f1 20000" % (MEAS, AMP, T))
    time.sleep(9.9)
    t1 = now_iso()
    print("  [play %s] %s -> %s" % (name, t0, t1), flush=True)
    return {"variant": name, "start": t0, "end": t1}


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--outdir", default=None)
    args = ap.parse_args()
    stamp = datetime.now().strftime("%Y%m%d_%H%M%S")
    outdir = args.outdir or os.path.join(HERE, "records", "phone_p0_2_basic_" + stamp)
    os.makedirs(outdir, exist_ok=True)
    adb("logcat", "-c")
    print("now:", now_iso(), flush=True)
    vol = shell("dumpsys audio | grep -A 12 'STREAM_MUSIC:' | grep streamVolume")
    print("STREAM_MUSIC:", vol, flush=True)
    pre = read_snapshot()
    pre_vals = pre["eq_vals"]
    pre_surround = pre.get("surround", 2)
    pre_loudness = pre.get("loudness", 1)
    print("  [pre] eq=%s surround=%s loudness=%s" % (pre_vals, pre_surround, pre_loudness), flush=True)
    sched = []
    # V0: 当前原厂状态
    sched.append(play_sweep("v0_current"))
    # V1: 仅 EQ 置平（CUSTOMIZE 9 段全 0，走 AudioControlManagerBasic）
    logs = ctl("eqflatbasic")
    basic_ok = "EQ_BASIC_WRITE" in logs
    if not basic_ok:
        print("ERROR: 车机当前 audiosdk 不支持 eqflatbasic（未装新版 APK）；已停止，未改变原厂状态。", flush=True)
        # 安全兜底：用旧路径尽力恢复
        ctl("seteq", vals=",".join(str(v) for v in pre_vals))
        with open(os.path.join(outdir, "sequence_logcat.txt"), "w", encoding="utf-8") as f:
            f.write(get_logs())
        sys.exit(2)
    sched.append(play_sweep("v1_eqflat_basic"))
    # V2: 保持 EQ 置平，surround 2 -> 1
    ctl("surround", val=1)
    sched.append(play_sweep("v2_eqflat_basic_surround1"))
    # V3: 恢复 surround，loudness 1 -> 0
    ctl("surround", val=pre_surround)
    ctl("loudness", val=0)
    sched.append(play_sweep("v3_eqflat_basic_surround%d_loud0" % pre_surround))
    # 恢复 EQ 当前值 + loudness，确认回到基线
    ctl("seteqbasic", vals=",".join(str(v) for v in pre_vals))
    ctl("loudness", val=pre_loudness)
    post_state = read_snapshot()
    print("  [post] eq=%s surround=%s loudness=%s" % (post_state["eq_vals"], post_state.get("surround"), post_state.get("loudness")), flush=True)
    sched.append(play_sweep("v4_restored"))
    time.sleep(0.8)
    post = get_logs()
    with open(os.path.join(outdir, "sequence_logcat.txt"), "w", encoding="utf-8") as f:
        f.write(post)
    with open(os.path.join(outdir, "schedule.json"), "w", encoding="utf-8") as f:
        json.dump({"pre_vals": pre_vals, "pre_surround": pre_surround, "pre_loudness": pre_loudness,
                   "pre_snapshot": pre, "post_snapshot": post_state, "variants": sched}, f, ensure_ascii=False, indent=1)
    print("OUTDIR:", outdir, flush=True)
    print("DONE", now_iso(), flush=True)


if __name__ == "__main__":
    main()