package ru.potracheno.app

import android.app.Application
import android.content.Context
import androidx.room.Room
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.HiltAndroidApp
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import ru.potracheno.adapter.out.*
import ru.potracheno.expenses.application.*
import ru.potracheno.categories.application.*
import java.time.Clock
import java.time.ZoneId
import javax.inject.Singleton

@HiltAndroidApp
class Potracheno : Application()

@Module
@InstallIn(SingletonComponent::class)
object Graph {
    @Provides @Singleton
    fun database(@ApplicationContext context: Context): JournalDatabase =
        Room.databaseBuilder(context, JournalDatabase::class.java, "journal.db").addMigrations(migration2To3).build()

    @Provides fun transfer(store: RoomTransfer, @ApplicationContext context: Context, clock: Clock): Transfer =
        TransferExpenses(store, AndroidDocuments(context.contentResolver), clock)

    @Provides fun clock(): Clock = Clock.systemUTC()
    @Provides fun expenseStore(store: RoomExpenses): ExpenseStore = store
    @Provides fun categoryStore(store: RoomCategories): CategoryStore = store
    @Provides fun analytics(store: ExpenseStore, categories: CategoryStore): Analytics =
        ObserveSpending(store, categories)
    @Provides fun expenses(store: ExpenseStore, clock: Clock): Expenses =
        ManageExpenses(store, clock, ZoneId::systemDefault)
    @Provides fun categories(store: CategoryStore, clock: Clock): Categories = ManageCategories(store, clock)
}
