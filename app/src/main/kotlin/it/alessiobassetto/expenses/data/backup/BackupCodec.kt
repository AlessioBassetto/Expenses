package it.alessiobassetto.expenses.data.backup

import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import java.time.DateTimeException

/**
 * Conversione tra BackupFile e JSON.
 *
 * Il formato ha una versione propria ([FORMAT_VERSION]). Un backup di formato più vecchio
 * viene portato al formato attuale passo per passo ([STEPS]) prima di essere letto; uno di
 * formato più recente viene rifiutato con un messaggio chiaro invece di essere letto a metà.
 */
object BackupCodec {

    const val FORMAT_ID = "expenses-backup"
    const val FORMAT_VERSION = 1

    /** BOM che alcuni editor aggiungono in testa ai file UTF-8. */
    private val UTF8_BOM = Char(0xFEFF).toString()

    /**
     * encodeDefaults: ogni campo viene scritto anche se ha il valore predefinito, così un
     * cambio futuro dei valori predefiniti non altera i backup vecchi.
     * ignoreUnknownKeys resta false: un campo sconosciuto significa file estraneo o manomesso.
     */
    internal val json = Json {
        prettyPrint = true
        encodeDefaults = true
    }

    /** Passi di conversione: la chiave è la versione di partenza (v → v+1). */
    private val STEPS: Map<Int, (JsonObject) -> JsonObject> = emptyMap()

    fun encode(file: BackupFile): ByteArray =
        json.encodeToString(BackupFile.serializer(), file).encodeToByteArray()

    fun decode(bytes: ByteArray): BackupFile {
        val text = bytes.decodeToString().removePrefix(UTF8_BOM)
        val root = try {
            json.parseToJsonElement(text)
        } catch (_: SerializationException) {
            throw BackupException.NotABackup()
        }
        val obj = root as? JsonObject ?: throw BackupException.NotABackup()
        val format = (obj["format"] as? JsonPrimitive)?.contentOrNull
        if (format != FORMAT_ID) throw BackupException.NotABackup()
        val version = (obj["formatVersion"] as? JsonPrimitive)?.intOrNull ?: throw BackupException.NotABackup()
        if (version < 1) throw BackupException.NotABackup()
        if (version > FORMAT_VERSION) throw BackupException.UnsupportedVersion(version, FORMAT_VERSION)

        val current = migrate(obj, version)
        return try {
            json.decodeFromJsonElement(BackupFile.serializer(), current)
        } catch (e: SerializationException) {
            throw BackupException.Invalid(listOf(e.message ?: "struttura non valida"))
        } catch (e: IllegalArgumentException) {
            throw BackupException.Invalid(listOf(e.message ?: "valore non valido"))
        } catch (e: DateTimeException) {
            throw BackupException.Invalid(listOf("Data non valida: ${e.message}"))
        }
    }

    private fun migrate(obj: JsonObject, from: Int): JsonObject {
        var current = obj
        for (version in from until FORMAT_VERSION) {
            val step = STEPS[version] ?: error("Manca la conversione del backup dal formato $version")
            current = step(current)
        }
        return current
    }
}
