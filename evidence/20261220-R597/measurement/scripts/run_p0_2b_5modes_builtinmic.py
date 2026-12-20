import os, sys, time, subprocess, hashlib, json

ADB = r"C:\AndroidDev\sdk\platform-tools\adb.exe"
DEV = "R3258H241597"
BASE = r"<AVTR_MEASURE_DIR>"
OUT = os.path.join(BASE, "records", "run_20261220", "p0_2b_5modes_builtinmic_1320")
os.makedirs(OUT, exist_ok=True)

def adb_shell(*args, timeout=30):
    r = subprocess.run([ADB, "-s", DEV, "shell"] + list(args), capture_output=True, text=True, timeout=timeout, encoding="utf-8", errors="replace")
    return r.stdout.strip()

def force_stop(pkg):
    adb_shell("am", "force-stop", "--user", "12", pkg)

def audiosdk(op, extras=None):
    force_stop("com.probe.audiosdk")
    args = ["am", "start", "--user", "12", "-n", "com.probe.audiosdk/.MainActivity", "--es", "op", op]
    if extras:
        args += extras
    out = adb_shell(*args)
    time.sleep(1.1)
    return out

def rec(name):
    force_stop("com.probe.micrec")
    force_stop("com.probe.meas")
    pcm_remote = name + ".pcm"
    out1 = adb_shell("am", "start", "--user", "12", "-n", "com.probe.micrec/.MainActivity", "--es", "secs", "13", "--es", "name", pcm_remote)
    time.sleep(1.2)
    out2 = adb_shell("am", "start", "--user", "12", "-n", "com.probe.meas/.MainActivity", "--es", "mode", "sweep", "--ei", "ch", "0", "--ei", "amp", "24000", "--ei", "T", "6", "--ei", "f0", "20", "--ei", "f1", "20000")
    time.sleep(14.8)
    local = os.path.join(OUT, pcm_remote)
    raw = b""
    for attempt in range(4):
        r = subprocess.run([ADB, "-s", DEV, "exec-out", "content", "read", "--uri", "content://com.probe.micrec.files/" + pcm_remote, "--user", "12"], capture_output=True, timeout=40)
        raw = r.stdout
        if len(raw) >= 48000 * 2 * 5:
            break
        time.sleep(1.5)
    with open(local, "wb") as f:
        f.write(raw)
    print("REC", name, len(raw), "bytes", flush=True)
    return len(raw)

def main():
    print("START", time.strftime("%H:%M:%S"), flush=True)
    # snapshot before
    print("SNAP_BEFORE", audiosdk("snapshot"), flush=True)
    log = []
    log.append("=== " + time.strftime("%Y-%m-%d %H:%M:%S") + " P0#2b built-in mic 5 surround modes ===\n")
    # ensure EQ flat via basic
    audiosdk("eqflatbasic")
    modes = [1, 2, 3, 5, 7]
    for s in modes:
        audiosdk("surround", ["--ei", "val", str(s)])
        log.append("SET surround=%d\n" % s)
        rec("s%d_flat" % s)
    # EQ bass0=3 per mode, restore flat each time
    for s in modes:
        audiosdk("surround", ["--ei", "val", str(s)])
        audiosdk("seteqbasic", ["--es", "vals", "3,0,0,0,0,0,0,0,0"])
        log.append("SET surround=%d eq=bass0+3\n" % s)
        rec("s%d_eq3" % s)
        audiosdk("eqflatbasic")
    # restore factory snapshot: EQ original via basic, surround=2
    audiosdk("seteqbasic", ["--es", "vals", "1,-1,-1,1,1,1,0,0,0"])
    audiosdk("surround", ["--ei", "val", "2"])
    print("RESTORED", flush=True)
    print("SNAP_AFTER", audiosdk("snapshot"), flush=True)
    # collect AUDIOSDK log
    lc = adb_shell("logcat", "-d", "-v", "time", "-s", "AUDIOSDK:I", timeout=30)
    with open(os.path.join(OUT, "logcat_audiosdk_p0_2b.txt"), "w", encoding="utf-8") as f:
        f.write(lc)
    with open(os.path.join(OUT, "protocol.txt"), "w", encoding="utf-8") as f:
        f.write("".join(log))
    print("DONE", time.strftime("%H:%M:%S"), flush=True)

if __name__ == "__main__":
    main()
