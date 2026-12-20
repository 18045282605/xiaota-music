package com.xiaota.engine.bus16

import com.xiaota.engine.api.EngineMode
import com.xiaota.engine.api.OutputRoute
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** 第 5 节 #7：生命周期（pin/恢复/强杀 journal/焦点/看门狗/切路由 reconfigure/测试静默模式）。 */
class EngineLifecycleTest {

    private class FakeFactoryControl(var snapshot: FactorySnapshot) : FactoryAudioControl {
        val ops = ArrayList<String>()
        var available = true
        var ignoreWrites = false
        var failRestore = false
        var readbackOverride: FactorySnapshot? = null

        override fun isAvailable(): Boolean = available

        override fun readSnapshot(): FactorySnapshot? {
            ops.add("read")
            return readbackOverride ?: snapshot
        }

        override fun writeEq(eq: List<Int>): Boolean {
            ops.add("writeEq:$eq")
            if (!ignoreWrites) snapshot = snapshot.copy(eq = eq)
            return true
        }

        override fun writeSurround(mode: Int): Boolean {
            ops.add("writeSurround:$mode")
            if (!ignoreWrites) snapshot = snapshot.copy(surround = mode)
            return true
        }

        override fun restoreSnapshot(snapshot: FactorySnapshot): Boolean {
            ops.add("restore:$snapshot")
            if (failRestore) return false
            if (!ignoreWrites) this.snapshot = snapshot
            return true
        }
    }

    private class FakeSink : EngineOutputPort {
        var openCalls = 0
        var startCalls = 0
        var pauseCalls = 0
        var stopCalls = 0
        var releaseCalls = 0
        var openResult = true
        var startResult = true
        var ready = false
        var playing = false
        var openedRoute: OutputRoute? = null

        override fun open(route: OutputRoute): Boolean {
            openCalls++
            openedRoute = route
            if (!openResult) return false
            ready = true
            return true
        }

        override fun start(): Boolean {
            startCalls++
            if (!startResult) return false
            playing = true
            return true
        }

        override fun pause() {
            pauseCalls++
            playing = false
        }

        override fun flush() {}
        override fun stop() {
            stopCalls++
            playing = false
        }

        override fun release() {
            releaseCalls++
            playing = false
            ready = false
        }

        override val isReady: Boolean get() = ready
        override val isPlaying: Boolean get() = playing
    }

    private class FakeFocusPort(var grant: Boolean = true) : AudioFocusPort {
        var requestCalls = 0
        var abandonCalls = 0
        override fun requestAudioFocus(): Boolean {
            requestCalls++
            return grant
        }

        override fun abandonAudioFocus() {
            abandonCalls++
        }
    }

    private fun baseline(): FactorySnapshot = FactorySnapshot(
        eq = listOf(1, -1, -1, 1, 1, 1, 0, 0, 0),
        surround = 1,
        loudness = 1,
        smartVolume = 2,
        volumeAdaptive = true,
        headrest = 3,
    )

    private fun controller(
        control: FakeFactoryControl,
        store: FactoryJournalStore,
        sinks: MutableList<FakeSink>,
        focus: FakeFocusPort = FakeFocusPort(),
        watchdog: PlaybackWatchdog = PlaybackWatchdog(),
        sleeperCalls: MutableList<Long>? = null,
    ): EngineController {
        val pin = FactoryPinController(
            control = control,
            store = store,
            configuredSurround = 2,
            requiredEqBands = 9,
            settleDelayMs = 200,
            sleeper = { ms -> sleeperCalls?.add(ms) },
        )
        return EngineController(
            sinkFactory = { route ->
                val s = FakeSink()
                sinks.add(s)
                s
            },
            pinController = pin,
            focusPort = focus,
            watchdog = watchdog,
            engineMode = EngineMode.HYBRID,
            enableShutdownHook = false,
        )
    }

