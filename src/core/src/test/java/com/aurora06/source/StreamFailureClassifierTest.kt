package com.aurora06.source

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertSame
import kotlin.test.assertTrue

class StreamFailureClassifierTest {

    @Test
    fun refinesGenericNoStreamToConcreteVipDrmRegionCopyright() {
        assertEquals(
            FailureReason.VIP_REQUIRED,
            refineStreamFailure(FailureReason.NO_STREAM, "QQ 取流返回 104003：需要 VIP 会员或购买数字专辑"),
        )
        assertEquals(
            FailureReason.VIP_REQUIRED,
            refineStreamFailure(FailureReason.INVALID_RESPONSE, "open api failed", "paywall: need purchase"),
        )
        assertEquals(
            FailureReason.DRM_BLOCKED,
            refineStreamFailure(FailureReason.NO_STREAM, "该音源受 DRM 保护（Widevine），无法直接取流"),
        )
        assertEquals(
            FailureReason.REGION_BLOCKED,
            refineStreamFailure(FailureReason.NO_STREAM, "not available in your region / 当前地区不可用"),
        )
        assertEquals(
            FailureReason.COPYRIGHT_RESTRICTED,
            refineStreamFailure(FailureReason.NO_STREAM, "因版权方要求已下架（无版权）"),
        )
        assertEquals(
            FailureReason.COPYRIGHT_RESTRICTED,
            refineStreamFailure(FailureReason.NOT_FOUND, "copyright restricted by label"),
        )
    }

    @Test
    fun explicitSpecificReasonsAreNotOverwritten() {
        assertEquals(
            FailureReason.LOGIN_REQUIRED,
            refineStreamFailure(FailureReason.LOGIN_REQUIRED, "需要登录，VIP 曲也受限"),
        )
        assertEquals(
            FailureReason.REGION_BLOCKED,
            refineStreamFailure(FailureReason.REGION_BLOCKED, "版权受限"),
        )
        assertEquals(
            FailureReason.NO_STREAM,
            refineStreamFailure(FailureReason.NO_STREAM, "upstream returned empty url"),
        )
    }

    @Test
    fun unifiedWrapperKeepsMessageHttpCodeAndDetail() {
        val original = SourceException(
            FailureReason.NO_STREAM,
            "酷我取流失败",
            httpCode = 200,
            detail = "err=版权方限制，该地区不可播放",
        )
        val refined = original.withUnifiedStreamFailure()
        assertEquals(FailureReason.REGION_BLOCKED, refined.reason)
        assertEquals("酷我取流失败", refined.message)
        assertEquals(200, refined.httpCode)
        assertEquals("err=版权方限制，该地区不可播放", refined.detail)
        assertSame(original, original.withUnifiedStreamFailure().cause ?: original)

        // 已经是明确原因时原样返回，不重复包装
        val vip = SourceException(FailureReason.VIP_REQUIRED, "会员专享")
        assertSame(vip, vip.withUnifiedStreamFailure())
    }

    @Test
    fun userHintsNameTheConcreteFailureCategory() {
        assertTrue(SourceException(FailureReason.VIP_REQUIRED, "x").userHint().contains("VIP"))
        assertTrue(SourceException(FailureReason.DRM_BLOCKED, "x").userHint().contains("DRM"))
        assertTrue(SourceException(FailureReason.REGION_BLOCKED, "x").userHint().contains("地区"))
        assertTrue(SourceException(FailureReason.COPYRIGHT_RESTRICTED, "x").userHint().contains("版权"))
    }
}
