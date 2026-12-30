package ru.potracheno.categories.application

import kotlinx.coroutines.flow.Flow
import ru.potracheno.categories.domain.*
import java.time.Clock
import java.time.Instant

class DuplicateName : Exception()
class EmptyName : Exception()

interface CategoryStore {
    fun observe(): Flow<List<Category>>
    suspend fun put(category: Category, creating: Boolean)
    suspend fun count(id: CategoryId): Int
    suspend fun remove(id: CategoryId, at: Instant)
}

interface Categories {
    fun all(): Flow<List<Category>>
    suspend fun save(id: CategoryId?, name: String, color: CategoryColor): Category
    suspend fun count(id: CategoryId): Int
    suspend fun delete(id: CategoryId)
}

class ManageCategories(private val store: CategoryStore, private val clock: Clock) : Categories {
    override fun all() = store.observe()
    override suspend fun count(id: CategoryId) = store.count(id)
    override suspend fun delete(id: CategoryId) = store.remove(id, clock.instant())

    override suspend fun save(id: CategoryId?, name: String, color: CategoryColor): Category {
        if (name.isBlank()) throw EmptyName()
        val category = Category(id ?: CategoryId(), name.trim(), color)
        store.put(category, id == null)
        return category
    }
}
