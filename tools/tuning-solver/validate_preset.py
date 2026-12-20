#!/usr/bin/env python3
"""校验 tuning-solver 输出的 TuningPreset JSON：schema、取值域、单位、守卫与扩展字段。

用途：验收 tools/tuning-solver 输出（含 preamp/limiter/autoEq/vocalRider 扩展）与现有
      EngineModels.kt TuningPreset/PresetMeta 的向后兼容性；可选 --report 交叉校验求解报告。
输入：preset JSON（位置参数）；可选 --report solver_report.json
输出：stdout JSON 校验结果；exit 0=通过，1=失败。
用法：python3 validate_preset.py samples/r597_candidate_preset.json --report samples/r597_solver_report.json
"""
from __future__ import annotations

import argparse
import json
import math
import re
import sys
from pathlib import Path

HERE = Path(__file__).resolve().parent
if str(HERE) not in sys.path:
    sys.path.insert(0, str(HERE))

import curve_guard as cg  # noqa: E402

CABIN10_HZ = cg.CABIN10_HZ
CHANNEL_NAMES = ["FL", "FR", "FC", "LFE", "BL", "BR", "SL", "SR", "TFL", "TFR", "TBL", "TBR"]
PEQ_TYPES = {"PK", "LS", "HS", "HP", "LP"}
STRATEGIES = {"exact", "natural", "grid"}
TOP_LEVEL_BASE = {"schemaVersion", "id", "channels", "crossover", "upmix", "compensation", "guards", "meta"}
TOP_LEVEL_EXT = {"preampDb", "limiter", "autoEq", "vocalRider"}
TOP_LEVEL_ALL = TOP_LEVEL_BASE | TOP_LEVEL_EXT
META_KEYS = {"name", "source", "seat", "createdAt", "factoryBaselineHash"}


def num(x):
    return isinstance(x, (int, float)) and not isinstance(x, bool) and math.isfinite(x)


class Validator:
    def __init__(self):
        self.errors = []
        self.warnings = []
        self.checks = {}

    def err(self, path, msg, actual=None):
        self.errors.append({"path": path, "message": msg, "actual": actual})

    def warn(self, path, msg, actual=None):
        self.warnings.append({"path": path, "message": msg, "actual": actual})

    def require_obj(self, obj, path):
        if not isinstance(obj, dict):
            self.err(path, "应为 object", type(obj).__name__)
            return False
        return True

    def require_num(self, obj, key, path, lo=None, hi=None, unit=None, lo_open=False, hi_open=False):
        p = f"{path}.{key}" if path else key
        if not isinstance(obj, dict) or key not in obj:
            self.err(p, f"缺失必填数值字段{f'（{unit}）' if unit else ''}")
            return None
        v = obj.get(key)
        if not num(v):
            self.err(p, f"应为有限数值{f'（{unit}）' if unit else ''}", v)
            return None
        if lo is not None and (v < lo if not lo_open else v <= lo):
            self.err(p, f"低于下界 {lo} {unit or ''}".strip(), v)
        if hi is not None and (v > hi if not hi_open else v >= hi):
            self.err(p, f"高于上界 {hi} {unit or ''}".strip(), v)
        return float(v)

    def require_bool(self, obj, key, path):
        p = f"{path}.{key}" if path else key
        if not isinstance(obj, dict) or key not in obj:
            self.err(p, "缺失必填布尔字段")
            return None
        v = obj.get(key)
        if not isinstance(v, bool):
            self.err(p, "应为 bool", v)
            return None
        return v

    def require_str(self, obj, key, path):
        p = f"{path}.{key}" if path else key
        if not isinstance(obj, dict) or key not in obj:
            self.err(p, "缺失必填字符串字段")
            return None
        v = obj.get(key)
        if not isinstance(v, str):
            self.err(p, "应为 string", v)
            return None
        return v