    @Test
    fun pinSuccessWritesZeroEqConfiguredSurroundReadbackThenStopRestoresBaseline() {
        val initial = baseline()
        val control = FakeFactoryControl(initial)
        val store = InMemoryFactoryJournalStore()
        val sinks = ArrayList<FakeSink>()
        val sleeps = ArrayList<Long>()
        val focus = FakeFocusPort()
        val c = controller(control, store, sinks, focus, sleeperCalls = sleeps)

        assertTrue(c.start(OutputRoute.THREE_DA_12CH))
        assertEquals(EngineState.RUNNING, c.state)
        assertEquals(listOf(200L), sleeps) // save→pin→100–300 ms→读回
        assertEquals(List(9) { 0 }, control.snapshot.eq)
        assertEquals(2, control.snapshot.surround)
        assertEquals(initial, store.loadPendingRestore()) // dirty journal 持久化
        // 顺序：read 当前快照 → writeEq → writeSurround → read 读回校验
        assertEquals("read", control.ops[0])
        assertTrue(control.ops[1].startsWith("writeEq:"))
        assertEquals("writeSurround:2", control.ops[2])
        assertEquals("read", control.ops[3])
        assertEquals(1, sinks.size)
        assertEquals(OutputRoute.THREE_DA_12CH, sinks[0].openedRoute)

        c.stop()
        assertEquals(EngineState.IDLE, c.state)
        assertEquals(initial, control.snapshot) // 恢复原厂快照
        assertNull(store.loadPendingRestore()) // 清 journal
        assertEquals(1, sinks[0].releaseCalls)
        assertTrue(control.ops.any { it.startsWith("restore:") })
    }

    @Test
    fun pinReadbackMismatchAbortsAndRestoresBaseline() {
        val initial = baseline()
        val control = FakeFactoryControl(initial)
        control.ignoreWrites = true // 写接口返回 true 但读回不变 → 模拟读回不一致
        val store = InMemoryFactoryJournalStore()
        val sinks = ArrayList<FakeSink>()
        val c = controller(control, store, sinks)

        assertFalse(c.start(OutputRoute.THREE_DA_12CH))
        assertEquals(EngineState.IDLE, c.state)
        assertTrue(c.lastError!!.contains("readback mismatch"))
        assertEquals(initial, control.snapshot) // 已恢复基线
        assertNull(store.loadPendingRestore()) // 恢复成功才清 journal
        assertTrue(sinks.isEmpty()) // 未建轨
        assertTrue(control.ops.any { it.startsWith("restore:") })
    }

    @Test
    fun killLeavesDirtyJournalAndNextStartupRestoresBeforeFreshSnapshotAndPin() {
        val initial = baseline()
        val control = FakeFactoryControl(initial)
        val store = InMemoryFactoryJournalStore()
        val sinksA = ArrayList<FakeSink>()
        val a = controller(control, store, sinksA)
        assertTrue(a.start(OutputRoute.THREE_DA_12CH))
        assertEquals(List(9) { 0 }, control.snapshot.eq)
        assertEquals(2, control.snapshot.surround)
        // 模拟强杀：不调用 a.stop()；原厂不会自动恢复，journal 仍 dirty
        assertNotNull(store.loadPendingRestore())
        assertTrue(control.snapshot != initial)

        // 下次启动：新 controller 共享同一 journal store 与仍处于 pinned 的原厂状态
        control.ops.clear()
        val sinksB = ArrayList<FakeSink>()
        val b = controller(control, store, sinksB)
        assertTrue(b.start(OutputRoute.THREE_DA_12CH))
        // 先恢复旧快照（读回校验）再读当前快照作为新会话基线，然后再次 pin
        assertTrue(control.ops[0].startsWith("restore:$initial"))
        assertEquals("read", control.ops[1])
        val firstWriteIdx = control.ops.indexOfFirst { it.startsWith("writeEq:") }
        val readBeforePin = control.ops.subList(0, firstWriteIdx).count { it == "read" }
        assertTrue("must read fresh snapshot before pin", readBeforePin >= 2)
        // 新会话基线 = 恢复后的原厂快照（不是重启前缓存的旧值）
        assertEquals(initial, store.loadPendingRestore())
        assertEquals(List(9) { 0 }, control.snapshot.eq)
        assertEquals(2, control.snapshot.surround)
        b.stop()
        assertEquals(initial, control.snapshot)
        assertNull(store.loadPendingRestore())
    }

