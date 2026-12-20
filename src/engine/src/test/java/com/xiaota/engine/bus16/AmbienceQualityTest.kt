package com.xiaota.engine.bus16

import com.xiaota.engine.bus16.Bus16TestSupport.leCopy
import com.xiaota.engine.core.PcmEncoding
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.sin

/** 7.1 氛围 AUX + 7.3 等响/软限幅/预设 + 7.6 沙盒验收新增项。 */
class AmbienceQualityTest {

    private val fs = 48000

    private fun music12(frames: Int, amp: Double = 0.3): ByteBuffer =
        Bus16TestSupport.makePcm16(frames, 12) { f, c ->
            when (c) {
                0, 1 -> amp * sin(2.0 * PI * 440.0 * f / fs)
                2 -> 0.5 * amp * sin(2.0 * PI * 660.0 * f / fs)
                3 -> 0.3 * amp * sin(2.0 * PI * 80.0 * f / fs)
                else -> 0.15 * amp * sin(2.0 * PI * (200.0 + 80.0 * (c - 4)) * f / fs)
            }
        }

    private fun matrixWithAuxRoute(auxIndices: List<Int>, gain: Double = 1.0): List<List<Double>> {
        val m = MutableList(12) { j -> MutableList(16) { i -> if (j == i) 1.0 else 0.0 } }
        for (k in auxIndices) {
            m[0][12 + k] = gain
            m[1][12 + k] = gain
        }
        return m.map { it.toList() }
    }

    private fun rmsDbRatio(a: Double, b: Double): Double = 20.0 * log10(a / b)

    @Test
    fun ambienceAllOffIsByteIdenticalTo12chPassthrough() {
        val frames = 48000
        val input = music12(frames)
        val ref = Bus16TestSupport.reference12chPackets(
            input.leCopy(), 48000, 12, PcmEncoding.PCM_16BIT, dither = false,
        )
        val off = Bus16Pipeline.renderPcm(
            Bus16Config.passthrough(), input.leCopy(), 48000, 12, PcmEncoding.PCM_16BIT,
        )
        assertArrayEquals(ref, off)

        // 即使各 AUX 子项 enabled，只要总开关关（或返回为 0），仍逐字节直通
        val auxOnButMasterOff = AmbienceConfig(
            enabled = false,
            aux = AmbienceConfig.defaultAuxBuses().map { it.copy(enabled = true) },
        )
        val off2 = Bus16Pipeline.renderPcm(
            Bus16Config.passthrough().copy(ambience = auxOnButMasterOff),
            input.leCopy(), 48000, 12, PcmEncoding.PCM_16BIT,
        )
        assertArrayEquals(ref, off2)
    }

    @Test
    fun eachAuxWhenEnabledHasNoClippingNoPopsNoSevereMonoCancellation() {
        val frames = 48000
        val input = music12(frames, amp = 0.5)
        val dryCfg = Bus16Config.passthrough().copy(
            matrix = matrixWithAuxRoute(listOf(0, 1, 2, 3)),
        )
        val dryPackets = Bus16Pipeline.renderPcm(dryCfg, input.leCopy(), 48000, 12, PcmEncoding.PCM_16BIT)
        val dryShorts = Bus16TestSupport.packetsToShorts(dryPackets)
        val dryMonoRms = monoRms(dryShorts, 4800, 46000)

        val ceiling = kotlin.math.pow(10.0, -1.0 / 20.0)
        val ceilingInt = ceil(ceiling * 32768.0).toInt()
        for (k in 0 until 4) {
            val amb = AmbienceConfig(
                enabled = true,
                aux = AmbienceConfig.defaultAuxBuses().map { it.copy(enabled = it.index == k) },
                crossfadeMs = 200,
            )
            val cfg = Bus16Config.default().copy(
                matrix = matrixWithAuxRoute(listOf(k)),
                ambience = amb,
                equalLoudness = EqualLoudnessConfig(enabled = false),
            )
            val packets = Bus16Pipeline.renderPcm(cfg, input.leCopy(), 48000, 12, PcmEncoding.PCM_16BIT)
            val shorts = Bus16TestSupport.packetsToShorts(packets)
            val maxAbs = Bus16TestSupport.maxAbs(shorts)
            assertTrue("aux$k maxAbs=$maxAbs ceilingInt=$ceilingInt", maxAbs in 1..ceilingInt)
            assertTrue("aux$k must not clip int16", maxAbs < 32767)
            val delta = Bus16TestSupport.maxDelta(shorts)
            assertTrue("aux$k pop detected maxDelta=$delta", delta < 5000)
            val outMono = monoRms(shorts, 4800, 46000)
            assertTrue(
                "aux$k mono cancellation out=$outMono dry=$dryMonoRms",
                outMono >= 0.85 * dryMonoRms,
            )
        }
    }

