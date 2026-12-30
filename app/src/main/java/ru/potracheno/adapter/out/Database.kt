package ru.potracheno.adapter.out

import androidx.room.*
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "expense", indices = [Index("expenseDate", "dayPosition"), Index("deletedAt"), Index("insertionOrder", unique = true)])
data class ExpenseRow(
    @PrimaryKey val id: String,
    val name: String,
    val nameKey: String,
    val kopecks: Long,
    val expenseDate: Long,
    val createdAt: Long,
    val updatedAt: Long,
    val insertionOrder: Long,
    val dayPosition: Int,
    val deletedAt: Long? = null
)

@Entity(tableName = "category", indices = [Index("activeName", unique = true)])
data class CategoryRow(
    @PrimaryKey val id: String,
    val name: String,
    val activeName: String?,
    val color: String,
    val iconKey: String? = null,
    val deletedAt: Long? = null
)

@Entity(
    tableName = "expense_category", primaryKeys = ["expenseId", "categoryId"],
    indices = [Index("categoryId")],
    foreignKeys = [
        ForeignKey(ExpenseRow::class, ["id"], ["expenseId"]),
        ForeignKey(CategoryRow::class, ["id"], ["categoryId"])
    ]
)
data class Link(val expenseId: String, val categoryId: String)

data class Purchase(
    @Embedded val row: ExpenseRow,
    @Relation(
        parentColumn = "id", entityColumn = "id",
        associateBy = Junction(Link::class, parentColumn = "expenseId", entityColumn = "categoryId")
    ) val categories: List<CategoryRow>
)

@Entity(tableName = "sample", indices = [Index("rgb", unique = true)])
data class SampleRow(val rgb: Int, @PrimaryKey(autoGenerate = true) val position: Long = 0)

val migration2To3 = object : androidx.room.migration.Migration(2, 3) {
    override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE category ADD COLUMN iconKey TEXT")
        db.execSQL("CREATE TABLE sample (rgb INTEGER NOT NULL, position INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL)")
        db.execSQL("CREATE UNIQUE INDEX index_sample_rgb ON sample (rgb)")
    }
}

data class DateCount(val expenseDate: Long, val purchases: Int)

@Dao
interface JournalDao {
    @Query("SELECT expenseDate, COUNT(*) AS purchases FROM expense WHERE deletedAt IS NULL GROUP BY expenseDate")
    suspend fun activeCounts(): List<DateCount>

    @Query("SELECT * FROM category WHERE deletedAt IS NULL")
    suspend fun activeCategories(): List<CategoryRow>

    @Transaction
    @Query("""SELECT * FROM expense WHERE deletedAt IS NULL AND expenseDate >= :start
        AND expenseDate < :end ORDER BY expenseDate, dayPosition""")
    suspend fun snapshot(start: Long, end: Long): List<Purchase>

    @Query("""UPDATE expense SET deletedAt = :at, updatedAt = :at
        WHERE deletedAt IS NULL AND expenseDate >= :start AND expenseDate < :end""")
    suspend fun archiveMonth(start: Long, end: Long, at: Long)

    @Query("SELECT rgb FROM sample ORDER BY position")
    fun samples(): Flow<List<Int>>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun addSample(sample: SampleRow)

    @Query("DELETE FROM sample WHERE rgb = :rgb")
    suspend fun removeSample(rgb: Int)

