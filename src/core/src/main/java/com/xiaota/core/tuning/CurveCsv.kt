package com.xiaota.core.tuning

import android.content.Context
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.add
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlin.math.abs
import kotlin.math.ln

/** 协议 §3.2 校准元数据（YAML 头块）；缺失不拒收，标 uncalibrated/provisional。 */
data class CalibrationMetadata(
    val micModel: String? = null,
    val serial: String? = null,
    val calDate: String? = null,
    val certId: String? = null,
    val fsHz: Int? = null,
    val bits: Int? = null,
    val targetSplRef: String? = null,
    val provenance: String? = null,
) {
    val hasAny: Boolean
        get() = listOf(micModel, serial, calDate, certId, provenance, targetSplRef).any { !it.isNullOrBlank() } ||
            fsHz != null || bits != null
}

/** 协议 §3.1 曲线点（6 列）；2 列兼容格式仅填 frequencyHz/gainDb。 */
data class CurvePoint(
    val frequencyHz: Double,
    val gainDb: Double,
    val phaseDeg: Double? = null,
    val coherence: Double? = null,
    val delayMs: Double? = null,
    val polarity: Int? = null,
    val lowConfidence: Boolean = false,
)

data class CurveProfile(
    val name: String,
    val points: List<CurvePoint>,
    val importedAtMs: Long? = null,
    /** "two_col"（freq_hz,gain_db 兼容）或 "six_col"（协议 §3.1 六列）。 */
    val format: String = FORMAT_TWO_COL,
    val metadata: CalibrationMetadata? = null,
    /** 无元数据/无 cal_date 或 2 列兼容格式 → uncalibrated/provisional。 */
    val uncalibrated: Boolean = true,
    /** 按 §3.4 剔除的异常点数（相邻跳变 >12dB 且 coherence < 0.6）。 */
    val droppedAnomalies: Int = 0,
) {
    val minFrequencyHz: Double get() = points.minOfOrNull { it.frequencyHz } ?: 0.0
    val maxFrequencyHz: Double get() = points.maxOfOrNull { it.frequencyHz } ?: 0.0
    val minGainDb: Double get() = points.minOfOrNull { it.gainDb } ?: 0.0
    val maxGainDb: Double get() = points.maxOfOrNull { it.gainDb } ?: 0.0
    val lowConfidenceCount: Int get() = points.count { it.lowConfidence }
    val calibrationStatusLabel: String get() = if (uncalibrated) "uncalibrated/provisional" else "calibrated"

    val summary: String
        get() = "${points.size} 点 · %.0f–%.0f Hz · 增益 %.1f…%+.1f dB · %s".format(
            minFrequencyHz, maxFrequencyHz, minGainDb, maxGainDb, calibrationStatusLabel,
        )

    companion object {
        const val FORMAT_TWO_COL = "two_col"
        const val FORMAT_SIX_COL = "six_col"
    }
}

sealed interface CurveParseResult {
    data class Success(val profile: CurveProfile) : CurveParseResult
    data class Failure(val message: String) : CurveParseResult
}

/**
 * 校准/测量曲线 CSV 解析（协议 §3 + owner 裁决）：
 * - 兼容 2 列 `freq_hz,gain_db`（兼容旧名 frequency,gainDb）与协议 6 列
 *   `freq_hz,spl_db,phase_deg,coherence,delay_ms,polarity`；
 * - 6 列可带 `---` 包裹的 YAML 元数据头块（mic_model/serial/cal_date/cert_id/fs_hz/bits/target_spl_ref/provenance）；
 * - 元数据/cal_date 缺失不拒收，标 uncalibrated/provisional；coherence < 0.6 标低可信（lowConfidence）。
 */
object CurveCsv {
    const val HEADER_2COL = "freq_hz,gain_db"
    const val HEADER_6COL = "freq_hz,spl_db,phase_deg,coherence,delay_ms,polarity"
    const val MAX_FREQUENCY_HZ = 24_000.0
    const val MAX_ABS_GAIN_DB = 120.0
    const val LOW_COHERENCE = 0.6
    const val ANOMALY_JUMP_DB = 12.0