    @Test
    fun fileJournalSurvivesNewProcessInstance() {
        val file = File.createTempFile("xiaota-factory-journal-", ".json")
        try {
            val initial = baseline()
            val control = FakeFactoryControl(initial)
            val storeA = FileFactoryJournalStore(file)
            val sinksA = ArrayList<FakeSink>()
            val a = controller(control, storeA, sinksA)
            assertTrue(a.start(OutputRoute.THREE_DA_12CH))
            // 不 stop（模拟强杀）；文件 journal 仍在
            assertTrue(file.exists())
            // 新“进程”：新 store 实例读取同一文件
            control.ops.clear()
            val storeB = FileFactoryJournalStore(file)
            assertEquals(initial, storeB.loadPendingRestore())
            val sinksB = ArrayList<FakeSink>()
            val b = controller(control, storeB, sinksB)
            assertTrue(b.start(OutputRoute.THREE_DA_12CH))
            assertTrue(control.ops[0].startsWith("restore:"))
            b.stop()
            assertFalse(file.exists())
            assertEquals(initial, control.snapshot)
        } finally {
            file.delete()
        }
    }

    @Test
    fun focusLossTransientPausesImmediatelyAndRegainDoesNotAutoResume() {
        val control = FakeFactoryControl(baseline())
        val store = InMemoryFactoryJournalStore()
        val sinks = ArrayList<FakeSink>()
        val focus = FakeFocusPort()
        var focusPausedCallbacks = 0
        val c = controller(control, store, sinks, focus)
        c.setCallbacks(object : EngineControllerCallbacks {
            override fun onFocusLostTransientPaused() {
                focusPausedCallbacks++
            }
        })
        assertTrue(c.start(OutputRoute.THREE_DA_12CH))
        assertTrue(c.play())
        val sink = sinks[0]
        assertEquals(PlaybackState.PLAYING, c.playbackState)
        assertEquals(1, focus.requestCalls)
        assertEquals(1, sink.startCalls)

        // 失焦：立即暂停，不等待
        c.onAudioFocusChange(AudioFocusChange.LOSS_TRANSIENT)
        assertEquals(PlaybackState.PAUSED, c.playbackState)
        assertEquals(1, sink.pauseCalls)
        assertEquals(1, focusPausedCallbacks)
        assertEquals(1, focus.abandonCalls)
        assertFalse(c.watchdog.isTiming)

        // 失焦恢复：不得自动续播
        c.onAudioFocusChange(AudioFocusChange.GAIN)
        assertEquals(PlaybackState.PAUSED, c.playbackState)
        assertEquals(1, sink.startCalls) // 没有自动 start
        assertFalse(c.watchdog.isTiming)

        // 停止释放焦点
        c.stop()
        assertTrue(focus.abandonCalls >= 1)
        assertEquals(EngineState.IDLE, c.state)
    }

    @Test
    fun explicitPlayRequestsFocusOnlyWhenActuallyPlayingAndStopReleasesIt() {
        val control = FakeFactoryControl(baseline())
        val store = InMemoryFactoryJournalStore()
        val sinks = ArrayList<FakeSink>()
        val focus = FakeFocusPort()
        val c = controller(control, store, sinks, focus)
        assertTrue(c.start(OutputRoute.THREE_DA_12CH))
        // 仅 start 未播放：不请求焦点
        assertEquals(0, focus.requestCalls)
        assertTrue(c.play())
        assertEquals(1, focus.requestCalls)
        c.pause()
        assertEquals(1, focus.abandonCalls)
        assertEquals(PlaybackState.PAUSED, c.playbackState)
        // 再次播放重新请求焦点
        assertTrue(c.play())
        assertEquals(2, focus.requestCalls)
        c.stop()
        assertEquals(2, focus.abandonCalls)
    }

