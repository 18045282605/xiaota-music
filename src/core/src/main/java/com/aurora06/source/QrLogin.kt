package com.aurora06.source

data class QrLoginKey(
    val key: String,
    /** 二维码内容；UI 用 zxing 等生成二维码图片即可。 */
    val content: String,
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