    fun parse(name: String, content: String, importedAtMs: Long? = null): CurveParseResult {
        val cleanName = name.trim().ifEmpty { "未命名校准" }
        val rawLines = content.removePrefix("\uFEFF").lines()
        var index = 0
        var metadata: CalibrationMetadata? = null

        // 跳过开头空行
        while (index < rawLines.size && rawLines[index].trim().isEmpty()) index++
        if (index < rawLines.size && rawLines[index].trim() == "---") {
            index++
            val map = HashMap<String, String>()
            var closed = false
            while (index < rawLines.size) {
                val line = rawLines[index].trim()
                index++
                if (line == "---") {
                    closed = true
                    break
                }
                if (line.isEmpty() || line.startsWith("#")) continue
                val sep = line.indexOf(':')
                if (sep <= 0) continue
                val key = line.substring(0, sep).trim()
                val value = stripInlineComment(line.substring(sep + 1)).trim().trim('"').trim('\'')
                if (value.isNotEmpty()) map[key] = value
            }
            if (!closed) return CurveParseResult.Failure("元数据头块未以 --- 结束")
            metadata = CalibrationMetadata(
                micModel = map["mic_model"],
                serial = map["serial"],
                calDate = map["cal_date"],
                certId = map["cert_id"],
                fsHz = map["fs_hz"]?.toIntOrNull(),
                bits = map["bits"]?.toIntOrNull(),
                targetSplRef = map["target_spl_ref"],
                provenance = map["provenance"],
            ).takeIf { it.hasAny }
        }

        val lines = ArrayList<Pair<Int, String>>()
        while (index < rawLines.size) {
            val line = rawLines[index].trim()
            if (line.isNotEmpty()) lines += (index + 1) to line
            index++
        }
        if (lines.isEmpty()) {
            return CurveParseResult.Failure("CSV 为空，需要表头 `$HEADER_2COL` 或 `$HEADER_6COL` 与至少 2 行数据")
        }
        val (headerLineNo, header) = lines.first()
        val cols = header.split(',').map { it.trim().trim('"').lowercase() }
        val isTwoCol = cols.size == 2 &&
            (cols[0] == "freq_hz" || cols[0] == "frequency") &&
            (cols[1] == "gain_db" || cols[1] == "gaindb")
        val isSixCol = cols == listOf("freq_hz", "spl_db", "phase_deg", "coherence", "delay_ms", "polarity")
        if (!isTwoCol && !isSixCol) {
            return CurveParseResult.Failure(
                "第 $headerLineNo 行表头不受支持：`$header`；需 `$HEADER_2COL`（或旧名 frequency,gainDb）或 `$HEADER_6COL`"
            )
        }

        val parsed = ArrayList<CurvePoint>()
        for ((lineNo, line) in lines.drop(1)) {
            val cells = line.split(',').map { it.trim().trim('"') }
            val need = if (isSixCol) 6 else 2
            if (cells.size != need) {
                return CurveParseResult.Failure("第 $lineNo 行应为 $need 列，实际 ${cells.size} 列")
            }
            val freq = cells[0].toDoubleOrNull()
            if (freq == null || !freq.isFinite() || freq <= 0.0 || freq > MAX_FREQUENCY_HZ) {
                return CurveParseResult.Failure("第 $lineNo 行频率无效（需 0 < f ≤ ${MAX_FREQUENCY_HZ.toInt()} Hz）：`${cells[0]}`")
            }
            val gain = cells[1].toDoubleOrNull()
            if (gain == null || !gain.isFinite() || abs(gain) > MAX_ABS_GAIN_DB) {
                return CurveParseResult.Failure("第 $lineNo 行增益无效（需 |gain| ≤ ${MAX_ABS_GAIN_DB.toInt()} dB）：`${cells[1]}`")
            }
            if (isTwoCol) {
                parsed += CurvePoint(frequencyHz = freq, gainDb = gain)
            } else {
                val phase = if (cells[2].isEmpty()) {
                    null
                } else {
                    parseOptionalDouble(cells[2]) ?: return optErr(lineNo, "phase_deg", cells[2])
                }
                val coherence = cells[3].toDoubleOrNull()
                if (coherence == null || !coherence.isFinite() || coherence < 0.0 || coherence > 1.0) {
                    return CurveParseResult.Failure("第 $lineNo 行 coherence 必须为 0–1 数字：`${cells[3]}`")
                }
                val delay = if (cells[4].isEmpty()) {
                    null
                } else {
                    parseOptionalDouble(cells[4]) ?: return optErr(lineNo, "delay_ms", cells[4])
                }
                val polarity = if (cells[5].isEmpty()) {
                    null
                } else {
                    val p = cells[5].toIntOrNull()
                    if (p == null || p !in -1..1) {
                        return CurveParseResult.Failure("第 $lineNo 行 polarity 必须为 +1 / -1 / 0（或留空）：`${cells[5]}`")
                    }
                    p
                }
                parsed += CurvePoint(
                    frequencyHz = freq,
                    gainDb = gain,
                    phaseDeg = phase,
                    coherence = coherence,
                    delayMs = delay,
                    polarity = polarity,
                    lowConfidence = coherence < LOW_COHERENCE,
                )
            }
        }
        if (parsed.size < 2) {
            return CurveParseResult.Failure("至少需要 2 个有效频点（当前 ${parsed.size} 个）")
        }
        val sorted = parsed.sortedBy { it.frequencyHz }
        for (i in 1 until sorted.size) {
            if (abs(sorted[i].frequencyHz - sorted[i - 1].frequencyHz) < 0.01) {
                return CurveParseResult.Failure("存在重复频率点：%.2f Hz".format(sorted[i].frequencyHz))
            }
        }
        // §3.4：相邻频点 dB 跳变 > 12 dB 且 coherence < 0.6 → 判异常点剔除并留痕
        var dropped = 0
        val kept = ArrayList<CurvePoint>()
        for (p in sorted) {
            val prev = kept.lastOrNull()
            if (prev != null && p.lowConfidence && abs(p.gainDb - prev.gainDb) > ANOMALY_JUMP_DB) {
                dropped++
            } else {
                kept += p
            }
        }
        if (kept.size < 2) {
            return CurveParseResult.Failure("异常点剔除后不足 2 个有效频点（剔除 $dropped 个）")
        }
        val uncalibrated = if (isTwoCol) true else metadata?.calDate.isNullOrBlank()
        return CurveParseResult.Success(
            CurveProfile(
                name = cleanName,
                points = kept,
                importedAtMs = importedAtMs,
                format = if (isSixCol) CurveProfile.FORMAT_SIX_COL else CurveProfile.FORMAT_TWO_COL,
                metadata = metadata,
                uncalibrated = uncalibrated,
                droppedAnomalies = dropped,
            )
        )
    }

