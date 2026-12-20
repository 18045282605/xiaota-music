#!/usr/bin/env python3
"""16ch 内部母线测试 · 参考向量 / 测试数据生成器（纯 Python 3 标准库，确定性可复现）。

用途：
  为《docs/测试_16ch内部母线_v1.md》的 T1–T12 生成离线参考向量：
    - 3DA16 44,472 B 包（dither off / dither on，默认 seed 与现有 ThreeDaPacketizer 一致）
    - 16ch float32 小端交错输入（默认直通、AUX 隔离、矩阵、DSP、旁路、性能、氛围、过载等）
    - 预期 12ch float32 输出 / PEQ 解析频响 / 延时判据 / 生命周期夹具 / 10 分钟切换调度
    - manifest.json：全部文件 sha256、字节数、格式、判定口径

输入：无（除本脚本）；不依赖 Java / Gradle / numpy。
输出：默认写入本脚本同级 vectors/ 目录（可用 --out 指定）。

用法：
  python3 tools/qa/16ch-bus/gen_vectors.py
  python3 tools/qa/16ch-bus/gen_vectors.py --out /tmp/16ch-vectors --quiet

口径：
  - 协议/量化/TPDF 逐位复刻 src/engine/.../ThreeDaProtocol.kt 与 ThreeDaPacketizer.kt（基线 ee007cb）。
  - 量化：x = v * 32768.0 + (dither ? nextUnit()-nextUnit() : 0.0)；clamp [-32768, 32767]；
    Math.round 等价 floor(x + 0.5)。
  - PEQ：逐位复刻 src/engine/.../Biquad.kt 的 RBJ 公式。
  - 不包含任何物理通道映射 / 实车延时猜测；矩阵、延时、PEQ 均为显式注入的测试参数。
"""
from __future__ import annotations

import argparse
import array
import hashlib
import json
import math
import struct
import sys
from pathlib import Path

# ---------------------------------------------------------------------------
# 协议常量（与 ThreeDaProtocol.kt 基线 ee007cb 一致）
# ---------------------------------------------------------------------------
FS = 48000
OUT_CHANNELS = 12
IN_CHANNELS = 16
FRAME_BYTES = 24
META_FRAMES = 826
PAYLOAD_FRAMES = 1024
PACKET_FRAMES = 1853
PACKET_BYTES = 44472
MAGIC = 0xFFFFAF3D
META_BYTES = 19824
HEADER_BYTES = 19896
PAYLOAD_OFFSET = 19896
META_FRAME_INDEX = 2
PAYLOAD_COUNT_OFFSET = 19872

META_OFF_HAS_STATIC = 0x0
META_OFF_HAS_DYNAMIC = 0x2
META_OFF_NUM_PACKS = 0x814
META_OFF_PACK0_MATCH0 = 0x820
META_OFF_PACK0_MATCH1 = 0x822
META_OFF_TOTAL_CHANS = 0xA3A
META_OFF_OUT_OBJ_NUM = 0x406E

DEFAULT_SEED = 0x5EED1234
CHANNEL_NAMES = ["FL", "FR", "FC", "LFE", "BL", "BR", "SL", "SR", "TFL", "TFR", "TBL", "TBR"]
EXT_NAMES = ["O0/AUX0", "O1/AUX1", "O2/AUX2", "O3/AUX3"]


# ---------------------------------------------------------------------------
# 基础工具
# ---------------------------------------------------------------------------
def sha256_bytes(data: bytes) -> str:
    return hashlib.sha256(data).hexdigest()


def write_bytes(path: Path, data: bytes) -> None:
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_bytes(data)


def write_json(path: Path, obj: object) -> None:
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(json.dumps(obj, ensure_ascii=False, indent=2, sort_keys=False) + "\n", encoding="utf-8")


def write_f32(path: Path, frames: list[list[float]]) -> None:
    """frames[f][c]，交错写入 float32 little-endian。"""
    flat = array.array("f")
    for fr in frames:
        flat.extend(fr)
    if sys.byteorder != "little":
        flat.byteswap()
    write_bytes(path, flat.tobytes())


def write_f32_flat(path: Path, values: list[float]) -> None:
    flat = array.array("f", values)
    if sys.byteorder != "little":
        flat.byteswap()
    write_bytes(path, flat.tobytes())


def f32(x: float) -> float:
    """模拟 float32 往返（用于说明输入是 f32）。"""
    return struct.unpack("<f", struct.pack("<f", x))[0]


# ---------------------------------------------------------------------------
# 3DA16 打包模型（逐位复刻 ThreeDaProtocol / ThreeDaPacketizer）
# ---------------------------------------------------------------------------
def build_header() -> bytes:
    h = bytearray(HEADER_BYTES)
    struct.pack_into("<I", h, 0, MAGIC)
    struct.pack_into("<i", h, 24, META_BYTES)
    m = META_FRAME_INDEX * FRAME_BYTES
    struct.pack_into("<h", h, m + META_OFF_HAS_STATIC, 0)
    struct.pack_into("<h", h, m + META_OFF_HAS_DYNAMIC, 0)
    struct.pack_into("<h", h, m + META_OFF_NUM_PACKS, 1)
    struct.pack_into("<h", h, m + META_OFF_PACK0_MATCH0, 1)
    struct.pack_into("<h", h, m + META_OFF_PACK0_MATCH1, 0x3F)
    struct.pack_into("<h", h, m + META_OFF_TOTAL_CHANS, OUT_CHANNELS)
    struct.pack_into("<h", h, m + META_OFF_OUT_OBJ_NUM, 0)
    struct.pack_into("<i", h, PAYLOAD_COUNT_OFFSET, PAYLOAD_FRAMES)
    return bytes(h)


HEADER = build_header()


class XorShift32:
    """与 ThreeDaPacketizer.nextUnit 完全一致的 xorshift32。"""

    def __init__(self, seed: int = DEFAULT_SEED) -> None:
        self.x = seed & 0xFFFFFFFF

    def next_unit(self) -> float:
        x = self.x
        x = (x ^ ((x << 13) & 0xFFFFFFFF)) & 0xFFFFFFFF
        x = (x ^ (x >> 17)) & 0xFFFFFFFF
        x = (x ^ ((x << 5) & 0xFFFFFFFF)) & 0xFFFFFFFF
        self.x = x
        return (x >> 8) / 16777216.0


def quantize(v: float, dither_offset: float = 0.0) -> int:
    if not math.isfinite(v):
        v = 0.0
    x = v * 32768.0 + dither_offset
    clamped = 32767.0 if x > 32767.0 else (-32768.0 if x < -32768.0 else x)
    q = math.floor(clamped + 0.5)  # Java Math.round(Double) 等价
    return max(-32768, min(32767, q))


class PacketizerModel:
    def __init__(self, dither: bool = False, seed: int = DEFAULT_SEED) -> None:
        self.dither = dither
        self.rng = XorShift32(seed)

    def packet(self, frames12: list[list[float]]) -> bytes:
        if len(frames12) != PAYLOAD_FRAMES:
            raise ValueError(f"expected {PAYLOAD_FRAMES} frames, got {len(frames12)}")
        payload = bytearray(PAYLOAD_FRAMES * OUT_CHANNELS * 2)
        off = 0
        for fr in frames12:
            if len(fr) != OUT_CHANNELS:
                raise ValueError(f"expected {OUT_CHANNELS} channels, got {len(fr)}")
            for v in fr:
                d = (self.rng.next_unit() - self.rng.next_unit()) if self.dither else 0.0
                struct.pack_into("<h", payload, off, quantize(v, d))
                off += 2
        return HEADER + bytes(payload)

    def packets(self, frames12: list[list[float]]) -> bytes:
        if len(frames12) % PAYLOAD_FRAMES != 0:
            raise ValueError("frames must be a multiple of 1024 for full packets")
        out = bytearray()
        for i in range(0, len(frames12), PAYLOAD_FRAMES):
            out += self.packet(frames12[i : i + PAYLOAD_FRAMES])
        return bytes(out)


# ---------------------------------------------------------------------------
# RBJ Biquad 模型（逐位复刻 Biquad.kt）
# ---------------------------------------------------------------------------
Q_BUTTERWORTH = 0.7071067811865476
Q_DEFAULT_PEAK = 1.4142135623730951