def validate_peq_band(v, path, vdr: Validator, auto_eq: bool = False):
    if not vdr.require_obj(v, path):
        return
    typ = vdr.require_str(v, "type", path)
    if typ is not None and typ.upper() not in PEQ_TYPES:
        vdr.err(f"{path}.type", f"未知滤波类型（允许 {sorted(PEQ_TYPES)}）", typ)
    fc = vdr.require_num(v, "fcHz", path, lo=0.0, hi=24000.0, unit="Hz", lo_open=True, hi_open=True)
    if fc is not None and auto_eq and fc > 20000.0:
        vdr.err(f"{path}.fcHz", "AutoEQ 频点须 ∈ (0,20000] Hz", fc)
    g = vdr.require_num(v, "gainDb", path, lo=-24.0, hi=12.0, unit="dB")
    q = vdr.require_num(v, "q", path, lo=0.1, hi=3.0, unit="无量纲")
    if typ is not None and typ.upper() in ("HP", "LP") and q is not None:
        if abs(q - cg.BUTTERWORTH_Q) > 1e-9:
            vdr.warn(f"{path}.q", "HP/LP 建议使用 EngineSpec.BUTTERWORTH_Q=0.7071067811865476", q)


def validate_preset(preset):
    v = Validator()
    if not v.require_obj(preset, "$"):
        return v

    # ---------- schema / 顶层 ----------
    keys = set(preset.keys())
    missing_base = sorted(TOP_LEVEL_BASE - keys)
    missing_ext = sorted(TOP_LEVEL_EXT - keys)
    unknown = sorted(keys - TOP_LEVEL_ALL)
    if missing_base:
        v.err("$", f"缺少现有 TuningPreset 必填字段: {missing_base}")
    if missing_ext:
        v.err("$", f"缺少扩展字段: {missing_ext}")
    if unknown:
        v.warn("$", f"存在未声明顶层字段（旧引擎会忽略）: {unknown}")
    v.checks["schema_top_level"] = {
        "passed": not (missing_base or missing_ext),
        "base_fields": sorted(TOP_LEVEL_BASE),
        "extension_fields": sorted(TOP_LEVEL_EXT),
        "missing_base": missing_base,
        "missing_extension": missing_ext,
        "unknown": unknown,
    }

    if preset.get("schemaVersion") != 1:
        v.err("schemaVersion", "必须为 1（EngineSpec.PRESET_SCHEMA_VERSION）", preset.get("schemaVersion"))
    if not isinstance(preset.get("id"), str) or not preset.get("id"):
        v.err("id", "必须为非空 string", preset.get("id"))

    # ---------- 现有契约字段（严格按 EngineModels.kt） ----------
    # channels
    channels = preset.get("channels")
    if not isinstance(channels, list):
        v.err("channels", "应为 12 路数组", type(channels).__name__)
        channels = []
    if len(channels) != 12:
        v.err("channels", "必须为 12 路", len(channels))
    seen = set()
    for i, ch in enumerate(channels):
        p = f"channels[{i}]"
        if not v.require_obj(ch, p):
            continue
        idx = ch.get("index")
        if not isinstance(idx, int) or isinstance(idx, bool) or not (0 <= idx < 12):
            v.err(f"{p}.index", "index 必须为 0..11 整数", idx)
        elif idx in seen:
            v.err(f"{p}.index", "index 重复", idx)
        else:
            seen.add(idx)
        # 契约建议 -12..+6；越界按 warning（最终受守卫/limiter），但类型必须有限数值
        if "gainDb" in ch:
            if not num(ch["gainDb"]):
                v.err(f"{p}.gainDb", "应为有限数值（dB）", ch["gainDb"])
            elif not (-12.0 <= ch["gainDb"] <= 6.0):
                v.warn(f"{p}.gainDb", "超出建议范围 [-12,+6] dB", ch["gainDb"])
        else:
            v.err(f"{p}.gainDb", "缺失（旧契约默认 0.0）")
        d = v.require_num(ch, "delayMs", p, lo=0.0, hi=20.0, unit="ms")
        if "polarity" in ch:
            if ch["polarity"] not in (1, -1):
                v.err(f"{p}.polarity", "polarity 只允许 +1/-1", ch["polarity"])
        else:
            v.err(f"{p}.polarity", "缺失（旧契约默认 1）")
        if not isinstance(ch.get("mute"), bool):
            v.err(f"{p}.mute", "mute 应为 bool", ch.get("mute"))
        peq = ch.get("peq")
        if not isinstance(peq, list):
            v.err(f"{p}.peq", "peq 应为数组", type(peq).__name__)
        else:
            if len(peq) > 20:
                v.warn(f"{p}.peq", "peq 段数 > 20", len(peq))
            for j, b in enumerate(peq):
                validate_peq_band(b, f"{p}.peq[{j}]", v, auto_eq=False)
    if seen != set(range(12)):
        v.err("channels", f"通道索引未完整覆盖 0..11，实际={sorted(seen)}")

    crossover = preset.get("crossover")
    if v.require_obj(crossover, "crossover"):
        if crossover.get("type") != "LR24":
            v.warn("crossover.type", "目前只实现 LR24", crossover.get("type"))
        v.require_num(crossover, "hpHz", "crossover", lo=60.0, hi=200.0, unit="Hz")
        v.require_num(crossover, "lpHz", "crossover", lo=60.0, hi=200.0, unit="Hz")
        v.require_num(crossover, "lfeLpHz", "crossover", lo=60.0, hi=200.0, unit="Hz")
        sat = crossover.get("satellitesLpHz")
        if sat is not None and (not num(sat) or not (60.0 <= sat <= 200.0)):
            v.err("crossover.satellitesLpHz", "应为 null 或 60..200 Hz", sat)

    upmix = preset.get("upmix")
    if v.require_obj(upmix, "upmix"):
        if upmix.get("mode") not in ("off", "safe"):
            v.err("upmix.mode", "只允许 off/safe", upmix.get("mode"))
        v.require_num(upmix, "widthDb", "upmix", lo=0.0, hi=3.0, unit="dB")
        if upmix.get("heightMode") not in ("off", "decorrelated"):
            v.err("upmix.heightMode", "只允许 off/decorrelated", upmix.get("heightMode"))

    comp = preset.get("compensation")
    if v.require_obj(comp, "compensation"):
        v.require_bool(comp, "enable", "compensation")
        if comp.get("speedLevel") not in (0, 3, 6):
            v.err("compensation.speedLevel", "只允许 0/3/6 dB 三档", comp.get("speedLevel"))
        v.require_bool(comp, "volumeCompEnabled", "compensation")

    guards = preset.get("guards")
    caps = cg.GuardCfg()
    if v.require_obj(guards, "guards"):
        cc = v.require_num(guards, "capCurveDb", "guards", lo=0.1, hi=24.0, unit="dB")
        sh = v.require_num(guards, "capSideHardDb", "guards", lo=0.1, hi=12.0, unit="dB")
        ss = v.require_num(guards, "capSideSoftDb", "guards", lo=0.0, hi=12.0, unit="dB")
        cm = v.require_num(guards, "capModalDb", "guards", lo=0.1, hi=24.0, unit="dB")
        if sh is not None and ss is not None and ss > sh:
            v.err("guards.capSideSoftDb", "软线不能高于硬线", f"{ss}>{sh}")
        if all(x is not None for x in (cc, sh, ss, cm)):
            caps = cg.GuardCfg(cc, sh, ss, cm)

    meta = preset.get("meta")
    if v.require_obj(meta, "meta"):
        extra_meta = sorted(set(meta.keys()) - META_KEYS)
        if extra_meta:
            v.err("meta", f"PresetMeta 不得增加字段: {extra_meta}")
        for k in ("name", "source", "seat", "createdAt", "factoryBaselineHash"):
            v.require_str(meta, k, "meta")
        if isinstance(meta.get("createdAt"), str) and meta["createdAt"]:
            if not re.match(r"^\d{4}-\d{2}-\d{2}T\d{2}:\d{2}", meta["createdAt"]):
                v.warn("meta.createdAt", "建议 ISO-8601 时间", meta["createdAt"])

    # ---------- 扩展字段 ----------
    preamp = v.require_num(preset, "preampDb", "", lo=-24.0, hi=12.0, unit="dB")
    if isinstance(preamp, (int, float)) and preamp > 0.0:
        v.warn("preampDb", "生产预设建议 <= 0 dB（headroom 余量）", preamp)

    limiter = preset.get("limiter")
    if v.require_obj(limiter, "limiter"):
        v.require_num(limiter, "thresholdDb", "limiter", lo=-24.0, hi=0.0, unit="dBFS")

    auto_eq = preset.get("autoEq")
    auto_bands = []
    amount = None
    auto_eq_name = None
    auto_eq_preamp = None
    auto_eq_preamp_effective = None
    strategy = None
    if v.require_obj(auto_eq, "autoEq"):
        enabled = v.require_bool(auto_eq, "enabled", "autoEq")
        name = v.require_str(auto_eq, "name", "autoEq")
        if name is not None:
            auto_eq_name = name
            if name == "":
                v.warn("autoEq.name", "未设置 AutoEQ 文件名（name 仅作文件名，不承载档位）")
            else:
                if "/" in name or "\\" in name or ".." in name or name != name.strip():
                    v.err("autoEq.name", "name 只作 AutoEQ 文件名（basename，不得含路径/首尾空白）", name)
                if name.strip().lower() in STRATEGIES or name.strip() in ("精确", "自然", "网格"):
                    v.err("autoEq.name", "name 只作 AutoEQ 文件名，不承载档位（档位由 strategy 表达）", name)
        amount = v.require_num(auto_eq, "amount", "autoEq", lo=0.0, hi=1.0, unit="无量纲 [0,1]")
        strategy = auto_eq.get("strategy")
        if strategy not in STRATEGIES:
            v.err("autoEq.strategy", f"只允许 {sorted(STRATEGIES)}，默认 exact", strategy)
        auto_eq_preamp = v.require_num(auto_eq, "preampDb", "autoEq", lo=-24.0, hi=12.0, unit="dB")
        if auto_eq_preamp is not None:
            if auto_eq_preamp > 0.0:
                v.warn("autoEq.preampDb", "AutoEQ 层内 preampDb 建议 <= 0 dB（headroom 余量）", auto_eq_preamp)
            if amount is not None:
                if amount == 0.0:
                    auto_eq_preamp_effective = 0.0
                    if auto_eq_preamp != 0.0:
                        v.err("autoEq.preampDb", "amount=0 时层内 preampDb 必须一并归零（写 0.0）", auto_eq_preamp)
                else:
                    auto_eq_preamp_effective = auto_eq_preamp * amount
                    if abs(auto_eq_preamp_effective) < 1e-12:
                        auto_eq_preamp_effective = 0.0
        bands = auto_eq.get("bands")
        if not isinstance(bands, list):
            v.err("autoEq.bands", "应为 PeqBand 数组", type(bands).__name__)
            bands = []
        if len(bands) > 20:
            v.err("autoEq.bands", "最多 20 段（方案 §3.5 防过拟合上限）", len(bands))
        for i, b in enumerate(bands):
            validate_peq_band(b, f"autoEq.bands[{i}]", v, auto_eq=True)
        if bands and strategy == "exact":
            hz_set = [b.get("fcHz") for b in bands if isinstance(b, dict)]
            if len(bands) == 10 and all(num(x) for x in hz_set):
                matched = sum(1 for x in hz_set if any(abs(float(x) - h) <= 0.01 for h in CABIN10_HZ))
                if matched != 10:
                    v.warn("autoEq.bands", "exact 策略 10 段未完全落在 CABIN10_HZ 网格", hz_set)
        auto_bands = [
            cg.PeqBand(str(b.get("type", "PK")).upper(), float(b["fcHz"]), float(b["gainDb"]), float(b["q"]))
            for b in bands if isinstance(b, dict) and all(k in b for k in ("fcHz", "gainDb", "q"))
        ]

    vr = preset.get("vocalRider")
    if v.require_obj(vr, "vocalRider"):
        extra_vr = sorted(set(vr.keys()) - {"enabled", "amount"})
        if extra_vr:
            v.err("vocalRider", "只保留 enabled/amount（仅契约与 JSON 透传、不进实时链、不影响音频）",
                  extra_vr)
        vr_enabled = v.require_bool(vr, "enabled", "vocalRider")
        vr_amount = v.require_num(vr, "amount", "vocalRider", lo=0.0, hi=1.0, unit="无量纲 [0,1]")

    # ---------- 单位/有效增益/守卫 ----------
    effective_bands = []
    if amount is not None:
        if amount == 0.0:
            effective_bands = [cg.PeqBand(b.type, b.fcHz, 0.0, b.q) for b in auto_bands]
        else:
            effective_bands = [cg.PeqBand(b.type, b.fcHz, b.gainDb * amount, b.q) for b in auto_bands]
    else:
        effective_bands = list(auto_bands)

    # amount=0 逐位旁路检查：有效 AutoEQ 响应在全部探测点为精确 0.0
    bypass_zero = True
    max_abs_zero = 0.0
    if amount == 0.0:
        for hz in cg.PROBE_HZ:
            g = cg.profile_gain_db(effective_bands, hz)
            max_abs_zero = max(max_abs_zero, abs(g))
            if g != 0.0:
                bypass_zero = False
        if not bypass_zero:
            v.err("autoEq.amount", "amount=0 时有效 AutoEQ 响应必须精确为 0（逐位等价旁路）", max_abs_zero)
        if auto_eq and auto_eq.get("enabled") is True:
            v.err("autoEq.enabled", "amount=0 时应保持 enabled=false（或等价旁路）", True)
        if preamp is not None and preamp != 0.0:
            v.warn("preampDb", "amount=0 旁路时建议 preampDb=0.0", preamp)
    v.checks["amount_bypass"] = {
        "passed": (amount != 0.0) or bypass_zero,
        "amount": amount,
        "effective_response_max_abs_db_at_amount0": max_abs_zero,
    }

    # 三道守卫实际复算（逐通道：channels[].peq + 生效 AutoEQ 层；主 PEQ 为空时即 AutoEQ）
    worst = {
        "ok": True, "maxPeakDb": -1e9, "modalMaxDb": -1e9, "sideWorstDb": 0.0,
        "modalRelCeilingDb": 0.0, "maxModalRelCeilingDb": -1e9,
        "hits": [], "softHits": [], "per_channel": [],
    }
    ch_list = channels if isinstance(channels, list) and channels else []
    if not ch_list:
        ch_list = [{"index": 0, "peq": []}]
    for ch in ch_list:
        cpeq = []
        if isinstance(ch, dict) and isinstance(ch.get("peq"), list):
            for b in ch["peq"]:
                if isinstance(b, dict) and all(k in b for k in ("fcHz", "gainDb", "q")):
                    cpeq.append(cg.PeqBand(str(b.get("type", "PK")).upper(), float(b["fcHz"]),
                                           float(b["gainDb"]), float(b["q"])))
        extra = cpeq + effective_bands
        rep = cg.guard_report([0.0] * 10, extra, None, caps, "exact")
        if not rep["ok"]:
            worst["ok"] = False
        worst["maxPeakDb"] = max(worst["maxPeakDb"], rep["maxPeakDb"])
        worst["modalMaxDb"] = max(worst["modalMaxDb"], rep["modalMaxDb"])
        worst["modalRelCeilingDb"] = max(worst["modalRelCeilingDb"], rep["modalRelCeilingDb"])
        worst["sideWorstDb"] = min(worst["sideWorstDb"], rep["sideWorstDb"])
        worst["hits"].extend([f"ch{ch.get('index', '?')}:{h}" for h in rep["hits"]])
        worst["softHits"].extend([f"ch{ch.get('index', '?')}:{h}" for h in rep["softHits"]])
        worst["per_channel"].append({"index": ch.get("index"), "ok": rep["ok"],
                                     "maxPeakDb": round(rep["maxPeakDb"], 4),
                                     "modalMaxDb": round(rep["modalMaxDb"], 4),
                                     "modalRelCeilingDb": round(rep["modalRelCeilingDb"], 4),
                                     "sideWorstDb": round(rep["sideWorstDb"], 4)})
    if worst["maxPeakDb"] < -1e8:
        worst["maxPeakDb"] = 0.0
    if worst["modalMaxDb"] < -1e8:
        worst["modalMaxDb"] = 0.0
    if worst["modalRelCeilingDb"] < -1e8:
        worst["modalRelCeilingDb"] = 0.0
    if not worst["ok"]:
        v.err("guards", "输出预设复算三道守卫未通过（顺序 cap_curve→cap_side→cap_modal rel）", worst["hits"])
    if worst["maxPeakDb"] > caps.capCurveDb + 1e-6:
        v.err("guards.capCurveDb", "cap_curve 越界", worst["maxPeakDb"])
    if worst["sideWorstDb"] < -caps.capSideHardDb - 1e-6:
        v.err("guards.capSideHardDb", "cap_side 硬线越界", worst["sideWorstDb"])
    if worst["modalMaxDb"] > worst["modalRelCeilingDb"] + 1e-6:
        v.err("guards.capModalDb", "cap_modal(rel) 越界", worst["modalMaxDb"])
    v.checks["guards_recompute"] = {
        "passed": worst["ok"],
        "order": ["cap_curve 8.0", "cap_side 2.5 (soft 1.2)", "cap_modal 80-170Hz 7.0 rel"],
        "caps": {"capCurveDb": caps.capCurveDb, "capSideHardDb": caps.capSideHardDb,
                 "capSideSoftDb": caps.capSideSoftDb, "capModalDb": caps.capModalDb},
        "maxPeakDb": round(worst["maxPeakDb"], 4),
        "modalMaxDb": round(worst["modalMaxDb"], 4),
        "modalRelCeilingDb": round(worst["modalRelCeilingDb"], 4),
        "sideWorstDb": round(worst["sideWorstDb"], 4),
        "hits": worst["hits"],
        "softHits": worst["softHits"],
        "channels": len(worst["per_channel"]),
    }

    # 旧 TuningPreset 加载兼容性：只取现有 base 字段检查结构（扩展字段旧内核 ignoreUnknownKeys 忽略）
    base_only = {k: preset[k] for k in preset if k in TOP_LEVEL_BASE}
    legacy_ok = (
        not missing_base
        and base_only.get("schemaVersion") == 1
        and isinstance(base_only.get("channels"), list) and len(base_only["channels"]) == 12
        and isinstance(base_only.get("meta"), dict)
        and not (set(base_only.get("meta", {}).keys()) - META_KEYS)
    )
    v.checks["legacy_TuningPreset_loadable"] = {
        "passed": legacy_ok,
        "note": "按 EngineModels.kt 现有字段；JSON 配置 ignoreUnknownKeys=true 会忽略扩展字段",
        "base_keys": sorted(base_only.keys()),
    }

    # 单位汇总检查
    unit_summary = {
        "preampDb": {"unit": "dB", "value": preamp, "domain": "[-24,+12]", "scope": "global"},
        "limiter.thresholdDb": {"unit": "dBFS", "value": limiter.get("thresholdDb") if isinstance(limiter, dict) else None, "domain": "[-24,0]"},
        "autoEq.strategy": {"enum": ["exact", "natural", "grid"], "default": "exact", "value": strategy},
        "autoEq.name": {
            "value": auto_eq_name,
            "semantics": "仅 AutoEQ 文件名（basename），不承载档位；档位由 strategy 表达；不参与音频/守卫/评分",
        },
        "autoEq.amount": {"unit": "无量纲", "value": amount, "domain": "[0,1]"},
        "autoEq.preampDb": {
            "unit": "dB", "base": auto_eq_preamp, "effective": auto_eq_preamp_effective,
            "domain": "[-24,+12]", "formula": "autoEq.preampDb_eff = autoEq.preampDb * amount；amount=0 → 0.0",
        },
        "autoEq.bands": {
            "count": len(auto_bands),
            "gainDb_unit": "dB", "fcHz_unit": "Hz", "q_unit": "无量纲",
            "max_abs_gainDb": max((abs(b.gainDb) for b in auto_bands), default=0.0),
        },
        "vocalRider": {
            "unit": "无量纲", "enabled": vr.get("enabled") if isinstance(vr, dict) else None,
            "amount": vr.get("amount") if isinstance(vr, dict) else None,
            "semantics": "仅契约与 JSON 透传、不进实时链、不影响音频",
        },
    }
    v.checks["units"] = unit_summary

    v.checks["summary"] = {
        "passed": len(v.errors) == 0,
        "errors": len(v.errors),
        "warnings": len(v.warnings),
        "preampDb": preamp,
        "limiterThresholdDb": limiter.get("thresholdDb") if isinstance(limiter, dict) else None,
        "autoEq": {
            "enabled": auto_eq.get("enabled") if isinstance(auto_eq, dict) else None,
            "name": auto_eq_name,
            "strategy": strategy,
            "amount": amount,
            "preampDb": auto_eq_preamp,
            "preampDbEffective": auto_eq_preamp_effective,
            "bands": len(auto_bands),
        },
        "vocalRider": {
            "enabled": vr.get("enabled") if isinstance(vr, dict) else None,
            "amount": vr.get("amount") if isinstance(vr, dict) else None,
            "passthroughOnly": True,
            "affectsAudio": False,
        },
    }
    return v


