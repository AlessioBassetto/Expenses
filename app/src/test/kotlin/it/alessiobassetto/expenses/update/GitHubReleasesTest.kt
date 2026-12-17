package it.alessiobassetto.expenses.update

import kotlinx.coroutines.test.runTest
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.IOException
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class GitHubReleasesTest {

    @get:Rule val tmp = TemporaryFolder()

    private val apkBytes = ByteArray(300_000) { (it * 31 % 251).toByte() }
    private val apkHash = Checksums.sha256(apkBytes)
    private val apkUrl = "https://github.com/o/r/releases/download/v1.1.0/Expenses-v1.1.0.apk"
    private val sumUrl = "$apkUrl.sha256"

    /** Server finto: risponde dagli indirizzi noti e registra quelli chiesti. */
    private class FakeHttp(private val routes: Map<String, Pair<Int, ByteArray>>) : HttpGet {
        val requested = mutableListOf<String>()
        override fun open(url: String, accept: String): HttpResponse {
            requested += url
            val (code, body) = routes[url] ?: throw IOException("nessuna rotta per $url")
            return HttpResponse(code, ByteArrayInputStream(body), body.size.toLong())
        }
    }

    private fun releaseJson(digest: String?, size: Long = apkBytes.size.toLong()) = """{
        "tag_name": "v1.1.0",
        "assets": [
            {"name": "Expenses-v1.1.0.apk", "size": $size, "browser_download_url": "$apkUrl"
             ${digest?.let { """, "digest": "sha256:$it"""" } ?: ""}},
            {"name": "Expenses-v1.1.0.apk.sha256", "size": 90, "browser_download_url": "$sumUrl"}
        ]
    }""".toByteArray()

    private fun releases(vararg routes: Pair<String, Pair<Int, ByteArray>>) = FakeHttp(routes.toMap()).let { it to GitHubReleases("o/r", it) }

    @Test
    fun `ultima release dall'API e risposte d'errore spiegate`() {
        val latest = "https://api.github.com/repos/o/r/releases/latest"
        val (_, ok) = releases(latest to (200 to releaseJson(apkHash)))
        assertEquals(AppVersion(1, 1, 0), ok.latest().version)

        val (_, none) = releases(latest to (404 to "{}".toByteArray()))
        assertEquals("Sul repository non c'è ancora nessuna release pubblicata", assertFailsWith<UpdateException> { none.latest() }.message)

        val (_, limited) = releases(latest to (403 to "{}".toByteArray()))
        assertTrue(assertFailsWith<UpdateException> { limited.latest() }.message!!.contains("riprova tra un'ora"))

        val (_, huge) = releases(latest to (200 to ByteArray(UpdatePolicy.MAX_JSON_BYTES + 1) { ' '.code.toByte() }))
        assertFailsWith<UpdateException> { huge.latest() }
    }

    @Test
    fun `scarica e verifica lo SHA-256 calcolato da GitHub`() = runTest {
        val (http, source) = releases(apkUrl to (200 to apkBytes))
        val release = ReleaseParser.parse(String(releaseJson(apkHash)))
        val target = tmp.newFile("x.apk")
        var lastProgress = 0L
        val expected = source.expectedSha256(release)
        source.download(release, expected, target) { read, total ->
            assertEquals(apkBytes.size.toLong(), total)
            lastProgress = read
        }
        assertContentEquals(apkBytes, target.readBytes())
        assertEquals(apkBytes.size.toLong(), lastProgress)
        assertEquals(listOf(apkUrl), http.requested) // nessuna richiesta del file .sha256: basta il digest
    }

    @Test
    fun `senza digest usa il file sha256 della release`() = runTest {
        val sums = "$apkHash  Expenses-v1.1.0.apk\n".toByteArray()
        val (http, source) = releases(apkUrl to (200 to apkBytes), sumUrl to (200 to sums))
        val release = ReleaseParser.parse(String(releaseJson(digest = null)))
        val target = tmp.newFile("x.apk")
        source.download(release, source.expectedSha256(release), target) { _, _ -> }
        assertContentEquals(apkBytes, target.readBytes())
        assertEquals(listOf(sumUrl, apkUrl), http.requested)
    }

    @Test
    fun `file alterato, troncato o senza checksum non resta sul telefono`() = runTest {
        val tampered = apkBytes.copyOf().also { it[1000] = (it[1000] + 1).toByte() }
        val (_, source) = releases(apkUrl to (200 to tampered))
        val release = ReleaseParser.parse(String(releaseJson(apkHash)))
        val target = tmp.newFile("x.apk")
        val error = assertFailsWith<UpdateException> { source.download(release, apkHash, target) { _, _ -> } }
        assertTrue(error.message!!.contains("SHA-256"))
        assertFalse(target.exists())

        val (_, short) = releases(apkUrl to (200 to apkBytes.copyOf(1000)))
        val truncated = tmp.newFile("y.apk")
        assertEquals("Download incompleto: riprova", assertFailsWith<UpdateException> { short.download(release, apkHash, truncated) { _, _ -> } }.message)
        assertFalse(truncated.exists())

        val (_, noSums) = releases()
        val unsigned = ReleaseParser.parse(String(releaseJson(digest = null))).copy(checksumAsset = null)
        assertFailsWith<UpdateException> { noSums.expectedSha256(unsigned) }
    }

    @Test
    fun `l'APK fuori misura viene rifiutato prima di scaricarlo`() = runTest {
        val (_, source) = releases(apkUrl to (200 to apkBytes))
        val release = ReleaseParser.parse(String(releaseJson(apkHash, size = UpdatePolicy.MAX_APK_BYTES + 1)))
        val target = tmp.newFile("x.apk")
        assertFailsWith<UpdateException> { source.download(release, apkHash, target) { _, _ -> } }
        assertFalse(target.exists())
    }
}