class BiquadModel:
    def __init__(self, b0=1.0, b1=0.0, b2=0.0, a1=0.0, a2=0.0) -> None:
        self.b0, self.b1, self.b2, self.a1, self.a2 = b0, b1, b2, a1, a2

    @staticmethod
    def from_type(kind: str, fs: float, f0: float, gain_db: float = 0.0, q: float = Q_BUTTERWORTH) -> "BiquadModel":
        kind = kind.upper()
        if kind in ("PK", "PEQ"):
            if gain_db == 0.0:
                return BiquadModel()
            A = 10.0 ** (gain_db / 40.0)
            w0 = 2.0 * math.pi * f0 / fs
            cw, sw = math.cos(w0), math.sin(w0)
            alpha = sw / (2.0 * q)
            a0 = 1.0 + alpha / A
            return BiquadModel(
                (1.0 + alpha * A) / a0,
                (-2.0 * cw) / a0,
                (1.0 - alpha * A) / a0,
                (-2.0 * cw) / a0,
                (1.0 - alpha / A) / a0,
            )
        if kind == "LS":
            if gain_db == 0.0:
                return BiquadModel()
            A = 10.0 ** (gain_db / 40.0)
            w0 = 2.0 * math.pi * f0 / fs
            cw, sw = math.cos(w0), math.sin(w0)
            alpha = sw / (2.0 * q)
            two_sqrt_a_alpha = 2.0 * math.sqrt(A) * alpha
            a0 = (A + 1) + (A - 1) * cw + two_sqrt_a_alpha
            return BiquadModel(
                A * ((A + 1) - (A - 1) * cw + two_sqrt_a_alpha) / a0,
                2 * A * ((A - 1) - (A + 1) * cw) / a0,
                A * ((A + 1) - (A - 1) * cw - two_sqrt_a_alpha) / a0,
                -2 * ((A - 1) + (A + 1) * cw) / a0,
                ((A + 1) + (A - 1) * cw - two_sqrt_a_alpha) / a0,
            )
        if kind == "HS":
            if gain_db == 0.0:
                return BiquadModel()
            A = 10.0 ** (gain_db / 40.0)
            w0 = 2.0 * math.pi * f0 / fs
            cw, sw = math.cos(w0), math.sin(w0)
            alpha = sw / (2.0 * q)
            two_sqrt_a_alpha = 2.0 * math.sqrt(A) * alpha
            a0 = (A + 1) - (A - 1) * cw + two_sqrt_a_alpha
            return BiquadModel(
                A * ((A + 1) + (A - 1) * cw + two_sqrt_a_alpha) / a0,
                -2 * A * ((A - 1) + (A + 1) * cw) / a0,
                A * ((A + 1) + (A - 1) * cw - two_sqrt_a_alpha) / a0,
                2 * ((A - 1) - (A + 1) * cw) / a0,
                ((A + 1) - (A - 1) * cw - two_sqrt_a_alpha) / a0,
            )
        if kind == "HP":
            w0 = 2.0 * math.pi * f0 / fs
            cw, sw = math.cos(w0), math.sin(w0)
            alpha = sw / (2.0 * q)
            a0 = 1.0 + alpha
            return BiquadModel(
                (1.0 + cw) / 2.0 / a0,
                -(1.0 + cw) / a0,
                (1.0 + cw) / 2.0 / a0,
                -2.0 * cw / a0,
                (1.0 - alpha) / a0,
            )
        if kind == "LP":
            w0 = 2.0 * math.pi * f0 / fs
            cw, sw = math.cos(w0), math.sin(w0)
            alpha = sw / (2.0 * q)
            a0 = 1.0 + alpha
            return BiquadModel(
                (1.0 - cw) / 2.0 / a0,
                (1.0 - cw) / a0,
                (1.0 - cw) / 2.0 / a0,
                -2.0 * cw / a0,
                (1.0 - alpha) / a0,
            )
        return BiquadModel()

    def response_db(self, fs: float, freq: float) -> float:
        if (self.b0, self.b1, self.b2, self.a1, self.a2) == (1.0, 0.0, 0.0, 0.0, 0.0):
            return 0.0
        w = 2.0 * math.pi * freq / fs
        c1, s1 = math.cos(w), math.sin(w)
        c2, s2 = math.cos(2.0 * w), math.sin(2.0 * w)
        num_re = self.b0 + self.b1 * c1 + self.b2 * c2
        num_im = -(self.b1 * s1 + self.b2 * s2)
        den_re = 1.0 + self.a1 * c1 + self.a2 * c2
        den_im = -(self.a1 * s1 + self.a2 * s2)
        mag2 = (num_re * num_re + num_im * num_im) / (den_re * den_re + den_im * den_im)
        mag = math.sqrt(max(mag2, 0.0))
        return 20.0 * math.log10(mag) if mag > 1e-12 else -240.0


def peq_response_db(bands: list[dict], freqs: list[float]) -> list[float]:
    filters = [
        BiquadModel.from_type(
            b["type"], FS, b["fcHz"], b.get("gainDb", 0.0), b.get("q", Q_BUTTERWORTH)
        )
        for b in bands
    ]
    out = []
    for f in freqs:
        out.append(round(sum(flt.response_db(FS, f) for flt in filters), 6))
    return out


def self_test_models() -> None:
    """生成前自检：对照现有 ThreeDaProtocolTest / BiquadTest 金标准。"""
    h = build_header()
    assert len(h) == 19896
    assert struct.unpack_from("<I", h, 0)[0] == MAGIC
    assert struct.unpack_from("<i", h, 24)[0] == 19824
    m = 48
    assert struct.unpack_from("<h", h, m + 0x0)[0] == 0
    assert struct.unpack_from("<h", h, m + 0x2)[0] == 0
    assert struct.unpack_from("<h", h, m + 0x814)[0] == 1
    assert struct.unpack_from("<h", h, m + 0x820)[0] == 1
    assert struct.unpack_from("<h", h, m + 0x822)[0] == 0x3F
    assert struct.unpack_from("<h", h, m + 0xA3A)[0] == 12
    assert struct.unpack_from("<h", h, m + 0x406E)[0] == 0
    assert struct.unpack_from("<i", h, 19872)[0] == 1024
    assert h[19895] == 0

    pk = BiquadModel.from_type("PK", FS, 1000.0, 6.0, Q_DEFAULT_PEAK)
    for f, exp in [(100.0, 0.0328), (500.0, 1.132), (1000.0, 6.0), (2000.0, 1.1224), (4000.0, 0.2108)]:
        assert abs(pk.response_db(FS, f) - exp) < 2e-4, (f, pk.response_db(FS, f), exp)
    ls = BiquadModel.from_type("LS", FS, 60.0, 3.0, Q_BUTTERWORTH)
    for f, exp in [(20.0, 2.9627), (60.0, 1.5), (120.0, 0.1794), (250.0, 0.0101)]:
        assert abs(ls.response_db(FS, f) - exp) < 2e-4, (f, ls.response_db(FS, f), exp)
    hs = BiquadModel.from_type("HS", FS, 14000.0, 2.0, Q_BUTTERWORTH)
    for f, exp in [(4000.0, 0.0036), (8000.0, 0.0748), (14000.0, 1.0), (18000.0, 1.8424)]:
        assert abs(hs.response_db(FS, f) - exp) < 2e-4, (f, hs.response_db(FS, f), exp)
    hp = BiquadModel.from_type("HP", FS, 120.0, 0.0, Q_BUTTERWORTH)
    for f, exp in [(30.0, -24.0997), (60.0, -12.3047), (120.0, -3.0103), (240.0, -0.2632)]:
        assert abs(hp.response_db(FS, f) - exp) < 2e-4, (f, hp.response_db(FS, f), exp)
    lp = BiquadModel.from_type("LP", FS, 120.0, 0.0, Q_BUTTERWORTH)
    for f, exp in [(30.0, -0.0169), (60.0, -0.2633), (120.0, -3.0103), (240.0, -12.3055)]:
        assert abs(lp.response_db(FS, f) - exp) < 2e-4, (f, lp.response_db(FS, f), exp)


# ---------------------------------------------------------------------------
# 测试信号与矩阵
# ---------------------------------------------------------------------------
def default_matrix() -> list[list[float]]:
    g = [[0.0] * IN_CHANNELS for _ in range(OUT_CHANNELS)]
    for j in range(OUT_CHANNELS):
        g[j][j] = 1.0
    return g


def apply_matrix(g: list[list[float]], frame16: list[float]) -> list[float]:
    return [sum(g[j][i] * frame16[i] for i in range(IN_CHANNELS)) for j in range(OUT_CHANNELS)]


def pattern_pcm12(f: int, c: int) -> float:
    """与 ThreeDaPacketizerTest 相同风格的 PCM16 网格值（f32 可精确表示）。"""
    q = ((f * 12 + c) % 2001) - 1000
    return q / 32768.0


def pattern_pcm16(f: int, c: int) -> float:
    if c < 12:
        return pattern_pcm12(f, c)
    q = ((f * 5 + (c - 12) * 331) % 1201) - 600
    return q / 32768.0


def frame16_default(f: int) -> list[float]:
    fr = [0.0] * IN_CHANNELS
    for c in range(12):
        fr[c] = pattern_pcm12(f, c)
    return fr


def frame16_ext_only(f: int) -> list[float]:
    fr = [0.0] * IN_CHANNELS
    for c in range(12, 16):
        fr[c] = pattern_pcm16(f, c)
    return fr


def frame16_all_pattern(f: int) -> list[float]:
    return [pattern_pcm16(f, c) for c in range(IN_CHANNELS)]


def frames16_from_fn(n: int, fn) -> list[list[float]]:
    return [fn(f) for f in range(n)]


def frames12_from_fn(n: int, fn) -> list[list[float]]:
    return [fn(f) for f in range(n)]