    @Test
    fun testSilentModePreventsAutoPlayAndBackgroundFocusGrab() {
        val control = FakeFactoryControl(baseline())
        val store = InMemoryFactoryJournalStore()
        val sinks = ArrayList<FakeSink>()
        val focus = FakeFocusPort()
        val c = controller(control, store, sinks, focus)
        assertTrue(c.start(OutputRoute.THREE_DA_12CH, autoPlay = true, testSilentMode = true))
        assertEquals(EngineState.RUNNING, c.state)
        assertEquals(PlaybackState.STOPPED, c.playbackState)
        assertEquals(0, sinks[0].startCalls)
        assertEquals(0, focus.requestCalls)
        assertFalse(sinks[0].isPlaying)
        c.stop()

        // 非测试静默模式且 autoPlay=true 才自动起播
        val sinks2 = ArrayList<FakeSink>()
        val focus2 = FakeFocusPort()
        val c2 = controller(FakeFactoryControl(baseline()), InMemoryFactoryJournalStore(), sinks2, focus2)
        assertTrue(c2.start(OutputRoute.THREE_DA_12CH, autoPlay = true, testSilentMode = false))
        assertEquals(PlaybackState.PLAYING, c2.playbackState)
        assertEquals(1, sinks2[0].startCalls)
        assertEquals(1, focus2.requestCalls)
        c2.stop()
    }

    @Test
    fun routeSwitchRebuildsSinkClearsWatchdogLatchAndReconfiguresCurrentTrack() {
        var now = 0L
        val watchdog = PlaybackWatchdog(timeoutMs = 6000L, clockMs = { now })
        val control = FakeFactoryControl(baseline())
        val store = InMemoryFactoryJournalStore()
        val sinks = ArrayList<FakeSink>()
        val c = controller(control, store, sinks, watchdog = watchdog)
        val reconfigures = ArrayList<String>()
        val routeEvents = ArrayList<OutputRoute?>()
        c.setCallbacks(object : EngineControllerCallbacks {
            override fun onRouteChanged(route: OutputRoute?) {
                routeEvents.add(route)
            }

            override fun onReconfigureCurrentTrack(reason: String) {
                reconfigures.add(reason)
            }
        })
        assertTrue(c.start(OutputRoute.THREE_DA_12CH))
        assertTrue(c.play())
        assertTrue(watchdog.isTiming)

        // 触发一次超时锁存 → 自动回退 2ch 并 reconfigure 当前曲
        now += 7000
        assertTrue(c.tickWatchdog())
        assertEquals(OutputRoute.STEREO_2CH, c.route)
        assertEquals(2, sinks.size)
        assertEquals(OutputRoute.STEREO_2CH, sinks[1].openedRoute)
        assertTrue(reconfigures.isNotEmpty())
        assertTrue(routeEvents.contains(OutputRoute.STEREO_2CH))
        assertTrue(watchdog.isLatched)

        // 显式切路由清锁、重建 sink 并再次 reconfigure
        val before = reconfigures.size
        assertTrue(c.switchRoute(OutputRoute.THREE_DA_12CH, "explicit switch"))
        assertFalse(watchdog.isLatched)
        assertEquals(OutputRoute.THREE_DA_12CH, c.route)
        assertEquals(3, sinks.size)
        assertEquals(OutputRoute.THREE_DA_12CH, sinks[2].openedRoute)
        assertEquals(1, sinks[2].startCalls) // 原来在播 → 新 sink 重新起播
        assertTrue(reconfigures.size > before)
        assertTrue(reconfigures.last().contains("explicit switch"))
        c.stop()
    }