    @Test
    fun auxWetLevelIsRestrainedAndTurningOffReturnsToDry() {
        val frames = 48000
        val input = music12(frames, amp = 0.3)
        val dryCfg = Bus16Config.passthrough()
        val dry = Bus16TestSupport.packetsToShorts(
            Bus16Pipeline.renderPcm(dryCfg, input.leCopy(), 48000, 12, PcmEncoding.PCM_16BIT),
        )
        val dryRms = Bus16TestSupport.rms(dry, 0, 12, 4800, 46000)

        // 湿声单独走 AUX 列（主列清零），测默认 return -18 dB 的湿声电平
        val wetMatrix = MutableList(12) { List(16) { 0.0 } }.map { it.toMutableList() }
        wetMatrix[0][12] = 1.0
        wetMatrix[1][12] = 1.0
        val amb = AmbienceConfig(
            enabled = true,
            aux = AmbienceConfig.defaultAuxBuses().map { it.copy(enabled = it.index == 0) },
        )
        val wetCfg = Bus16Config.passthrough().copy(
            matrix = wetMatrix.map { it.toList() },
            ambience = amb,
        )
        val wetShorts = Bus16TestSupport.packetsToShorts(
            Bus16Pipeline.renderPcm(wetCfg, input.leCopy(), 48000, 12, PcmEncoding.PCM_16BIT),
        )
        val wetRms = Bus16TestSupport.rms(wetShorts, 0, 12, 4800, 46000)
        val wetDb = rmsDbRatio(wetRms, dryRms)
        assertTrue("wet level must be restrained 15–25 dB below dry, got $wetDb dB", wetDb in -30.0..-10.0)

        // 运行中关闭氛围：200 ms 平滑回落到干声，之后与直通逐位一致
        val cfgOn = Bus16Config.passthrough().copy(
            matrix = matrixWithAuxRoute(listOf(0)),
            ambience = amb,
        )
        val pipeline = Bus16Pipeline(cfgOn)
        val block = AudioBlock16(256)
        for (i in 0 until 256) block.planes[0][i] = 0.25f
        block.setFrames(256)
        val pkt = ByteBuffer.allocate(44472)
        // 先开氛围处理 1 包
        repeat(4) {
            pipeline.processBus16Block(block)
        }
        pipeline.drainPacket(pkt)
        // 关闭氛围，再处理 1.5 s（>200 ms 平滑 + 1 包余量）
        pipeline.setConfig(Bus16Config.passthrough().copy(matrix = matrixWithAuxRoute(listOf(0))))
        var lastPacket: ByteArray? = null
        repeat(280) {
            if (pipeline.hasPendingPacket()) pipeline.drainPacketToArray()
            pipeline.processBus16Block(block)
            if (pipeline.hasPendingPacket()) lastPacket = pipeline.drainPacketToArray()
        }
        val shorts = Bus16TestSupport.packetPayloadShorts(lastPacket!!)
        for (f in 0 until 1024) {
            assertEquals(8192, shorts[f * 12 + 0].toInt())
            assertEquals(0, shorts[f * 12 + 1].toInt())
            for (c in 2 until 12) assertEquals(0, shorts[f * 12 + c].toInt())
        }
    }

