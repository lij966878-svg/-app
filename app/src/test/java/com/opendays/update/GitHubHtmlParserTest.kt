package com.opendays.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GitHubHtmlParserTest {

    @Test
    fun `从跳转地址解析tag`() {
        val tag = GitHubHtmlParser.parseTag(
            "https://github.com/lij966878-svg/-app/releases/tag/v1.0.8",
            "<html></html>"
        )
        assertEquals("v1.0.8", tag)
    }

    @Test
    fun `从页面HTML解析tag`() {
        val html = """<meta property="og:url" content="/a/b/releases/tag/v1.2.3" />"""
        assertEquals("v1.2.3", GitHubHtmlParser.parseTag("https://github.com/a/b/releases/latest", html))
    }

    @Test
    fun `解析 og description 更新说明`() {
        val html = """
            <meta property="og:description" content="版本 1.0.8&#10;versionCode: 10008&#10;SHA-256: f3a9e3507c1d790965b15c5d4aeb07f0d43836677284852ef914df5ef0c89030" />
        """.trimIndent()
        val body = GitHubHtmlParser.parseBody(html)
        assertTrue(body.contains("版本 1.0.8"))
        assertEquals(10008, GitHubHtmlParser.parseVersionCode(body))
        assertEquals(
            "f3a9e3507c1d790965b15c5d4aeb07f0d43836677284852ef914df5ef0c89030",
            GitHubHtmlParser.parseSha256FromBody(body)
        )
    }

    @Test
    fun `解析 expanded assets 里的 APK 路径和摘要`() {
        val html = """
            <div><ul>
            <li class="Box-row">
              <a href="/lij966878-svg/-app/releases/download/v1.0.8/opendays-1.0.8.apk">opendays-1.0.8.apk</a>
              <span>sha256:f3a9e3507c1d790965b15c5d4aeb07f0d43836677284852ef914df5ef0c89030</span>
            </li>
            <li class="Box-row">
              <a href="/lij966878-svg/-app/releases/download/v1.0.8/SHA256SUMS.txt">SHA256SUMS.txt</a>
            </li>
            </ul></div>
        """.trimIndent()
        val asset = GitHubHtmlParser.parseApkAsset(html)
        assertNotNull(asset)
        assertEquals(
            "https://github.com/lij966878-svg/-app/releases/download/v1.0.8/opendays-1.0.8.apk",
            asset!!.url
        )
        assertEquals(
            "f3a9e3507c1d790965b15c5d4aeb07f0d43836677284852ef914df5ef0c89030",
            asset.sha256
        )
    }

    @Test
    fun `没有APK时返回null`() {
        val html = """<li><a href="/x/SHA256SUMS.txt">SHA256SUMS.txt</a></li>"""
        assertNull(GitHubHtmlParser.parseApkAsset(html))
    }

    @Test
    fun `HTML实体解码`() {
        assertEquals("a & b < c \"d\"", GitHubHtmlParser.unescapeHtml("a &amp; b &lt; c &quot;d&quot;"))
    }
}
