package it.alessiobassetto.expenses.data.db

import androidx.room.migration.Migration

/**
 * Migrazioni dello schema, in ordine. Procedura per ogni nuova versione:
 * 1. incrementare [AppDatabase.VERSION];
 * 2. aggiungere qui la Migration (o una AutoMigration se la modifica è solo additiva);
 * 3. compilare: Room esporta il nuovo schema in app/schemas/ (da versionare in git);
 * 4. scrivere il test con MigrationTestHelper partendo dallo schema precedente;
 * 5. se cambia la forma dei dati, aggiornare anche il formato del backup (BackupCodec).
 */
object AppMigrations {
    val ALL: Array<Migration> = emptyArray()
}
