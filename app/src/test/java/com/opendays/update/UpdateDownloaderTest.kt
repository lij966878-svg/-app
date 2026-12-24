package com.opendays.update

import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.security.MessageDigest
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread

/**
 * 下载器端到端测试：用本机极简 HTTP 服务器（ServerSocket 手写，避免依赖 Android 桩 jar 里缺失的类）
 * 模拟 GitHub Release 附件：支持 Range / 忽略 Range / 连接中断等，验证并行分段下载、回退单连接与校验。
 */
class UpdateDownloaderTest {

    @get:Rule
    val temp = TemporaryFolder()

    private val payload: ByteArray = ByteArray(600 * 1024) { i -> ((i * 37 + 11) and 0xFF).toByte() }
    private val sha: String = MessageDigest.getInstance("SHA-256").digest(payload)
        .joinToString("") { "%02x".format(it) }

    private val rangeRequests = AtomicInteger(0)
    private val fullRequests = AtomicInteger(0)
    private val active = AtomicInteger(0)
    private val maxActive = AtomicInteger(0)
    private val failNext = AtomicInteger(0)

    @Volatile
    private var running = true
    private lateinit var server: ServerSocket
    private lateinit var baseUrl: String

    @Before
    fun setUp() {
        server = ServerSocket(0, 50, InetAddress.getByName("127.0.0.1"))
        baseUrl = "http://127.0.0.1:${server.localPort}"
        thread(name = "mini-http", isDaemon = true) {
            while (running) {
                val socket = try { server.accept() } catch (e: Exception) { break }
                thread(isDaemon = true) { runCatching { handle(socket) } }
            }
        }
    }

    @After
    fun tearDown() {
        running = false
        runCatching { server.close() }
    }

    // ------------------------------------------------------------------
    // 极简 HTTP 服务器
    // ------------------------------------------------------------------

    private fun handle(socket: Socket) {
        socket.use { s ->
            s.soTimeout = 5000
            val input = s.getInputStream().buffered()
            val requestLine = readLine(input) ?: return
            // 读完请求头，取出 Range
            var range: String? = null
            while (true) {
                val line = readLine(input) ?: break
                if (line.isEmpty()) break
                val idx = line.indexOf(':')
                if (idx > 0 && line.substring(0, idx).trim().equals("Range", ignoreCase = true)) {
                    range = line.substring(idx + 1).trim()
                }
            }
            val path = requestLine.split(' ').getOrNull(1).orEmpty()
            val out = s.getOutputStream()
            when {
                path.startsWith("/broken/") -> {
                    respond(out, 503, "Service Unavailable", "text/plain", null, null,
                        "down".toByteArray(), 0, 0)
                }
                path.startsWith("/good/") || path.startsWith("/backup/") -> serveRange(out, range)
                path.startsWith("/norange/") -> serveFull(out)
                else -> respond(out, 404, "Not Found", "text/plain", null, null, "nf".toByteArray(), 0, 0)
            }
            runCatching { out.flush() }
        }
    }

    private fun readLine(input: InputStream): String? {
        val sb = StringBuilder()
        while (true) {
            val c = input.read()
            if (c < 0) return if (sb.isEmpty()) null else sb.toString()
            if (c == '\r'.code) continue
            if (c == '\n'.code) return sb.toString()
            sb.append(c.toChar())
        }
    }

    private fun respond(
        out: OutputStream, code: Int, reason: String, contentType: String,
        contentRange: String?, acceptRanges: String?, body: ByteArray, offset: Int, length: Int
    ) {
        val sb = StringBuilder()
        sb.append("HTTP/1.1 $code $reason\r\n")
        sb.append("Content-Type: $contentType\r\n")
        sb.append("Content-Length: $length\r\n")
        if (contentRange != null) sb.append("Content-Range: $contentRange\r\n")
        if (acceptRanges != null) sb.append("Accept-Ranges: $acceptRanges\r\n")
        sb.append("Connection: close\r\n\r\n")
        out.write(sb.toString().toByteArray(Charsets.ISO_8859_1))
        out.write(body, offset, length)
        out.flush()
    }

    private fun serveFull(out: OutputStream) {
        fullRequests.incrementAndGet()
        val now = active.incrementAndGet()
        maxActive.accumulateAndGet(now) { a, b -> maxOf(a, b) }
        try {
            // 简单延迟一点，模拟单连接较慢
            Thread.sleep(5)
            respond(out, 200, "OK", "application/vnd.android.package-archive", null, "bytes",
                payload, 0, payload.size)
        } finally {
            active.decrementAndGet()
        }
    }

