package com.xiaota.core.engine

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject

/**
 * 引擎诊断 JSON 的 UI 侧补齐（不修改引擎模块契约）：
 * 引擎原文只有 route / packetsWritten / underruns / shortWrites / lufs / truePeakDb 等字段，
 * 这里补 `fallbackReason`，值与设置页/播放页展示的「降级原因」原文同源；其余字段原样保留。
 */
object EngineDiagnosticsJson {

    fun withFallbackReason(rawJson: String, fallbackReason: String?): String {
        val root = runCatching { Json.parseToJsonElement(rawJson) as? JsonObject }.getOrNull()
            ?: return rawJson
        val reason: JsonElement = fallbackReason
            ?.takeIf { it.isNotBlank() }
            ?.let(::JsonPrimitive)
            ?: JsonNull
        val patched = buildJsonObject {
            root.forEach { (key, value) ->
                if (key != "fallbackReason") put(key, value)
            }
            put("fallbackReason", reason)
        }
        return patched.toString()
    }
}
