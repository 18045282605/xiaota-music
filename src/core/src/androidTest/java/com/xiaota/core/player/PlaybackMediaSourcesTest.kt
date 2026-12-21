package com.xiaota.core.player

import android.content.Context
import android.net.Uri
import androidx.media3.common.C
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.DefaultDataSource
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * 仪器测试（需真机/模拟器运行）：验证 P1 修复后本地 file:// 与 content:// 都能经
 * [DefaultDataSource.Factory] 取到字节，而不是被 HTTP-only 数据源拒绝。
 */
@RunWith(AndroidJUnit4::class)
class PlaybackMediaSourcesTest {

    @Test
    fun localFileAndContentUrisAreReadableThroughPlaybackDataSourceFactory() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val payload = "aurora-0.2.2-local-playback-test".toByteArray()
        val factory = PlaybackMediaSources.dataSourceFactory(
            context,
            mapOf("User-Agent" to "AuroraTest/1.0", "Referer" to "https://example.com/"),
        )
        assertTrue(factory is DefaultDataSource.Factory)

        // file://
        val localFile = File(context.cacheDir, "aurora_test_file_audio.bin").apply { writeBytes(payload) }
        assertArrayEquals(payload, readAll(factory.createDataSource(), Uri.fromFile(localFile)))

        // content://（通过测试 ContentProvider 暴露字节）
        TestAudioProvider.payload = payload
        val contentUri = Uri.parse("content://${TestAudioProvider.AUTHORITY}/audio.bin")
        assertArrayEquals(payload, readAll(factory.createDataSource(), contentUri))

        // MediaSource 装配层同样接受 content://（ExoPlayer 实际拿到的就是它）
        val mediaSource = PlaybackMediaSources.createMediaSource(context, contentUri.toString(), emptyMap())
        assertTrue(mediaSource.mediaItem.localConfiguration?.uri == contentUri)
    }

    private fun readAll(dataSource: DataSource, uri: Uri): ByteArray {
        dataSource.open(DataSpec(uri))
        try {
            val out = java.io.ByteArrayOutputStream()
            val buffer = ByteArray(1024)
            while (true) {
                val read = dataSource.read(buffer, 0, buffer.size)
                if (read == C.RESULT_END_OF_INPUT) break
                out.write(buffer, 0, read)
            }
            return out.toByteArray()
        } finally {
            dataSource.close()
        }
    }
}
