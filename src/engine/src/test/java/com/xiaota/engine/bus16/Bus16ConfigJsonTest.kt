package com.xiaota.engine.bus16

import com.xiaota.engine.api.PeqBand
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 统一 JSON 配置：矩阵/增益/延时/PEQ/氛围/等响/限幅/钩子全部从一份 JSON 驱动。 */
class Bus16ConfigJsonTest {

    @Test
    fun defaultConfigRoundTripsAndHasSafeDefaults() {
        val cfg = Bus16Config.default()
        val text = Bus16ConfigJson.encode(cfg)
        assertTrue(text.contains("\"matrix\""))
        assertTrue(text.contains("\"channels\""))
        assertTrue(text.contains("\"delayMs\":0.0"))
        assertFalse("no guessed physical speaker mapping", text.contains("physical"))
        assertFalse("no guessed speaker delay table", text.contains("delay_ms"))
        val back = Bus16ConfigJson.decode(text)
        assertEquals(cfg, back)
        assertEquals(16, back.channels.size)
        assertTrue(back.channels.all { it.delayMs == 0.0 }) // 不猜测任何延时表
        // 默认矩阵：j=0..11 直通，ch12–15 列为 0
        for (j in 0 until 12) {
            assertEquals(1.0, back.matrix[j][j], 0.0)
            for (i in 12 until 16) assertEquals(0.0, back.matrix[j][i], 0.0)
        }
        // 默认氛围关、AUX 关、7.5 自适应全关
        assertFalse(back.ambience.enabled)
        assertTrue(back.ambience.aux.all { !it.enabled })
        assertFalse(back.adaptive.speedCompensationEnabled)
        assertFalse(back.adaptive.roadNoiseCompensationEnabled)
        assertFalse(back.adaptive.noiseReductionEnabled)
        assertFalse(back.adaptive.conversationModeEnabled)
        // 默认等响：volume=1.0 → 0 dB；限幅默认 -1 dBFS
        assertEquals(1.0, back.equalLoudness.volume, 0.0)
        assertEquals(-1.0, back.limiter.ceilingDb, 0.0)
        assertTrue(back.limiter.enabled)
        assertFalse(back.dither)
    }

    @Test
    fun customConfigWithMatrixDspAmbienceRoundTrips() {
        val m = MutableList(12) { j -> MutableList(16) { i -> if (j == i) 1.0 else 0.0 } }
        m[0][12] = 0.25
        m[3][0] = -0.5
        val channels = Bus16Config.defaultChannels().map { ch ->
            when (ch.index) {
                0 -> ch.copy(
                    gainDb = -1.5, polarity = -1, delayMs = 0.5,
                    peq = listOf(PeqBand("PK", 1000.0, 2.0, 1.4142135623730951)),
                )
                12 -> ch.copy(gainDb = -18.0)
                else -> ch
            }
        }
        val cfg = Bus16Config.default().copy(
            matrix = m.map { it.toList() },
            channels = channels,
            masterGainDb = -0.5,
            ambience = AmbienceConfig(
                enabled = true,
                aux = AmbienceConfig.defaultAuxBuses().map {
                    if (it.index == 0) it.copy(enabled = true, sendDb = -3.0, returnDb = -20.0, preDelayMs = 5.0, width = 0.7)
                    else it
                },
                crossfadeMs = 250,
            ),
            equalLoudness = EqualLoudnessConfig(enabled = true, volume = 0.35, smoothMs = 2000),
            limiter = LimiterConfig(enabled = true, ceilingDb = -1.0, kneeRatio = 0.75),
            upmix = UpmixConfig16(enabled = true, mode = "safe", widthDb = 1.5, blendMs = 220),
        )
        val back = Bus16ConfigJson.decode(Bus16ConfigJson.encode(cfg))
        assertEquals(cfg, back)
        assertEquals(0.25, back.matrix[0][12], 0.0)
        assertEquals(-0.5, back.matrix[3][0], 0.0)
        assertEquals(-1.5, back.channels[0].gainDb, 0.0)
        assertEquals(0.5, back.channels[0].delayMs, 0.0)
        assertEquals(1, back.channels[0].peq.size)
        assertEquals(0.7, back.ambience.aux[0].width, 0.0)
        assertEquals(250, back.ambience.crossfadeMs)
        assertEquals(0.35, back.equalLoudness.volume, 0.0)
        assertEquals(1.5, back.upmix.widthDb, 0.0)
    }

    @Test
    fun partialJsonUsesDefaultsAndIgnoresUnknownFields() {
        val minimal = """{"schemaVersion":1,"futureField":"x","limiter":{"ceilingDb":-2.0}}"""
        val cfg = Bus16ConfigJson.decode(minimal)
        assertEquals(1, cfg.schemaVersion)
        assertEquals(-2.0, cfg.limiter.ceilingDb, 0.0)
        assertTrue(cfg.limiter.enabled)
        assertEquals(16, cfg.channels.size)
        assertEquals(12, cfg.matrix.size)
    }

    @Test
    fun internalBusNamingMatchesB0toB11PlusO0toO3() {
        for (i in 0 until 12) assertEquals("B$i", AudioBlock16.busName(i))
        for (i in 0 until 4) assertEquals("O$i", AudioBlock16.busName(12 + i))
        assertEquals(16, AudioBlock16.MAIN_BUS_NAMES.size + AudioBlock16.AUX_BUS_NAMES.size)
        assertEquals("O0_AUX1_FRONT", AuxBusConfig(index = 0).name)
        assertEquals("O3_AUX4_LOW_FILL", AuxBusConfig(index = 3).name)
    }

    @Test
    fun presetsAllSerializeAndDecode() {
        val names = Bus16Presets.all().map { it.first }
        assertEquals(listOf("natural", "live", "surround", "night", "private"), names)
        for ((_, preset) in Bus16Presets.all()) {
            val back = Bus16ConfigJson.decode(Bus16ConfigJson.encode(preset))
            assertEquals(preset, back)
        }
    }
}