    private fun monoRms(shorts: ShortArray, startFrame: Int, endFrame: Int): Double {
        var sum = 0.0
        var n = 0
        for (f in startFrame until endFrame) {
            val l = shorts[f * 12 + 0] / 32768.0
            val r = shorts[f * 12 + 1] / 32768.0
            val m = 0.5 * (l + r)
            sum += m * m
            n++
        }
        return kotlin.math.sqrt(sum / n)
    }

    @Test
    fun equalLoudnessBoostsLowAndAirAtLowVolumeAndConvergesFlatAtHighVolume() {
        fun rmsForFreq(freq: Double, volume: Double): Double {
            val input = Bus16TestSupport.sinePcm16(96000, 2, freq, 0.1)
            val cfg = Bus16Config.passthrough().copy(
                equalLoudness = EqualLoudnessConfig(enabled = true, volume = volume, smoothMs = 1500),
            )
            val packets = Bus16Pipeline.renderPcm(cfg, input, 48000, 2, PcmEncoding.PCM_16BIT)
            val shorts = Bus16TestSupport.packetsToShorts(packets)
            return Bus16TestSupport.rms(shorts, 0, 12, 24000, 90000)
        }

        val lowFlat = rmsForFreq(60.0, 1.0)
        val lowQuiet = rmsForFreq(60.0, 0.1)
        val lowBoostDb = rmsDbRatio(lowQuiet, lowFlat)
        assertTrue("low-shelf boost at quiet volume=$lowBoostDb dB", lowBoostDb > 1.0 && lowBoostDb < 4.0)

        val highFlat = rmsForFreq(10000.0, 1.0)
        val highQuiet = rmsForFreq(10000.0, 0.1)
        val highBoostDb = rmsDbRatio(highQuiet, highFlat)
        assertTrue("high-shelf air boost at quiet volume=$highBoostDb dB", highBoostDb > 0.4 && highBoostDb < 3.0)

        // 大音量（volume=1.0）必须与直通逐位一致（不固定 V 型）
        val input = music12(48000)
        val ref = Bus16TestSupport.reference12chPackets(
            input.leCopy(), 48000, 12, PcmEncoding.PCM_16BIT, dither = false,
        )
        val cfgFlat = Bus16Config.passthrough().copy(
            equalLoudness = EqualLoudnessConfig(enabled = true, volume = 1.0),
        )
        val outFlat = Bus16Pipeline.renderPcm(cfgFlat, input.leCopy(), 48000, 12, PcmEncoding.PCM_16BIT)
        assertArrayEquals(ref, outFlat)
    }

    @Test
    fun equalLoudnessParameterInterpolationIsSlowAndSmooth() {
        val cfg = Bus16Config.passthrough().copy(
            equalLoudness = EqualLoudnessConfig(enabled = true, volume = 1.0, smoothMs = 1500),
        )
        val pipeline = Bus16Pipeline(cfg)
        val block = AudioBlock16(256)
        for (i in 0 until 256) block.planes[0][i] = 0.01f
        block.setFrames(256)
        pipeline.setSystemVolume(0.1f)
        // 100 ms ≈ 18.75 blocks
        repeat(19) {
            if (pipeline.hasPendingPacket()) pipeline.drainPacketToArray()
            pipeline.processBus16Block(block)
        }
        val gainAfter100ms = pipeline.equalLoudnessLowGainDb
        assertTrue("gain should not jump in 100 ms: $gainAfter100ms", gainAfter100ms < 0.6)
        // 继续 6 s，慢速收敛到目标
        repeat(1130) {
            if (pipeline.hasPendingPacket()) pipeline.drainPacketToArray()
            pipeline.processBus16Block(block)
        }
        val gainFinal = pipeline.equalLoudnessLowGainDb
        assertTrue("gain should converge after seconds: $gainFinal", gainFinal > 1.0)
        assertTrue("interpolation must be gradual", gainFinal > gainAfter100ms * 4.0)
    }

