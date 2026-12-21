package com.aurora06.source

data class QrLoginKey(
    val key: String,
    /** 二维码内容；UI 用 zxing 等生成二维码图片即可。 */
    val content: String,
    /** QQ 网页登录 ptqrshow 直接返回的 PNG；非空时 UI 直接展示原图，不用 zxing 编码 content。 */
    val pngBytes: ByteArray? = null,
    /** 二维码有效秒数（QQ 实测约 120 秒；其余源沿用默认值）。 */
    val expiresInSeconds: Int = 120,
)

sealed interface QrLoginState {
    data object Waiting : QrLoginState
    data object Scanned : QrLoginState
    data object Confirmed : QrLoginState
    data object Expired : QrLoginState
    data class Success(val nickname: String, val userId: String, val avatarUrl: String? = null) : QrLoginState
    data class Failed(val message: String) : QrLoginState
}

data class AccountProfile(
    val source: Source,
    val userId: String,
    val nickname: String,
    val avatarUrl: String? = null,
    val isVip: Boolean = false,
)
