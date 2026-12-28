package ru.potracheno.tags.application

import kotlinx.coroutines.flow.Flow
import ru.potracheno.tags.domain.*
import java.time.Clock
import java.time.Instant

class DuplicateName : Exception()
class EmptyName : Exception()

interface TagStore {
    fun observe(): Flow<List<Tag>>
    suspend fun put(tag: Tag, creating: Boolean)
    suspend fun count(id: TagId): Int
    suspend fun remove(id: TagId, at: Instant)
}

interface Tags {
    fun all(): Flow<List<Tag>>
    suspend fun save(id: TagId?, name: String, color: TagColor): Tag
    suspend fun count(id: TagId): Int
    suspend fun delete(id: TagId)
}

class ManageTags(private val store: TagStore, private val clock: Clock) : Tags {
    override fun all() = store.observe()
    override suspend fun count(id: TagId) = store.count(id)
    override suspend fun delete(id: TagId) = store.remove(id, clock.instant())

    override suspend fun save(id: TagId?, name: String, color: TagColor): Tag {
        if (name.isBlank()) throw EmptyName()
        val tag = Tag(id ?: TagId(), name.trim(), color)
        store.put(tag, id == null)
        return tag
    }
}