def sine_frame16(n: int, chans: dict[int, tuple[float, float]], others: float = 0.0) -> list[list[float]]:
    """chans: {channel: (freq_hz, amplitude)}；返回 n 帧 16ch。"""
    frames = []
    for f in range(n):
        fr = [others] * IN_CHANNELS
        for c, (freq, amp) in chans.items():
            fr[c] = amp * math.sin(2.0 * math.pi * freq * f / FS)
        frames.append(fr)
    return frames


def deterministic_noise(n: int, amp: float = 0.25, seed: int = 0xA5A5F00D) -> list[float]:
    rng = XorShift32(seed)
    out = []
    for _ in range(n):
        u = rng.next_unit()
        out.append((u * 2.0 - 1.0) * amp)
    return out


def matrix_sparse() -> list[list[float]]:
    g = [[0.0] * IN_CHANNELS for _ in range(OUT_CHANNELS)]
    entries = [
        (0, 0, 1.0), (0, 1, -0.25),
        (1, 1, 0.5), (1, 12, 0.5),
        (2, 2, 0.75), (2, 13, -0.125),
        (3, 3, 0.25), (3, 14, 0.25),
        (4, 4, 1.0), (4, 15, -0.5),
        (5, 5, 0.5), (5, 12, 0.125), (5, 13, 0.125),
        (6, 6, 0.75),
        (7, 7, -0.75), (7, 14, 0.25),
        (8, 8, 0.5), (8, 15, 0.25),
        (9, 9, 0.125),
        (10, 10, 1.0), (10, 12, -0.25),
        (11, 11, 0.5), (11, 13, 0.25), (11, 15, 0.125),
    ]
    for j, i, v in entries:
        g[j][i] = v
    return g


def matrix_json(g: list[list[float]]) -> dict:
    return {"rows": OUT_CHANNELS, "cols": IN_CHANNELS, "G": g}


# ---------------------------------------------------------------------------
# 生成各测试向量
# ---------------------------------------------------------------------------
class Manifest:
    def __init__(self, out_dir: Path) -> None:
        self.out_dir = out_dir
        self.files: dict[str, dict] = {}
        self.vectors: list[dict] = []

    def add_file(self, rel_path: str) -> dict:
        p = self.out_dir / rel_path
        data = p.read_bytes()
        meta = {"path": rel_path, "bytes": len(data), "sha256": sha256_bytes(data)}
        self.files[rel_path] = meta
        return meta

    def add_vector(self, entry: dict) -> None:
        self.vectors.append(entry)


def gen_t1(out: Path, mf: Manifest) -> None:
    d = out / "T1"
    frames16 = frames16_from_fn(1024, frame16_default)
    frames12 = [[fr[c] for c in range(12)] for fr in frames16]
    write_f32(d / "input_16ch_default.f32", frames16)
    write_f32(d / "input_12ch_default.f32", frames12)
    pkt_off = PacketizerModel(dither=False).packet(frames12)
    pkt_on = PacketizerModel(dither=True, seed=DEFAULT_SEED).packet(frames12)
    write_bytes(d / "expected_12ch_dither_off.pkt", pkt_off)
    write_bytes(d / "expected_12ch_dither_on_seed5EED1234.pkt", pkt_on)
    write_json(d / "case.json", {
        "test": "T1",
        "section": "§5-1",
        "description": "默认直通配置：16ch 输出 vs 现有 12ch 输出逐字节一致（44472 B/包）",
        "input_format": "float32 LE interleaved, 1024 frames x 16ch / 12ch",
        "matrix": matrix_json(default_matrix()),
        "dither": ["off", f"on(seed=0x{DEFAULT_SEED:08X})"],
        "expected": {
            "dither_off": "expected_12ch_dither_off.pkt",
            "dither_on": "expected_12ch_dither_on_seed5EED1234.pkt",
        },
        "realcar_reference": {
            "available": False,
            "note": "实车仅有 66 包/122,298 帧/2.55 s/underruns=0 随后 -101 的旁证，无合法包样本/sha；"
                    "本项只能用仓库 12ch 参考路径（ThreeDaPacketizer@ee007cb），不得声称已与实车逐字节对齐",
        },
        "criteria": {"packet_bytes": PACKET_BYTES, "byte_diff": 0, "max_abs_lsb_diff": 0},
    })
    for rel in [
        "T1/input_16ch_default.f32", "T1/input_12ch_default.f32",
        "T1/expected_12ch_dither_off.pkt", "T1/expected_12ch_dither_on_seed5EED1234.pkt",
        "T1/case.json",
    ]:
        mf.add_file(rel)
    mf.add_vector({
        "id": "V-T1-default-passthrough", "test": "T1",
        "files": ["T1/input_16ch_default.f32", "T1/input_12ch_default.f32",
                  "T1/expected_12ch_dither_off.pkt", "T1/expected_12ch_dither_on_seed5EED1234.pkt"],
        "expected_packet_bytes": PACKET_BYTES,
        "criteria": "dither off: 0 byte diff / 0 LSB; dither on(seed 0x5EED1234): 0 byte diff / 0 LSB",
    })


def gen_t2(out: Path, mf: Manifest) -> None:
    d = out / "T2"
    frames16 = frames16_from_fn(1024, frame16_ext_only)
    write_f32(d / "input_16ch_ext_only.f32", frames16)
    zero12 = [[0.0] * 12 for _ in range(1024)]
    write_bytes(d / "expected_12ch_zero_dither_off.pkt", PacketizerModel(dither=False).packet(zero12))
    write_bytes(d / "expected_12ch_zero_dither_on_seed5EED1234.pkt",
                PacketizerModel(dither=True, seed=DEFAULT_SEED).packet(zero12))
    write_json(d / "case.json", {
        "test": "T2",
        "section": "§5-2",
        "description": "16ch 隔离：仅 ch12–15 注入信号，默认矩阵下 12ch 输出全零",
        "input_format": "float32 LE interleaved, 1024 frames x 16ch; ch0-11=0, ch12-15=pattern",
        "matrix": matrix_json(default_matrix()),
        "expected": {
            "dither_off": "expected_12ch_zero_dither_off.pkt",
            "dither_on": "expected_12ch_zero_dither_on_seed5EED1234.pkt",
        },
        "criteria": {
            "dither_off": {"max_abs_lsb": 0, "nonzero_payload_samples": 0},
            "dither_on": {"max_abs_lsb": 1, "note": "TPDF ±1 LSB 属预期；不得有 >1 LSB 或信号相关分量"},
        },
    })
    for rel in [
        "T2/input_16ch_ext_only.f32", "T2/expected_12ch_zero_dither_off.pkt",
        "T2/expected_12ch_zero_dither_on_seed5EED1234.pkt", "T2/case.json",
    ]:
        mf.add_file(rel)
    mf.add_vector({
        "id": "V-T2-ext-isolation", "test": "T2",
        "files": ["T2/input_16ch_ext_only.f32", "T2/expected_12ch_zero_dither_off.pkt",
                  "T2/expected_12ch_zero_dither_on_seed5EED1234.pkt"],
        "criteria": "dither off: payload 全 0; dither on: max |q| <= 1 且无信号相关分量",
    })


def gen_t3(out: Path, mf: Manifest) -> None:
    d = out / "T3"
    cases = []

    def make_case(name: str, g: list[list[float]], active: list[int], tolerance_lsb: int, desc: str) -> None:
        def fn(f: int) -> list[float]:
            fr = [0.0] * IN_CHANNELS
            for c in active:
                fr[c] = pattern_pcm16(f, c)
            return fr
        frames16 = frames16_from_fn(1024, fn)
        frames12 = [apply_matrix(g, fr) for fr in frames16]
        write_f32(d / f"input_{name}.f32", frames16)
        write_f32(d / f"expected_{name}.f32", frames12)
        write_bytes(d / f"expected_{name}.pkt", PacketizerModel(dither=False).packet(frames12))
        write_json(d / f"case_{name}.json", {
            "name": name,
            "description": desc,
            "matrix": matrix_json(g),
            "active_inputs": active,
            "tolerance_lsb": tolerance_lsb,
            "input": f"input_{name}.f32",
            "expected_f32": f"expected_{name}.f32",
            "expected_packet_dither_off": f"expected_{name}.pkt",
        })
        for rel in [f"T3/input_{name}.f32", f"T3/expected_{name}.f32",
                    f"T3/expected_{name}.pkt", f"T3/case_{name}.json"]:
            mf.add_file(rel)
        cases.append({"name": name, "tolerance_lsb": tolerance_lsb,
                      "files": [f"T3/input_{name}.f32", f"T3/expected_{name}.f32",
                                f"T3/expected_{name}.pkt", f"T3/case_{name}.json"]})

    g1 = [[0.0] * 16 for _ in range(12)]
    g1[3][12] = 0.5
    make_case("single", g1, [12], 0, "单路径：G[3][12]=0.5，输出 ch3 = 0.5 * 输入 ch12")

    g2 = [[0.0] * 16 for _ in range(12)]
    g2[0][0] = 0.5
    g2[0][12] = 0.25
    g2[5][13] = -0.75
    g2[11][15] = 0.125
    make_case("sum", g2, [0, 12, 13, 15], 0, "叠加：G[0][0]=0.5,G[0][12]=0.25,G[5][13]=-0.75,G[11][15]=0.125")

    g3 = matrix_sparse()
    make_case("sparse", g3, list(range(16)), 0, "稀疏矩阵：12x16 多路非零（2 的幂系数），全 16 路输入")

    g4 = [[0.0] * 16 for _ in range(12)]
    g4[4][0] = 0.5
    g4[4][12] = 0.7071067811865476
    make_case("irrational", g4, [0, 12], 1, "非 2 的幂系数 G[4][12]=0.7071067811865476，允许 1 LSB 舍入")

    write_json(d / "cases_index.json", {"test": "T3", "section": "§5-3", "cases": cases})
    mf.add_file("T3/cases_index.json")
    mf.add_vector({
        "id": "V-T3-matrix", "test": "T3",
        "cases": cases,
        "criteria": "单路径/叠加/稀疏：dither off 逐样本 0 LSB；非 2 的幂系数 ≤1 LSB；且 G[j][i]=0 的路径必须精确为 0",
    })


