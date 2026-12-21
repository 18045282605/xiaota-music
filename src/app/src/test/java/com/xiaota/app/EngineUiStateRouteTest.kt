package com.xiaota.app

import com.xiaota.engine.api.EngineStatus
import com.xiaota.engine.api.OutputRoute
import com.xiaota.feature.engine.EngineUiState
import kotlin.test.Test
import kotlin.test.assertEquals

class EngineUiStateRouteTest {

    @Test
    fun tabletFallbackStatusShowsStereoFallbackCapsuleText() {
        val state = EngineUiState(
            status = EngineStatus(
                opened = true,
                route = OutputRoute.STEREO_2CH,
                fallbackReason = "bus10_3da_out 不可用，已回退 2ch",
            ),
        )
        assertEquals("STEREO FALLBACK", state.routeLabel)
        assertEquals(true, state.ready)
    }

    @Test
    fun realCar3daStatusShows12ch48k3daCapsuleText() {
        val state = EngineUiState(
            status = EngineStatus(
                opened = true,
                route = OutputRoute.THREE_DA_12CH,
                factorySdkAvailable = true,
            ),
        )
        assertEquals("12CH · 48K · 3DA", state.routeLabel)
        assertEquals(true, state.ready)
    }

    @Test
    fun routeLabelFollowsStatusRouteAndCallFallback() {
        assertEquals(
            "STEREO FALLBACK",
            EngineUiState(
                status = EngineStatus(opened = true, route = OutputRoute.STEREO_2CH),
                inCall = true,
            ).routeLabel,
        )
        assertEquals(
            "STEREO · 48K",
            EngineUiState(
                status = EngineStatus(opened = true, route = OutputRoute.STEREO_2CH),
            ).routeLabel,
        )
        assertEquals(
            "引擎未就绪",
            EngineUiState(status = EngineStatus(opened = false, route = null)).routeLabel,
        )
    }
}