    private fun parseOptionalDouble(raw: String): Double? {
        val v = raw.toDoubleOrNull()
        return if (v != null && v.isFinite()) v else null
    }

    private fun optErr(lineNo: Int, field: String, raw: String): CurveParseResult =
        CurveParseResult.Failure("第 $lineNo 行 $field 不是有效数字（或留空）：`$raw`")

    private fun stripInlineComment(raw: String): String {
        val idx = raw.indexOf(" #")
        return if (idx >= 0) raw.substring(0, idx) else raw
    }

    /** 对数频率线性插值（dB 域线性）；低可信点不参与（若剔除后不足 2 点则退回全部点）；两端夹到端点。 */
    fun interpolateDb(points: List<CurvePoint>, frequencyHz: Double): Double {
        if (points.isEmpty()) return 0.0
        val usable = points.filter { !it.lowConfidence }.ifEmpty { points }.sortedBy { it.frequencyHz }
        if (usable.size == 1) return usable[0].gainDb
        if (frequencyHz <= usable.first().frequencyHz) return usable.first().gainDb
        if (frequencyHz >= usable.last().frequencyHz) return usable.last().gainDb
        for (i in 1 until usable.size) {
            val a = usable[i - 1]
            val b = usable[i]
            if (frequencyHz <= b.frequencyHz) {
                val la = ln(a.frequencyHz)
                val lb = ln(b.frequencyHz)
                val lf = ln(frequencyHz)
                val t = if (lb > la) ((lf - la) / (lb - la)).toFloat() else 0f
                return a.gainDb + (b.gainDb - a.gainDb) * t
            }
        }
        return usable.last().gainDb
    }