def gen_t4(out: Path, mf: Manifest) -> None:
    d = out / "T4"
    # 输入模板
    def impulse_frames(ch: int, n: int = 1024, pos: int = 16, amp: float = 0.5) -> list[list[float]]:
        frames = [[0.0] * IN_CHANNELS for _ in range(n)]
        frames[pos][ch] = amp
        return frames

    write_f32(d / "impulse_ch0_1024f.f32", impulse_frames(0))
    write_f32(d / "impulse_ch12_1024f.f32", impulse_frames(12))
    write_f32(d / "sine1k_ch0_1024f.f32", sine_frame16(1024, {0: (1000.0, 0.1)}))
    write_f32(d / "sine1k_ch12_1024f.f32", sine_frame16(1024, {12: (1000.0, 0.1)}))
    write_f32(d / "sine1k_all16_1024f.f32",
              [[0.1 * math.sin(2.0 * math.pi * 1000.0 * f / FS + 0.07 * c) for c in range(16)]
               for f in range(1024)])

    # PEQ 解析频响
    freqs = [20.0, 30.0, 60.0, 100.0, 120.0, 250.0, 500.0, 1000.0, 2000.0, 4000.0,
             8000.0, 12000.0, 16000.0, 20000.0]
    peq_cases = [
        {"name": "pk_boost_1k", "bands": [{"type": "PK", "fcHz": 1000.0, "gainDb": 6.0, "q": Q_DEFAULT_PEAK}]},
        {"name": "pk_cut_100", "bands": [{"type": "PK", "fcHz": 100.0, "gainDb": -6.0, "q": Q_DEFAULT_PEAK}]},
        {"name": "ls_60", "bands": [{"type": "LS", "fcHz": 60.0, "gainDb": 3.0, "q": Q_BUTTERWORTH}]},
        {"name": "hs_14k", "bands": [{"type": "HS", "fcHz": 14000.0, "gainDb": 2.0, "q": Q_BUTTERWORTH}]},
        {"name": "hp_120", "bands": [{"type": "HP", "fcHz": 120.0, "gainDb": 0.0, "q": Q_BUTTERWORTH}]},
        {"name": "lp_120", "bands": [{"type": "LP", "fcHz": 120.0, "gainDb": 0.0, "q": Q_BUTTERWORTH}]},
        {"name": "cascade_pk", "bands": [
            {"type": "PK", "fcHz": 1000.0, "gainDb": 3.0, "q": Q_DEFAULT_PEAK},
            {"type": "PK", "fcHz": 2000.0, "gainDb": -3.0, "q": Q_DEFAULT_PEAK},
        ]},
    ]
    peq_expected = []
    for case in peq_cases:
        peq_expected.append({
            "name": case["name"],
            "bands": case["bands"],
            "freqs_hz": freqs,
            "expected_db": peq_response_db(case["bands"], freqs),
        })
    write_json(d / "peq_expected.json", {
        "test": "T4",
        "fs": FS,
        "analytical_tolerance_db": 1e-4,
        "time_domain_tolerance_db": 0.1,
        "realcar_oem_eq_judgment_hz": [20, 8000],
        "oem_eq_scope_note": "以上频点为离线引擎 DSP 参考；原厂 EQ 实车判定限 20–8000 Hz（>10 kHz 不可信）。"
                             "G2 实测实际在 s1：b0–b7 约 1:1（40 Hz–8 kHz），b8 无响应；仅 s1 下用户 EQ 生效"
                             "（旧 seteq 与 Basic seteqbasic 等效）；s2 屏蔽用户 EQ（s3/5/7 亦屏蔽）；"
                             "Advanced/b8 无数据，不纳入判定",
        "cases": peq_expected,
    })

    # 延时判据（不假设算法；整数要求逐位，分数给实现无关包络）
    delay_cases = {
        "test": "T4",
        "delay_unit": "samples @ 48000 Hz; delayMs = samples * 1000 / 48000",
        "integer": [
            {"samples": 0, "delayMs": 0.0},
            {"samples": 1, "delayMs": 1 * 1000.0 / FS},
            {"samples": 47, "delayMs": 47 * 1000.0 / FS},
            {"samples": 48, "delayMs": 48 * 1000.0 / FS},
            {"samples": 480, "delayMs": 480 * 1000.0 / FS},
        ],
        "fractional": [
            {"samples": 0.5, "delayMs": 0.5 * 1000.0 / FS},
            {"samples": 1.25, "delayMs": 1.25 * 1000.0 / FS},
            {"samples": 48.5, "delayMs": 48.5 * 1000.0 / FS},
            {"samples": 96.75, "delayMs": 96.75 * 1000.0 / FS},
        ],
        "criteria": {
            "integer": "输出脉冲逐样本精确移位 d（dither off：0 LSB 误差；脉冲外全 0）",
            "fractional": {
                "impulse_centroid_err_samples_max": 0.1,
                "energy_outside_window_db_max": -60.0,
                "window": "[floor(d)-2, ceil(d)+2] samples",
                "passband_100_8000hz_ripple_db_max": 1.5,
                "dc_gain_err_db_max": 0.05,
                "note": "若分支声明具体分数延时算法，则另按该算法解析响应比对（≤0.1 dB），不得临时猜测算法",
            },
            "drift": "连续 48000 帧内首/尾脉冲位置偏移 ≤0.1 sample（无累积漂移）",
        },
    }
    write_json(d / "delay_criteria.json", delay_cases)

    dsp_cases = {
        "test": "T4",
        "section": "§5-4",
        "input_format": "float32 LE interleaved 16ch; 未列出的通道为 0",
        "order": "gain -> PEQ cascade -> delay -> polarity -> mute（与 ChannelProcessor.kt 一致；若分支顺序不同须在绑定记录中注明并单独评估）",
        "gain": {
            "cases": [
                {"gainDb": 0.0, "input": "sine1k_ch0_1024f.f32", "ch": 0, "expected_linear_ratio": 1.0},
                {"gainDb": -6.020599913279624, "input": "sine1k_ch0_1024f.f32", "ch": 0, "expected_linear_ratio": 0.5},
                {"gainDb": 6.020599913279624, "input": "sine1k_ch0_1024f.f32", "ch": 0, "expected_linear_ratio": 2.0},
            ],
            "criteria": "稳态 RMS 增益误差 ≤0.01 dB；gainDb=0 逐位直通（0 LSB）",
        },
        "polarity": {
            "cases": [{"polarity": -1, "input": "sine1k_ch0_1024f.f32", "ch": 0},
                      {"polarity": 1, "input": "sine1k_ch0_1024f.f32", "ch": 0}],
            "criteria": "polarity=-1 输出 = -输入（dither off 逐样本 0 LSB）",
        },
        "mute": {
            "cases": [{"mute": True, "input": "sine1k_ch0_1024f.f32", "ch": 0}],
            "criteria": "mute=true 输出全 0（dither off 0 LSB）",
        },
        "delay": "delay_criteria.json",
        "peq": "peq_expected.json",
        "crosstalk": {
            "channels_tested": list(range(16)),
            "input_templates": ["impulse_ch0_1024f.f32", "sine1k_ch0_1024f.f32"],
            "criteria": {
                "dither_off": "非目标输出通道全 0（0 LSB）",
                "dither_on": "非目标输出通道 max |q| ≤1 LSB 且与输入无相关信号",
                "adjacent_channel_leakage_db_max": -120.0,
            },
        },
    }
    write_json(d / "dsp_cases.json", dsp_cases)
    for rel in [
        "T4/impulse_ch0_1024f.f32", "T4/impulse_ch12_1024f.f32",
        "T4/sine1k_ch0_1024f.f32", "T4/sine1k_ch12_1024f.f32", "T4/sine1k_all16_1024f.f32",
        "T4/peq_expected.json", "T4/delay_criteria.json", "T4/dsp_cases.json",
    ]:
        mf.add_file(rel)
    mf.add_vector({
        "id": "V-T4-dsp", "test": "T4",
        "files": ["T4/impulse_ch0_1024f.f32", "T4/sine1k_ch0_1024f.f32",
                  "T4/peq_expected.json", "T4/delay_criteria.json", "T4/dsp_cases.json"],
        "criteria": "增益 ≤0.01 dB；极性/整数延时/静音 0 LSB；分数延时按 envelope；PEQ 解析 ≤1e-4 dB / 时域 ≤0.1 dB；相邻串扰 ≤-120 dBFS 或 0 LSB",
    })


