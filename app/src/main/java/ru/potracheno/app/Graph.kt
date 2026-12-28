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
import ru.potracheno.tags.application.*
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
        Room.databaseBuilder(context, JournalDatabase::class.java, "journal.db").build()

    @Provides fun clock(): Clock = Clock.systemUTC()
    @Provides fun expenseStore(store: RoomExpenses): ExpenseStore = store
    @Provides fun tagStore(store: RoomTags): TagStore = store
    @Provides fun expenses(store: ExpenseStore, clock: Clock): Expenses =
        ManageExpenses(store, clock, ZoneId::systemDefault)
    @Provides fun tags(store: TagStore, clock: Clock): Tags = ManageTags(store, clock)
}
