package com.xiaota.app

import android.graphics.Bitmap
import android.graphics.Color
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.common.BitMatrix
import com.google.zxing.qrcode.QRCodeWriter

/**
 * 登录二维码渲染：轻量依赖 zxing core（约 0.6 MB，Apache-2.0），不引图片加载库/重型依赖。
 * encodeMatrix 为纯 JVM 可测逻辑；encodeBitmap 仅做像素转换。
 */
object QrCodeEncoder {
    fun encodeMatrix(content: String, sizePx: Int = 480): BitMatrix {
        require(content.isNotBlank()) { "二维码内容为空" }
        val hints = mapOf(
            EncodeHintType.MARGIN to 1,
            EncodeHintType.CHARACTER_SET to "UTF-8",
        )
        return QRCodeWriter().encode(content, BarcodeFormat.QR_CODE, sizePx, sizePx, hints)
    }

    fun encodeBitmap(content: String, sizePx: Int = 480): Bitmap {
        val matrix = encodeMatrix(content, sizePx)
        val width = matrix.width
        val height = matrix.height
        val pixels = IntArray(width * height)
        for (y in 0 until height) {
            val offset = y * width
            for (x in 0 until width) {
                pixels[offset + x] = if (matrix.get(x, y)) Color.BLACK else Color.WHITE
            }
        }
        return Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).apply {
            setPixels(pixels, 0, width, 0, 0, width, height)
        }
    }
}
