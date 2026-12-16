package com.opendays.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

class DownloadSourcesTest {

    @Test
    fun `GitHub Release 地址生成主线路加镜像候选`() {
        val url = "https://github.com/lij966878-svg/-app/releases/download/v1.0.9/opendays-1.0.9.apk"
        val candidates = DownloadSources.candidates(url)
        assertEquals(url, candidates.first())
        assertTrue(candidates.size > 1)
        assertTrue(candidates.all { it.endsWith("opendays-1.0.9.apk") || it.contains("/releases/download/v1.0.9") })
    }

    @Test
    fun `非 GitHub Release 地址不追加镜像`() {
        val url = "https://example.com/app-release.apk"
        assertEquals(listOf(url), DownloadSources.candidates(url))
    }

    @Test
    fun `空白地址没有候选`() {
        assertTrue(DownloadSources.candidates("").isEmpty())
        assertTrue(DownloadSources.candidates(null).isEmpty())
    }

    @Test
    fun `解析 Content-Range`() {
        val header = "bytes 1024-2047/2922958"
        assertEquals(2922958L, DownloadSources.parseContentRangeTotal(header))
        assertEquals(1024L, DownloadSources.parseContentRangeStart(header))
        assertEquals(null, DownloadSources.parseContentRangeTotal(null))
        assertEquals(null, DownloadSources.parseContentRangeTotal("bytes */2922958"))
    }

    @Test
    fun `截断异常转换成中文网络提示`() {
        val e = IOException("unexpected end of stream on com.android.okhttp.Address@3dcc4814")
        val message = DownloadSources.describeFailure(e)
        assertTrue(message.contains("网络连接中断"))
        assertFalse(message.contains("unexpected end of stream"))
        assertFalse(message.contains("okhttp"))
    }

    @Test
    fun `校验失败保持校验提示`() {
        val message = DownloadSources.describeFailure(IOException("SHA-256 校验失败，已删除下载的文件"))
        assertTrue(message.contains("校验失败"))
    }

    @Test
    fun `连接重置也识别为网络中断`() {
        val e = IOException("Connection reset", IOException("something"))
        assertTrue(DownloadSources.describeFailure(e).contains("网络连接中断"))
    }
}
