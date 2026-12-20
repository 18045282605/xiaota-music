package com.xiaota.engine.core

import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * 阿维塔 06 3DA 7.1.4 直出协议常量（来自云屿 probe17b / probe17c / probe17d 真车实测）。
 *
 * 所有魔数/偏移只允许在本文件出现；打包器与 sink 都从这里取。
 *
 * AudioTrack：ENC=1001（3DA16）/ 48000 Hz / 12ch / MASK 0x000B58FC / 设备地址 "bus10_3da_out"
 * 每包 1853 帧 × 24 B = 44,472 B：
 *   frame 0     首 dword = magic 0xFFFFAF3D
 *   frame 1     首 dword = metadata 字节数 19,824（826 帧 × 24 B）
 *   frame 2..827          metadata（必填字段见 META_OFF_*）
 *   frame 828   首 dword = payload 帧数 1024（0x400）
 *   frame 829..1852       1024 帧 × 12ch × PCM16 = 24,576 B
 */
object ThreeDaProtocol {
    const val SAMPLE_RATE = 48000
    const val CHANNELS = 12
    const val ENCODING_3DA_16BIT = 1001
    const val CHANNEL_MASK = 0x000B58FC
    const val DEVICE_ADDRESS_HINT = "bus10_3da_out"
    const val DEVICE_TYPE_BUS = 21

    const val FRAME_BYTES = 24
    const val META_FRAMES = 826
    const val PAYLOAD_FRAMES = 1024
    const val PACKET_FRAMES = 1853
    const val PACKET_BYTES = 44472 // 1853 * 24
    const val MAGIC = 0xFFFFAF3D.toInt()

    const val META_FRAME_INDEX = 2
    const val META_BYTES = META_FRAMES * FRAME_BYTES // 19824
    const val META_SIZE_OFFSET = FRAME_BYTES // frame1 首 dword
    const val PAYLOAD_COUNT_FRAME_INDEX = META_FRAME_INDEX + META_FRAMES // 828
    const val PAYLOAD_COUNT_OFFSET = PAYLOAD_COUNT_FRAME_INDEX * FRAME_BYTES // 19872
    const val PAYLOAD_OFFSET = (PAYLOAD_COUNT_FRAME_INDEX + 1) * FRAME_BYTES // 19896
    const val HEADER_BYTES = PAYLOAD_OFFSET
    const val PAYLOAD_BYTES = PAYLOAD_FRAMES * FRAME_BYTES // 24576

    // MCR metadata 最小字段（偏移相对 metadata 起点）
    const val META_OFF_HAS_STATIC = 0x0
    const val META_OFF_HAS_DYNAMIC = 0x2
    const val META_OFF_NUM_PACKS = 0x814
    const val META_OFF_PACK0_MATCH0 = 0x820
    const val META_OFF_PACK0_MATCH1 = 0x822
    const val META_OFF_TOTAL_CHANS = 0xa3a
    const val META_OFF_OUT_OBJ_NUM = 0x406e

    /** 逻辑 12 通道顺序（与 mask bit 升序一致）：FL FR FC LFE BL BR SL SR TFL TFR TBL TBR。 */
    val LOGICAL_NAMES = arrayOf(
        "FL", "FR", "FC", "LFE", "BL", "BR", "SL", "SR", "TFL", "TFR", "TBL", "TBR",
    )

    /**
     * 生成 19,896 B 的包头模板（frame0/1、826 帧 metadata、frame828 帧数）。
     * 打包时每个包先 copy 这段，再在 PAYLOAD_OFFSET 后写 1024 帧 PCM16。
     */
    fun buildHeaderTemplate(): ByteArray {
        val out = ByteArray(HEADER_BYTES)
        val b = ByteBuffer.wrap(out).order(ByteOrder.LITTLE_ENDIAN)
        b.putInt(0, MAGIC)
        b.putInt(META_SIZE_OFFSET, META_BYTES)
        val m = META_FRAME_INDEX * FRAME_BYTES
        b.putShort(m + META_OFF_HAS_STATIC, 0)
        b.putShort(m + META_OFF_HAS_DYNAMIC, 0)
        b.putShort(m + META_OFF_NUM_PACKS, 1)
        b.putShort(m + META_OFF_PACK0_MATCH0, 1)
        b.putShort(m + META_OFF_PACK0_MATCH1, 0x3f)
        b.putShort(m + META_OFF_TOTAL_CHANS, CHANNELS.toShort())
        b.putShort(m + META_OFF_OUT_OBJ_NUM, 0) // bed 直通
        b.putInt(PAYLOAD_COUNT_OFFSET, PAYLOAD_FRAMES)
        return out
    }
}
