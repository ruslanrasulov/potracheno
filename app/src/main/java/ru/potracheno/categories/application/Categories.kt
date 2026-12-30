package ru.potracheno.categories.application

import kotlinx.coroutines.flow.Flow
import ru.potracheno.categories.domain.*
import java.time.Clock
import java.time.Instant

class DuplicateName : Exception()
class EmptyName : Exception()

interface CategoryStore {
    fun samples(): Flow<List<Rgb>>
    suspend fun addSample(color: Rgb)
    suspend fun removeSample(color: Rgb)
    fun observe(): Flow<List<Category>>
    suspend fun put(category: Category, creating: Boolean)
    suspend fun count(id: CategoryId): Int
    suspend fun remove(id: CategoryId, at: Instant)
}

interface Categories {
    fun samples(): Flow<List<Rgb>>
    suspend fun addSample(color: Rgb)
    suspend fun removeSample(color: Rgb)
    fun all(): Flow<List<Category>>
    suspend fun save(id: CategoryId?, name: String, color: Shade, icon: IconKey? = null): Category
    suspend fun count(id: CategoryId): Int
    suspend fun delete(id: CategoryId)
}

class ManageCategories(private val store: CategoryStore, private val clock: Clock) : Categories {
    override fun samples() = store.samples()
    override suspend fun addSample(color: Rgb) = store.addSample(color)
    override suspend fun removeSample(color: Rgb) = store.removeSample(color)
    override fun all() = store.observe()
    override suspend fun count(id: CategoryId) = store.count(id)
    override suspend fun delete(id: CategoryId) = store.remove(id, clock.instant())

    override suspend fun save(id: CategoryId?, name: String, color: Shade, icon: IconKey?): Category {
        if (name.isBlank()) throw EmptyName()
        val category = Category(id ?: CategoryId(), name.trim(), color, icon)
        store.put(category, id == null)
        return category
    }
}
