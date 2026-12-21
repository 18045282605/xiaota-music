package com.aurora06.source

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.longOrNull
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.net.Proxy
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

internal val SourceJson = Json { ignoreUnknownKeys = true; isLenient = true }

internal fun defaultSourceHttp(timeoutSec: Long = 15L): OkHttpClient = OkHttpClient.Builder()
    .proxy(Proxy.NO_PROXY)
    .connectTimeout(timeoutSec, TimeUnit.SECONDS)
    .readTimeout(timeoutSec, TimeUnit.SECONDS)
    .writeTimeout(timeoutSec, TimeUnit.SECONDS)
    .followRedirects(true)
    .build()

private val UNICODE_ESCAPE = Regex("""\\+[uU]([0-9a-fA-F]{4})""")

/**
 * 统一反转义源站残留的 Unicode 转义串（如双重转义后仍留在 JSON 字符串里的 `\u0026` / `\u003c`）。
 * 兼容一个或多个反斜杠前缀；代理对逐码元还原后仍是合法 UTF-16 字符串。
 */
internal fun decodeUnicodeEscapes(s: String): String =
    if (!s.contains("\\u") && !s.contains("\\U")) {
        s
    } else {
        UNICODE_ESCAPE.replace(s) { m -> m.groupValues[1].toInt(16).toChar().toString() }
    }

internal fun JsonElement?.obj(): JsonObject? = this as? JsonObject
internal fun JsonObject.obj(key: String): JsonObject? = this[key] as? JsonObject
internal fun JsonObject.arr(key: String): JsonArray? = this[key] as? JsonArray
internal fun JsonElement?.arr(): JsonArray? = this as? JsonArray
internal fun JsonObject.str(key: String): String? =
    (this[key] as? JsonPrimitive)?.contentOrNull?.let(::decodeUnicodeEscapes)

internal fun JsonObject.int(key: String): Int? = (this[key] as? JsonPrimitive)?.intOrNull
internal fun JsonObject.long(key: String): Long? = (this[key] as? JsonPrimitive)?.longOrNull
internal fun JsonObject.bool(key: String): Boolean? = (this[key] as? JsonPrimitive)?.booleanOrNull
internal fun JsonObject.numStr(key: String): String? {
    val p = this[key] as? JsonPrimitive ?: return null
    if (p is JsonNull) return null
    return p.contentOrNull?.let(::decodeUnicodeEscapes)
}

internal fun String.https(): String =
    if (startsWith("http://")) "https://" + removePrefix("http://") else this

internal fun md5Hex(input: String): String =
    MessageDigest.getInstance("MD5").digest(input.toByteArray()).joinToString("") { "%02x".format(it) }

internal fun md5Hex(bytes: ByteArray): String =
    MessageDigest.getInstance("MD5").digest(bytes).joinToString("") { "%02x".format(it) }

internal fun HttpUrl.Builder.addQuery(params: Map<String, String>): HttpUrl.Builder {
    params.forEach { (k, v) -> addQueryParameter(k, v) }
    return this
}

internal data class ProbeResult(
    val ok: Boolean,
    val httpCode: Int = 0,
    val contentType: String = "",
    val contentLength: Long = 0L,
    val contentRange: String = "",
    val headHex: String = "",
    val error: String = "",
) {
    /** 文件总字节数：优先从 Content-Range 的 `bytes 0-127/总长` 解析，拿不到再看 Content-Length。 */
    val totalBytes: Long
        get() = contentRange.substringAfterLast('/', "").trim().toLongOrNull() ?: contentLength

    fun summary(): String = if (ok) {
        "http=$httpCode ct=$contentType total=$totalBytes cr=$contentRange"
    } else {
        "FAIL http=$httpCode ct=$contentType $error"
    }
}

/** 用 Range: bytes=0-127 实探直链，只认能拉出音频字节的地址，防止把 200 空壳/HTML 当可播。 */
internal fun probeStream(
    client: OkHttpClient,
    url: String,
    referer: String? = null,
    userAgent: String? = null,
): ProbeResult {
    return try {
        val req = Request.Builder()
            .url(url)
            .apply { if (!userAgent.isNullOrBlank()) header("User-Agent", userAgent) }
            .header("Range", "bytes=0-127")
            .header("Accept", "*/*")
            .apply {
                if (!referer.isNullOrBlank()) header("Referer", referer)
            }
            .get()
            .build()
        client.newCall(req).execute().use { res ->
            val bytes = res.body?.bytes() ?: ByteArray(0)
            val ct = res.header("Content-Type").orEmpty()
            val cr = res.header("Content-Range").orEmpty()
            val total = res.header("Content-Length")?.toLongOrNull()
                ?: cr.substringAfter('/', "").toLongOrNull() ?: 0L
            val looksBinary = bytes.isNotEmpty() && bytes.any { it != 0.toByte() }
            val audioType = ct.startsWith("audio/", true) || ct.startsWith("video/", true) ||
                ct.contains("octet-stream", true) || ct.contains("mpegurl", true) || ct.isBlank()
            val ok = (res.code == 200 || res.code == 206) && looksBinary && audioType
            ProbeResult(
                ok = ok,
                httpCode = res.code,
                contentType = ct,
                contentLength = total,
                contentRange = cr,
                headHex = bytes.take(8).joinToString("") { "%02x".format(it) },
            )
        }
    } catch (e: IOException) {
        ProbeResult(ok = false, error = "err=${e.javaClass.simpleName}:${e.message?.take(80)}")
    } catch (e: IllegalArgumentException) {
        ProbeResult(ok = false, error = "bad-url:${e.message?.take(80)}")
    }
}

internal fun parseJsonOrThrow(text: String, context: String): JsonObject =
    runCatching { SourceJson.parseToJsonElement(text).obj() }
        .getOrNull() ?: throw SourceException(
        FailureReason.INVALID_RESPONSE,
        "$context 返回非 JSON：${text.take(120)}",
    )

/** 简单字符串格式化，用于诊断输出；不含任何凭据明文。 */
internal fun maskSecret(s: String?): String {
    if (s.isNullOrBlank()) return "<empty>"
    return if (s.length <= 6) "***" else s.take(3) + "***" + s.takeLast(2)
}
