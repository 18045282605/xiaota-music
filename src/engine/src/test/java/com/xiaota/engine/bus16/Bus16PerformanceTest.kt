package com.xiaota.engine.bus16

import com.xiaota.engine.api.PeqBand
import com.xiaota.engine.core.ThreeDaProtocol
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.sin

/** 第 5 节 #6：实时性能（xRT/CPU、音频线程零分配、连续 10 分钟渲染）与 7.6.5 连续切换稳定性。 */
class Bus16PerformanceTest {

    private val blockFrames = 256
    private val fs = 48000

    private fun allDspConfig(): Bus16Config {
        val channels = Bus16Config.defaultChannels().map { ch ->
            val idx = ch.index
            ch.copy(
                gainDb = -1.0 - (idx % 4) * 0.5,
                polarity = if (idx % 2 == 0) 1 else -1,
                delayMs = 0.5 + (idx % 3) * 0.25,
                peq = listOf(
                    PeqBand("PK", 800.0 + idx * 120.0, 2.0, 1.4142135623730951),
                    PeqBand("HS", 8000.0, -1.0, 0.7071067811865476),
                ),
            )
        }
        return Bus16Config.default().copy(
            channels = channels,
            equalLoudness = EqualLoudnessConfig(enabled = true, volume = 0.6, smoothMs = 1500),
            limiter = LimiterConfig(enabled = true, ceilingDb = -1.0, kneeRatio = 0.8, masterRampMs = 130),
        )
    }

    private fun makeActiveBlock(phaseOffset: Double = 0.0): AudioBlock16 {
        val block = AudioBlock16(blockFrames)
        for (c in 0 until 16) {
            // 256 帧整周期（187.5 Hz 整数倍），块循环无相位跳变，便于检测引擎自身爆音
            val freq = 187.5 * (c + 1)
            val amp = 0.12
            for (i in 0 until blockFrames) {
                block.planes[c][i] = (amp * sin(2.0 * PI * freq * i / fs + phaseOffset + c * 0.3)).toFloat()
            }
        }
        block.setFrames(blockFrames)
        return block
    }

    @Test
    fun offlineRenderSpeedAndCpuUsageAt48kBlock256All16StripsDspOn() {
        val pipeline = Bus16Pipeline(allDspConfig())
        val block = makeActiveBlock()
        val pkt = ByteBuffer.allocate(ThreeDaProtocol.PACKET_BYTES)
        repeat(400) {
            pipeline.processBus16Block(block)
            if (pipeline.hasPendingPacket()) {
                pkt.clear()
                pipeline.drainPacket(pkt)
            }
        }
        val audioSeconds = 10.0
        val blocks = (fs * audioSeconds / blockFrames).toInt() // 1875 blocks
        val framesBefore = pipeline.framesProcessed
        val t0 = System.nanoTime()
        repeat(blocks) {
            pipeline.processBus16Block(block)
            if (pipeline.hasPendingPacket()) {
                pkt.clear()
                pipeline.drainPacket(pkt)
            }
        }
        val elapsedSec = (System.nanoTime() - t0) / 1e9
        val xrt = audioSeconds / elapsedSec
        val cpuPercent = elapsedSec / audioSeconds * 100.0
        println(
            "PERF: 16 strips x (gain+polarity+delay+2 PEQ) + equal-loudness + limiter; " +
                "audio=${audioSeconds}s elapsed=${"%.4f".format(elapsedSec)}s xRT=${"%.2f".format(xrt)}x " +
                "CPU(single-core)=${"%.2f".format(cpuPercent)}%",
        )
        assertEquals(blocks * blockFrames, (pipeline.framesProcessed - framesBefore).toInt())
        assertTrue("xRT must be > 1x realtime, got $xrt", xrt > 1.0)
        assertTrue("single-core CPU should be well under 100%, got $cpuPercent%", cpuPercent < 100.0)
        assertTrue("output finite and under ceiling", pipeline.outputPeak <= 1.0f)
    }

    @Test
    fun audioThreadSteadyStateIsZeroAllocation() {
        val pipeline = Bus16Pipeline(allDspConfig())
        val block = makeActiveBlock()
        val pkt = ByteBuffer.allocate(ThreeDaProtocol.PACKET_BYTES)
        fun run(n: Int) {
            repeat(n) {
                pipeline.processBus16Block(block)
                if (pipeline.hasPendingPacket()) {
                    pkt.clear()
                    pipeline.drainPacket(pkt)
                }
            }
        }
        run(500) // warmup + JIT
        val a0 = Bus16TestSupport.allocatedBytes()
        val a1 = Bus16TestSupport.allocatedBytes()
        val before = Bus16TestSupport.allocatedBytes()
        run(2000)
        val after = Bus16TestSupport.allocatedBytes()
        if (a0 != null && a1 != null && before != null && after != null) {
            // 反射调用本身会分配少量对象；先标定一次调用开销，再扣掉
            val callOverhead = a1 - a0
            val rawDelta = after - before
            val audioDelta = rawDelta - callOverhead
            println(
                "ALLOC: steady-state 2000 blocks (512k frames) raw=$rawDelta bytes, " +
                    "measurementOverhead=$callOverhead bytes, audioPathDelta=$audioDelta bytes",
            )
            assertTrue("audio path must not allocate, audioDelta=$audioDelta bytes", audioDelta < 4 * 1024)
        } else {
            println("ALLOC: ThreadMXBean allocation counter unavailable on this runtime")
        }
    }