    @Transaction
    @Query("""SELECT e.* FROM expense e WHERE e.deletedAt IS NOT NULL
        AND (instr(e.nameKey, :text) > 0 OR e.kopecks = :exact)
        AND (:min IS NULL OR e.kopecks >= :min) AND (:max IS NULL OR e.kopecks <= :max)
        AND (:start IS NULL OR e.expenseDate >= :start) AND (:end IS NULL OR e.expenseDate <= :end)
        AND (:since IS NULL OR e.deletedAt >= :since) AND (:before IS NULL OR e.deletedAt < :before)
        AND (:allCategories OR EXISTS (
            SELECT 1 FROM expense_category l JOIN category c ON c.id = l.categoryId
            WHERE l.expenseId = e.id AND c.deletedAt IS NULL AND c.id IN (:ids))
            OR (:uncategorized AND NOT EXISTS (
            SELECT 1 FROM expense_category l JOIN category c ON c.id = l.categoryId
            WHERE l.expenseId = e.id AND c.deletedAt IS NULL)))
        ORDER BY e.deletedAt DESC, e.insertionOrder DESC""")
    fun archived(text: String, exact: Long?, min: Long?, max: Long?, start: Long?, end: Long?,
        since: Long?, before: Long?, allCategories: Boolean, ids: List<String>, uncategorized: Boolean
    ): Flow<List<Purchase>>

    @Transaction
    @Query("""SELECT * FROM expense WHERE deletedAt IS NULL AND expenseDate >= :start
        AND expenseDate < :end ORDER BY expenseDate DESC, dayPosition ASC""")
    fun month(start: Long, end: Long): Flow<List<Purchase>>

    @Transaction
    @Query("SELECT * FROM expense WHERE deletedAt IS NULL AND instr(nameKey, :prefix) = 1")
    fun search(prefix: String): Flow<List<Purchase>>

    @Query("SELECT * FROM category WHERE deletedAt IS NULL ORDER BY activeName")
    fun categories(): Flow<List<CategoryRow>>

    @Query("SELECT * FROM expense WHERE id = :id")
    suspend fun expense(id: String): ExpenseRow?

    @Query("SELECT * FROM category WHERE id = :id")
    suspend fun category(id: String): CategoryRow?

    @Query("SELECT * FROM expense_category WHERE expenseId = :id")
    suspend fun links(id: String): List<Link>

    @Query("""SELECT COUNT(*) FROM expense_category JOIN expense ON expenseId = expense.id
        JOIN category ON categoryId = category.id WHERE categoryId = :id AND expense.deletedAt IS NULL AND category.deletedAt IS NULL""")
    suspend fun count(id: String): Int

    @Query("SELECT COALESCE(MAX(insertionOrder), 0) FROM expense")
    suspend fun lastOrder(): Long

    @Query("SELECT * FROM expense WHERE expenseDate = :date ORDER BY dayPosition")
    suspend fun day(date: Long): List<ExpenseRow>

    @Query("UPDATE expense SET dayPosition = :position WHERE id = :id")
    suspend fun place(id: String, position: Int)

    @Query("UPDATE expense SET deletedAt = NULL, updatedAt = :at WHERE id = :id AND deletedAt IS NOT NULL")
    suspend fun restore(id: String, at: Long)

    @Insert suspend fun insertExpense(row: ExpenseRow)
    @Update suspend fun updateExpense(row: ExpenseRow)
    @Insert suspend fun insertCategory(row: CategoryRow)
    @Update suspend fun updateCategory(row: CategoryRow)
    @Insert suspend fun link(link: Link)

    @Query("""DELETE FROM expense_category WHERE expenseId = :id
        AND categoryId IN (SELECT id FROM category WHERE deletedAt IS NULL)""")
    suspend fun clearActiveLinks(id: String)

    @Query("UPDATE expense SET deletedAt = :at, updatedAt = :at WHERE id = :id AND deletedAt IS NULL")
    suspend fun deleteExpense(id: String, at: Long)

    @Query("UPDATE category SET deletedAt = :at, activeName = NULL WHERE id = :id AND deletedAt IS NULL")
    suspend fun deleteCategory(id: String, at: Long)
}

@Database(entities = [ExpenseRow::class, CategoryRow::class, Link::class, SampleRow::class], version = 3, exportSchema = true)
abstract class JournalDatabase : RoomDatabase() {
    abstract fun dao(): JournalDao
}
