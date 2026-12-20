#!/usr/bin/env python3
"""16ch 内部母线测试 · 3DA16 44,472 B 包校验器（纯 Python 3 标准库）。

用途：
  1) inspect  校验单个/多包 3DA16 流：包长、magic、metadata 字段、payload 帧数、通道数。
  2) compare  逐字节/逐样本比对两份包流（16ch 引擎输出 vs 12ch 参考 / 金标准向量），
              输出 byte_diff、max_abs_lsb_diff、逐通道最大差、SHA-256 与 PASS/FAIL。
  3) zero     校验静音包 payload 是否全零（T2 隔离）或仅含 ±1 LSB TPDF 抖动。

输入：3DA16 包文件（.pkt，长度应为 44472 的整数倍）。
输出：标准输出文本 + 可选 --json 报告文件（可直接作为证据 artifacts 引用）。

用法：
  python3 tools/qa/16ch-bus/verify_packets.py inspect --file out.pkt --json inspect.json
  python3 tools/qa/16ch-bus/verify_packets.py compare --actual out.pkt \
      --expected tools/qa/16ch-bus/vectors/T1/expected_12ch_dither_off.pkt --allow-lsb 0 --json cmp.json
  python3 tools/qa/16ch-bus/verify_packets.py zero --actual out.pkt --dither off --json zero.json

退出码：0 = PASS，1 = FAIL，2 = 参数/IO 错误。
"""
from __future__ import annotations

import argparse
import hashlib
import json
import struct
import sys
from pathlib import Path

PACKET_BYTES = 44472
HEADER_BYTES = 19896
PAYLOAD_OFFSET = 19896
PAYLOAD_FRAMES = 1024
CHANNELS = 12
MAGIC = 0xFFFFAF3D
META_BYTES = 19824
META_FRAME_INDEX = 2
META_OFF_HAS_STATIC = 0x0
META_OFF_HAS_DYNAMIC = 0x2
META_OFF_NUM_PACKS = 0x814
META_OFF_PACK0_MATCH0 = 0x820
META_OFF_PACK0_MATCH1 = 0x822
META_OFF_TOTAL_CHANS = 0xA3A
META_OFF_OUT_OBJ_NUM = 0x406E


def sha256_file(p: Path) -> str:
    h = hashlib.sha256()
    with p.open("rb") as f:
        for chunk in iter(lambda: f.read(1 << 20), b""):
            h.update(chunk)
    return h.hexdigest()


def load(path: Path) -> bytes:
    data = path.read_bytes()
    if len(data) == 0 or len(data) % PACKET_BYTES != 0:
        raise ValueError(f"{path}: length {len(data)} is not a positive multiple of {PACKET_BYTES}")
    return data


def inspect_packet(pkt: bytes, index: int = 0) -> dict:
    errors = []
    if len(pkt) != PACKET_BYTES:
        return {"index": index, "ok": False, "errors": [f"packet length {len(pkt)} != {PACKET_BYTES}"]}
    magic = struct.unpack_from("<I", pkt, 0)[0]
    meta_size = struct.unpack_from("<i", pkt, 24)[0]
    m = META_FRAME_INDEX * 24
    has_static = struct.unpack_from("<h", pkt, m + META_OFF_HAS_STATIC)[0]
    has_dynamic = struct.unpack_from("<h", pkt, m + META_OFF_HAS_DYNAMIC)[0]
    num_packs = struct.unpack_from("<h", pkt, m + META_OFF_NUM_PACKS)[0]
    match0 = struct.unpack_from("<h", pkt, m + META_OFF_PACK0_MATCH0)[0]
    match1 = struct.unpack_from("<h", pkt, m + META_OFF_PACK0_MATCH1)[0]
    total_chans = struct.unpack_from("<h", pkt, m + META_OFF_TOTAL_CHANS)[0]
    out_obj_num = struct.unpack_from("<h", pkt, m + META_OFF_OUT_OBJ_NUM)[0]
    payload_frames = struct.unpack_from("<i", pkt, 19872)[0]

    checks = {
        "magic": (magic, MAGIC),
        "meta_size": (meta_size, META_BYTES),
        "has_static": (has_static, 0),
        "has_dynamic": (has_dynamic, 0),
        "num_packs": (num_packs, 1),
        "match0": (match0, 1),
        "match1": (match1, 0x3F),
        "total_chans": (total_chans, CHANNELS),
        "out_obj_num": (out_obj_num, 0),
        "payload_frames": (payload_frames, PAYLOAD_FRAMES),
    }
    for k, (got, exp) in checks.items():
        if got != exp:
            errors.append(f"{k}={got} expected {exp}")
    return {
        "index": index,
        "ok": not errors,
        "errors": errors,
        "fields": {k: got for k, (got, _) in checks.items()},
    }


def cmd_inspect(args: argparse.Namespace) -> int:
    data = load(Path(args.file))
    packets = len(data) // PACKET_BYTES
    results = [inspect_packet(data[i * PACKET_BYTES:(i + 1) * PACKET_BYTES], i) for i in range(packets)]
    ok = all(r["ok"] for r in results)
    report = {
        "file": str(args.file),
        "bytes": len(data),
        "sha256": sha256_file(Path(args.file)),
        "packets": packets,
        "packet_bytes": PACKET_BYTES,
        "status": "PASS" if ok else "FAIL",
        "packets_detail": results,
    }
    emit(report, args.json, f"inspect: {packets} packet(s) {len(data)} B -> {report['status']}")
    return 0 if ok else 1


