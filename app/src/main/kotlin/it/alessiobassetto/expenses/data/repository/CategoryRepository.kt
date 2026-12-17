package it.alessiobassetto.expenses.data.repository

import it.alessiobassetto.expenses.data.db.AppDatabase
import it.alessiobassetto.expenses.data.db.entity.CategoryEntity
import it.alessiobassetto.expenses.engine.model.CategoryKey
import kotlinx.coroutines.flow.Flow

class CategoryRepository(db: AppDatabase) {

    private val dao = db.categoryDao()

    fun observeActive(): Flow<List<CategoryEntity>> = dao.observeActive()

    suspend fun getAll(): List<CategoryEntity> = dao.getAll()

    suspend fun get(id: Long): CategoryEntity? = dao.getById(id)

    suspend fun byKey(key: CategoryKey): CategoryEntity =
        dao.getBySystemKey(key.name) ?: throw NotFoundException("Categoria ${key.defaultName}")

    suspend fun add(name: String, iconKey: String, colorHex: String, isEssential: Boolean): Long {
        val category = CategoryEntity(
            name = name.trim(),
            iconKey = iconKey,
            colorHex = colorHex,
            isEssential = isEssential,
            sortOrder = dao.maxSortOrder() + 1,
        )
        requireValid(DataRules.category(category))
        return dao.insert(category)
    }

    /** Rinomina, cambia colore o "essenziale". La chiave di sistema non si può cambiare. */
    suspend fun update(category: CategoryEntity) {
        val existing = dao.getById(category.id) ?: throw NotFoundException("Categoria #${category.id}")
        val updated = category.copy(name = category.name.trim(), systemKey = existing.systemKey)
        requireValid(DataRules.category(updated))
        dao.update(updated)
    }

    /** Le categorie non si cancellano (i movimenti le usano): si archiviano. */
    suspend fun setArchived(id: Long, archived: Boolean) {
        val existing = dao.getById(id) ?: throw NotFoundException("Categoria #$id")
        dao.update(existing.copy(isArchived = archived))
    }
}
