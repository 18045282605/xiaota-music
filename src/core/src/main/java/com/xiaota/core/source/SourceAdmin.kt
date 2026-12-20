package com.xiaota.core.source

import com.aurora06.source.Source

/**
 * 音源管理页的导入执行层接口。
 *
 * 目前没有可用的凭据导入执行层（扫码登录 / Cookie 文本解析 / 写回 [com.aurora06.source.SourceSessionStore]
 * 均未接），因此只提供接口与 [StubSourceCredentialImporter]：
 * 入参校验后明确返回失败，不写任何 Cookie/token、不发起网络请求。
 * 后续接真实导入时替换实现，UI 调用点保持不变。
 */
enum class SourceImportKind(val label: String) {
    COOKIE_TEXT("Cookie / 会话文本"),
}

data class SourceImportRequest(
    val source: Source,
    val kind: SourceImportKind = SourceImportKind.COOKIE_TEXT,
    val payload: String,
)

sealed interface SourceImportResult {
    data class Accepted(val account: String) : SourceImportResult
    data class Failed(val code: String, val message: String) : SourceImportResult
}

interface SourceCredentialImporter {
    fun import(request: SourceImportRequest): SourceImportResult
}

class StubSourceCredentialImporter : SourceCredentialImporter {
    override fun import(request: SourceImportRequest): SourceImportResult {
        if (request.payload.isBlank()) {
            return SourceImportResult.Failed("EMPTY_PAYLOAD", "导入内容为空")
        }
        return SourceImportResult.Failed(
            code = "IMPORT_NOT_WIRED",
            message = "${request.source.label}：导入执行层未接入（stub），未写入任何 Cookie / token",
        )
    }
}
