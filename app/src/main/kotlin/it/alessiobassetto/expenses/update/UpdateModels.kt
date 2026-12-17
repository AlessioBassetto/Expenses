package it.alessiobassetto.expenses.update

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.net.URI
import java.security.MessageDigest
import java.time.Instant

/** Errore già spiegato in italiano, da mostrare così com'è. */
class UpdateException(message: String) : Exception(message)

/**
 * Versione MAJOR.MINOR.PATCH, con eventuale anteprima (1.2.0-beta.1) come nel versionamento semantico:
 * 1.2.0 > 1.2.0-beta.2 > 1.2.0-beta.1 > 1.1.9.
 */
data class AppVersion(
    val major: Int,
    val minor: Int,
    val patch: Int,
    val preRelease: String? = null,
) : Comparable<AppVersion> {

    /** Stesso calcolo del versionCode in app/build.gradle.kts. */
    val code: Int get() = major * 10_000 + minor * 100 + patch

    override fun compareTo(other: AppVersion): Int {
        val core = compareValuesBy(this, other, AppVersion::major, AppVersion::minor, AppVersion::patch)
        return if (core != 0) core else comparePreRelease(preRelease, other.preRelease)
    }

    override fun toString(): String = "$major.$minor.$patch" + (preRelease?.let { "-$it" } ?: "")

    companion object {
        private val PATTERN =
            Regex("""[vV]?(\d{1,5})(?:\.(\d{1,5}))?(?:\.(\d{1,5}))?(?:-([0-9A-Za-z-]+(?:\.[0-9A-Za-z-]+)*))?(?:\+[0-9A-Za-z.-]+)?""")

        /** Accetta "1.2.3", "v1.2.3", "1.2" (= 1.2.0), "1.2.3-beta.1"; null se non è una versione. */
        fun parse(text: String?): AppVersion? {
            val match = PATTERN.matchEntire(text?.trim() ?: return null) ?: return null
            val (major, minor, patch, pre) = match.destructured
            return AppVersion(
                major = major.toInt(),
                minor = minor.ifEmpty { "0" }.toInt(),
                patch = patch.ifEmpty { "0" }.toInt(),
                preRelease = pre.ifEmpty { null },
            )
        }

        private fun comparePreRelease(a: String?, b: String?): Int = when {
            a == b -> 0
            a == null -> 1 // la versione stabile viene dopo le sue anteprime
            b == null -> -1
            else -> {
                val left = a.split('.')
                val right = b.split('.')
                left.zip(right).firstNotNullOfOrNull { (x, y) -> compareIdentifier(x, y).takeIf { it != 0 } }
                    ?: left.size.compareTo(right.size)
            }
        }

        private fun compareIdentifier(x: String, y: String): Int {
            val nx = x.toLongOrNull()
            val ny = y.toLongOrNull()
            return when {
                nx != null && ny != null -> nx.compareTo(ny)
                nx != null -> -1 // i numeri vengono prima delle parole
                ny != null -> 1
                else -> x.compareTo(y)
            }
        }
    }
}

/** Un file allegato alla release. [sha256] è quello calcolato da GitHub, se presente. */
data class ReleaseAsset(
    val name: String,
    val url: String,
    val size: Long,
    val sha256: String?,
)

data class ReleaseInfo(
    val version: AppVersion,
    val tag: String,
    val title: String,
    val notes: String,
    val pageUrl: String?,
    val publishedAt: Instant?,
    val apk: ReleaseAsset,
    /** File "<apk>.sha256" pubblicato dal workflow: serve se GitHub non fornisce il suo digest. */
    val checksumAsset: ReleaseAsset?,
)

/** Regole del controllo aggiornamenti, senza Android: testabili sul PC. */
object UpdatePolicy {

    const val MAX_APK_BYTES: Long = 200L * 1024 * 1024
    const val MAX_JSON_BYTES: Int = 512 * 1024
    const val MAX_NOTES_CHARS: Int = 4_000
    const val CHECK_INTERVAL_MILLIS: Long = 7L * 24 * 60 * 60 * 1_000

    /** Solo HTTPS e solo GitHub: l'API, le pagine e il server da cui GitHub serve gli allegati. */
    fun isTrustedUrl(url: String?): Boolean {
        val uri = runCatching { URI(url ?: return false) }.getOrNull() ?: return false
        if (!"https".equals(uri.scheme, ignoreCase = true)) return false
        if (uri.rawUserInfo != null) return false
        val host = uri.host?.lowercase() ?: return false
        return host == "github.com" || host == "api.github.com" || host.endsWith(".githubusercontent.com")
    }

    /** Il controllo automatico parte al massimo una volta a settimana (o se l'orologio è tornato indietro). */
    fun weeklyCheckDue(lastCheckMillis: Long?, nowMillis: Long): Boolean =
        lastCheckMillis == null || nowMillis < lastCheckMillis || nowMillis - lastCheckMillis >= CHECK_INTERVAL_MILLIS

