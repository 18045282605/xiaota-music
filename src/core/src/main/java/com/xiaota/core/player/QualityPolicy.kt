package com.xiaota.core.player

import com.aurora06.source.AudioQuality

/**
 * 音质档位口径（交互层对齐云屿 496：音质回落提示 + 实际档位标签跟随）：
 * 三源返回的档位字符串不统一（QQ/酷狗是中文标签，网易云是 `standard/higher/exhigh/lossless/hires/vivid…`），
 * 这里统一成可展示标签，并判断实际档位是否低于请求档位。
 *
 * 注意：Q003 实测不是真 7.1.4，只按「5.1 核心/扩展」归一为多声道，不再出现 7.1.4 / 全景声字样。
 */
object QualityPolicy {

    /** 原始档位字符串 → UI 展示标签（档位标签跟随实际取流结果）。 */
    fun displayLabel(raw: String): String {
        val q = raw.trim()
        val lower = q.lowercase()
        return when {
            // 网易云原始英文 level 归一为中文标签；QQ / 酷狗中文标签原样保留（档位标签跟随实际结果）
            lower == "hires" || lower == "hi-res" -> "Hi-Res / 母带"
            lower == "lossless" || lower == "flac" -> "无损"
            lower == "exhigh" -> "极高 320k"
            lower == "higher" -> "较高 192k"
            lower == "standard" -> "标准 128k"
            lower == "vivid" || lower == "dolby" || lower == "sky" || lower == "spatial" -> "多声道"
            else -> q
        }
    }

    /** 是否多声道档位（含 Q003 的 5.1 核心/扩展、Q001 5.1、Q005 4.0 等）。 */
    fun isSpatial(label: String): Boolean {
        val q = label.lowercase()
        return q.contains("5.1") || q.contains("4.0") || q.contains("多声道") ||
            q.contains("全景声") || q.contains("vivid") || q.contains("dolby") ||
            q.contains("sky") || q.contains("spatial")
    }

    /** 立体声/无损档位等级：64k=0, 128k=1, 192k=2, 320k=3, 无损=4, 母带=5；多声道按 5 处理。 */
    fun rankOf(label: String): Int {
        if (isSpatial(label)) return 5
        val q = label.lowercase()
        return when {
            q.contains("母带") || q.contains("hi-res") || q.contains("hires") -> 5
            q.contains("无损") || q.contains("lossless") || q.contains("flac") -> 4
            q.contains("320") || q.contains("exhigh") -> 3
            q.contains("192") || q.contains("higher") -> 2
            q.contains("128") || q.contains("standard") -> 1
            q.contains("64") -> 0
            else -> 1
        }
    }

    private fun requiredRank(quality: AudioQuality): Int = when (quality) {
        AudioQuality.STANDARD -> 1
        AudioQuality.HIGHER -> 2
        AudioQuality.EXHIGH -> 3
        AudioQuality.LOSSLESS -> 4
        AudioQuality.HIRES -> 5
        AudioQuality.SPATIAL -> 5
    }

    /**
     * 音质回落提示：请求档位未被满足时返回一句可展示提示，满足时返回 null。
     * 试听片段视为回落（即使码率标签看似足够）。
     */
    fun downgradeHint(requested: AudioQuality, actualRaw: String, trial: Boolean = false, trialSeconds: Int = 0): String? {
        val actual = displayLabel(actualRaw)
        if (trial) {
            val suffix = if (trialSeconds > 0) "（试听 ${trialSeconds}s）" else "（试听片段）"
            return "音质回落：请求「${requested.label}」，实际「$actual」$suffix"
        }
        if (requested == AudioQuality.SPATIAL) {
            if (isSpatial(actual)) return null
        } else if (rankOf(actual) >= requiredRank(requested)) {
            return null
        }
        return "音质回落：请求「${requested.label}」，实际「$actual」"
    }

    /** 档位短标签：给播放页窄条胶囊用。 */
    fun shortLabel(quality: AudioQuality): String = when (quality) {
        AudioQuality.STANDARD -> "标准"
        AudioQuality.HIGHER -> "较高"
        AudioQuality.EXHIGH -> "极高"
        AudioQuality.LOSSLESS -> "无损"
        AudioQuality.HIRES -> "母带"
        AudioQuality.SPATIAL -> "多声道"
    }
}
