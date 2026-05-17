package com.snakesan.protocolhydration

import android.content.Context
import androidx.room.*

@Entity(tableName = "daily_hydration")
data class DailyHydration(
    @PrimaryKey val dayId: Int,
    val count: Int = 0,
    val lastUpdated: Long = System.currentTimeMillis()
)

@Dao
interface HydrationDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun setDailyStats(stats: DailyHydration)

    @Query("SELECT * FROM daily_hydration WHERE dayId = :dayId LIMIT 1")
    suspend fun getDailyStats(dayId: Int): DailyHydration?

    @Query("DELETE FROM daily_hydration WHERE dayId = :dayId")
    suspend fun clearDay(dayId: Int)

    @Query("DELETE FROM daily_hydration")
    suspend fun nukeAll()
}

@Database(entities = [DailyHydration::class], version = 1)
abstract class HydrationDatabase : RoomDatabase() {
    abstract fun hydrationDao(): HydrationDao

    companion object {
        @Volatile private var INSTANCE: HydrationDatabase? = null

        fun getDatabase(context: Context): HydrationDatabase {
            return INSTANCE ?: synchronized(this) {
                Room.databaseBuilder(
                    context, 
                    HydrationDatabase::class.java, 
                    "hydration_sys.db"
                ).fallbackToDestructiveMigration().build().also { INSTANCE = it }
            }
        }
    }
}
