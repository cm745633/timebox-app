package app.timebox.data

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Update
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

@Dao
interface CategoryDao {
    @Query("SELECT * FROM category ORDER BY position, id")
    fun observeAll(): Flow<List<CategoryEntity>>

    @Query("SELECT * FROM category ORDER BY position, id")
    suspend fun all(): List<CategoryEntity>

    @Query("SELECT COUNT(*) FROM category")
    suspend fun count(): Int

    @Insert
    suspend fun insertAll(items: List<CategoryEntity>)

    @Insert
    suspend fun insert(item: CategoryEntity): Long

    @Update
    suspend fun updateAll(items: List<CategoryEntity>)

    @Query("DELETE FROM category")
    suspend fun deleteAll()
}

@Dao
interface SessionDao {
    @Insert
    suspend fun insert(s: SessionEntity): Long

    @Update
    suspend fun update(s: SessionEntity)

    @Query("SELECT * FROM session WHERE id = :id")
    suspend fun get(id: Long): SessionEntity?

    /** The session that is timing or waiting for answers, if any. */
    @Query("SELECT * FROM session WHERE status IN ('timing', 'time_up_unanswered') AND isTest = 0 ORDER BY startAt DESC LIMIT 1")
    suspend fun active(): SessionEntity?

    @Query("SELECT * FROM session WHERE status IN ('timing', 'time_up_unanswered') AND isTest = 1 ORDER BY startAt DESC LIMIT 1")
    suspend fun activeTest(): SessionEntity?

    /** Real and test sessions that are timing or waiting for answers. */
    @Query("SELECT * FROM session WHERE status IN ('timing', 'time_up_unanswered') ORDER BY startAt")
    suspend fun unfinished(): List<SessionEntity>

    @Query("SELECT * FROM session WHERE status IN ('timing', 'time_up_unanswered') AND isTest = 0 ORDER BY startAt DESC LIMIT 1")
    fun observeActive(): Flow<SessionEntity?>

    @Query("SELECT * FROM session WHERE status IN ('timing', 'time_up_unanswered') AND isTest = 1 ORDER BY startAt DESC LIMIT 1")
    fun observeActiveTest(): Flow<SessionEntity?>

    /** The most recently started real session. */
    @Query("SELECT * FROM session WHERE isTest = 0 ORDER BY startAt DESC, id DESC LIMIT 1")
    fun observeLatest(): Flow<SessionEntity?>

    @Query("SELECT * FROM session WHERE isTest = 0 ORDER BY startAt DESC, id DESC LIMIT 1")
    suspend fun latest(): SessionEntity?

    /** Real sessions that started at or after [from] (and before [until], if given). */
    @Query("SELECT * FROM session WHERE isTest = 0 AND startAt >= :from AND (:until IS NULL OR startAt < :until) ORDER BY startAt")
    fun observeBetween(from: Long, until: Long?): Flow<List<SessionEntity>>

    @Query("SELECT * FROM session WHERE id = :id")
    fun observe(id: Long): Flow<SessionEntity?>

    /** All real sessions, in start order. */
    @Query("SELECT * FROM session WHERE isTest = 0 ORDER BY startAt, id")
    fun observeAllReal(): Flow<List<SessionEntity>>

    @Query("SELECT * FROM session WHERE isTest = 0 ORDER BY startAt, id")
    suspend fun allReal(): List<SessionEntity>

    @Query("DELETE FROM session WHERE id = :id")
    suspend fun delete(id: Long): Int

    /** Every session, the first-day test included, in creation order. */
    @Query("SELECT * FROM session ORDER BY id")
    suspend fun everything(): List<SessionEntity>

    @Insert
    suspend fun insertAll(items: List<SessionEntity>)

    @Query("DELETE FROM session")
    suspend fun deleteAll()
}

@Dao
interface DayDao {
    @Query("SELECT * FROM day ORDER BY startAt")
    suspend fun all(): List<DayEntity>

    @Query("SELECT * FROM day ORDER BY startAt DESC LIMIT 1")
    fun observeLast(): Flow<DayEntity?>

    @Query("SELECT * FROM day ORDER BY startAt")
    fun observeAll(): Flow<List<DayEntity>>

    @Upsert
    suspend fun upsert(items: List<DayEntity>)

    @Insert
    suspend fun insertAll(items: List<DayEntity>)

    @Query("DELETE FROM day")
    suspend fun deleteAll()
}

@Dao
interface AlarmRecordDao {
    @Insert
    suspend fun insert(r: AlarmRecordEntity): Long

    @Update
    suspend fun update(r: AlarmRecordEntity)

    @Query("SELECT * FROM alarm_record WHERE id = :id")
    suspend fun get(id: Long): AlarmRecordEntity?

    @Query("SELECT * FROM alarm_record WHERE sessionId = :sessionId ORDER BY id DESC LIMIT 1")
    suspend fun latestFor(sessionId: Long): AlarmRecordEntity?

    @Query("SELECT * FROM alarm_record ORDER BY id")
    suspend fun all(): List<AlarmRecordEntity>

    /** How many records say the reminder of [sessionId] went off. */
    @Query("SELECT COUNT(*) FROM alarm_record WHERE sessionId = :sessionId AND kind IN ('fire', 'test_fire')")
    suspend fun firedCount(sessionId: Long): Int

    @Insert
    suspend fun insertAll(items: List<AlarmRecordEntity>)

    @Query("DELETE FROM alarm_record")
    suspend fun deleteAll()
}

@Database(
    entities = [CategoryEntity::class, SessionEntity::class, DayEntity::class, AlarmRecordEntity::class],
    version = AppDatabase.VERSION,
    exportSchema = true,
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun categories(): CategoryDao
    abstract fun sessions(): SessionDao
    abstract fun days(): DayDao
    abstract fun alarmRecords(): AlarmRecordDao

    companion object {
        const val NAME = "timebox.db"

        /** The database version; keep it equal to the version in @Database. */
        const val VERSION = 2

        /** The tables of the app; a backup without any of them is not the app's. */
        val TABLES = listOf("category", "session", "day", "alarm_record")

        /** Version 2 adds the bedtime question 「有做到一件小事？」 to the day table. */
        val MIGRATION_1_2 = object : androidx.room.migration.Migration(1, 2) {
            override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `day` ADD COLUMN `smallThing` TEXT")
            }
        }

        /** Migrations between versions go here; there is no destructive fallback. */
        val MIGRATIONS = arrayOf<androidx.room.migration.Migration>(MIGRATION_1_2)

        /** [name] is a file name in the app's database folder or an absolute path; null keeps it in memory. */
        fun open(context: Context, name: String? = NAME): AppDatabase {
            val builder = if (name == null) {
                Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            } else {
                Room.databaseBuilder(context, AppDatabase::class.java, name)
            }
            return builder.addMigrations(*MIGRATIONS).build()
        }
    }
}
