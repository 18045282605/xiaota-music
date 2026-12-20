package com.xiaota.engine.android

import org.junit.Assert.assertEquals
import org.junit.Test

class ThreeDaDeviceSelectorTest {

    @Test
    fun selectsDeviceByAddressHintNotByDevId() {
        val addresses = listOf(
            "bus0_media_out",
            "bus10_3da_out",
            "bus1_navigation",
        )
        assertEquals(1, ThreeDaDeviceSelector.selectIndex(addresses))
    }

    @Test
    fun selectsWhenDevIdIsNot29() {
        // 真车 dev id 随开机变化，只有 address 含 bus10_3da_out 才算命中
        val addresses = listOf("bus0_media_out", "bus10_3da_out")
        assertEquals(1, ThreeDaDeviceSelector.selectIndex(addresses))
    }

    @Test
    fun returnsMinusOneWhenNoThreeDaDevice() {
        val addresses = listOf("bus0_media_out", "bus1_navigation", "bus2_bt_out")
        assertEquals(-1, ThreeDaDeviceSelector.selectIndex(addresses))
    }
}