def gen_t5(out: Path, mf: Manifest) -> None:
    d = out / "T5"
    n = 2048
    noise = deterministic_noise(n * 12, amp=0.25)
    frames16 = []
    for f in range(n):
        fr = [0.0] * IN_CHANNELS
        for c in range(12):
            # 量化到 PCM16 网格，保证 f32 精确
            q = max(-12000, min(12000, int(round(noise[f * 12 + c] * 32768.0))))
            fr[c] = q / 32768.0
        frames16.append(fr)
    frames12 = [[fr[c] for c in range(12)] for fr in frames16]
    write_f32(d / "input_16ch_bypass_2048f.f32", frames16)
    write_f32(d / "input_12ch_bypass_2048f.f32", frames12)
    write_bytes(d / "expected_12ch_bypass_2pkts_dither_off.pkt",
                PacketizerModel(dither=False).packets(frames12))
    write_bytes(d / "expected_12ch_bypass_2pkts_dither_on_seed5EED1234.pkt",
                PacketizerModel(dither=True, seed=DEFAULT_SEED).packets(frames12))
    write_json(d / "case.json", {
        "test": "T5",
        "section": "§5-5",
        "description": "旁路一致性：16ch 默认配置 vs 12ch 参考路径，连续 2 包（2048 帧）逐字节/逐样本比对",
        "input_format": "float32 LE interleaved, 2048 frames x 16ch / 12ch",
        "matrix": matrix_json(default_matrix()),
        "expected": {
            "dither_off": "expected_12ch_bypass_2pkts_dither_off.pkt",
            "dither_on": "expected_12ch_bypass_2pkts_dither_on_seed5EED1234.pkt",
        },
        "criteria": {"max_abs_lsb_diff": 0, "hard_fail_if_gt_lsb": 1, "packets": 2},
    })
    for rel in [
        "T5/input_16ch_bypass_2048f.f32", "T5/input_12ch_bypass_2048f.f32",
        "T5/expected_12ch_bypass_2pkts_dither_off.pkt",
        "T5/expected_12ch_bypass_2pkts_dither_on_seed5EED1234.pkt", "T5/case.json",
    ]:
        mf.add_file(rel)
    mf.add_vector({
        "id": "V-T5-bypass-consistency", "test": "T5",
        "files": ["T5/input_16ch_bypass_2048f.f32", "T5/input_12ch_bypass_2048f.f32",
                  "T5/expected_12ch_bypass_2pkts_dither_off.pkt",
                  "T5/expected_12ch_bypass_2pkts_dither_on_seed5EED1234.pkt"],
        "criteria": "同 dither 配置下 0 LSB；硬门限 ≤1 LSB（超过即 FAIL）；包长 44472 B",
    })


def gen_t6(out: Path, mf: Manifest) -> None:
    d = out / "T6"
    frames = sine_frame16(256, {c: (997.0 + 31.0 * c, 0.08) for c in range(12)})
    noise = deterministic_noise(256 * 4, amp=0.03, seed=0x1616BEEF)
    for f in range(256):
        for c in range(12, 16):
            frames[f][c] = noise[f * 4 + (c - 12)]
    write_f32(d / "input_block_256f_16ch.f32", frames)
    perf_config = {
        "test": "T6",
        "section": "§5-6",
        "sample_rate": FS,
        "block_frames": 256,
        "in_channels": IN_CHANNELS,
        "out_channels": OUT_CHANNELS,
        "input": "input_block_256f_16ch.f32",
        "matrix": matrix_json(default_matrix()),
        "dsp_all_enabled": {
            "description": "16 路全部开启增益/极性/整数或分数延时/PEQ（每路 ≥2 段）",
            "channels": [
                {
                    "index": c,
                    "gainDb": -3.0 + 0.5 * (c % 8),
                    "polarity": -1 if (c % 2 == 1) else 1,
                    "delayMs": (0.5 + c) * 1000.0 / FS if (c % 3 == 0) else c * 1000.0 / FS,
                    "peq": [
                        {"type": "PK", "fcHz": 1000.0 + 100.0 * c, "gainDb": 1.5, "q": Q_DEFAULT_PEAK},
                        {"type": "PK", "fcHz": 120.0 + 10.0 * c, "gainDb": -1.0, "q": Q_DEFAULT_PEAK},
                    ],
                }
                for c in range(16)
            ],
        },
        "timing": {
            "warmup_blocks": 2000,
            "xrt_measure_blocks": 11250,
            "xrt_measure_audio_s": 11250 * 256 / FS,
            "repeats": 3,
            "soak_audio_s": 600,
            "soak_blocks": 112500,
            "soak_packets": 112500 * 256 // 1024,
        },
        "gates": {
            "xrt_min": 50.0,
            "p99_block_ms_max": 2.6667,
            "deadline_misses_max": 0,
            "block_budget_ms": 256 * 1000.0 / FS,
            "audio_thread_cpu_pct_max": 25.0,
            "steady_state_alloc_bytes_max": 0,
            "soak_exceptions_max": 0,
            "nonfinite_samples_max": 0,
            "peak_dbfs_max": -1.0,
            "xrt_16ch_vs_12ch_ratio_min": 0.5,
            "note": "JVM 参考主机门限；真车另按 T6-car 门限（音频线程 CPU ≤15% 单核、进程 ≤30% 单核、underrun/shortWrite=0、xRT ≥20×）",
        },
    }
    write_json(d / "perf_config.json", perf_config)
    for rel in ["T6/input_block_256f_16ch.f32", "T6/perf_config.json"]:
        mf.add_file(rel)
    mf.add_vector({
        "id": "V-T6-perf", "test": "T6",
        "files": ["T6/input_block_256f_16ch.f32", "T6/perf_config.json"],
        "criteria": "xRT≥50×; p99≤2.667ms; deadline miss=0; 音频线程稳态分配=0B; 10min=112500 blocks=28125 packets 无异常",
    })