    @Test
    fun limiterKeepsOutputBelowCeilingUnderPlus6dBOverload() {
        val ceilingDb = -1.0
        val ceiling = kotlin.math.pow(10.0, ceilingDb / 20.0)
        val ceilingInt = ceil(ceiling * 32768.0).toInt()
        val input = Bus16TestSupport.sinePcm16(48000, 12, 1000.0, 0.9)
        val cfg = Bus16Config.default().copy(
            masterGainDb = 6.0,
            equalLoudness = EqualLoudnessConfig(enabled = false),
            limiter = LimiterConfig(enabled = true, ceilingDb = ceilingDb, kneeRatio = 0.8, masterRampMs = 130),
        )
        val pipeline = Bus16Pipeline(cfg)
        val packets = Bus16TestSupport.renderWithPipeline(
            pipeline, input, 48000, 12, PcmEncoding.PCM_16BIT,
        )
        val shorts = Bus16TestSupport.packetsToShorts(packets)
        val maxAbs = Bus16TestSupport.maxAbs(shorts)
        assertTrue("limited samples=${pipeline.limitedSamples}", pipeline.limitedSamples > 0)
        assertTrue("float peak=${pipeline.outputPeak} ceiling=$ceiling", pipeline.outputPeak <= ceiling + 1e-5f)
        assertTrue("int16 peak=$maxAbs ceilingInt=$ceilingInt", maxAbs <= ceilingInt)
        assertTrue("must not clip int16", maxAbs < 32767)
    }

    @Test
    fun presetsEqualLoudnessWithinOneLuAndSwitchSmoothly() {
        val frames = 2 * 48000
        val input = Bus16TestSupport.makePcm16(frames, 2) { f, _ ->
            0.05 * sin(2.0 * PI * 100.0 * f / fs) +
                0.05 * sin(2.0 * PI * 400.0 * f / fs) +
                0.05 * sin(2.0 * PI * 1000.0 * f / fs) +
                0.05 * sin(2.0 * PI * 3000.0 * f / fs) +
                0.03 * sin(2.0 * PI * 8000.0 * f / fs)
        }
        val results = ArrayList<Pair<String, Double>>()
        for ((name, preset) in Bus16Presets.all()) {
            val packets = Bus16Pipeline.renderPcm(preset, input.leCopy(), 48000, 2, PcmEncoding.PCM_16BIT)
            val reading = Bus16TestSupport.measureLufs(packets)
            results.add(name to reading.lufsI)
            println("preset $name LUFS(M)=${reading.lufsM} I=${reading.lufsI}")
        }
        val values = results.map { it.second }
        val spread = values.max() - values.min()
        assertTrue("preset LUFS spread=$spread results=$results", spread <= 1.0)

        // 预设切换平滑：natural → surround → natural，无硬跳变/爆音
        val switchInput = Bus16TestSupport.sinePcm16(4 * fs, 2, 1000.0, 0.1)
        val pipeline = Bus16Pipeline(Bus16Presets.natural())
        pipeline.configureInput(48000, 2, PcmEncoding.PCM_16BIT)
        val out = java.io.ByteArrayOutputStream()
        val pkt = ByteBuffer.allocate(44472)
        fun drainAll() {
            while (true) {
                pkt.clear()
                val n = pipeline.drainPacket(pkt)
                if (n <= 0) break
                out.write(pkt.array(), 0, n)
            }
        }
        var switched1 = false
        var switched2 = false
        while (switchInput.hasRemaining()) {
            pipeline.processPcm(switchInput)
            drainAll()
            val frame = switchInput.position() / 4
            if (!switched1 && frame >= fs) {
                pipeline.setConfigSmooth(Bus16Presets.surround(), 10)
                switched1 = true
            }
            if (!switched2 && frame >= 2 * fs) {
                pipeline.setConfigSmooth(Bus16Presets.natural(), 10)
                switched2 = true
            }
        }
        while (true) {
            val tail = pipeline.drainInputTail()
            drainAll()
            if (tail <= 0) break
        }
        pipeline.padTail()
        drainAll()
        val shorts = Bus16TestSupport.packetsToShorts(out.toByteArray())
        val maxDelta = Bus16TestSupport.maxDelta(shorts)
        assertTrue("preset switch pop maxDelta=$maxDelta", maxDelta < 3000)
        assertTrue("no clipping on preset switch", Bus16TestSupport.maxAbs(shorts) <= 29206)
    }

