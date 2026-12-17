package it.alessiobassetto.expenses.data.db.entity

import androidx.room.Entity
import androidx.room.PrimaryKey
import kotlinx.serialization.Serializable

/**
 * Impostazioni che descrivono le tue finanze (regola del giorno di paga, patrono,
 * soglie...). Stanno nel database perché devono finire nel backup. Le impostazioni
 * legate al dispositivo (blocco, tema) stanno invece in DataStore.
 */
@Serializable
@Entity(tableName = "app_settings")
data class AppSettingEntity(
    @PrimaryKey val key: String,
    val value: String,
)