def payload_samples(pkt: bytes) -> list[int]:
    n = PAYLOAD_FRAMES * CHANNELS
    return list(struct.unpack_from(f"<{n}h", pkt, PAYLOAD_OFFSET))


def cmd_compare(args: argparse.Namespace) -> int:
    a = load(Path(args.actual))
    b = load(Path(args.expected))
    packets = max(len(a), len(b)) // PACKET_BYTES
    byte_diff = 0
    max_lsb = 0
    diff_samples = 0
    total_samples = 0
    per_channel_max = [0] * CHANNELS
    payload_byte_diff = 0
    header_mismatch_packets = []
    min_len = min(len(a), len(b))
    # 整包字节差
    byte_diff = sum(1 for i in range(min_len) if a[i] != b[i]) + abs(len(a) - len(b))
    for p in range(min(len(a), len(b)) // PACKET_BYTES):
        pa = a[p * PACKET_BYTES:(p + 1) * PACKET_BYTES]
        pb = b[p * PACKET_BYTES:(p + 1) * PACKET_BYTES]
        if pa[:HEADER_BYTES] != pb[:HEADER_BYTES]:
            header_mismatch_packets.append(p)
        sa = payload_samples(pa)
        sb = payload_samples(pb)
        total_samples += len(sa)
        for idx, (x, y) in enumerate(zip(sa, sb)):
            d = abs(x - y)
            if d:
                diff_samples += 1
                if d > max_lsb:
                    max_lsb = d
                c = idx % CHANNELS
                if d > per_channel_max[c]:
                    per_channel_max[c] = d
        payload_byte_diff += sum(1 for x, y in zip(pa[PAYLOAD_OFFSET:], pb[PAYLOAD_OFFSET:]) if x != y)
    ok = (len(a) == len(b)) and (max_lsb <= args.allow_lsb) and not header_mismatch_packets
    report = {
        "actual": str(args.actual),
        "expected": str(args.expected),
        "actual_sha256": sha256_file(Path(args.actual)),
        "expected_sha256": sha256_file(Path(args.expected)),
        "packets": packets,
        "actual_bytes": len(a),
        "expected_bytes": len(b),
        "byte_diff": byte_diff,
        "payload_byte_diff": payload_byte_diff,
        "header_mismatch_packets": header_mismatch_packets,
        "total_samples": total_samples,
        "differing_samples": diff_samples,
        "max_abs_lsb_diff": max_lsb,
        "allow_lsb": args.allow_lsb,
        "per_channel_max_abs_lsb_diff": per_channel_max,
        "status": "PASS" if ok else "FAIL",
    }
    emit(report, args.json,
         f"compare: packets={packets} byte_diff={byte_diff} max_lsb={max_lsb} "
         f"(allow {args.allow_lsb}) -> {report['status']}")
    return 0 if ok else 1


def cmd_zero(args: argparse.Namespace) -> int:
    data = load(Path(args.actual))
    packets = len(data) // PACKET_BYTES
    max_abs = 0
    nonzero = 0
    rms_sum = 0.0
    total = 0
    for p in range(packets):
        sa = payload_samples(data[p * PACKET_BYTES:(p + 1) * PACKET_BYTES])
        for x in sa:
            ax = abs(x)
            if ax:
                nonzero += 1
                if ax > max_abs:
                    max_abs = ax
            rms_sum += float(x) * x
            total += 1
    rms = (rms_sum / total) ** 0.5 if total else 0.0
    limit = 0 if args.dither == "off" else 1
    ok = max_abs <= limit
    report = {
        "actual": str(args.actual),
        "actual_sha256": sha256_file(Path(args.actual)),
        "packets": packets,
        "total_samples": total,
        "nonzero_samples": nonzero,
        "max_abs_lsb": max_abs,
        "rms_lsb": round(rms, 6),
        "dither": args.dither,
        "allowed_max_abs_lsb": limit,
        "status": "PASS" if ok else "FAIL",
    }
    emit(report, args.json,
         f"zero: packets={packets} max_abs_lsb={max_abs} (allow {limit}) -> {report['status']}")
    return 0 if ok else 1


def emit(report: dict, json_path: str | None, text: str) -> None:
    print(text)
    if json_path:
        p = Path(json_path)
        p.parent.mkdir(parents=True, exist_ok=True)
        p.write_text(json.dumps(report, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")


def main() -> int:
    ap = argparse.ArgumentParser(description="Verify 3DA16 44,472 B packets for 16ch internal-bus QA")
    sub = ap.add_subparsers(dest="cmd", required=True)

    p_ins = sub.add_parser("inspect")
    p_ins.add_argument("--file", required=True)
    p_ins.add_argument("--json")
    p_ins.set_defaults(func=cmd_inspect)

    p_cmp = sub.add_parser("compare")
    p_cmp.add_argument("--actual", required=True)
    p_cmp.add_argument("--expected", required=True)
    p_cmp.add_argument("--allow-lsb", type=int, default=0)
    p_cmp.add_argument("--json")
    p_cmp.set_defaults(func=cmd_compare)

    p_zero = sub.add_parser("zero")
    p_zero.add_argument("--actual", required=True)
    p_zero.add_argument("--dither", choices=["off", "on"], default="off")
    p_zero.add_argument("--json")
    p_zero.set_defaults(func=cmd_zero)

    args = ap.parse_args()
    try:
        return args.func(args)
    except (OSError, ValueError) as e:
        print(f"error: {e}", file=sys.stderr)
        return 2


if __name__ == "__main__":
    raise SystemExit(main())
