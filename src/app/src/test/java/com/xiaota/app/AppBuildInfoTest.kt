package com.xiaota.app

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class AppBuildInfoTest {

    @Test
    fun buildConfigCarriesVersionAndGitCommitForInPackageVerification() {
        assertEquals("0.2.8", BuildConfig.VERSION_NAME)
        assertEquals(10, BuildConfig.VERSION_CODE)
        assertTrue(
            Regex("[0-9a-f]{7,40}").matches(BuildConfig.GIT_COMMIT),
            "BuildConfig.GIT_COMMIT 应为 7 位以上 git 短/长哈希，实际=${BuildConfig.GIT_COMMIT}",
        )
    }
}
