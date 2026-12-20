package com.xiaota.engine.core

import com.xiaota.engine.api.ChannelParams
import com.xiaota.engine.api.EngineSpec
import com.xiaota.engine.api.PeqBand
import com.xiaota.engine.api.TuningPreset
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
    }

    @Test
    fun partialJsonUsesDefaultsAndIgnoresUnknownFields() {
        val minimal = """{"schemaVersion":1,"id":"car-base","futureField":123}"""
        val p = json.decodeFromString<TuningPreset>(minimal)
        assertEquals("car-base", p.id)
        assertEquals(12, p.channels.size)
        assertEquals(8.0, p.guards.capCurveDb, 0.0)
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