    @Test
    fun tenMinutesContinuousRenderWithTrackPresetAmbienceSwitchingNoPops() {
        val configs = listOf(
            Bus16Presets.natural(),
            Bus16Presets.live(),
            Bus16Presets.surround(),
            Bus16Presets.night(),
            Bus16Presets.private(),
            Bus16Presets.natural().copy(
                ambience = AmbienceConfig(
                    enabled = true,
                    aux = AmbienceConfig.defaultAuxBuses().map { it.copy(enabled = it.index == 0 || it.index == 1) },
                ),
            ),
        )
        val pipeline = Bus16Pipeline(configs[0])
        val blockA = makeActiveBlock()
        val pkt = ByteBuffer.allocate(ThreeDaProtocol.PACKET_BYTES).order(ByteOrder.LITTLE_ENDIAN)
        val totalBlocks = (10 * 60 * fs) / blockFrames // 112,500
        val switchEvery = 375 // ≈2 s
        val ceilingInt = ceil(0.8912509381337456 * 32768.0).toInt()
        var maxAbs = 0
        var maxDelta = 0
        var maxDeltaInfo = ""
        var prevLast = IntArray(12)
        var configIndex = 0
        var packets = 0
        val t0 = System.nanoTime()
        for (b in 0 until totalBlocks) {
            if (b > 0 && b % switchEvery == 0) {
                configIndex = (configIndex + 1) % configs.size
                // 模拟切预设/开关氛围：10 ms 淡出淡入 + 氛围自身 200 ms 平滑
                pipeline.setConfigSmooth(configs[configIndex], fadeMs = 10)
            }
            pipeline.processBus16Block(blockA)
            if (pipeline.hasPendingPacket()) {
                pkt.clear()
                pipeline.drainPacket(pkt)
                packets++
                val payloadBase = ThreeDaProtocol.PAYLOAD_OFFSET
                for (f in 0 until ThreeDaProtocol.PAYLOAD_FRAMES) {
                    val base = payloadBase + f * 12 * 2
                    for (c in 0 until 12) {
                        val v = pkt.getShort(base + c * 2).toInt()
                        val av = abs(v)
                        if (av > maxAbs) maxAbs = av
                        val d = abs(v - prevLast[c])
                        if (d > maxDelta) {
                            maxDelta = d
                            maxDeltaInfo = "block=$b pkt=$packets frame=$f ch=$c cfg=$configIndex prev=${prevLast[c]} v=$v"
                        }
                        prevLast[c] = v
                    }
                }
            }
        }
        val elapsedSec = (System.nanoTime() - t0) / 1e9
        println(
            "10MIN: blocks=$totalBlocks frames=${pipeline.framesProcessed} packets=${pipeline.packetsBuilt} " +
                "drained=$packets elapsed=${"%.2f".format(elapsedSec)}s maxAbs=$maxAbs maxDelta=$maxDelta " +
                "limited=${pipeline.limitedSamples} peak=${pipeline.outputPeak} maxDeltaAt=[$maxDeltaInfo]",
        )
        assertEquals(10L * 60 * fs, pipeline.framesProcessed)
        assertEquals((10L * 60 * fs / 1024L).toInt(), pipeline.packetsBuilt.toInt())
        assertEquals(pipeline.packetsBuilt.toInt(), packets)
        assertTrue("peak must stay under ceiling, maxAbs=$maxAbs", maxAbs <= ceilingInt)
        assertTrue("no accumulated pops, maxDelta=$maxDelta", maxDelta < 6000)
    }

    @Test
    fun delayDoesNotDriftOverLongRun() {
        val cfg = Bus16Config.passthrough().copy(
            channels = Bus16Config.defaultChannels().map { ch ->
                if (ch.index == 0) ch.copy(delayMs = 1.0) else ch // 48 samples
            },
        )
        val pipeline = Bus16Pipeline(cfg)
        val pkt = ByteBuffer.allocate(ThreeDaProtocol.PACKET_BYTES).order(ByteOrder.LITTLE_ENDIAN)
        val block = AudioBlock16(blockFrames)
        val totalBlocks = (30 * fs) / blockFrames // 30 s
        val impulsePeriodFrames = 10 * fs
        val absPositions = ArrayList<Int>()
        for (b in 0 until totalBlocks) {
            for (c in 0 until 16) block.planes[c].fill(0f)
            val frameBase = b * blockFrames
            if (frameBase % impulsePeriodFrames == 0) block.planes[0][0] = 0.5f
            block.setFrames(blockFrames)
            pipeline.processBus16Block(block)
            if (pipeline.hasPendingPacket()) {
                pkt.clear()
                pipeline.drainPacket(pkt)
                val packetFrameBase = (pipeline.packetsBuilt - 1) * 1024L
                val base = ThreeDaProtocol.PAYLOAD_OFFSET
                for (f in 0 until ThreeDaProtocol.PAYLOAD_FRAMES) {
                    if (pkt.getShort(base + f * 12 * 2).toInt() != 0) {
                        absPositions.add((packetFrameBase + f).toInt())
                    }
                }
            }
        }
        assertTrue("expected >= 3 impulses, got $absPositions", absPositions.size >= 3)
        assertEquals(48, absPositions[0])
        for (i in 1 until absPositions.size) {
            assertEquals("delay drift detected at impulse $i", impulsePeriodFrames, absPositions[i] - absPositions[i - 1])
        }
    }
}