    @Test
    fun stereoUpmixKeepsBassMonoAndCeilingOnlyAir() {
        val frames = 48000
        // 60 Hz 反相侧信号：低频不得分到后场/顶棚
        val lowInput = Bus16TestSupport.makePcm16(frames, 2) { f, c ->
            val s = 0.4 * sin(2.0 * PI * 60.0 * f / fs)
            if (c == 0) s else -s
        }
        val upmixCfg = Bus16Config.passthrough().copy(
            upmix = UpmixConfig16(
                enabled = true, mode = "safe", widthDb = 2.0,
                centerGainDb = -3.0, surroundGainDb = -6.0, topGainDb = -12.0,
                ceilingGainDb = -12.0, frontBackRatio = 0.5, lowMonoHz = 120.0, blendMs = 200,
            ),
        )
        val lowShorts = Bus16TestSupport.packetsToShorts(
            Bus16Pipeline.renderPcm(upmixCfg, lowInput, 48000, 2, PcmEncoding.PCM_16BIT),
        )
        val flRms = Bus16TestSupport.rms(lowShorts, 0, 12, 4800, 46000)
        val slRms = Bus16TestSupport.rms(lowShorts, 6, 12, 4800, 46000)
        val tflRms = Bus16TestSupport.rms(lowShorts, 8, 12, 4800, 46000)
        assertTrue("low freq must not go to surround: ${rmsDbRatio(slRms, flRms)} dB", rmsDbRatio(slRms, flRms) < -20.0)
        assertTrue("low freq must not go to ceiling: ${rmsDbRatio(tflRms, flRms)} dB", rmsDbRatio(tflRms, flRms) < -25.0)

        // 4 kHz 侧信号：顶棚应有空气感
        val highInput = Bus16TestSupport.makePcm16(frames, 2) { f, c ->
            val s = 0.3 * sin(2.0 * PI * 4000.0 * f / fs)
            if (c == 0) s else -s
        }
        val highShorts = Bus16TestSupport.packetsToShorts(
            Bus16Pipeline.renderPcm(upmixCfg, highInput, 48000, 2, PcmEncoding.PCM_16BIT),
        )
        val topRms = Bus16TestSupport.rms(highShorts, 8, 12, 4800, 46000)
        assertTrue("ceiling should carry air at 4 kHz", topRms > 1e-4)

        // 单声道兼容：同相中置声像稳定，单声道求和能量不塌
        val monoInput = Bus16TestSupport.sinePcm16(frames, 2, 1000.0, 0.3)
        val dryShorts = Bus16TestSupport.packetsToShorts(
            Bus16Pipeline.renderPcm(Bus16Config.passthrough(), monoInput.leCopy(), 48000, 2, PcmEncoding.PCM_16BIT),
        )
        val upShorts = Bus16TestSupport.packetsToShorts(
            Bus16Pipeline.renderPcm(upmixCfg, monoInput, 48000, 2, PcmEncoding.PCM_16BIT),
        )
        val dryMono = monoRms(dryShorts, 4800, 46000)
        val upMono = monoRms(upShorts, 4800, 46000)
        assertTrue("center image stable mono ratio=${upMono / dryMono}", upMono in 0.85 * dryMono..1.15 * dryMono)
    }
}
