package com.xiaota.core.source

import com.aurora06.source.Source
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

class SourceAdminStubTest {
    private val importer = StubSourceCredentialImporter()

    @Test fun blankPayloadIsRejectedBeforeStubCheck() {
        val r = importer.import(SourceImportRequest(Source.NETEASE, payload = "   "))
        val failed = assertIs<SourceImportResult.Failed>(r)
        assertEquals("EMPTY_PAYLOAD", failed.code)
    }

    @Test fun stubNeverPretendsToImportCredentials() {
        Source.values().forEach { source ->
            val r = importer.import(
                SourceImportRequest(source, SourceImportKind.COOKIE_TEXT, "uin=1; qm_keyst=secret"),
            )
            val failed = assertIs<SourceImportResult.Failed>(r)
            assertEquals("IMPORT_NOT_WIRED", failed.code)
            assertTrue(failed.message.contains(source.label))
            assertTrue(failed.message.contains("未写入"))
            assertTrue(!failed.message.contains("secret"))
        }
    }
}