def validate_report(report, preset, v: Validator):
    if not v.require_obj(report, "report"):
        return
    checks = {}
    checks["schema_version"] = report.get("schema_version") == "tuning-solver.report.v1"
    checks["candidate_flag"] = report.get("candidate") is True and report.get("production_ready") is False
    solver = report.get("solver") or {}
    checks["lambda_0.3"] = solver.get("lambda") == 0.3
    checks["active_set_present"] = isinstance(solver.get("active_set"), list)
    scoring = report.get("scoring") or {}
    checks["err_definition"] = "target - measured" in str(scoring.get("definition"))
    checks["compensation_excluded"] = scoring.get("compensation_or_vocal_rider_included") is False
    guards = report.get("guards") or {}
    order = guards.get("order") or []
    checks["guard_order"] = (len(order) == 3 and all(x in order[0] for x in ("cap_curve", "8.0"))
                             and all(x in order[1] for x in ("cap_side", "2.5"))
                             and all(x in order[2] for x in ("cap_modal", "7.0", "rel")))
    checks["guard_after_ok"] = bool((guards.get("after") or {}).get("ok"))
    if not checks["guard_after_ok"]:
        v.err("report.guards.after.ok", "求解报告最终守卫未通过")
    # 与 preset 交叉一致
    auto_eq = preset.get("autoEq") or {}
    stored = solver.get("stored_autoEq_gains_db") or {}
    bands = auto_eq.get("bands") or []
    cross = []
    for b in bands:
        if isinstance(b, dict) and "fcHz" in b and "gainDb" in b:
            key = str(int(float(b["fcHz"])) if float(b["fcHz"]).is_integer() else float(b["fcHz"]))
            # report keys来自 str(CABIN10_HZ[j])，如 '60.0'/'2000.0'
            for k in stored:
                if abs(float(k) - float(b["fcHz"])) < 1e-9:
                    cross.append(abs(float(stored[k]) - float(b["gainDb"])) < 1e-6)
                    break
    checks["preset_bands_match_report"] = bool(cross) and all(cross)
    checks["preamp_match"] = abs(float(solver.get("preamp_db", 1e9)) - float(preset.get("preampDb", 0))) < 1e-9
    checks["amount_match"] = abs(float(solver.get("amount", -1)) - float(auto_eq.get("amount", -1))) < 1e-9
    checks["bypass_match"] = (report.get("bypass_bitwise") is True) == (auto_eq.get("amount") == 0.0)
    # 口径新增检查：strategy / name / autoEq.preampDb 等比联动 / vocalRider 仅两字段透传
    ae_amount = auto_eq.get("amount")
    ae_preamp = auto_eq.get("preampDb")
    checks["strategy_match"] = (solver.get("strategy") == auto_eq.get("strategy")
                                and auto_eq.get("strategy") in STRATEGIES)
    checks["auto_eq_name_match"] = solver.get("auto_eq_name") == auto_eq.get("name")
    checks["auto_eq_preamp_field_match"] = (
        ae_preamp is not None and abs(float(solver.get("auto_eq_preamp_db_field", 1e9)) - float(ae_preamp)) < 1e-9
    )
    if ae_amount == 0.0:
        checks["auto_eq_preamp_link"] = (ae_preamp == 0.0
                                         and solver.get("auto_eq_preamp_db_effective") == 0.0)
    else:
        eff = float(solver.get("auto_eq_preamp_db_effective", 1e9))
        checks["auto_eq_preamp_link"] = (
            ae_preamp is not None and ae_amount is not None
            and abs(float(ae_preamp) * float(ae_amount) - eff) < 1e-6
            and abs(float(solver.get("auto_eq_preamp_db_base", 1e9)) - float(ae_preamp)) < 1e-6
        )
    max_eff_gain = 0.0
    if ae_amount is not None and ae_amount > 0.0:
        gains = [float(b.get("gainDb", 0.0)) for b in (auto_eq.get("bands") or []) if isinstance(b, dict)]
        max_eff_gain = max(0.0, max(gains, default=0.0)) * float(ae_amount)
    checks["auto_eq_preamp_headroom"] = (
        ae_amount == 0.0 or abs(-max_eff_gain - float(solver.get("auto_eq_preamp_db_effective", 1e9))) <= 0.011
    )
    vr_preset = preset.get("vocalRider") or {}
    checks["vocalRider_passthrough_only"] = (isinstance(vr_preset, dict)
                                              and set(vr_preset.keys()) == {"enabled", "amount"})
    for k, ok in checks.items():
        if not ok:
            v.err(f"report.{k}", "报告一致性检查失败")
    v.checks["report_consistency"] = {"passed": all(checks.values()), **checks}