    /** 导出为协议六列 CSV（含元数据头块，若存在）。 */
    fun exportProtocolCsv(profile: CurveProfile): String = buildString {
        profile.metadata?.let { m ->
            appendLine("---")
            appendLine("mic_model: \"${m.micModel.orEmpty()}\"")
            appendLine("serial: \"${m.serial.orEmpty()}\"")
            appendLine("cal_date: \"${m.calDate.orEmpty()}\"")
            appendLine("cert_id: \"${m.certId.orEmpty()}\"")
            appendLine("fs_hz: ${m.fsHz ?: 48000}")
            appendLine("bits: ${m.bits ?: 24}")
            appendLine("target_spl_ref: \"${m.targetSplRef ?: "relative"}\"")
            appendLine("provenance: \"${m.provenance.orEmpty()}\"")
            appendLine("---")
        }
        appendLine(HEADER_6COL)
        profile.points.forEach { p ->
            appendLine(
                listOf(
                    "%.2f".format(p.frequencyHz),
                    "%.3f".format(p.gainDb),
                    p.phaseDeg?.let { "%.2f".format(it) } ?: "",
                    p.coherence?.let { "%.3f".format(it) } ?: "1.000",
                    p.delayMs?.let { "%.3f".format(it) } ?: "",
                    p.polarity?.toString() ?: "",
                ).joinToString(",")
            )
        }
    }
}

data class CalibrationState(
    val profiles: List<CurveProfile> = emptyList(),
    val selectedName: String? = null,
) {
    val selected: CurveProfile? get() = profiles.firstOrNull { it.name == selectedName }
}

interface CalibrationStorage {
    fun read(): String?
    fun write(text: String)
}

/** 校准配置落盘：SharedPreferences 同步 commit，重启保留已保存与当前选择。 */
class PrefCalibrationStorage(context: Context) : CalibrationStorage {
    private val prefs = context.applicationContext.getSharedPreferences("aurora_measure", Context.MODE_PRIVATE)

    override fun read(): String? = prefs.getString(KEY, null)

    override fun write(text: String) {
        prefs.edit().putString(KEY, text).commit()
    }

    companion object {
        private const val KEY = "calibrations.v1"
    }
}

class CalibrationStore(private val storage: CalibrationStorage) {
    fun load(): CalibrationState {
        val raw = storage.read() ?: return CalibrationState()
        return runCatching {
            val obj = Json.parseToJsonElement(raw).jsonObject
            val profiles = obj["profiles"]?.let { arr ->
                (arr as? JsonArray).orEmpty().mapNotNull { el ->
                    runCatching { decodeProfile(el.jsonObject) }.getOrNull()
                }
            }.orEmpty()
            val names = profiles.map { it.name }.toSet()
            val selected = obj["selectedName"]?.jsonPrimitive?.contentOrNull?.takeIf { it in names }
            CalibrationState(profiles = profiles, selectedName = selected)
        }.getOrElse { CalibrationState() }
    }

    fun save(profile: CurveProfile): CalibrationState {
        val current = load()
        val merged = current.profiles.filterNot { it.name == profile.name } + profile
        val next = CalibrationState(profiles = merged, selectedName = profile.name)
        persist(next)
        return next
    }

    fun select(name: String): CalibrationState {
        val current = load()
        val next = if (current.profiles.any { it.name == name }) current.copy(selectedName = name) else current
        persist(next)
        return next
    }

    private fun persist(state: CalibrationState) {
        val obj = buildJsonObject {
            put("profiles", buildJsonArray { state.profiles.forEach { add(encodeProfile(it)) } })
            put("selectedName", state.selectedName)
        }
        storage.write(obj.toString())
    }

