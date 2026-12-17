package it.alessiobassetto.expenses.update

import it.alessiobassetto.expenses.BuildConfig
import org.junit.Test
import java.time.Instant
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class UpdateModelsTest {

    private val apkHash = "a".repeat(64)

    private fun release(
        tag: String = "v1.2.0",
        assets: String = """[
            {"name": "Expenses-v1.2.0.apk", "size": 1234, "state": "uploaded",
             "browser_download_url": "https://github.com/AlessioBassetto/Expenses/releases/download/v1.2.0/Expenses-v1.2.0.apk",
             "digest": "sha256:${apkHash.uppercase()}"},
            {"name": "Expenses-v1.2.0.apk.sha256", "size": 90, "state": "uploaded",
             "browser_download_url": "https://github.com/AlessioBassetto/Expenses/releases/download/v1.2.0/Expenses-v1.2.0.apk.sha256"}
        ]""",
        extra: String = "",
    ) = """{
        "tag_name": "$tag", "name": "Expenses $tag", "body": "  Novità\r\n- grafici  ",
        "html_url": "https://github.com/AlessioBassetto/Expenses/releases/tag/$tag",
        "published_at": "2026-12-17T08:30:00Z", "author": {"login": "x"}, "assets": $assets $extra
    }"""

    @Test
    fun `versioni lette e confrontate come il versionamento semantico`() {
        assertEquals(AppVersion(1, 2, 3), AppVersion.parse("v1.2.3"))
        assertEquals(AppVersion(1, 2, 0), AppVersion.parse(" 1.2 "))
        assertEquals(AppVersion(2, 0, 0, "beta.1"), AppVersion.parse("V2.0.0-beta.1+build.7"))
        assertNull(AppVersion.parse("ultima"))
        assertNull(AppVersion.parse("1.2.3.4"))
        assertNull(AppVersion.parse(null))

        val ordered = listOf("0.9.9", "1.0.0-alpha", "1.0.0-alpha.1", "1.0.0-alpha.beta", "1.0.0-beta.2", "1.0.0-beta.11", "1.0.0", "1.0.1", "1.10.0")
            .map { AppVersion.parse(it)!! }
        assertEquals(ordered, ordered.shuffled(kotlin.random.Random(7)).sorted())
        assertTrue(AppVersion.parse("1.10.0")!! > AppVersion.parse("1.9.0")!!)
    }

    @Test
    fun `il versionCode della build segue la versione`() {
        assertEquals(10_203, AppVersion(1, 2, 3).code)
        val built = AppVersion.parse(BuildConfig.VERSION_NAME)!!
        assertEquals(BuildConfig.VERSION_CODE, built.code)
    }

    @Test
    fun `release di GitHub letta con APK, checksum e note`() {
        val info = ReleaseParser.parse(release())
        assertEquals(AppVersion(1, 2, 0), info.version)
        assertEquals("Expenses v1.2.0", info.title)
        assertEquals("Novità\r\n- grafici", info.notes)
        assertEquals(Instant.parse("2026-12-17T08:30:00Z"), info.publishedAt)
        assertEquals("Expenses-v1.2.0.apk", info.apk.name)
        assertEquals(1234, info.apk.size)
        assertEquals(apkHash, info.apk.sha256)
        assertEquals("Expenses-v1.2.0.apk.sha256", info.checksumAsset?.name)
        assertNull(info.checksumAsset?.sha256)
    }

    @Test
    fun `release senza APK, con tag strano, bozza o host estraneo viene rifiutata`() {
        assertFailsWith<UpdateException> { ReleaseParser.parse(release(assets = "[]")) }
        assertFailsWith<UpdateException> { ReleaseParser.parse(release(tag = "ultima")) }
        assertFailsWith<UpdateException> { ReleaseParser.parse(release(extra = """, "prerelease": true""")) }
        assertFailsWith<UpdateException> { ReleaseParser.parse(release(extra = """, "draft": true""")) }
        assertFailsWith<UpdateException> { ReleaseParser.parse("non è json") }
        assertFailsWith<UpdateException> {
            ReleaseParser.parse(
                release(assets = """[{"name": "x.apk", "size": 1, "browser_download_url": "https://example.com/x.apk"}]"""),
            )
        }
        // Un allegato ancora in caricamento non conta.
        assertFailsWith<UpdateException> {
            ReleaseParser.parse(
                release(assets = """[{"name": "x.apk", "size": 1, "state": "starter", "browser_download_url": "https://github.com/a/b/x.apk"}]"""),
            )
        }
    }

    @Test
    fun `solo HTTPS verso GitHub`() {
        assertTrue(UpdatePolicy.isTrustedUrl("https://api.github.com/repos/a/b/releases/latest"))
        assertTrue(UpdatePolicy.isTrustedUrl("https://github.com/a/b/releases/download/v1/x.apk"))
        assertTrue(UpdatePolicy.isTrustedUrl("https://release-assets.githubusercontent.com/github-production-release-asset/1?sig=x"))
        assertTrue(UpdatePolicy.isTrustedUrl("https://objects.githubusercontent.com/x"))
        assertFalse(UpdatePolicy.isTrustedUrl("http://github.com/a/b"))
        assertFalse(UpdatePolicy.isTrustedUrl("https://github.com.evil.example/x.apk"))
        assertFalse(UpdatePolicy.isTrustedUrl("https://evilgithubusercontent.com/x"))
        assertFalse(UpdatePolicy.isTrustedUrl("https://user:pw@github.com/x"))
        assertFalse(UpdatePolicy.isTrustedUrl("file:///sdcard/x.apk"))
        assertFalse(UpdatePolicy.isTrustedUrl("non un url"))
        assertFalse(UpdatePolicy.isTrustedUrl(null))
    }

    @Test
    fun `controllo settimanale e notifica una volta per versione`() {
        val week = UpdatePolicy.CHECK_INTERVAL_MILLIS
        assertTrue(UpdatePolicy.weeklyCheckDue(null, 1_000))
        assertFalse(UpdatePolicy.weeklyCheckDue(1_000, 1_000 + week - 1))
        assertTrue(UpdatePolicy.weeklyCheckDue(1_000, 1_000 + week))
        assertTrue(UpdatePolicy.weeklyCheckDue(5_000, 1_000)) // orologio tornato indietro

        val installed = AppVersion(1, 0, 0)
        assertTrue(UpdatePolicy.shouldNotify(AppVersion(1, 1, 0), installed, lastNotified = null))
        assertFalse(UpdatePolicy.shouldNotify(AppVersion(1, 1, 0), installed, lastNotified = "1.1.0"))
        assertTrue(UpdatePolicy.shouldNotify(AppVersion(1, 2, 0), installed, lastNotified = "1.1.0"))
        assertFalse(UpdatePolicy.shouldNotify(AppVersion(1, 0, 0), installed, lastNotified = null))
    }

    @Test
    fun `checksum da GitHub e da file sha256sum`() {
        val hash = "0123456789abcdef".repeat(4)
        assertEquals(hash, Checksums.fromGitHubDigest("sha256:${hash.uppercase()}"))
        assertNull(Checksums.fromGitHubDigest("sha512:$hash"))
        assertNull(Checksums.fromGitHubDigest("sha256:1234"))
        assertNull(Checksums.fromGitHubDigest(null))

        assertEquals(hash, Checksums.fromChecksumFile("$hash  Expenses-v1.apk\n", "Expenses-v1.apk"))
        assertEquals(hash, Checksums.fromChecksumFile("$hash *Expenses-v1.apk", "Expenses-v1.apk"))
        assertEquals(hash, Checksums.fromChecksumFile("$hash\n", "qualunque.apk"))
        assertEquals(hash, Checksums.fromChecksumFile("${"f".repeat(64)}  altro.apk\n$hash  Expenses-v1.apk", "Expenses-v1.apk"))
        assertNull(Checksums.fromChecksumFile("${"f".repeat(64)}  altro.apk", "Expenses-v1.apk"))
        assertNull(Checksums.fromChecksumFile("niente", "Expenses-v1.apk"))

        // Vettore noto: SHA-256 della stringa "abc".
        assertEquals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad", Checksums.sha256("abc".toByteArray()))
        assertTrue(Checksums.matches(hash.uppercase(), hash))
        assertFalse(Checksums.matches(hash, "f".repeat(64)))
    }
}