def main(argv=None):
    ap = argparse.ArgumentParser(description="校验 tuning-solver 输出的 TuningPreset JSON")
    ap.add_argument("preset", help="preset JSON 路径")
    ap.add_argument("--report", default="", help="可选 solver report JSON，交叉校验")
    args = ap.parse_args(argv)
    p = Path(args.preset)
    if not p.exists():
        print(json.dumps({"passed": False, "errors": [{"path": args.preset, "message": "file not found"}]},
                         ensure_ascii=False, indent=2))
        return 2
    try:
        preset = json.loads(p.read_text(encoding="utf-8"))
    except Exception as e:  # noqa: BLE001
        print(json.dumps({"passed": False, "errors": [{"path": args.preset, "message": f"JSON 解析失败: {e}"}]},
                         ensure_ascii=False, indent=2))
        return 2
    v = validate_preset(preset)
    if args.report:
        rp = Path(args.report)
        if not rp.exists():
            v.err("report", "report 文件不存在", str(rp))
        else:
            try:
                report = json.loads(rp.read_text(encoding="utf-8"))
                validate_report(report, preset, v)
            except Exception as e:  # noqa: BLE001
                v.err("report", f"report 解析失败: {e}")
    result = {
        "validator": "tuning-solver/validate_preset/1.0",
        "file": str(p),
        "passed": len(v.errors) == 0,
        "errors": v.errors,
        "warnings": v.warnings,
        **v.checks,
    }
    print(json.dumps(result, ensure_ascii=False, indent=2))
    return 0 if result["passed"] else 1


if __name__ == "__main__":
    raise SystemExit(main())