def gen_t7(out: Path, mf: Manifest) -> None:
    d = out / "T7"
    snapshot = {
        "note": "夹具数据，仅用于 JVM/平板 fake SDK 状态机验证；真车必须现场快照读回，不得以本夹具替代",
        "surround": 2,
        "eqMode": "CUSTOMIZE",
        "eqBands": [1, -1, -1, 1, 1, 1, 0, 0, 0],
        "loudness": 1,
        "smartVolume": 1,
        "volumeAdaptive": 0,
        "headrest": 0,
        "spatialEffect": 1,
        "soundSim": 10,
        "specField": 3,
        "sweetSpot": 0,
        "ssAdaptive": 1,
        "mediaFeature": 1,
        "interrupted_observed_state": {
            "note": "实车实测：原厂不会自动恢复；中断后 EQ 全 0、surround=3（本地 AI 2026-12-20 结论）",
            "surround": 3,
            "eqBands": [0, 0, 0, 0, 0, 0, 0, 0, 0],
        },
    }
    write_json(d / "oem_snapshot_fixture.json", snapshot)
    surround_policy = {
        "note": "默认 surround 策略（本地 AI 实车结论，2026-12-20）：s2 候选、s5 不建议、s1 需写平校验",
        "default_candidate": 2,
        "not_recommended": [5],
        "requires_flat_eq_write_and_readback": [1],
        "eq_activation": {
            "s1": "用户 9 段 EQ 生效；G2 实测实际在 s1，b0–b7 约 1:1（40 Hz–8 kHz），b8 无响应；"
                  "旧 seteq 与 Basic seteqbasic 等效；pin 时必须写平 9 段并逐段读回校验",
            "s2": "屏蔽用户 EQ（默认候选；仍写平并读回作冗余保险；不得以声学响应判 EQ 生效）",
            "s3": "屏蔽用户 EQ",
            "s5": "屏蔽用户 EQ；不建议作为默认值",
            "s7": "屏蔽用户 EQ",
        },
        "eq_scope": {
            "judgment_hz": [20, 8000],
            "note": ">10 kHz 不可信；Advanced/b8 无数据，不纳入判定",
        },
    }
    write_json(d / "surround_policy.json", surround_policy)
    cases = {
        "test": "T7",
        "section": "§5-7",
        "note": "状态机用 fake OEM SDK + fake AudioOutput + 可控时钟验证；原厂不会自动恢复（实测中断后 EQ 全 0、surround=3）；"
                "pin/读回/强杀恢复/路由切换/通话态真车项见 T7-realcar / T7-call",
        "cases": [
            {
                "id": "T7-1-pin-success",
                "steps": ["记录初始快照", "启动/打开引擎触发 pin", "校验写入序列与读回", "校验状态"],
                "criteria": [
                    "pin 前保存完整初始快照",
                    "9 段 EQ 写平（全 0）并逐段读回一致",
                    "surround 按策略写入并读回一致：默认候选 s2；s5 不建议；若选 s1 必须写平 9 段并读回校验",
                    "status 标记 pin 成功；未产生失败/回退",
                ],
            },
            {
                "id": "T7-1b-dirty-journal-startup-recovery",
                "steps": [
                    "构造脏 journal：上次会话未正常结束，持久化记录保留初始快照，fake SDK 处于中断后状态（EQ 全 0、surround=3）",
                    "模拟下次启动：新建引擎实例读取 dirty journal",
                    "检查恢复顺序与最终状态",
                ],
                "criteria": [
                    "启动检测到 dirty journal（原厂不会自动恢复，不能依赖原厂回滚）",
                    "在重新 pin 之前，先用 journal 中的初始快照恢复原厂状态（EQ/surround 等逐字段一致）",
                    "恢复完成后才允许执行新的 pin；调用序列含恢复证据",
                    "若 journal 损坏/缺失，必须安全失败并记录错误，不得静默覆盖原厂状态",
                ],
            },
            {
                "id": "T7-2-readback-mismatch-abort-restore",
                "steps": ["fake SDK 令某个读回值与写入不一致（分别覆盖 EQ 段/surround）", "触发 pin", "检查中止与恢复"],
                "criteria": [
                    "pin 必须中止（不得进入 3DA 输出/正常播放态）",
                    "按逆序/快照恢复初始值；最终 fake SDK 状态 == 初始快照",
                    "status.lastError/fallbackReason 非空且可诊断",
                    "未写出任何 3DA 包（packetsWritten == 0）",
                ],
            },
            {
                "id": "T7-3-normal-stop-restore",
                "steps": ["pin 成功", "正常 close()/stop()", "检查恢复"],
                "criteria": [
                    "恢复初始快照全部字段（逐字段相等）",
                    "恢复幂等：重复 close 不产生额外错误/重复破坏",
                    "恢复调用序列有日志/诊断证据",
                ],
            },
            {
                "id": "T7-4-force-kill-next-launch-recover",
                "steps": ["pin 成功（留下未清理会话/日志）", "模拟强杀：不调用 close 直接丢弃实例/终止进程（持久化状态保留，OEM 不会自动恢复）", "同一持久化 fake SDK 状态上新建引擎实例（模拟下次启动）", "检查恢复再 pin"],
                "criteria": [
                    "下次启动检测到未完成会话/脏 journal（原厂不会自动恢复）",
                    "先恢复初始快照，再执行新 pin",
                    "恢复后最终状态与初始快照一致；调用序列包含恢复证据",
                    "若实现依赖看门狗，额外验证看门狗在超时后恢复（真车）",
                ],
            },
            {
                "id": "T7-5-focus-loss-no-auto-resume",
                "steps": ["播放中", "触发失焦/暂停（AUDIOFOCUS_LOSS / LOSS_TRANSIENT 或 onPause）", "等待并检查输出", "归还焦点/回到前台", "检查是否自动续播"],
                "criteria": [
                    "失焦后输出停止：packetsWritten/已写帧数不再增长，状态为 paused",
                    "失焦期间无新包、无 underrun 累计异常",
                    "恢复焦点/前台后不得自动续播：帧数保持不增长，直到显式 play/start 调用",
                    "显式恢复后从暂停位置继续，无爆音",
                ],
            },
            {
                "id": "T7-6-route-switch-reconfigure",
                "steps": ["播放中先只调用 routeSet 写偏好（验证不即时生效）", "再触发 reconfigure/reload 切路由（如 3DA→2ch→3DA 或 routingMode 变更）", "检查 reconfigure 调用序列与状态"],
                "criteria": [
                    "routeSet 仅写偏好：不触发实际输出切换时不得声称切路由成功（若实现未接 reconfigure 则 FAIL）",
                    "触发 reconfigure/reload：旧 sink/track 停止并释放，再按新路由重新打开并播放",
                    "status().route 与当前实际输出一致",
                    "调用序列无重叠双写；无异常/崩溃；切换无爆音（click 指标）",
                ],
            },
        ],
        "fixtures": {"oem_snapshot": "oem_snapshot_fixture.json", "surround_policy": "surround_policy.json"},
        "realcar_extra": {
            "id": "T7-realcar",
            "device": "R3258H241597 Android 12 API 31",
            "criteria": [
                "真车原厂 SDK 快照/读回/恢复全部字段与现场快照一致；原厂不会自动恢复，依赖引擎 journal/恢复",
                "dirty journal 启动恢复、正常 stop 恢复、强杀后下次启动恢复均通过",
                "默认 surround 遵守策略：s2 候选、s5 不建议、s1 必须写平 9 段并读回校验",
                "EQ 声学判定限 20–8000 Hz（>10 kHz 不可信）；G2 实际在 s1：b0–b7 约 1:1（40 Hz–8 kHz），b8 无响应；"
                "仅 s1 下用户 EQ 生效；s2 屏蔽用户 EQ（s3/5/7 亦屏蔽）；旧 seteq 与 Basic seteqbasic 等效；"
                "Advanced/b8 无数据不纳入判定",
                "失焦暂停与恢复不自动续播；切路由必须 reconfigure/reload 实际重建 3DA/2ch 输出并出声正常",
            ],
        },
        "call_state": {
            "id": "T7-call",
            "status": "QUALIFIED_PENDING_REPRO",
            "status_text": "已定性、全链路待复现",
            "qualification": {
                "486_failure": "蓝牙通话态（MODE_IN_CALL / HFP Call ACTIVE），AudioPolicy 拒绝 3DA direct 输出，status -38",
                "487_behavior": "通话中瞬态回退不锁 failedThisBoot；挂断后 onRouteReallowed 重载当前曲并恢复 3DA",
            },
            "pending": "真车全链路复现：通话中瞬态回退不锁 + 挂断 onRouteReallowed 重载 + 恢复 3DA",
            "criteria": [
                "通话中瞬态回退：route=2CH 且不锁死 failedThisBoot（可诊断原因 in-call/direct-out-refused）",
                "挂断触发 onRouteReallowed → 重新加载当前曲 → 恢复 route=3DA",
                "不得用平板/推断结果替代真车全链路复现证据",
            ],
        },
    }
    write_json(d / "lifecycle_cases.json", cases)
    for rel in ["T7/oem_snapshot_fixture.json", "T7/surround_policy.json", "T7/lifecycle_cases.json"]:
        mf.add_file(rel)
    mf.add_vector({
        "id": "V-T7-lifecycle", "test": "T7",
        "files": ["T7/oem_snapshot_fixture.json", "T7/surround_policy.json", "T7/lifecycle_cases.json"],
        "criteria": "7 个 fake 状态机用例（含 dirty journal 启动恢复）全 PASS；T7-realcar/T7-call 单独标记；原厂不会自动恢复",
    })


def gen_t8(out: Path, mf: Manifest) -> None:
    d = out / "T8"
    cfg = {
        "test": "T8",
        "section": "§7-1",
        "description": "氛围全关时与 12ch 直通逐字节一致",
        "ambience": {
            "enabled": False,
            "aux": [{"index": i, "enabled": False, "wetDb": -20.0} for i in range(12, 16)],
            "dryWetTransitionMs": 200.0,
        },
        "matrix": matrix_json(default_matrix()),
        "reference_vectors": {
            "one_packet": "T1/expected_12ch_dither_off.pkt",
            "two_packets": "T5/expected_12ch_bypass_2pkts_dither_off.pkt",
            "inputs": ["T1/input_16ch_default.f32", "T5/input_16ch_bypass_2048f.f32"],
        },
        "criteria": {"packet_bytes": PACKET_BYTES, "byte_diff": 0, "max_abs_lsb_diff": 0},
    }
    write_json(d / "ambience_off_config.json", cfg)
    mf.add_file("T8/ambience_off_config.json")
    mf.add_vector({
        "id": "V-T8-ambience-off-identity", "test": "T8",
        "files": ["T8/ambience_off_config.json", "T1/expected_12ch_dither_off.pkt",
                  "T5/expected_12ch_bypass_2pkts_dither_off.pkt"],
        "criteria": "氛围/AUX 全关：输出与 12ch 直通逐字节一致（0 byte diff / 0 LSB / 44472 B 包）",
    })


