package com.aurora06.source

/** 统一音源枚举。UI 和队列里请用 Source + id 作为稳定 key，不要用解析后的临时直链。 */
enum class Source(val label: String) {
    NETEASE("网易云"),
    QQ("QQ 音乐"),
    KUGOU("酷狗"),
    KUWO("酷我"),
    MIGU("咪咕"),
    BILIBILI("哔哩哔哩"),
    TAIHE("千千音乐"),
    LOCAL("本地"),
    ;

    companion object {
        /** 在线音源（统一搜索 / 跨源兜底 / 音源管理都只针对在线源；LOCAL 由本地扫描单独提供）。 */
        val online: List<Source> = listOf(NETEASE, QQ, KUGOU, KUWO, MIGU, BILIBILI, TAIHE)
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
    DRM_BLOCKED,
    REGION_BLOCKED,
    COPYRIGHT_RESTRICTED,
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

/** 给 UI 显示的一句话建议：明确区分 VIP / DRM / 地区 / 版权，不能只报「播放失败」。 */
fun SourceException.userHint(): String = when (reason) {
    FailureReason.LOGIN_REQUIRED -> "登录态无效：需要登录该音源账号，或换源播放"
    FailureReason.VIP_REQUIRED -> "VIP 受限：该歌曲需要会员/数字专辑权益，建议换源"
    FailureReason.DRM_BLOCKED -> "DRM 受限：受数字版权保护，无法直接播放"
    FailureReason.REGION_BLOCKED -> "地区受限：当前网络出口被音源限区/风控，建议换网或换源"
    FailureReason.COPYRIGHT_RESTRICTED -> "版权受限：版权方限制，暂无播放权限，建议换源"
    FailureReason.RATE_LIMITED -> "请求太频繁，稍后重试"
    FailureReason.CRISIS_BLOCKED -> "登录态被风控拒绝，请重新扫码登录"
    FailureReason.NO_STREAM -> "该音源没有可用播放地址，建议换源"
    FailureReason.NOT_FOUND -> "未找到歌曲"
    FailureReason.NETWORK -> "网络连接失败，稍后重试"
    FailureReason.INVALID_RESPONSE -> "音源返回异常，稍后重试"
}

private val STREAM_SPECIFIC_REASONS = setOf(
    FailureReason.LOGIN_REQUIRED,
    FailureReason.VIP_REQUIRED,
    FailureReason.DRM_BLOCKED,
    FailureReason.REGION_BLOCKED,
    FailureReason.COPYRIGHT_RESTRICTED,
    FailureReason.RATE_LIMITED,
    FailureReason.CRISIS_BLOCKED,
    FailureReason.NETWORK,
)

private val DRM_PATTERN = Regex(
    """\bdrm\b|widevine|fairplay|数字版权管理|drm\s*保护|加密音源|\bcenc\b|encrypted""",
    RegexOption.IGNORE_CASE,
)
private val VIP_PATTERN = Regex(
    """\bvip\b|会员|绿钻|数字专辑|付费|购买|paywall|purchase|need.*pay|trial only|臻品|豪华绿钻""",
    RegexOption.IGNORE_CASE,
)
private val REGION_PATTERN = Regex(
    """\bregion\b|地区|区域|海外|境外|geo[- ]?block|area limit|not available in your|限区|ip\s*限制""",
    RegexOption.IGNORE_CASE,
)
private val COPYRIGHT_PATTERN = Regex(
    """版权|copyright|下架|无版权|没有版权|版权方|授权|restricted|not authorized|不可播放""",
    RegexOption.IGNORE_CASE,
)

/**
 * 所有音源统一的取流失败细化：源适配层若只给出 NO_STREAM / INVALID_RESPONSE / NOT_FOUND，
 * 再根据各源返回的原始码/提示文本归一到 VIP / DRM / 地区 / 版权四类；已有明确原因不覆盖。
 * 这样“登录成功但取流失败”时，UI 能显示具体原因而不是笼统的播放失败。
 */
fun refineStreamFailure(reason: FailureReason, message: String?, detail: String? = null): FailureReason {
    if (reason in STREAM_SPECIFIC_REASONS) return reason
    val text = buildString {
        if (!message.isNullOrBlank()) append(message)
        if (!detail.isNullOrBlank()) {
            if (isNotEmpty()) append(' ')
            append(detail)
        }
    }
    if (text.isBlank()) return reason
    return when {
        DRM_PATTERN.containsMatchIn(text) -> FailureReason.DRM_BLOCKED
        VIP_PATTERN.containsMatchIn(text) -> FailureReason.VIP_REQUIRED
        REGION_PATTERN.containsMatchIn(text) -> FailureReason.REGION_BLOCKED
        COPYRIGHT_PATTERN.containsMatchIn(text) -> FailureReason.COPYRIGHT_RESTRICTED
        else -> reason
    }
}

/** 把任意音源抛出的 SourceException 统一细化后再上抛。 */
fun SourceException.withUnifiedStreamFailure(): SourceException {
    val refined = refineStreamFailure(reason, message, detail)
    return if (refined == reason) {
        this
    } else {
        SourceException(
            reason = refined,
            message = message ?: userHint(),
            httpCode = httpCode,
            detail = detail,
            cause = this,
        )
    }
}