    @Test
    fun watchdogOnlyTimesWhilePlayingRouteReadyAndNotPausedBufferingOrFocusLost() {
        var now = 0L
        val w = PlaybackWatchdog(timeoutMs = 6000L, clockMs = { now })
        w.updateState(playing = true, routeReady = true, buffering = false, focusHeld = true)
        assertTrue(w.isTiming)
        now += 5000
        assertFalse(w.tick())
        // 暂停不计时
        w.updateState(playing = false, routeReady = true, buffering = false, focusHeld = true)
        assertFalse(w.isTiming)
        now += 10000
        assertFalse(w.tick())
        // 恢复计时从 0 开始
        w.updateState(playing = true, routeReady = true, buffering = false, focusHeld = true)
        now += 5000
        assertFalse(w.tick())
        // 缓冲不计时
        w.updateState(playing = true, routeReady = true, buffering = true, focusHeld = true)
        assertFalse(w.isTiming)
        now += 10000
        assertFalse(w.tick())
        // 失焦不计时
        w.updateState(playing = true, routeReady = true, buffering = false, focusHeld = false)
        assertFalse(w.isTiming)
        now += 10000
        assertFalse(w.tick())
        // 路由未就绪不计时
        w.updateState(playing = true, routeReady = false, buffering = false, focusHeld = true)
        assertFalse(w.isTiming)
        now += 10000
        assertFalse(w.tick())
        // 恢复：重新计时，达到 6 s 超时锁存
        w.updateState(playing = true, routeReady = true, buffering = false, focusHeld = true)
        now += 5999
        assertFalse(w.tick())
        now += 1
        assertTrue(w.tick())
        assertTrue(w.isLatched)
        assertFalse(w.isTiming)
        // 锁存后不再重复触发
        w.updateState(playing = true, routeReady = true, buffering = false, focusHeld = true)
        assertFalse(w.isTiming)
        now += 10000
        assertFalse(w.tick())
        // 显式切路由清锁
        w.clearLatchOnRouteSwitch()
        assertFalse(w.isLatched)
        w.updateState(playing = true, routeReady = true, buffering = false, focusHeld = true)
        now += 6000
        assertTrue(w.tick())
        assertEquals(2, w.timeoutCount)
    }

    @Test
    fun bufferingStopsWatchdogDuringControllerPlayback() {
        var now = 0L
        val watchdog = PlaybackWatchdog(timeoutMs = 6000L, clockMs = { now })
        val c = controller(FakeFactoryControl(baseline()), InMemoryFactoryJournalStore(), ArrayList(), watchdog = watchdog)
        assertTrue(c.start(OutputRoute.THREE_DA_12CH))
        assertTrue(c.play())
        now += 4000
        c.onBuffering(true)
        assertFalse(watchdog.isTiming)
        now += 20000
        assertFalse(c.tickWatchdog())
        c.onBuffering(false)
        assertTrue(watchdog.isTiming)
        now += 6000
        assertTrue(c.tickWatchdog())
        c.stop()
    }

    @Test
    fun callStateHookPausesWithoutAutoResumeAndIsTestable() {
        val c = controller(FakeFactoryControl(baseline()), InMemoryFactoryJournalStore(), ArrayList())
        var lastCall: Boolean? = null
        c.setCallStateHook(object : CallStateHook {
            override fun onCallStateChanged(inCall: Boolean) {
                lastCall = inCall
            }
        })
        assertTrue(c.start(OutputRoute.THREE_DA_12CH))
        assertTrue(c.play())
        c.onCallStateChanged(true)
        assertEquals(true, lastCall)
        assertEquals(PlaybackState.PAUSED, c.playbackState)
        c.onCallStateChanged(false)
        assertEquals(false, lastCall)
        assertEquals(PlaybackState.PAUSED, c.playbackState) // 不承诺自动恢复
        c.stop()
    }