def gen_t9(out: Path, mf: Manifest) -> None:
    d = out / "T9"
    # 参考信号：主路径与 AUX 注入同一 997Hz 正弦（-20 dBFS 峰值 0.1）
    frames = sine_frame16(2048, {0: (997.0, 0.1), 1: (997.0, 0.1), 12: (997.0, 0.1),
                                 13: (997.0, 0.1), 14: (997.0, 0.1), 15: (997.0, 0.1)})
    write_f32(d / "input_aux_ref_2048f.f32", frames)
    # 冲激：ch12 AUX 冲激，用于早期反射 10–40 ms
    imp = [[0.0] * IN_CHANNELS for _ in range(1024)]
    imp[16][12] = 0.5
    write_f32(d / "input_aux_impulse_1024f.f32", imp)
    # 低频单声道测试：L=R=60Hz+100Hz，4096 帧（~85 ms）
    low = []
    for f in range(4096):
        v = 0.15 * math.sin(2.0 * math.pi * 60.0 * f / FS) + 0.15 * math.sin(2.0 * math.pi * 100.0 * f / FS)
        fr = [0.0] * IN_CHANNELS
        fr[0] = v
        fr[1] = v
        low.append(fr)
    write_f32(d / "input_mono_low_4096f.f32", low)
    # 热输入（多音，峰值约 -3 dBFS），用于削波/峰值上限
    hot = []
    for f in range(2048):
        fr = [0.0] * IN_CHANNELS
        for c in range(12):
            fr[c] = 0.1 * math.sin(2.0 * math.pi * (400.0 + 173.0 * c) * f / FS)
        hot.append(fr)
    write_f32(d / "input_aux_hot_2048f.f32", hot)
    cases = {
        "test": "T9",
        "section": "§7-2",
        "description": "任一 AUX 打开：无削波、无爆音、无单声道严重抵消；AUX 湿声比主声低 15–25 dB；短早期反射 10–40 ms；输出峰值上限 -1 dBFS；120 Hz 以下单声道",
        "semantic_config": "AUX 开关/湿声量字段需在绑定分支 API 时映射；不假设物理喇叭映射",
        "cases": [
            {"id": "aux12_only", "enabled_aux": [12], "wetDb_target": -20.0},
            {"id": "aux13_only", "enabled_aux": [13], "wetDb_target": -20.0},
            {"id": "aux14_only", "enabled_aux": [14], "wetDb_target": -20.0},
            {"id": "aux15_only", "enabled_aux": [15], "wetDb_target": -20.0},
            {"id": "aux_all", "enabled_aux": [12, 13, 14, 15], "wetDb_target": -20.0},
        ],
        "inputs": {
            "wet_dry_ref": "input_aux_ref_2048f.f32",
            "impulse": "input_aux_impulse_1024f.f32",
            "mono_low": "input_mono_low_4096f.f32",
            "hot": "input_aux_hot_2048f.f32",
        },
        "acoustic_judgment_range_hz": [20, 8000],
        "acoustic_scope_note": "实车声学判定限 20–8000 Hz（>10 kHz 不可信）；离线合成信号可按全频分析但结论需标注频段",
        "criteria": {
            "wet_dry_db_min": -25.0,
            "wet_dry_db_max": -15.0,
            "early_reflection_ms_min": 10.0,
            "early_reflection_ms_max": 40.0,
            "early_reflection_pre_energy_db_max": -60.0,
            "early_reflection_principal_tap_rel_db_min": -20.0,
            "peak_dbfs_max": -1.0,
            "true_peak_dbtp_max": -1.0,
            "click_max_delta_factor": 1.2,
            "mono_below_120hz_side_to_mid_db_max": -20.0,
            "mono_below_120hz_corr_min": 0.98,
            "mono_below_120hz_loss_db_max": 1.0,
            "note": "热输入下峰值不得超过 -1 dBFS；切换/起播窗口按 click 指标判定无爆音",
        },
    }
    write_json(d / "aux_cases.json", cases)
    for rel in [
        "T9/input_aux_ref_2048f.f32", "T9/input_aux_impulse_1024f.f32",
        "T9/input_mono_low_4096f.f32", "T9/input_aux_hot_2048f.f32", "T9/aux_cases.json",
    ]:
        mf.add_file(rel)
    mf.add_vector({
        "id": "V-T9-aux-quality", "test": "T9",
        "files": ["T9/input_aux_ref_2048f.f32", "T9/input_aux_impulse_1024f.f32",
                  "T9/input_mono_low_4096f.f32", "T9/input_aux_hot_2048f.f32", "T9/aux_cases.json"],
        "criteria": "湿/干 -25..-15 dB；早期反射 10–40 ms；峰值 ≤-1 dBFS；<120Hz side/mid ≤-20 dB 且相关 ≥0.98；无爆音/削波",
    })


def gen_t10(out: Path, mf: Manifest) -> None:
    d = out / "T10"
    frames = sine_frame16(1024, {0: (997.0, 0.1), 1: (997.0, 0.1)})
    write_f32(d / "input_sine997_1024f.f32", frames)
    cfg = {
        "test": "T10",
        "section": "§7-3",
        "description": "预设切换平滑；A/B 响度差 ≤1 LU 再交人耳判断；干/湿 A/B 过渡 150–300 ms",
        "input": "input_sine997_1024f.f32",
        "presets": {
            "A_flat": {"channels": [{"index": i, "gainDb": 0.0, "polarity": 1, "delayMs": 0.0, "peq": []} for i in range(16)]},
            "B_peq": {"channels": [
                {"index": 0, "gainDb": 0.0, "polarity": 1, "delayMs": 0.0,
                 "peq": [{"type": "PK", "fcHz": 1000.0, "gainDb": 3.0, "q": Q_DEFAULT_PEAK}]},
                {"index": 1, "gainDb": 0.0, "polarity": 1, "delayMs": 0.0,
                 "peq": [{"type": "PK", "fcHz": 1000.0, "gainDb": 3.0, "q": Q_DEFAULT_PEAK}]},
            ]},
            "B_ambience_on": {"ambience": {"enabled": True, "aux": [{"index": 12, "enabled": True, "wetDb": -20.0}]}},
        },
        "sequence": [
            {"from": "A_flat", "to": "B_peq", "at_block": 100, "measure_transition_ms": True},
            {"from": "B_peq", "to": "B_ambience_on", "at_block": 400, "measure_transition_ms": True},
            {"from": "B_ambience_on", "to": "A_flat", "at_block": 700, "measure_transition_ms": True},
        ],
        "acoustic_judgment_range_hz": [20, 8000],
        "acoustic_scope_note": "实车声学 A/B 判定限 20–8000 Hz（>10 kHz 不可信）；LUFS 仍按 BS.1770-4 全频计量",
        "criteria": {
            "transition_ms_min": 150.0,
            "transition_ms_max": 300.0,
            "click_max_delta_factor": 1.2,
            "lufs_ab_diff_lu_max": 1.0,
            "peak_dbfs_max": -1.0,
            "no_zero_run_ms_max": 1.0,
            "note": "A/B 响度用同一输入、同一时长（≥10 s）分别积分测量；|LUFS(A)-LUFS(B)| ≤1.0 LU 才可进入听感 A/B",
        },
    }
    write_json(d / "preset_switch_cases.json", cfg)
    for rel in ["T10/input_sine997_1024f.f32", "T10/preset_switch_cases.json"]:
        mf.add_file(rel)
    mf.add_vector({
        "id": "V-T10-preset-smoothness", "test": "T10",
        "files": ["T10/input_sine997_1024f.f32", "T10/preset_switch_cases.json"],
        "criteria": "过渡 150–300 ms；无爆音；|ΔLUFS|≤1.0 LU；峰值 ≤-1 dBFS",
    })


def gen_t11(out: Path, mf: Manifest) -> None:
    d = out / "T11"
    amp = 10.0 ** (-1.0 / 20.0)  # -1 dBFS 峰值
    frames = sine_frame16(1024, {c: (997.0, amp) for c in range(12)})
    write_f32(d / "input_overload_1024f.f32", frames)
    burst = []
    for f in range(4096):
        on = (f % 1024) < 512
        fr = [0.0] * IN_CHANNELS
        if on:
            for c in range(12):
                fr[c] = amp * math.sin(2.0 * math.pi * 997.0 * f / FS)
        burst.append(fr)
    write_f32(d / "input_overload_burst_4096f.f32", burst)
    cfg = {
        "test": "T11",
        "section": "§7-4",
        "description": "限幅器 +6 dB 过载测试：输出不超过 ceiling (-1 dBFS)",
        "ceiling_dbfs": -1.0,
        "ceiling_linear": 10.0 ** (-1.0 / 20.0),
        "preset_gain_db": 6.0,
        "overload_db": 6.0,
        "inputs": {
            "steady": "input_overload_1024f.f32",
            "burst": "input_overload_burst_4096f.f32",
        },
        "note": "输入峰值 -1 dBFS + 预设 +6 dB = 内部 +5 dBFS（相对 ceiling -1 dBFS 过载 +6 dB）",
        "criteria": {
            "max_sample_peak_dbfs": -1.0,
            "true_peak_dbtp_max": -1.0,
            "samples_over_ceiling_max": 0,
            "overshoot_db_max": 0.0,
            "nonfinite_samples_max": 0,
            "dc_offset_abs_max": 0.01,
            "post_overload_return_overshoot_db_max": 0.0,
        },
    }
    write_json(d / "overload_config.json", cfg)
    for rel in ["T11/input_overload_1024f.f32", "T11/input_overload_burst_4096f.f32", "T11/overload_config.json"]:
        mf.add_file(rel)
    mf.add_vector({
        "id": "V-T11-limiter-overload", "test": "T11",
        "files": ["T11/input_overload_1024f.f32", "T11/input_overload_burst_4096f.f32", "T11/overload_config.json"],
        "criteria": "+6 dB 过载下 max sample peak ≤ -1.0 dBFS、true peak ≤ -1.0 dBTP、越 ceiling 样本数=0、无 NaN/DC 偏移",
    })


