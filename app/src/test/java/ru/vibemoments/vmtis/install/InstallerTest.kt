package ru.vibemoments.vmtis.install

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.Call
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import ru.vibemoments.vmtis.catalog.AndroidRelease
import ru.vibemoments.vmtis.catalog.Channel
import ru.vibemoments.vmtis.core.InstallIssue
import ru.vibemoments.vmtis.core.InstalledApp
import java.io.IOException
import java.net.SocketTimeoutException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

class InstallerTest {
    @get:Rule val folder = TemporaryFolder()

    @Test fun missingSignerForKnownUpdateCannotBecomeFirstInstall() {
        val installed = InstalledApp("org.example.app", "old", 1L)
        assertTrue(needsFirstInstallConsent(null, false))
        assertFalse(needsFirstInstallConsent(installed, true))
        assertIntegrityFailure { needsFirstInstallConsent(installed, false) }
    }

    @Test fun startupCleansOnlyAbandonedDownloadsAndCountsBytes() {
        val partial = folder.newFile("partial-123.apk").apply { writeText("unfinished") }
        val cached = folder.newFile("org.example.app-42-abcdef123456.apk").apply { writeText("abc") }
        val other = folder.newFile("partial-backup.apk")
        assertEquals(mapOf(cached.name to 3L), scanDownloads(folder.root))
        assertTrue(!partial.exists() && other.exists() && cached.exists())
    }

    @Test fun automaticCleanupRequiresMatchingPackageAndInstalledCode() {
        val installed = InstalledApp("org.example.app", "installed", 3000000001L)
        val files = listOf("org.example.app-3000000001", "org.example.app-3000000002", "org.example.other-3000000001")
            .map { folder.newFile("$it-abcdef123456.apk").apply { writeText("data") } }
        val kept = scanDownloads(folder.root, mapOf(installed.packageName to installed))
        assertEquals(files.drop(1).map { it.name }.toSet(), kept.keys)
        assertTrue(!files.first().exists() && files.drop(1).all { it.exists() })
    }

    private val release = AndroidRelease(
        "Пример", null, null, null, "org.example.app", "1.0", 1L, Channel.STABLE,
        "https://example.com/app.apk",
        "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad",
        3L, "a".repeat(64), null, null, 26, null,
    )

    // Always return a synthetic response, never touch DNS or the network.
    private fun downloader(code: Int = 200, location: String? = null, body: String = "abc") =
        ApkDownloader(OkHttpClient.Builder().followRedirects(false).addInterceptor { chain ->
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                .code(code).message("Private details").body(body.toResponseBody())
                .apply { location?.let { header("Location", it) } }.build()
        }.build())

    private fun assertIntegrityFailure(block: () -> Unit) {
        val error = runCatching { block() }.exceptionOrNull() as InstallFailure
        assertEquals(InstallIssue.INTEGRITY, error.issue)
    }

    @Test fun downloadedFileMustMatchBothSizeAndDigest() {
        val received = mutableListOf<Long>()
        val download = runBlocking {
            downloader().download(release, folder.newFile()) { received.add(it) }
        }
        assertEquals("abc", download.file.readText())
        assertEquals(3L, received.last())
        checkDownload(download, release)
        assertIntegrityFailure { checkDownload(download.copy(sha256 = "0".repeat(64)), release) }
        assertIntegrityFailure { checkDownload(download.copy(bytes = 2L), release) }
    }

    @Test fun unsafeOrLoopingRedirectsAreRejectedBeforeWriting() {
        for (next in listOf("http://example.com", "https://127.0.0.1/app", "/app.apk")) {
            val file = folder.newFile()
            assertIntegrityFailure { runBlocking { downloader(302, next).download(release, file) {} } }
            assertEquals(0L, file.length())
        }
    }

    @Test fun rejectsOversizedAndTruncatedBodies() {
        for (body in listOf("", "ab", "abcd")) {
            assertIntegrityFailure {
                runBlocking { downloader(body = body).download(release, folder.newFile()) {} }
            }
        }
    }

    @Test fun cancellationInterruptsCallEvenBeforeHeaders() = runBlocking {
        val started = CompletableDeferred<Call>()
        val resume = CountDownLatch(1)
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            started.complete(chain.call())
            resume.await(5, TimeUnit.SECONDS)
            throw IOException("Stopped")
        }.build()
        val job = launch(Dispatchers.IO) { ApkDownloader(client).download(release, folder.newFile()) {} }
        try {
            val call = withTimeout(5_000) { started.await() }
            job.cancel()
            assertTrue(call.isCanceled())
        } finally {
            resume.countDown()
            job.cancelAndJoin()
        }
    }

    @Test fun packageVersionSdkAndSignerMustMatchClaims() {
        val facts = ApkMetadataInspector.ApkFacts("org.example.app", "1.0", 1L, 26, listOf("A".repeat(64)))
        checkMetadata(facts, release)
        listOf(
            facts.copy(packageName = "org.example.other"),
            facts.copy(versionName = "1.1"),
            facts.copy(versionCode = 2L),
            facts.copy(minSdk = 27),
            facts.copy(signerSha256 = emptyList()),
            facts.copy(signerSha256 = listOf("b".repeat(64))),
            facts.copy(signerSha256 = listOf("a".repeat(64), "b".repeat(64))),
        ).forEach { changed -> assertIntegrityFailure { checkMetadata(changed, release) } }
    }

    @Test fun diagnosticsHideUrlsAndInternalMessages() {
        val secret = "https://example.com/?token=sensitive"
        listOf(
            IOException("ENOSPC: $secret") to InstallIssue.STORAGE,
            SocketTimeoutException(secret) to InstallIssue.NETWORK,
            IllegalStateException(secret) to InstallIssue.UNKNOWN,
        ).forEach { (failure, expected) ->
            val displayed = installError(failure)
            assertFalse(displayed.reason.contains("sensitive"))
            assertEquals(expected, displayed.issue)
        }
    }
}
