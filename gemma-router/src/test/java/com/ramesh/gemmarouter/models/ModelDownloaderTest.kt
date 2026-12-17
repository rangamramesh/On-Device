package com.ramesh.gemmarouter.models

import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.net.InetSocketAddress
import kotlin.random.Random

class ModelDownloaderTest {

    @get:Rule val tmp = TemporaryFolder()

    private val content = Random(7).nextBytes(1_000_000)
    private lateinit var server: HttpServer
    private var honourRange = true
    private var status = 200
    private val rangeHeaders = mutableListOf<String?>()
    private val authHeaders = mutableListOf<String?>()

    @Before fun startServer() {
        server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/model.litertlm") { ex ->
            val range = ex.requestHeaders.getFirst("Range")
            rangeHeaders += range
            authHeaders += ex.requestHeaders.getFirst("Authorization")
            if (status != 200) {
                ex.sendResponseHeaders(status, -1); ex.close(); return@createContext
            }
            val start = if (honourRange && range != null) range.removePrefix("bytes=").substringBefore('-').toInt() else 0
            val body = content.copyOfRange(start, content.size)
            ex.sendResponseHeaders(if (start > 0) 206 else 200, body.size.toLong())
            ex.responseBody.use { it.write(body) }
        }
        server.start()
    }

    @After fun stopServer() = server.stop(0)

    private val url get() = "http://127.0.0.1:${server.address.port}/model.litertlm"

    private fun spec(sha: String? = null) = ModelSpec(
        id = "test-model", displayName = "Test model", huggingFaceRepo = "o/r", revision = "a".repeat(40),
        fileName = "model.litertlm", sizeBytes = content.size.toLong(), sha256 = sha, minRamGb = 1,
        supportsImages = false, license = "L", licenseUrl = "https://x", requiresLicenseAcceptance = false,
    )

    private fun shaOf(bytes: ByteArray) =
        java.security.MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

    private fun downloader(
        free: Long = Long.MAX_VALUE,
        scheduler: kotlinx.coroutines.test.TestCoroutineScheduler,
        remoteSha: String? = null,
    ) = ModelDownloader(freeBytes = { free }, ioDispatcher = StandardTestDispatcher(scheduler), remoteSha256 = { _, _ -> remoteSha })

    @Test
    fun `downloads, verifies the checksum and renames into place`() = runTest {
        val dir = tmp.newFolder()
        val progress = mutableListOf<DownloadProgress>()
        val file = downloader(scheduler = testScheduler)
            .download(spec(shaOf(content)), dir, authToken = "hf_test", url = url) { progress += it }

        assertArrayEquals(content, file.readBytes())
        assertEquals(File(File(dir, "test-model"), "model.litertlm"), file)
        assertFalse(File(file.path + ".part").exists())
        assertEquals(1f, progress.last().fraction)
        assertEquals("Bearer hf_test", authHeaders.single())
    }

    @Test
    fun `resumes from a partial file with a Range request`() = runTest {
        val dir = tmp.newFolder()
        val part = File(File(dir, "test-model").apply { mkdirs() }, "model.litertlm.part")
        part.writeBytes(content.copyOfRange(0, 400_000))

        val file = downloader(scheduler = testScheduler).download(spec(), dir, url = url)

        assertEquals("bytes=400000-", rangeHeaders.single())
        assertArrayEquals(content, file.readBytes())
    }

    @Test
    fun `starts over when the server ignores Range`() = runTest {
        honourRange = false
        val dir = tmp.newFolder()
        File(File(dir, "test-model").apply { mkdirs() }, "model.litertlm.part").writeBytes(content.copyOfRange(0, 1_000))

        val file = downloader(scheduler = testScheduler).download(spec(), dir, url = url)
        assertArrayEquals(content, file.readBytes())
    }

    @Test
    fun `a wrong checksum deletes the file and is not retryable`() = runTest {
        val dir = tmp.newFolder()
        val e = runCatching {
            downloader(scheduler = testScheduler).download(spec("0".repeat(64)), dir, url = url)
        }.exceptionOrNull() as DownloadException
        assertTrue(e.message!!.startsWith("Checksum mismatch"))
        assertFalse(e.retryable)
        assertFalse(File(File(dir, "test-model"), "model.litertlm.part").exists())
    }

    @Test
    fun `without a pinned checksum, the one from Hugging Face is checked`() = runTest {
        val good = downloader(scheduler = testScheduler, remoteSha = shaOf(content))
        val dir = tmp.newFolder()
        assertTrue(good.download(spec(), dir, url = url).isFile)

        val bad = downloader(scheduler = testScheduler, remoteSha = "0".repeat(64))
        val dir2 = tmp.newFolder()
        try {
            bad.download(spec(), dir2, url = url)
            fail("expected a checksum mismatch")
        } catch (e: DownloadException) {
            assertTrue(e.message!!.contains("Checksum mismatch"))
            assertFalse(e.retryable)
        }
    }

    @Test
    fun `401 explains the Gemma token and terms`() = runTest {
        status = 401
        val e = runCatching {
            downloader(scheduler = testScheduler).download(spec(), tmp.newFolder(), url = url)
        }.exceptionOrNull() as DownloadException
        assertTrue(e.message!!, e.message!!.contains("Hugging Face token"))
        assertFalse(e.retryable)
    }

    @Test
    fun `server errors are retryable`() = runTest {
        status = 503
        val e = runCatching {
            downloader(scheduler = testScheduler).download(spec(), tmp.newFolder(), url = url)
        }.exceptionOrNull() as DownloadException
        assertTrue(e.retryable)
    }

    @Test
    fun `refuses to start without enough free space`() = runTest {
        val e = runCatching {
            downloader(free = 50L * 1024 * 1024, scheduler = testScheduler).download(spec(), tmp.newFolder(), url = url)
        }.exceptionOrNull() as DownloadException
        assertTrue(e.message!!, e.message!!.startsWith("Not enough storage"))
        assertTrue(rangeHeaders.isEmpty()) // never contacted the server
    }

    @Test
    fun `an already downloaded file is not fetched again`() = runTest {
        val dir = tmp.newFolder()
        File(File(dir, "test-model").apply { mkdirs() }, "model.litertlm").writeBytes(content)
        downloader(scheduler = testScheduler).download(spec(shaOf(content)), dir, url = url)
        assertTrue(rangeHeaders.isEmpty())
    }

    @Test
    fun `work states map to download states`() {
        assertEquals(DownloadState.Queued, ModelDownloads.toDownloadState("ENQUEUED", -1, 100, null, null))
        assertEquals(
            DownloadState.Running(DownloadProgress(40, 100)),
            ModelDownloads.toDownloadState("ENQUEUED", 40, 100, null, null), // waiting to retry, keeps progress
        )
        assertEquals(DownloadState.Running(DownloadProgress(0, 100)), ModelDownloads.toDownloadState("RUNNING", -1, 100, null, null))
        assertEquals(DownloadState.Done(File("/m")), ModelDownloads.toDownloadState("SUCCEEDED", 100, 100, "/m", null))
        assertEquals(DownloadState.Failed("nope"), ModelDownloads.toDownloadState("FAILED", 0, 100, null, "nope"))
        assertEquals(DownloadState.NotStarted, ModelDownloads.toDownloadState("CANCELLED", 0, 100, null, null))
        assertEquals(
            DownloadState.NotStarted, // file deleted after a finished download
            ModelDownloads.toDownloadState("SUCCEEDED", 100, 100, "/m", null, fileExists = false),
        )
    }
}