def gen_t12(out: Path, mf: Manifest) -> None:
    d = out / "T12"
    duration_s = 600
    block = 256
    total_blocks = duration_s * FS // block  # 112500
    events = []
    # 每 20 s 一个 slot：切歌 30 次；每 10 s 切预设 60 次；每 10 s 偏移 5 s 开关氛围 60 次
    song_idx = 0
    for slot in range(0, duration_s, 20):
        events.append({
            "time_s": float(slot), "block": slot * FS // block, "type": "song_change",
            "song_index": song_idx, "freq_hz": 440.0 + 37.0 * (song_idx % 12),
            "reset_input_stage": True,
        })
        song_idx += 1
        events.append({
            "time_s": slot + 10.0, "block": (slot + 10) * FS // block, "type": "song_change",
            "song_index": song_idx, "freq_hz": 440.0 + 37.0 * (song_idx % 12),
            "reset_input_stage": True,
        })
        song_idx += 1
    for t in range(0, duration_s, 10):
        events.append({
            "time_s": float(t) + 3.0, "block": (t * FS + 3 * FS) // block, "type": "preset_switch",
            "preset": "B_peq" if (t // 10) % 2 == 1 else "A_flat",
        })
        events.append({
            "time_s": float(t) + 5.0, "block": (t * FS + 5 * FS) // block, "type": "ambience_toggle",
            "enabled": (t // 10) % 2 == 0,
        })
    events.sort(key=lambda e: e["time_s"])
    schedule = {
        "test": "T12",
        "section": "§7-5",
        "description": "连续 10 分钟切歌 / 切预设 / 开关氛围，无累积爆音和延迟漂移",
        "sample_rate": FS,
        "block_frames": block,
        "duration_s": duration_s,
        "total_blocks": total_blocks,
        "expected_packets": total_blocks * block // 1024,
        "marker": {
            "channel": 11,
            "period_s": 1.0,
            "amplitude": 0.25,
            "note": "ch11 作为干路标记通道：所有预设保持 gain=0/delay=0，不参与切换；仅用于测量延迟漂移",
        },
        "events": events,
        "criteria": {
            "pop_violations_max": 0,
            "delay_drift_samples_max": 1,
            "max_delay_deviation_samples": 1,
            "peak_dbfs_max": -1.0,
            "nonfinite_samples_max": 0,
            "exceptions_max": 0,
            "packets_exact": total_blocks * block // 1024,
            "note": "每个事件窗口按 click 指标判定；延迟漂移由每秒标记脉冲峰值位置相对基线计算",
        },
    }
    write_json(d / "soak_schedule.json", schedule)
    mf.add_file("T12/soak_schedule.json")
    mf.add_vector({
        "id": "V-T12-10min-switching-soak", "test": "T12",
        "files": ["T12/soak_schedule.json"],
        "criteria": "10 min（112500 blocks / 28125 packets）：popViolations=0、延迟漂移 ≤1 sample、峰值 ≤-1 dBFS、无异常/NaN",
    })


def gen_cap(out: Path, mf: Manifest) -> None:
    d = out / "CAP"
    gaps = {
        "test": "CAP",
        "section": "§5-1 / 实车采集缺口",
        "note": "本地 AI 实车结论（2026-12-20，v1.2 更新）：CAP-150 仍 BLOCKED；CAP-12CH 存在性已验、回采未做；不得以旁证或存在性结果替代完整回采/150 包自检",
        "items": [
            {
                "id": "CAP-150",
                "title": "150 包启动自检",
                "status": "BLOCKED",
                "current_evidence": "实车仅做过 66 包 / 122,298 帧 / 2.55 s、underruns=0、随后 -101 的旁证；无合法包样本/sha",
                "required_for_pass": [
                    "真车连续写 150 包（≈3.13 s）underrun=0、无短写",
                    "合法包样本与 sha256 锁定",
                    "selfTest().passed=true（3DA 路由）",
                ],
            },
            {
                "id": "CAP-12CH",
                "title": "12ch 逐通道存在性 / 回采",
                "status": "EXISTENCE_VERIFIED_CAPTURE_PENDING",
                "status_text": "存在性已验、回采未做",
                "existence_verified": True,
                "existence_evidence": "p22 scan 34 s 验证 12 路逐通道均有声，包长 44,472 B；仅存在性，不证明 25 喇叭物理映射/延时",
                "capture_done": False,
                "current_evidence": "p22 scan 34 s：12/12 路有声、44,472 B；无 12ch 采集通路，完整回采未做",
                "required_for_pass": [
                    "建立 12ch 采集通路（外置校准麦/回采链路）",
                    "12/12 通道可辨且顺序与 FL FR FC LFE BL BR SL SR TFL TFR TBL TBR 一致",
                    "判定频段 20–8000 Hz（>10 kHz 不可信）",
                    "不得把存在性扫描当作完整回采/物理映射/延时验收",
                ],
            },
        ],
    }
    write_json(d / "capture_gaps.json", gaps)
    mf.add_file("CAP/capture_gaps.json")
    mf.add_vector({
        "id": "V-CAP-realcar-gaps", "test": "CAP",
        "files": ["CAP/capture_gaps.json"],
        "criteria": "CAP-150 仍 BLOCKED；CAP-12CH 存在性已验（p22 scan 34 s、12 路有声、44,472 B）、回采未做",
    })


def gen_ref(out: Path, mf: Manifest) -> None:
    d = out / "REF"
    ref = {
        "test": "REF",
        "title": "16ch 3DA 实验协议参考（不改变 12ch 输出测试）",
        "status": "reference_only",
        "note": "16ch 实验协议仅作参考，不用于主输出；主输出始终 12ch 3DA16 44,472 B 包，所有 T1–T12 判定仍按 12ch 输出",
        "protocol": {
            "packet_bytes": 52704,
            "frames": 1647,
            "total_chans": 12,
            "buses": "B0–B11 + O0–O3（16 路内部母线）",
            "note": "totalChans 必须写 12；16ch 仅内部研究/参考，不改变 12ch 主输出",
        },
        "related_db": ["VEH-AUDIO-003", "CON-AUDIO-021", "CON-DSP-001", "PND-AUDIO-010"],
    }
    write_json(d / "16ch_experimental_protocol.json", ref)
    mf.add_file("REF/16ch_experimental_protocol.json")
    mf.add_vector({
        "id": "V-REF-16ch-experimental-protocol", "test": "REF",
        "files": ["REF/16ch_experimental_protocol.json"],
        "criteria": "参考项：52,704 B / 1647 帧 / totalChans=12 / B0–B11+O0–O3；不改变 12ch 输出测试",
    })


def main() -> int:
    ap = argparse.ArgumentParser(description="Generate 16ch internal-bus QA reference vectors")
    ap.add_argument("--out", default=str(Path(__file__).resolve().parent / "vectors"),
                    help="output directory (default: ./vectors)")
    ap.add_argument("--quiet", action="store_true")
    args = ap.parse_args()

    self_test_models()

    out = Path(args.out).resolve()
    out.mkdir(parents=True, exist_ok=True)
    mf = Manifest(out)
    gen_t1(out, mf)
    gen_t2(out, mf)
    gen_t3(out, mf)
    gen_t4(out, mf)
    gen_t5(out, mf)
    gen_t6(out, mf)
    gen_t7(out, mf)
    gen_t8(out, mf)
    gen_t9(out, mf)
    gen_t10(out, mf)
    gen_t11(out, mf)
    gen_t12(out, mf)
    gen_cap(out, mf)
    gen_ref(out, mf)

    manifest = {
        "schema": "qa.16ch-bus.vectors.v1",
        "generated_by": "tools/qa/16ch-bus/gen_vectors.py",
        "baseline_commit": "ee007cb1c374fdad0fd6e9776dfdb94fec7910a1",
        "constants": {
            "sample_rate": FS,
            "in_channels": IN_CHANNELS,
            "out_channels": OUT_CHANNELS,
            "packet_bytes": PACKET_BYTES,
            "payload_frames": PAYLOAD_FRAMES,
            "header_bytes": HEADER_BYTES,
            "magic": f"0x{MAGIC:08X}",
            "default_dither_seed": f"0x{DEFAULT_SEED:08X}",
            "channel_names": CHANNEL_NAMES,
            "ext_names": EXT_NAMES,
        },
        "formats": {
            "f32": "little-endian float32, interleaved frames x channels",
            "pkt": "3DA16 44,472 B packet: 19,896 B header + 1024 frames x 12ch PCM16 LE",
        },
        "total_bytes": sum(v["bytes"] for v in mf.files.values()),
        "files": mf.files,
        "vectors": mf.vectors,
    }
    write_json(out / "manifest.json", manifest)

    if not args.quiet:
        print(f"vectors written to {out}")
        print(f"files={len(mf.files)} total_bytes={manifest['total_bytes']}")
        for v in mf.vectors:
            print(f"  {v['id']}: {v.get('criteria', '')}")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
