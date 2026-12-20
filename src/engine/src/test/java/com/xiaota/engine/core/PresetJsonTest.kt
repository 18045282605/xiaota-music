package com.xiaota.engine.core

import com.xiaota.engine.api.AutoEqCfg
import com.xiaota.engine.api.AutoEqStrategy
import com.xiaota.engine.api.ChannelParams
import com.xiaota.engine.api.EngineSpec
import com.xiaota.engine.api.LimiterCfg
import com.xiaota.engine.api.PeqBand
import com.xiaota.engine.api.TuningPreset
import com.xiaota.engine.api.VocalRiderCfg
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PresetJsonTest {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    @Test
    fun defaultPresetCirclesThroughJson() {
        val p = TuningPreset.default()
        val s = json.encodeToString(p)
        assertTrue(s.contains("\"schemaVersion\":1"))
        val back = json.decodeFromString<TuningPreset>(s)
        assertEquals(p, back)
        assertEquals(12, back.channels.size)
        assertEquals(EngineSpec.CHANNEL_NAMES, back.channels.map { EngineSpec.CHANNEL_NAMES[it.index] })
        assertEquals("off", back.upmix.mode)
        assertEquals(120.0, back.crossover.lpHz, 0.0)
        assertEquals(1, back.channels[0].polarity)
        assertEquals(0.0, back.preampDb, 0.0)
        assertEquals(-1.0, back.limiter.thresholdDb, 0.0)
        assertEquals(false, back.autoEq.enabled)
        assertEquals(AutoEqStrategy.NATURAL, back.autoEq.strategy)
        assertEquals("", back.autoEq.name)
        assertEquals(false, back.vocalRider.enabled)
        assertEquals(0.0, back.vocalRider.amount, 0.0)
    }

    @Test
    fun partialJsonUsesDefaultsAndIgnoresUnknownFields() {
        val minimal = """{"schemaVersion":1,"id":"car-base","futureField":123}"""
        val p = json.decodeFromString<TuningPreset>(minimal)
        assertEquals("car-base", p.id)
        assertEquals(12, p.channels.size)
        assertEquals(8.0, p.guards.capCurveDb, 0.0)
        assertEquals(0.0, p.preampDb, 0.0)
        assertEquals(-1.0, p.limiter.thresholdDb, 0.0)
        assertEquals(0, p.autoEq.bands.size)
        assertEquals(0.0, p.vocalRider.amount, 0.0)
    }

    @Test
    fun v12GlobalFieldsRoundTrip() {
        val p = TuningPreset(
            id = "v12",
            preampDb = -0.9,
            limiter = LimiterCfg(thresholdDb = -1.0),
            autoEq = AutoEqCfg(
                enabled = true,
                strategy = AutoEqStrategy.EXACT,
                name = "cabin-baseline",
                bands = listOf(
                    PeqBand("LS", 65.0, 2.0, 0.7071067811865476),
                    PeqBand("PK", 2800.0, 1.2, 1.4142135623730951),
                ),
                preampDb = -1.5,
                amount = 0.8,
            ),
            vocalRider = VocalRiderCfg(enabled = true, amount = 0.4),
        )
        val s = json.encodeToString(p)
        assertTrue(s.contains("\"preampDb\":-0.9"))
        assertTrue(s.contains("\"limiter\":{\"thresholdDb\":-1.0}"))
        assertTrue(s.contains("\"autoEq\":{"))
        assertTrue(s.contains("\"strategy\":\"exact\""))
        assertTrue(s.contains("\"vocalRider\":{\"enabled\":true,\"amount\":0.4}"))
        val back = json.decodeFromString<TuningPreset>(s)
        assertEquals(p, back)
        assertEquals(AutoEqStrategy.EXACT, back.autoEq.strategy)
        assertEquals("cabin-baseline", back.autoEq.name)
        assertEquals(2, back.autoEq.bands.size)
        assertEquals(-1.5, back.autoEq.preampDb, 0.0)
        assertEquals(0.8, back.autoEq.amount, 0.0)
        assertEquals(0.4, back.vocalRider.amount, 0.0)
    }

    @Test
    fun preV12JsonMissingFourNewFieldsLoadsWithDefaults() {
        // v1.2 之前的完整旧 JSON：不含 preampDb / limiter / autoEq / vocalRider 四个字段
        val legacyV11 = """
            {
              "schemaVersion": 1,
              "id": "legacy-v11",
              "channels": [
                { "index": 0, "gainDb": -1.0, "delayMs": 0.25, "polarity": -1, "mute": false,
                  "peq": [ { "type": "PK", "fcHz": 90.3, "gainDb": 1.5, "q": 1.4142135623730951 } ] }
              ],
              "crossover": { "type": "LR24", "hpHz": 60.0, "lpHz": 120.0, "lfeLpHz": 120.0, "satellitesLpHz": null },
              "upmix": { "mode": "off", "widthDb": 0.0, "heightMode": "off" },
              "compensation": { "enable": false, "speedLevel": 0, "volumeCompEnabled": true },
              "guards": { "capCurveDb": 8.0, "capSideHardDb": 2.5, "capSideSoftDb": 1.2, "capModalDb": 7.0 },
              "meta": { "name": "legacy", "source": "manual", "seat": "driver", "createdAt": "", "factoryBaselineHash": "" }
            }
        """.trimIndent()
        val p = json.decodeFromString<TuningPreset>(legacyV11)
        assertEquals("legacy-v11", p.id)
        assertEquals(1, p.channels.size)
        assertEquals(-1.0, p.channel(0).gainDb, 0.0)
        assertEquals(-1, p.channel(0).polarity)
        assertEquals(1, p.channel(0).peq.size)
        assertEquals(ChannelParams(index = 1), p.channel(1))
        // 四个新增字段按默认值补齐
        assertEquals(0.0, p.preampDb, 0.0)
        assertEquals(-1.0, p.limiter.thresholdDb, 0.0)
        assertEquals(AutoEqCfg(), p.autoEq)
        assertEquals(AutoEqStrategy.NATURAL, p.autoEq.strategy)
        assertEquals(false, p.autoEq.enabled)
        assertEquals(0.0, p.autoEq.preampDb, 0.0)
        assertEquals(1.0, p.autoEq.amount, 0.0)
        assertEquals(VocalRiderCfg(), p.vocalRider)
        assertEquals(false, p.vocalRider.enabled)
        assertEquals(0.0, p.vocalRider.amount, 0.0)
    }

    @Test
    fun strategyEnumParsesLegacyStringsAndSerializesLowercase() {
        fun decodeStrategy(raw: String): AutoEqStrategy {
            val jsonText = """{"schemaVersion":1,"id":"s","autoEq":{"enabled":true,"strategy":"$raw","bands":[]}}"""
            return json.decodeFromString<TuningPreset>(jsonText).autoEq.strategy
        }
        assertEquals(AutoEqStrategy.EXACT, decodeStrategy("exact"))
        assertEquals(AutoEqStrategy.NATURAL, decodeStrategy("natural"))
        assertEquals(AutoEqStrategy.GRID, decodeStrategy("grid"))
        // 旧字符串兼容：大小写/空白容错，未知值回退默认 natural
        assertEquals(AutoEqStrategy.NATURAL, decodeStrategy(" Natural "))
        assertEquals(AutoEqStrategy.GRID, decodeStrategy("GRID"))
        assertEquals(AutoEqStrategy.NATURAL, decodeStrategy("legacy-unknown"))
        assertEquals(AutoEqStrategy.NATURAL, AutoEqStrategy.DEFAULT)

        val encoded = json.encodeToString(
            TuningPreset(autoEq = AutoEqCfg(enabled = true, strategy = AutoEqStrategy.GRID)),
        )
        assertTrue(encoded.contains("\"strategy\":\"grid\""))
        assertEquals(AutoEqStrategy.GRID, json.decodeFromString<TuningPreset>(encoded).autoEq.strategy)
    }

    @Test
    fun customPresetKeepsPeqAndDelays() {
        val p = TuningPreset(
            id = "test-1",
            channels = TuningPreset.defaultChannels().map { ch ->
                if (ch.index == 0) ch.copy(
                    gainDb = -1.5,
                    delayMs = 0.25,
                    polarity = -1,
                    peq = listOf(PeqBand("PK", 90.3, 3.0, 1.4142135623730951)),
                ) else ch
            },
        )
        val back = json.decodeFromString<TuningPreset>(json.encodeToString(p))
        val fl = back.channel(0)
        assertEquals(-1.5, fl.gainDb, 0.0)
        assertEquals(-1, fl.polarity)
        assertEquals(1, fl.peq.size)
        assertEquals(90.3, fl.peq[0].fcHz, 0.0)
        assertEquals(ChannelParams(index = 1), back.channel(1))
    }
}