    @Test
    fun callStateTransientFallbackDoesNotLockFailedThisBootAndHangupTriggersRouteReallowed() {
        val sinks = ArrayList<FakeSink>()
        val controller = EngineController(
            sinkFactory = { route ->
                val s = FakeSink()
                // 模拟 486：通话态 3DA 被 AudioPolicy 拒绝 status -38
                if (route == OutputRoute.THREE_DA_12CH) s.openResult = false
                sinks.add(s)
                s
            },
            pinController = null,
            focusPort = FakeFocusPort(),
            watchdog = PlaybackWatchdog(),
            engineMode = EngineMode.HYBRID,
            enableShutdownHook = false,
        )
        var reallowed = 0
        val reconfigured = ArrayList<String>()
        controller.setCallbacks(object : EngineControllerCallbacks {
            override fun onRouteReallowed() {
                reallowed++
            }

            override fun onReconfigureCurrentTrack(reason: String) {
                reconfigured.add(reason)
            }
        })
        // 通话中冷启：3DA 被拒 → 瞬态回退 2ch，不锁 failedThisBoot
        controller.onCallStateChanged(true)
        assertTrue(controller.start(OutputRoute.THREE_DA_12CH))
        assertEquals(EngineState.RUNNING, controller.state)
        assertEquals(OutputRoute.STEREO_2CH, controller.route)
        assertTrue(controller.transientCallFallback)
        assertFalse(controller.failedThisBoot)
        assertEquals(PlaybackState.STOPPED, controller.playbackState) // 不自动续播/起播
        assertTrue(reconfigured.any { it.contains("in-call") })
        // 挂断：onRouteReallowed 让上层重载当前曲；不自动续播
        controller.onCallStateChanged(false)
        assertEquals(1, reallowed)
        assertFalse(controller.transientCallFallback)
        assertFalse(controller.failedThisBoot)
        assertEquals(PlaybackState.STOPPED, controller.playbackState)
        // 挂断后显式切回 3DA 仍可重试（没有失败锁）；这里让新 sink 打开成功
        val oldFactory = controller
        // 用新的 controller 验证非通话失败锁与显式清锁
        val sinks2 = ArrayList<FakeSink>()
        var failThreeDa = true
        val c2 = EngineController(
            sinkFactory = { route ->
                val s = FakeSink()
                if (route == OutputRoute.THREE_DA_12CH && failThreeDa) s.openResult = false
                sinks2.add(s)
                s
            },
            pinController = null,
            focusPort = FakeFocusPort(),
            watchdog = PlaybackWatchdog(),
            engineMode = EngineMode.HYBRID,
            enableShutdownHook = false,
        )
        assertFalse(c2.start(OutputRoute.THREE_DA_12CH)) // 非通话失败：锁 failedThisBoot
        assertTrue(c2.failedThisBoot)
        assertEquals(EngineState.IDLE, c2.state)
        failThreeDa = false
        assertTrue(c2.start(OutputRoute.THREE_DA_12CH))
        assertEquals(OutputRoute.THREE_DA_12CH, c2.route)
        assertFalse(c2.failedThisBoot) // 新会话/新 controller 不继承失败锁
        c2.stop()
        oldFactory.stop()
    }

    @Test
    fun adaptiveHooksDefaultOffAndRequirePrivacyForMicFeatures() {
        val cfg = AdaptiveHooksConfig()
        val ctl = AdaptiveHookController(cfg)
        assertFalse(ctl.speedCompensationActive)
        assertFalse(ctl.roadNoiseCompensationActive)
        assertFalse(ctl.noiseReductionActive)
        assertFalse(ctl.conversationModeActive)
        // 即使配置打开，无稳定信号 / 未过隐私验证也不激活
        val on = AdaptiveHookController(
            AdaptiveHooksConfig(
                speedCompensationEnabled = true,
                roadNoiseCompensationEnabled = true,
                noiseReductionEnabled = true,
                conversationModeEnabled = true,
                micPrivacyVerified = false,
            ),
        )
        assertFalse(on.speedCompensationActive)
        assertFalse(on.roadNoiseCompensationActive)
        assertFalse(on.noiseReductionActive)
        assertFalse(on.conversationModeActive)
        on.attachSpeedNoiseProvider(object : SpeedNoiseProvider {
            override fun currentSpeedKph(): Float = 60f
            override fun currentRoadNoiseDb(): Float = 70f
        })
        assertTrue(on.speedCompensationActive)
        assertTrue(on.roadNoiseCompensationActive)
        assertFalse(on.noiseReductionActive)
    }
}