    private fun encodeProfile(p: CurveProfile): JsonObject = buildJsonObject {
        put("name", p.name)
        put("importedAtMs", p.importedAtMs)
        put("format", p.format)
        put("uncalibrated", p.uncalibrated)
        put("droppedAnomalies", p.droppedAnomalies)
        put("metadata", p.metadata?.let { m ->
            buildJsonObject {
                put("micModel", m.micModel)
                put("serial", m.serial)
                put("calDate", m.calDate)
                put("certId", m.certId)
                put("fsHz", m.fsHz)
                put("bits", m.bits)
                put("targetSplRef", m.targetSplRef)
                put("provenance", m.provenance)
            }
        } ?: JsonNull)
        put("points", buildJsonArray {
            p.points.forEach { pt ->
                addJsonObject {
                    put("frequencyHz", pt.frequencyHz)
                    put("gainDb", pt.gainDb)
                    put("phaseDeg", pt.phaseDeg)
                    put("coherence", pt.coherence)
                    put("delayMs", pt.delayMs)
                    put("polarity", pt.polarity)
                    put("lowConfidence", pt.lowConfidence)
                }
            }
        })
    }

    private fun decodeProfile(obj: JsonObject): CurveProfile {
        fun str(key: String): String? = obj[key]?.takeIf { it !is JsonNull }?.jsonPrimitive?.contentOrNull
        fun dbl(key: String): Double? = obj[key]?.takeIf { it !is JsonNull }?.jsonPrimitive?.doubleOrNull
        fun int(key: String): Int? = obj[key]?.takeIf { it !is JsonNull }?.jsonPrimitive?.intOrNull
        fun bool(key: String, default: Boolean): Boolean =
            obj[key]?.takeIf { it !is JsonNull }?.jsonPrimitive?.contentOrNull?.toBooleanStrictOrNull() ?: default

        val meta = obj["metadata"]?.takeIf { it !is JsonNull }?.jsonObject?.let { m ->
            CalibrationMetadata(
                micModel = m["micModel"]?.takeIf { it !is JsonNull }?.jsonPrimitive?.contentOrNull,
                serial = m["serial"]?.takeIf { it !is JsonNull }?.jsonPrimitive?.contentOrNull,
                calDate = m["calDate"]?.takeIf { it !is JsonNull }?.jsonPrimitive?.contentOrNull,
                certId = m["certId"]?.takeIf { it !is JsonNull }?.jsonPrimitive?.contentOrNull,
                fsHz = m["fsHz"]?.takeIf { it !is JsonNull }?.jsonPrimitive?.intOrNull,
                bits = m["bits"]?.takeIf { it !is JsonNull }?.jsonPrimitive?.intOrNull,
                targetSplRef = m["targetSplRef"]?.takeIf { it !is JsonNull }?.jsonPrimitive?.contentOrNull,
                provenance = m["provenance"]?.takeIf { it !is JsonNull }?.jsonPrimitive?.contentOrNull,
            )
        }
        val points = obj["points"]?.jsonArray?.map { el ->
            val pt = el.jsonObject
            CurvePoint(
                frequencyHz = pt["frequencyHz"]!!.jsonPrimitive.doubleOrNull ?: 0.0,
                gainDb = pt["gainDb"]!!.jsonPrimitive.doubleOrNull ?: 0.0,
                phaseDeg = pt["phaseDeg"]?.takeIf { it !is JsonNull }?.jsonPrimitive?.doubleOrNull,
                coherence = pt["coherence"]?.takeIf { it !is JsonNull }?.jsonPrimitive?.doubleOrNull,
                delayMs = pt["delayMs"]?.takeIf { it !is JsonNull }?.jsonPrimitive?.doubleOrNull,
                polarity = pt["polarity"]?.takeIf { it !is JsonNull }?.jsonPrimitive?.intOrNull,
                lowConfidence = pt["lowConfidence"]?.takeIf { it !is JsonNull }?.jsonPrimitive?.contentOrNull?.toBooleanStrictOrNull() ?: false,
            )
        }.orEmpty()
        return CurveProfile(
            name = str("name") ?: "未命名校准",
            points = points,
            importedAtMs = obj["importedAtMs"]?.takeIf { it !is JsonNull }?.jsonPrimitive?.contentOrNull?.toLongOrNull(),
            format = str("format") ?: CurveProfile.FORMAT_TWO_COL,
            metadata = meta,
            uncalibrated = bool("uncalibrated", true),
            droppedAnomalies = int("droppedAnomalies") ?: 0,
        )
    }
}
