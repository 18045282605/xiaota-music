package com.xiaota.core.source

import com.aurora06.source.FailureReason
import com.aurora06.source.Source
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class SourceHealthCenterTest {

    private class FakeClock(var now: Long = 1_000_000L) {
        val fn: () -> Long = { now }
    }

    @Test
    fun failuresTripCooldownAndSuccessClosesBreaker() {
        val clock = FakeClock()
        val center = SourceHealthCenter(
            clock = clock.fn,
            failureThreshold = 3,
            baseCooldownMs = 1_000L,
            maxCooldownMs = 8_000L,
        )
        center.recordFailure(Source.QQ, FailureReason.NETWORK, "timeout 1")
        center.recordFailure(Source.QQ, FailureReason.NETWORK, "timeout 2")
        assertEquals(SourceHealthState.DEGRADED, center.stateOf(Source.QQ))
        assertEquals(2, center.record(Source.QQ).consecutiveFailures)
        assertFalse(center.isCircuitOpen(Source.QQ))

        center.recordFailure(Source.QQ, FailureReason.NETWORK, "timeout 3")
        assertEquals(SourceHealthState.COOLING_DOWN, center.stateOf(Source.QQ))
        assertTrue(center.isCircuitOpen(Source.QQ))
        assertEquals(1_000L, center.cooldownRemainingMs(Source.QQ))
        assertTrue(Source.QQ in center.coolingDownSources())

        clock.now += 1_000L
        assertEquals(SourceHealthState.HALF_OPEN, center.stateOf(Source.QQ))
        assertFalse(center.isCircuitOpen(Source.QQ))

        center.recordSuccess(Source.QQ)
        assertEquals(SourceHealthState.HEALTHY, center.stateOf(Source.QQ))
        assertEquals(0, center.record(Source.QQ).consecutiveFailures)
        assertEquals(0L, center.cooldownRemainingMs(Source.QQ))
        assertTrue(center.recentLogs().any { it.message.contains("半开恢复成功") })
    }

    @Test
    fun halfOpenFailureDoublesCooldownUpToMaximum() {
        val clock = FakeClock()
        val center = SourceHealthCenter(
            clock = clock.fn,
            failureThreshold = 1,
            baseCooldownMs = 1_000L,
            maxCooldownMs = 5_000L,
        )
        center.recordFailure(Source.KUGOU, FailureReason.NETWORK, "down")
        assertEquals(1_000L, center.record(Source.KUGOU).activeCooldownMs)

        clock.now += 1_000L
        assertEquals(SourceHealthState.HALF_OPEN, center.stateOf(Source.KUGOU))
        center.recordFailure(Source.KUGOU, FailureReason.NETWORK, "still down")
        assertEquals(2_000L, center.record(Source.KUGOU).activeCooldownMs)
        assertEquals(SourceHealthState.COOLING_DOWN, center.stateOf(Source.KUGOU))

        clock.now += 2_000L
        center.recordFailure(Source.KUGOU, FailureReason.NETWORK, "still down 2")
        assertEquals(4_000L, center.record(Source.KUGOU).activeCooldownMs)

        clock.now += 4_000L
        center.recordFailure(Source.KUGOU, FailureReason.NETWORK, "still down 3")
        assertEquals(5_000L, center.record(Source.KUGOU).activeCooldownMs)
        assertTrue(center.recentLogs().any { it.message.contains("半开恢复失败") })
    }

    @Test
    fun trackLevelFailuresDoNotTripCircuitButAreLogged() {
        val clock = FakeClock()
        val center = SourceHealthCenter(
            clock = clock.fn,
            failureThreshold = 3,
            baseCooldownMs = 1_000L,
        )
        val trackReasons = listOf(
            FailureReason.VIP_REQUIRED,
            FailureReason.DRM_BLOCKED,
            FailureReason.REGION_BLOCKED,
            FailureReason.COPYRIGHT_RESTRICTED,
            FailureReason.LOGIN_REQUIRED,
            FailureReason.NO_STREAM,
            FailureReason.NOT_FOUND,
        )
        trackReasons.forEach { reason ->
            center.recordFailure(Source.NETEASE, reason, "曲目受限：${reason.name}")
        }
        val record = center.record(Source.NETEASE)
        assertEquals(SourceHealthState.HEALTHY, center.stateOf(Source.NETEASE))
        assertEquals(0, record.consecutiveFailures)
        assertEquals(trackReasons.size, record.totalFailures)
        assertEquals(FailureReason.NOT_FOUND, record.lastFailureReason)
        assertNotNull(record.lastError)
        assertTrue(center.coolingDownSources().isEmpty())
        assertTrue(center.recentLogs().any { it.message.contains("曲目级失败") })
        assertTrue(center.recentLogs().any { it.message.contains("VIP_REQUIRED") })
        assertTrue(center.recentLogs().any { it.message.contains("DRM_BLOCKED") })
        assertTrue(center.recentLogs().any { it.message.contains("REGION_BLOCKED") })
        assertTrue(center.recentLogs().any { it.message.contains("COPYRIGHT_RESTRICTED") })
    }

    @Test
    fun logsKeepOnlyMostRecentTwenty() {
        val clock = FakeClock()
        val center = SourceHealthCenter(clock = clock.fn, logLimit = 20)
        repeat(30) { index ->
            clock.now += 1_000L
            center.recordFailure(Source.MIGU, FailureReason.NETWORK, "failure-$index")
        }
        val logs = center.recentLogs()
        assertEquals(20, logs.size)
        assertTrue(logs.last().message.contains("failure-29"))
        assertFalse(logs.any { it.message.contains("failure-9") })
        assertTrue(logs.zipWithNext().all { (a, b) -> a.atMs <= b.atMs })
    }

    @Test
    fun diagnosticsTextShowsStateCooldownLastErrorCapabilitiesAndLogs() {
        val clock = FakeClock()
        val center = SourceHealthCenter(
            clock = clock.fn,
            failureThreshold = 1,
            baseCooldownMs = 30_000L,
        )
        center.recordFailure(Source.QQ, FailureReason.NETWORK, "连接超时")
        val text = center.diagnosticsText()
        assertTrue(text.contains("【音源健康与熔断】"))
        assertTrue(text.contains("QQ 音乐：冷却中（剩 30s）"))
        assertTrue(text.contains("最近错误[NETWORK] 连接超时"))
        assertTrue(text.contains("能力：搜索 · 取流 · 歌词 · 扫码登录"))
        assertTrue(text.contains("最近日志"))
    }

    @Test
    fun staticCapabilitiesDeclareLoginAndFeatures() {
        assertTrue(sourceCapabilities(Source.QQ).login)
        assertTrue(sourceCapabilities(Source.NETEASE).login)
        assertTrue(sourceCapabilities(Source.KUGOU).login)
        assertFalse(sourceCapabilities(Source.KUWO).login)
        assertFalse(sourceCapabilities(Source.MIGU).login)
        assertTrue(sourceCapabilities(Source.QQ).summary().contains("扫码登录"))
        assertTrue(sourceCapabilities(Source.KUWO).summary().contains("无需登录"))
        assertFalse(sourceCapabilities(Source.LOCAL).search)
        assertTrue(sourceCapabilities(Source.LOCAL).stream)
    }
}
