package com.xiaota.core.tuning

import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

class TuningDraftTest {

    @Test fun defaultDraftCoversTwelveLogicalChannelsInOrder() {
        val draft = TuningDraft.default()
        assertEquals(12, draft.channels.size)
        assertEquals(
            listOf("FL", "FR", "FC", "LFE", "BL", "BR", "SL", "SR", "TFL", "TFR", "TBL", "TBR"),
            draft.channels.map { it.name },
        )
        assertEquals((0..11).toList(), draft.channels.map { it.index })
        assertTrue(draft.provisional)
    }

    @Test fun delayIsQuantizedTo48kSamplesAndClamped() {
        // 1 sample @ 48 kHz = 1/48 ms ≈ 0.020833 ms
        val q = quantizeDelayMs(2.6)
        val samples = q * 48.0
        assertTrue(abs(samples - Math.round(samples)) < 1e-9)
        assertEquals(0.0, quantizeDelayMs(-3.0))
        assertEquals(20.0, quantizeDelayMs(99.0))

        val ch = TuningDraft.default().channel(0).withDelayMs(5.833)
        assertEquals(ch.quantizedDelayMs, ch.delayMs)
        assertEquals((ch.delayMs * 48.0).toInt().let { Math.round(ch.delayMs * 48.0).toInt() }, ch.delaySamples)
    }

    @Test fun polarityOnlyAcceptsPlusOrMinusOne() {
        val ch = TuningDraft.default().channel(0)
        assertEquals(-1, ch.withPolarity(-5).polarity)
        assertEquals(1, ch.withPolarity(0).polarity)
        assertEquals(1, ch.withPolarity(9).polarity)
        assertEquals(-1, ch.withPolarity(-1).polarity)
    }

    @Test fun gainAndPeqEditsClampAndStep() {
        val ch = TuningDraft.default().channel(0)
            .withGainDb(99.0)
            .withPeqGain(2, -99.0)
        assertEquals(6.0, ch.gainDb)
        assertEquals(-12.0, ch.peq.first { it.id == 2 }.gainDb)

        var edited = TuningDraft.default().updateChannel(3) { it.withPolarity(-1).withDelayMs(1.0) }
        assertEquals(-1, edited.channel(3).polarity)
        assertEquals(1.0, edited.channel(3).delayMs)
        assertEquals(1, edited.channel(0).polarity) // 其他通道不受影响

        val added = ch.addPeqBand()
        assertEquals(4, added.peq.size)
        val removed = added.removePeqBand(4)
        assertEquals(3, removed.peq.size)
    }

    @Test fun peqLimitIsSixBands() {
        var ch = TuningDraft.default().channel(0)
        repeat(10) { ch = ch.addPeqBand() }
        assertEquals(MAX_PEQ_BANDS, ch.peq.size)
    }

    @Test fun stubResponseReactsToGainDelayAndPolarity() {
        val flat = TuningDraft.default().channel(0)
        assertEquals(0.0, StubResponseModel.magnitudeDb(flat, 480.0), 1e-9)

        val boosted = flat.withPeqGain(2, 6.0)
        assertTrue(StubResponseModel.magnitudeDb(boosted, 480.0) > 5.0)
        assertTrue(abs(StubResponseModel.magnitudeDb(boosted, 480.0)) > abs(StubResponseModel.magnitudeDb(boosted, 20000.0)))

        val delayed = flat.withDelayMs(1.0)
        // 1 ms 延时在 440 Hz 处约 -158.4°，不会像 1 kHz 那样正好整周期回绕到 0°
        assertNotEquals(StubResponseModel.phaseDeg(flat, 440.0), StubResponseModel.phaseDeg(delayed, 440.0))
        val flipped = flat.withPolarity(-1)
        val deg = StubResponseModel.phaseDeg(flipped, 1000.0)
        assertTrue(deg > -180.0 && deg <= 180.0)
    }

    @Test fun stubResponseFrequenciesAreLogSpacedAndBounded() {
        val freqs = StubResponseModel.sampleFrequencies(31)
        assertEquals(31, freqs.size)
        assertEquals(StubResponseModel.FREQ_MIN_HZ, freqs.first(), 1e-6)
        assertEquals(StubResponseModel.FREQ_MAX_HZ, freqs.last(), 1e-3)
        assertTrue(freqs.zipWithNext().all { (a, b) -> b > a })
    }
}
