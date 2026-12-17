package it.alessiobassetto.expenses.update

import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.io.Closeable
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.net.URI
import java.security.MessageDigest
import javax.net.ssl.HttpsURLConnection

/** Una risposta HTTP aperta: chi la riceve la chiude. */
class HttpResponse(
    val code: Int,
    val body: InputStream?,
    val contentLength: Long,
    private val onClose: () -> Unit = {},
) : Closeable {
    override fun close() {
        runCatching { body?.close() }
        onClose()
    }
}

/** Il solo accesso alla rete dell'app. Separato per poterlo sostituire nei test. */
fun interface HttpGet {
    fun open(url: String, accept: String): HttpResponse
}

/**
 * GET in HTTPS verso GitHub, senza librerie esterne: niente cookie, niente cache, niente credenziali.
 * L'unica cosa che l'app dice di sé è lo User-Agent con nome e versione, richiesto dall'API di GitHub.
 */
class GitHubHttp(private val userAgent: String) : HttpGet {

    override fun open(url: String, accept: String): HttpResponse {
        if (!UpdatePolicy.isTrustedUrl(url)) throw UpdateException("Indirizzo non consentito per gli aggiornamenti")
        val connection = URI(url).toURL().openConnection() as HttpsURLConnection
        connection.connectTimeout = CONNECT_TIMEOUT_MILLIS
        connection.readTimeout = READ_TIMEOUT_MILLIS
        connection.useCaches = false
        // I download di GitHub passano da un redirect HTTPS verso i suoi server degli allegati.
        connection.instanceFollowRedirects = true
        connection.setRequestProperty("Accept", accept)
        connection.setRequestProperty("User-Agent", userAgent)
        connection.setRequestProperty("X-GitHub-Api-Version", "2022-11-28")
        try {
            val code = connection.responseCode
            // Dopo i redirect l'indirizzo finale deve essere ancora di GitHub.
            if (!UpdatePolicy.isTrustedUrl(connection.url.toString())) {
                throw UpdateException("Il download è stato rediretto a un indirizzo inatteso: interrotto")
            }
            val body = if (code in 200..299) connection.inputStream else connection.errorStream
            return HttpResponse(code, body, connection.contentLengthLong) { connection.disconnect() }
        } catch (e: Exception) {
            connection.disconnect()
            throw e
        }
    }

    private companion object {
        const val CONNECT_TIMEOUT_MILLIS = 15_000
        const val READ_TIMEOUT_MILLIS = 30_000
    }
}

/** Le release pubblicate su GitHub del repository [repo] ("proprietario/nome"). */
class GitHubReleases(private val repo: String, private val http: HttpGet) {

    val latestUrl: String get() = "https://api.github.com/repos/$repo/releases/latest"

    fun latest(): ReleaseInfo {
        val text = http.open(latestUrl, ACCEPT_JSON).use { response ->
            when (response.code) {
                200 -> response.readText(UpdatePolicy.MAX_JSON_BYTES)
                404 -> throw UpdateException("Sul repository non c'è ancora nessuna release pubblicata")
                403, 429 -> throw UpdateException("GitHub limita i controlli troppo ravvicinati: riprova tra un'ora")
                else -> throw UpdateException("GitHub ha risposto con un errore (${response.code}): riprova più tardi")
            }
        }
        return ReleaseParser.parse(text)
    }

    /** Il checksum atteso: quello calcolato da GitHub o, in mancanza, il file .sha256 allegato alla release. */
    fun expectedSha256(release: ReleaseInfo): String {
        release.apk.sha256?.let { return it }
        val asset = release.checksumAsset
            ?: throw UpdateException("La release non indica lo SHA-256 dell'APK: per sicurezza non la installo")
        val text = http.open(asset.url, ACCEPT_BINARY).use { response ->
            if (response.code != 200) throw UpdateException("Non riesco a leggere il checksum della release (${response.code})")
            response.readText(MAX_CHECKSUM_BYTES)
        }
        return Checksums.fromChecksumFile(text, release.apk.name)
            ?: throw UpdateException("Il file ${asset.name} non contiene uno SHA-256 valido per ${release.apk.name}")
    }

    /**
     * Scarica l'APK in [target] calcolando lo SHA-256 mentre arriva. Se dimensione o checksum non tornano,
     * il file viene cancellato e non si installa nulla.
     */
    suspend fun download(
        release: ReleaseInfo,
        expectedSha256: String,
        target: File,
        onProgress: (read: Long, total: Long) -> Unit,
    ) {
        try {
            http.open(release.apk.url, ACCEPT_BINARY).use { response ->
                if (response.code != 200) throw UpdateException("Download non riuscito (${response.code}): riprova più tardi")
                val input = response.body ?: throw UpdateException("Download vuoto: riprova più tardi")
                val total = release.apk.size.takeIf { it > 0 } ?: response.contentLength
                if (total > UpdatePolicy.MAX_APK_BYTES) throw UpdateException("L'APK è troppo grande per essere un aggiornamento di questa app")

                val digest = MessageDigest.getInstance("SHA-256")
                var read = 0L
                target.outputStream().use { out ->
                    val buffer = ByteArray(BUFFER_BYTES)
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val n = input.read(buffer)
                        if (n < 0) break
                        read += n
                        if (read > UpdatePolicy.MAX_APK_BYTES) throw UpdateException("L'APK è troppo grande per essere un aggiornamento di questa app")
                        digest.update(buffer, 0, n)
                        out.write(buffer, 0, n)
                        onProgress(read, total)
                    }
                }
                if (release.apk.size > 0 && read != release.apk.size) throw UpdateException("Download incompleto: riprova")
                if (!Checksums.matches(expectedSha256, Checksums.hex(digest.digest()))) {
                    throw UpdateException("Il file scaricato non corrisponde allo SHA-256 della release: scartato")
                }
            }
        } catch (e: Throwable) {
            target.delete()
            throw e
        }
    }

    private fun HttpResponse.readText(limit: Int): String {
        val input = body ?: return ""
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(8 * 1024)
        while (true) {
            val n = input.read(buffer)
            if (n < 0) break
            if (out.size() + n > limit) throw UpdateException("Risposta di GitHub troppo grande: ignorata")
            out.write(buffer, 0, n)
        }
        return out.toString(Charsets.UTF_8.name())
    }

    companion object {
        const val ACCEPT_JSON = "application/vnd.github+json"
        const val ACCEPT_BINARY = "application/octet-stream"
        private const val MAX_CHECKSUM_BYTES = 16 * 1024
        private const val BUFFER_BYTES = 64 * 1024
    }
}
