package ru.potracheno.adapter.out

import androidx.room.*
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "expense", indices = [Index("expenseDate"), Index("insertionOrder", unique = true)])
data class ExpenseRow(
    @PrimaryKey val id: String,
    val name: String,
    val nameKey: String,
    val kopecks: Long,
    val expenseDate: Long,
    val createdAt: Long,
    val updatedAt: Long,
    val insertionOrder: Long,
    val deletedAt: Long? = null
)

@Entity(tableName = "tag", indices = [Index("activeName", unique = true)])
data class TagRow(
    @PrimaryKey val id: String,
    val name: String,
    val activeName: String?,
    val color: String,
    val deletedAt: Long? = null
)

@Entity(
    tableName = "expense_tag", primaryKeys = ["expenseId", "tagId"],
    indices = [Index("tagId")],
    foreignKeys = [
        ForeignKey(ExpenseRow::class, ["id"], ["expenseId"]),
        ForeignKey(TagRow::class, ["id"], ["tagId"])
    ]
)
data class Link(val expenseId: String, val tagId: String)

data class Purchase(
    @Embedded val row: ExpenseRow,
    @Relation(
        parentColumn = "id", entityColumn = "id",
        associateBy = Junction(Link::class, parentColumn = "expenseId", entityColumn = "tagId")
    ) val tags: List<TagRow>
)

@Dao
interface JournalDao {
    @Transaction
    @Query("""SELECT * FROM expense WHERE deletedAt IS NULL AND expenseDate >= :start
        AND expenseDate < :end ORDER BY expenseDate DESC, insertionOrder DESC""")
    fun month(start: Long, end: Long): Flow<List<Purchase>>

    @Transaction
    @Query("SELECT * FROM expense WHERE deletedAt IS NULL AND instr(nameKey, :prefix) = 1")
    fun search(prefix: String): Flow<List<Purchase>>

    @Query("SELECT * FROM tag WHERE deletedAt IS NULL ORDER BY activeName")
    fun tags(): Flow<List<TagRow>>

    @Query("SELECT * FROM expense WHERE id = :id")
    suspend fun expense(id: String): ExpenseRow?

    @Query("SELECT * FROM tag WHERE id = :id")
    suspend fun tag(id: String): TagRow?

    @Query("SELECT * FROM expense_tag WHERE expenseId = :id")
    suspend fun links(id: String): List<Link>

    @Query("""SELECT COUNT(*) FROM expense_tag JOIN expense ON expenseId = expense.id
        JOIN tag ON tagId = tag.id WHERE tagId = :id AND expense.deletedAt IS NULL AND tag.deletedAt IS NULL""")
    suspend fun count(id: String): Int

    @Query("SELECT COALESCE(MAX(insertionOrder), 0) FROM expense")
    suspend fun lastOrder(): Long

    @Insert suspend fun insertExpense(row: ExpenseRow)
    @Update suspend fun updateExpense(row: ExpenseRow)
    @Insert suspend fun insertTag(row: TagRow)
    @Update suspend fun updateTag(row: TagRow)
    @Insert suspend fun link(link: Link)

    @Query("""DELETE FROM expense_tag WHERE expenseId = :id
        AND tagId IN (SELECT id FROM tag WHERE deletedAt IS NULL)""")
    suspend fun clearActiveLinks(id: String)

    @Query("UPDATE expense SET deletedAt = :at, updatedAt = :at WHERE id = :id AND deletedAt IS NULL")
    suspend fun deleteExpense(id: String, at: Long)

    @Query("UPDATE tag SET deletedAt = :at, activeName = NULL WHERE id = :id AND deletedAt IS NULL")
    suspend fun deleteTag(id: String, at: Long)
}

@Database(entities = [ExpenseRow::class, TagRow::class, Link::class], version = 1, exportSchema = true)
abstract class JournalDatabase : RoomDatabase() {
    abstract fun dao(): JournalDao
}
