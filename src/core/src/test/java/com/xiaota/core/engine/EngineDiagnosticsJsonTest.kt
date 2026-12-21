package com.xiaota.core.engine

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import kotlin.test.Test
import kotlin.test.assertEquals

class EngineDiagnosticsJsonTest {

    private val raw = """{"apiVersion":3,"route":"STEREO_2CH","routingMode":"AUTO","engineMode":"HYBRID","sampleRate":48000,"packetsWritten":0,"underruns":0,"shortWrites":0,"lufs":-120.0,"truePeakDb":-120.0,"factorySdkAvailable":false,"activePresetId":"flat","lastError":null}"""
    private val reason = "3DA output unavailable: no output device with address containing bus10_3da_out or AudioTrack(ENC=1001, 48000, 12ch) open failed"

    @Test
    fun addsFallbackReasonAndKeepsEngineFields() {
        val out = Json.parseToJsonElement(EngineDiagnosticsJson.withFallbackReason(raw, reason)).jsonObject
        // 保留 route / packetsWritten / underruns / shortWrites / lufs / truePeak 六字段
        assertEquals(JsonPrimitive("STEREO_2CH"), out["route"])
        assertEquals(JsonPrimitive(0), out["packetsWritten"])
        assertEquals(JsonPrimitive(0), out["underruns"])
        assertEquals(JsonPrimitive(0), out["shortWrites"])
        assertEquals(JsonPrimitive(-120.0), out["lufs"])
        assertEquals(JsonPrimitive(-120.0), out["truePeakDb"])
        // 补齐降级原因原文
        assertEquals(JsonPrimitive(reason), out["fallbackReason"])
        // 其它引擎字段不丢
        assertEquals(JsonPrimitive(3), out["apiVersion"])
        assertEquals(JsonPrimitive("AUTO"), out["routingMode"])
        assertEquals(JsonPrimitive("HYBRID"), out["engineMode"])
        assertEquals(JsonPrimitive(48000), out["sampleRate"])
        assertEquals(JsonPrimitive(false), out["factorySdkAvailable"])
        assertEquals(JsonPrimitive("flat"), out["activePresetId"])
        assertEquals(JsonNull, out["lastError"])
    }

    @Test
    fun writesJsonNullWhenNotDegraded() {
        val out = Json.parseToJsonElement(EngineDiagnosticsJson.withFallbackReason(raw, null)).jsonObject
        assertEquals(JsonNull, out["fallbackReason"])
        assertEquals(JsonPrimitive("STEREO_2CH"), out["route"])
    }

    @Test
    fun preservesOriginalWhenRawIsInvalid() {
        assertEquals("not-json", EngineDiagnosticsJson.withFallbackReason("not-json", reason))
    }
}
