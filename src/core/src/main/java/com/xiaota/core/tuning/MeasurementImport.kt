package com.xiaota.core.tuning

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * 测量文件导入（选择 + 解析预览）。
 *
 * 规格 docs/调音数据模型_v1.md §4 定义了 15 个 CSV/JSON 的完整解析与校验；
 * 本轮只接界面骨架与 [MeasurementParser] 接口，[StubMeasurementParser] 仅做结构与行列预览，
 * 不规范化入库、不改 evidence、不生成预设。
 */
data class MeasurementFile(
    val name: String,
    val content: String,
)

enum class MeasurementFormat(val label: String) {
    JSON("JSON"),
    CSV("CSV"),
    UNKNOWN("未知"),
}

data class MeasurementPreview(
    val fileName: String,
    val format: MeasurementFormat,
    val lineCount: Int,
    val columnCount: Int,
    val freqBandCount: Int,
    val channelLikeCount: Int,
    val provisional: Boolean,
    val summary: String,
    val issues: List<String>,
)

sealed interface MeasurementParseResult {
    data class Preview(val preview: MeasurementPreview) : MeasurementParseResult
    data class Failed(val message: String) : MeasurementParseResult
}

interface MeasurementParser {
    fun parse(file: MeasurementFile): MeasurementParseResult
}

/** 占位解析器：只做格式识别、语法检查与行列/频点列粗览，用于选择文件后的解析预览。 */
class StubMeasurementParser : MeasurementParser {
    private val json = Json { isLenient = false }

    override fun parse(file: MeasurementFile): MeasurementParseResult {
        val name = file.name.ifBlank { "未命名文件" }
        val text = file.content.removePrefix("\uFEFF")
        if (text.isBlank()) return MeasurementParseResult.Failed("文件为空：$name")
        val trimmed = text.trimStart()
        return when {
            trimmed.startsWith("{") || trimmed.startsWith("[") -> parseJson(name, text)
            else -> parseCsv(name, text)
        }
    }

    private fun parseJson(name: String, text: String): MeasurementParseResult {
        val element = runCatching { json.parseToJsonElement(text) }.getOrElse { e ->
            return MeasurementParseResult.Failed(
                "JSON 语法错误（${e.javaClass.simpleName}）：${e.message?.take(120).orEmpty()}",
            )
        }
        val lines = text.lines().count { it.isNotBlank() }
        val root = element as? JsonObject
        val keys = root?.keys?.toList().orEmpty()
        var freqBandCount = 0
        if (root != null) {
            listOf("bands_hz", "cents", "freq_hz").forEach { key ->
                (root[key] as? JsonArray)?.let { freqBandCount = maxOf(freqBandCount, it.size) }
            }
            // 嵌套一层：runs / variants 的第一个子对象里找频带数组
            listOf("runs", "variants").forEach { key ->
                val container = root[key] as? JsonObject ?: return@forEach
                val child = container.values.firstOrNull() as? JsonObject ?: return@forEach
                listOf("cents", "db", "bands_hz").forEach { arrKey ->
                    (child[arrKey] as? JsonArray)?.let { freqBandCount = maxOf(freqBandCount, it.size) }
                }
            }
        }
        val provisional = (root?.get("provisional") as? JsonPrimitive)?.content?.toBooleanStrictOrNull() ?: false
        val issues = mutableListOf("stub 解析器：仅做 JSON 语法与顶层结构预览，未做字段级校验/入库")
        if (provisional) issues += "含 provisional 标记：不得静默升级为 valid（规格 §1.3）"
        if (root == null) issues += "顶层是数组/标量，不是对象；需要人工确认对应模型"
        val summary = buildString {
            append("JSON · ").append(lines).append(" 行 · ")
            if (root == null) {
                append("顶层数组")
            } else {
                append("顶层 ").append(keys.size).append(" 键：")
                append(keys.take(4).joinToString(", "))
                if (keys.size > 4) append(" …")
            }
            if (freqBandCount > 0) append(" · 识别 ").append(freqBandCount).append(" 个频带")
        }
        return MeasurementParseResult.Preview(
            MeasurementPreview(
                fileName = name,
                format = MeasurementFormat.JSON,
                lineCount = lines,
                columnCount = keys.size,
                freqBandCount = freqBandCount,
                channelLikeCount = 0,
                provisional = provisional,
                summary = summary,
                issues = issues,
            ),
        )
    }

    private fun parseCsv(name: String, text: String): MeasurementParseResult {
        val rows = text.lines().map { it.trim() }.filter { it.isNotEmpty() }
        if (rows.size < 2) return MeasurementParseResult.Failed("CSV 至少需要表头 + 1 行数据：$name")
        val header = rows.first().split(',').map { it.trim().trim('"') }
        if (header.size < 2) return MeasurementParseResult.Failed("CSV 表头不足 2 列：$name")
        val dataRows = rows.drop(1)
        val freqColumns = header.count { FREQ_COL.matches(it) }
        val channelLike = dataRows.count { row ->
            // 宽表 ch 在第一列；长表 (seat,channel,logical,…) 的 channel 在前三列
            row.split(',').take(3).map { it.trim().trim('"') }.any { token ->
                CHANNEL_NAME.matches(token) || CHANNEL_INDEX.matches(token)
            }
        }
        val issues = mutableListOf("stub 解析器：仅做 CSV 行列与频点列预览，未做逐行校验/入库")
        if (freqColumns == 10) issues += "稀疏子集（10 频点）：不得补齐到 31 个 1/3 oct 频带（规格 §4.2）"
        if (channelLike in 1..11) issues += "只识别到 $channelLike 个通道行（规格要求 12 通道）"
        if (header.any { it.equals("spl_db", ignoreCase = true) }) {
            issues += "列名 spl_db：属于相对 dB，absolute_spl_db 必须保持 null（W_LEGACY_SPL_NAME）"
        }
        if (name.contains("subset", ignoreCase = true)) issues += "文件名含 subset：按稀疏网格处理，勿按 31 带解读"
        val summary = buildString {
            append("CSV · ").append(dataRows.size).append(" 数据行 × ").append(header.size).append(" 列")
            if (freqColumns > 0) append(" · 识别 ").append(freqColumns).append(" 个频点列")
            if (channelLike > 0) append(" · 通道行 ").append(channelLike)
        }
        return MeasurementParseResult.Preview(
            MeasurementPreview(
                fileName = name,
                format = MeasurementFormat.CSV,
                lineCount = rows.size,
                columnCount = header.size,
                freqBandCount = freqColumns,
                channelLikeCount = channelLike,
                provisional = name.contains("provisional", ignoreCase = true),
                summary = summary,
                issues = issues,
            ),
        )
    }

    private companion object {
        val FREQ_COL = Regex("^\\d+(?:\\.\\d+)?\\s*(?:Hz|HZ|hz)$")
        val CHANNEL_NAME = Regex("^(?:FL|FR|FC|LFE|BL|BR|SL|SR|TFL|TFR|TBL|TBR)$")
        val CHANNEL_INDEX = Regex("^ch\\d+$", RegexOption.IGNORE_CASE)
    }
}
