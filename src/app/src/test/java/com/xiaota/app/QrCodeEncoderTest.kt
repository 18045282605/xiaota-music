package com.xiaota.app

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class QrCodeEncoderTest {
    @Test
    fun encodesLoginContentIntoSquareMatrixWithDarkModules() {
        val content = "https://music.163.com/login?codekey=9f1c2b7d-4a4e-4d7a-9a3e-0d1f6b2c8e11"
        val matrix = QrCodeEncoder.encodeMatrix(content, 480)
        assertEquals(480, matrix.width)
        assertEquals(480, matrix.height)
        var dark = 0
        for (y in 0 until matrix.height) {
            for (x in 0 until matrix.width) {
                if (matrix.get(x, y)) dark++
            }
        }
        assertTrue(dark > 480 * 480 / 10, "二维码暗模块过少: $dark")
        assertTrue(dark < 480 * 480 * 9 / 10, "二维码暗模块过多: $dark")
        // 留白：左上角像素应为白色静区；三个定位角象限（左上/右上/左下）都应含大量暗模块
        assertTrue(!matrix.get(0, 0), "左上角应保留白色静区")
        fun darkIn(x0: Int, y0: Int, x1: Int, y1: Int): Int {
            var c = 0
            for (y in y0 until y1) for (x in x0 until x1) if (matrix.get(x, y)) c++
            return c
        }
        val half = 480 / 2
        assertTrue(darkIn(0, 0, half, half) > 100, "左上定位角缺失")
        assertTrue(darkIn(half, 0, 480, half) > 100, "右上定位角缺失")
        assertTrue(darkIn(0, half, half, 480) > 100, "左下定位角缺失")
    }

    @Test
    fun encodesLongKugouContentAndRejectsBlank() {
        val content = "https://h5.kugou.com/apps/loginQRCode/html/index.html?qrcode=5c0f585c0f585c0f585c0f585c0f585c"
        val matrix = QrCodeEncoder.encodeMatrix(content, 360)
        assertEquals(360, matrix.width)
        assertFailsWith<IllegalArgumentException> { QrCodeEncoder.encodeMatrix("   ") }
    }
}