    private fun serveRange(out: OutputStream, range: String?) {
        val now = active.incrementAndGet()
        maxActive.accumulateAndGet(now) { a, b -> maxOf(a, b) }
        try {
            if (range == null) {
                fullRequests.incrementAndGet()
                respond(out, 200, "OK", "application/vnd.android.package-archive", null, "bytes",
                    payload, 0, payload.size)
                return
            }
            if (failNext.getAndUpdate { if (it > 0) it - 1 else 0 } > 0) {
                respond(out, 503, "Service Unavailable", "text/plain", null, null, "busy".toByteArray(), 0, 4)
                return
            }
            rangeRequests.incrementAndGet()
            val m = Regex("""bytes=(\d+)-(\d*)""").find(range)
            val start = m?.groupValues?.get(1)?.toLongOrNull() ?: 0L
            val end = m?.groupValues?.get(2)?.toLongOrNull()?.takeIf { it >= start } ?: (payload.size - 1L)
            val len = (end - start + 1).toInt()
            val body = ByteArray(len)
            System.arraycopy(payload, start.toInt(), body, 0, len)
            respond(out, 206, "Partial Content", "application/vnd.android.package-archive",
                "bytes $start-$end/${payload.size}", "bytes", body, 0, len)
        } finally {
            active.decrementAndGet()
        }
    }

    // ------------------------------------------------------------------

    private fun info(size: Long) = UpdateCheck.Available(
        version = "9.9.9",
        versionCode = 1,
        changelog = "",
        apkUrl = null,
        assetId = null,
        apkSize = size,
        mandatory = false,
        sha256 = sha
    )

    @Test
    fun `支持Range的线路走并行分段下载并逐字节还原`() = runBlocking {
        val target = File(temp.root, "out/opendays-9.9.9.apk")
        var finalProgress = 0L
        var finalTotal = 0L
        UpdateDownloader.downloadWithCandidates(
            candidates = listOf("$baseUrl/good/app.apk"),
            target = target,
            info = info(payload.size.toLong()),
            expectedSha256 = sha
        ) { done, total ->
            finalProgress = done
            finalTotal = total
        }
        assertTrue(target.exists())
        assertArrayEquals(payload, target.readBytes())
        assertEquals(sha, UpdateDownloader.sha256(target))
        assertEquals(payload.size.toLong(), finalTotal)
        assertEquals(payload.size.toLong(), finalProgress)
        // 600KB / 256KB = 3 段 + 1 次探测 → 至少 4 次 Range 请求；且确实发生了并发
        assertTrue("应使用多个 Range 请求，实际 ${rangeRequests.get()}", rangeRequests.get() >= 4)
        assertTrue("应并发下载（最大并发 ${maxActive.get()}）", maxActive.get() >= 2)
    }

    @Test
    fun `线路不支持Range时自动回退单连接下载`() = runBlocking {
        val target = File(temp.root, "out/fallback.apk")
        UpdateDownloader.downloadWithCandidates(
            candidates = listOf("$baseUrl/norange/app.apk"),
            target = target,
            info = info(payload.size.toLong()),
            expectedSha256 = sha
        )
        assertArrayEquals(payload, target.readBytes())
        assertTrue(fullRequests.get() >= 1)
    }

    @Test
    fun `主线路失效时自动切换到可用线路`() = runBlocking {
        val target = File(temp.root, "out/failover.apk")
        UpdateDownloader.downloadWithCandidates(
            candidates = listOf("$baseUrl/broken/app.apk", "$baseUrl/backup/app.apk"),
            target = target,
            info = info(payload.size.toLong()),
            expectedSha256 = sha
        )
        assertArrayEquals(payload, target.readBytes())
        assertTrue(rangeRequests.get() >= 4)
    }

    @Test
    fun `分段偶发503时自动重试该段并成功`() = runBlocking {
        // 让前面几次 Range 请求（探测 + 可能的分段）返回 503，验证重试/换线后仍能下完
        failNext.set(2)
        val target = File(temp.root, "out/retry.apk")
        UpdateDownloader.downloadWithCandidates(
            candidates = listOf("$baseUrl/good/app.apk"),
            target = target,
            info = info(payload.size.toLong()),
            expectedSha256 = sha
        )
        assertArrayEquals(payload, target.readBytes())
    }

    @Test
    fun `SHA-256不匹配时抛出校验错误且不留下安装包`() = runBlocking {
        val target = File(temp.root, "out/bad.apk")
        var threw = false
        try {
            UpdateDownloader.downloadWithCandidates(
                candidates = listOf("$baseUrl/good/app.apk"),
                target = target,
                info = info(payload.size.toLong()),
                expectedSha256 = "0".repeat(64)
            )
        } catch (e: Exception) {
            threw = true
        }
        assertTrue("校验失败应抛异常", threw)
        assertTrue("校验失败不应留下安装包", !target.exists())
    }
}
