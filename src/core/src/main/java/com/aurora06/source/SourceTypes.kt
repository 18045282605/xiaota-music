package com.aurora06.source

/** 统一音源枚举。UI 和队列里请用 Source + id 作为稳定 key，不要用解析后的临时直链。 */
enum class Source(val label: String) {
    NETEASE("网易云"),
    QQ("QQ 音乐"),
    KUGOU("酷狗"),
    KUWO("酷我"),
    MIGU("咪咕"),
    BILIBILI("哔哩哔哩"),
    LOCAL("本地"),
    ;

    companion object {
        /** 在线音源（统一搜索 / 跨源兜底 / 音源管理都只针对在线源；LOCAL 由本地扫描单独提供）。 */
        val online: List<Source> = listOf(NETEASE, QQ, KUGOU, KUWO, MIGU, BILIBILI)
    }
}

/** 用户能感知的音质档位。每个音源内部会映射到自己的档位/前缀并逐档降级。 */
enum class AudioQuality(val label: String) {
    STANDARD("标准 128k"),
    HIGHER("较高 192k"),
    EXHIGH("极高 320k"),
    LOSSLESS("无损"),
    HIRES("Hi-Res / 母带"),
    SPATIAL("全景声 / 多声道"),
}

data class Track(
    val source: Source,
    val id: String,
    val title: String,
    val artists: List<String>,
    val album: String = "",
    val coverUrl: String? = null,
    val durationMs: Long = 0L,
    /** QQ 的 file.media_mid、酷狗基础 hash 等。queue/收藏只存 Track 时也够用。 */
    val mediaId: String? = null,
    /** 酷狗多档位 hash / 专辑 id 等，跨进程恢复解析时使用。 */
    val extra: Map<String, String> = emptyMap(),
) {
    val artistText: String get() = artists.joinToString(" / ")
    val key: String get() = "${source.name.lowercase()}:$id"
}

data class ResolvedStream(
    val url: String,
    val quality: String,
    val bitrate: Int = 0,
    val contentType: String? = null,
    val contentLength: Long = 0L,
    val trial: Boolean = false,
    val trialSeconds: Int = 0,
    val expiresInSec: Int = 0,
    val note: String = "",
)

data class LyricResult(
    val lrc: String?,
    val translation: String? = null,
    val wordByWord: String? = null,
)

enum class FailureReason {
    NOT_FOUND,
    NO_STREAM,
    LOGIN_REQUIRED,
    VIP_REQUIRED,
    REGION_BLOCKED,
    RATE_LIMITED,
    INVALID_RESPONSE,
    NETWORK,
    CRISIS_BLOCKED,
}

class SourceException(
    val reason: FailureReason,
    message: String,
    val httpCode: Int? = null,
    val detail: String = "",
    cause: Throwable? = null,
) : Exception(message, cause) {
    override fun toString(): String =
        "${javaClass.simpleName}($reason): $message" + if (detail.isNotBlank()) " [$detail]" else ""
}

/** 给 UI 显示的一句话建议。 */
fun SourceException.userHint(): String = when (reason) {
    FailureReason.LOGIN_REQUIRED -> "需要登录该音源账号，或换源播放"
    FailureReason.VIP_REQUIRED -> "该歌曲需要会员/数字专辑权益，建议换源"
    FailureReason.REGION_BLOCKED -> "当前网络出口被音源风控/限区，建议换网或换源"
    FailureReason.RATE_LIMITED -> "请求太频繁，稍后重试"
    FailureReason.CRISIS_BLOCKED -> "登录态被风控拒绝，请重新扫码登录"
    FailureReason.NO_STREAM -> "该音源没有可用播放地址，建议换源"
    FailureReason.NOT_FOUND -> "未找到歌曲"
    FailureReason.NETWORK -> "网络连接失败，稍后重试"
    FailureReason.INVALID_RESPONSE -> "音源返回异常，稍后重试"
}