    /** Notifica una versione nuova una volta sola, non a ogni controllo settimanale. */
    fun shouldNotify(latest: AppVersion, installed: AppVersion, lastNotified: String?): Boolean {
        if (latest <= installed) return false
        val notified = AppVersion.parse(lastNotified) ?: return true
        return latest > notified
    }
}

object Checksums {

    private val HEX64 = Regex("[0-9a-fA-F]{64}")

    fun sha256(bytes: ByteArray): String = hex(MessageDigest.getInstance("SHA-256").digest(bytes))

    fun hex(bytes: ByteArray): String = bytes.joinToString("") { "%02x".format(it.toInt() and 0xff) }

    /** "sha256:abc…" come lo scrive GitHub negli allegati; null per altri algoritmi o valori malformati. */
    fun fromGitHubDigest(digest: String?): String? {
        val value = digest?.trim() ?: return null
        if (!value.startsWith("sha256:", ignoreCase = true)) return null
        return value.substringAfter(':').takeIf(HEX64::matches)?.lowercase()
    }

    /**
     * Formato di `sha256sum`: "<hex>  <nome>" (o "<hex> *<nome>") per riga. Con più righe vale quella
     * del file cercato; una riga sola senza nome vale per qualunque file.
     */
    fun fromChecksumFile(text: String, fileName: String): String? {
        val lines = text.lineSequence().map(String::trim).filter(String::isNotEmpty).toList()
        for (line in lines) {
            val hash = line.substringBefore(' ').takeIf(HEX64::matches) ?: continue
            val name = line.substringAfter(' ', "").trim().removePrefix("*")
            if (name.isEmpty() && lines.size == 1) return hash.lowercase()
            if (name == fileName) return hash.lowercase()
        }
        return null
    }

    fun matches(expected: String, actual: String): Boolean = MessageDigest.isEqual(
        expected.lowercase().toByteArray(),
        actual.lowercase().toByteArray(),
    )
}

/** Legge la risposta di `GET /repos/{owner}/{repo}/releases/latest` dell'API di GitHub. */
object ReleaseParser {

    private val json = Json { ignoreUnknownKeys = true }

    fun parse(text: String): ReleaseInfo {
        val release = try {
            json.decodeFromString(GitHubRelease.serializer(), text)
        } catch (e: IllegalArgumentException) {
            throw UpdateException("Risposta di GitHub non riconosciuta")
        }
        if (release.draft || release.prerelease) throw UpdateException("L'ultima release è una bozza o un'anteprima: niente da installare")
        val version = AppVersion.parse(release.tagName)
            ?: throw UpdateException("La release \"${release.tagName}\" non ha un numero di versione riconoscibile")

        val ready = release.assets.filter { it.state == null || it.state == "uploaded" }
        val apk = ready.firstOrNull { it.name.endsWith(".apk", ignoreCase = true) }
            ?: throw UpdateException("La release ${release.tagName} non contiene un file APK")
        if (!UpdatePolicy.isTrustedUrl(apk.downloadUrl)) throw UpdateException("L'APK della release non è ospitato su GitHub: ignorato")
        val checksum = ready.firstOrNull { it.name.equals(apk.name + ".sha256", ignoreCase = true) }
            ?: ready.firstOrNull { it.name.endsWith(".sha256", ignoreCase = true) }

        return ReleaseInfo(
            version = version,
            tag = release.tagName,
            title = release.name?.takeIf(String::isNotBlank) ?: release.tagName,
            notes = release.body.orEmpty().trim().take(UpdatePolicy.MAX_NOTES_CHARS),
            pageUrl = release.htmlUrl?.takeIf(UpdatePolicy::isTrustedUrl),
            publishedAt = release.publishedAt?.let { runCatching { Instant.parse(it) }.getOrNull() },
            apk = apk.toAsset(),
            checksumAsset = checksum?.takeIf { UpdatePolicy.isTrustedUrl(it.downloadUrl) }?.toAsset(),
        )
    }

    private fun GitHubAsset.toAsset() = ReleaseAsset(name, downloadUrl, size, Checksums.fromGitHubDigest(digest))
}

@Serializable
internal data class GitHubRelease(
    @SerialName("tag_name") val tagName: String,
    val name: String? = null,
    val body: String? = null,
    @SerialName("html_url") val htmlUrl: String? = null,
    @SerialName("published_at") val publishedAt: String? = null,
    val draft: Boolean = false,
    val prerelease: Boolean = false,
    val assets: List<GitHubAsset> = emptyList(),
)

@Serializable
internal data class GitHubAsset(
    val name: String,
    val size: Long = 0,
    @SerialName("browser_download_url") val downloadUrl: String,
    val digest: String? = null,
    val state: String? = null,
)
