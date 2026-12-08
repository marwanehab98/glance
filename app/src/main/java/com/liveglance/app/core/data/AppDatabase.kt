package com.liveglance.app.core.data

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Transaction
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import kotlinx.coroutines.flow.Flow

@Dao
interface SportsTeamDao {
    @Query("SELECT * FROM sports_teams ORDER BY displayName ASC")
    fun observeAll(): Flow<List<SportsTeamEntity>>

    @Query("SELECT * FROM sports_teams ORDER BY displayName ASC")
    suspend fun getAll(): List<SportsTeamEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(team: SportsTeamEntity)

    @Query("DELETE FROM sports_teams WHERE id = :id")
    suspend fun deleteById(id: String)

    @Transaction
    suspend fun replaceTeams(deleteIds: List<String>, replacement: SportsTeamEntity) {
        deleteIds.forEach { deleteById(it) }
        upsert(replacement)
    }
}

@Dao
interface FinanceTickerDao {
    @Query("SELECT * FROM finance_tickers ORDER BY symbol ASC")
    fun observeAll(): Flow<List<FinanceTickerEntity>>

    @Query("SELECT * FROM finance_tickers ORDER BY symbol ASC")
    suspend fun getAll(): List<FinanceTickerEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(ticker: FinanceTickerEntity)

    @Query("DELETE FROM finance_tickers WHERE symbol = :symbol")
    suspend fun deleteBySymbol(symbol: String)
}

@Dao
interface WatchedAppDao {
    @Query("SELECT * FROM watched_apps ORDER BY appName ASC")
    fun observeAll(): Flow<List<WatchedAppEntity>>

    @Query("SELECT * FROM watched_apps WHERE category = :category ORDER BY appName ASC")
    fun observeByCategory(category: String): Flow<List<WatchedAppEntity>>

    @Query("SELECT * FROM watched_apps WHERE category = :category")
    suspend fun getByCategory(category: String): List<WatchedAppEntity>

    @Query("SELECT * FROM watched_apps WHERE packageName = :pkg")
    suspend fun findByPackage(pkg: String): List<WatchedAppEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(app: WatchedAppEntity)

    @Query("DELETE FROM watched_apps WHERE packageName = :pkg AND category = :category")
    suspend fun deleteByPackageAndCategory(pkg: String, category: String)

    @Query("DELETE FROM watched_apps WHERE packageName = :pkg")
    suspend fun deleteByPackage(pkg: String)
}

@Dao
interface TrackedFlightDao {
    @Query("SELECT * FROM tracked_flights ORDER BY departureEpochMs ASC")
    fun observeAll(): Flow<List<TrackedFlightEntity>>

    @Query("SELECT * FROM tracked_flights WHERE arrivalEpochMs >= :nowMs ORDER BY departureEpochMs ASC")
    suspend fun getUpcomingOrActive(nowMs: Long): List<TrackedFlightEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(flight: TrackedFlightEntity): Long

    @Query("DELETE FROM tracked_flights WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("DELETE FROM tracked_flights WHERE source = 'CALENDAR' AND arrivalEpochMs < :beforeMs")
    suspend fun pruneExpiredCalendarFlights(beforeMs: Long)
}

@Dao
interface ActivityLogDao {
    @Query("SELECT * FROM activity_logs ORDER BY timestampMs DESC LIMIT 200")
    fun observeRecent(): Flow<List<ActivityLogEntity>>

    @Query("SELECT * FROM activity_logs WHERE active = 1 ORDER BY timestampMs DESC")
    fun observeActive(): Flow<List<ActivityLogEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(entry: ActivityLogEntity): Long

    @Query("UPDATE activity_logs SET active = 0 WHERE notificationId = :notificationId")
    suspend fun markInactiveByNotificationId(notificationId: Int)

    @Query("UPDATE activity_logs SET active = 0 WHERE moduleKey = :moduleKey")
    suspend fun markInactiveByModule(moduleKey: String)

    @Query("DELETE FROM activity_logs")
    suspend fun clearAll()

    @Query(
        "DELETE FROM activity_logs WHERE id NOT IN " +
            "(SELECT id FROM activity_logs ORDER BY timestampMs DESC LIMIT 500)"
    )
    suspend fun pruneOld()
}

@Dao
interface DismissedAlertDao {
    @Query("SELECT * FROM dismissed_alerts WHERE dedupKey = :key LIMIT 1")
    suspend fun find(key: String): DismissedAlertEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(alert: DismissedAlertEntity)

    @Query("DELETE FROM dismissed_alerts WHERE expiresAtMs < :nowMs")
    suspend fun pruneExpired(nowMs: Long)
}

@Dao
interface NotificationRuleDao {
    @Query("SELECT * FROM notification_rules ORDER BY hitCount DESC, lastMatchedAtMs DESC, createdAtMs DESC")
    fun observeAll(): Flow<List<NotificationRuleEntity>>

    @Query("SELECT * FROM notification_rules WHERE packageName = :packageName AND category = :category AND enabled = 1")
    suspend fun getEnabledForApp(packageName: String, category: String): List<NotificationRuleEntity>

    @Query("SELECT * FROM notification_rules WHERE packageName = :packageName AND category = :category")
    suspend fun getAllForApp(packageName: String, category: String): List<NotificationRuleEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(rule: NotificationRuleEntity): Long

    @Query("UPDATE notification_rules SET hitCount = hitCount + 1, lastMatchedAtMs = :nowMs WHERE id = :id")
    suspend fun recordHit(id: Long, nowMs: Long)

    @Query("UPDATE notification_rules SET enabled = :enabled WHERE id = :id")
    suspend fun setEnabled(id: Long, enabled: Boolean)

    @Query("DELETE FROM notification_rules WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("DELETE FROM notification_rules WHERE packageName = :packageName AND category = :category")
    suspend fun deleteForApp(packageName: String, category: String)

    @Query("DELETE FROM notification_rules")
    suspend fun clearAll()

    /** Keeps only the [maxPerApp] most recently created-or-matched rules for one app & category. */
    @Query(
        "DELETE FROM notification_rules WHERE packageName = :packageName AND category = :category AND id NOT IN " +
            "(SELECT id FROM notification_rules WHERE packageName = :packageName AND category = :category " +
            "ORDER BY MAX(lastMatchedAtMs, createdAtMs) DESC, id DESC LIMIT :maxPerApp)"
    )
    suspend fun pruneForApp(packageName: String, category: String, maxPerApp: Int)

    /** Keeps only the [maxTotal] most recently created-or-matched rules across every app. */
    @Query(
        "DELETE FROM notification_rules WHERE id NOT IN " +
            "(SELECT id FROM notification_rules ORDER BY MAX(lastMatchedAtMs, createdAtMs) DESC, id DESC LIMIT :maxTotal)"
    )
    suspend fun pruneGlobal(maxTotal: Int)
}

@Database(
    entities = [
        SportsTeamEntity::class,
        FinanceTickerEntity::class,
        WatchedAppEntity::class,
        TrackedFlightEntity::class,
        ActivityLogEntity::class,
        DismissedAlertEntity::class,
        NotificationRuleEntity::class
    ],
    version = 3,
    exportSchema = true
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun sportsTeamDao(): SportsTeamDao
    abstract fun financeTickerDao(): FinanceTickerDao
    abstract fun watchedAppDao(): WatchedAppDao
    abstract fun trackedFlightDao(): TrackedFlightDao
    abstract fun activityLogDao(): ActivityLogDao
    abstract fun dismissedAlertDao(): DismissedAlertDao
    abstract fun notificationRuleDao(): NotificationRuleDao

    companion object {
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `watched_apps_new` (
                        `packageName` TEXT NOT NULL,
                        `appName` TEXT NOT NULL,
                        `category` TEXT NOT NULL,
                        PRIMARY KEY(`packageName`, `category`)
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    INSERT OR REPLACE INTO `watched_apps_new` (`packageName`, `appName`, `category`)
                    SELECT `packageName`, `appName`, `category` FROM `watched_apps`
                    """.trimIndent()
                )
                db.execSQL("DROP TABLE `watched_apps`")
                db.execSQL("ALTER TABLE `watched_apps_new` RENAME TO `watched_apps`")
            }
        }

        /** Adds the learned notification rule cache (`notification_rules`) and its two indices. */
        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `notification_rules` (" +
                        "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `packageName` TEXT NOT NULL, " +
                        "`appName` TEXT NOT NULL, `category` TEXT NOT NULL, `isLiveUpdate` INTEGER NOT NULL, " +
                        "`stage` TEXT NOT NULL, `titleTemplate` TEXT NOT NULL, `bodyTemplate` TEXT NOT NULL, " +
                        "`channelId` TEXT NOT NULL, `hasBigPicture` INTEGER NOT NULL, `source` TEXT NOT NULL, " +
                        "`modelId` TEXT NOT NULL, `sampleTitle` TEXT NOT NULL, `sampleBody` TEXT NOT NULL, " +
                        "`enabled` INTEGER NOT NULL, `hitCount` INTEGER NOT NULL, `createdAtMs` INTEGER NOT NULL, " +
                        "`lastMatchedAtMs` INTEGER NOT NULL)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_notification_rules_packageName_category_enabled` " +
                        "ON `notification_rules` (`packageName`, `category`, `enabled`)"
                )
                db.execSQL(
                    "CREATE UNIQUE INDEX IF NOT EXISTS " +
                        "`index_notification_rules_packageName_category_titleTemplate_bodyTemplate_channelId_hasBigPicture` " +
                        "ON `notification_rules` (`packageName`, `category`, `titleTemplate`, `bodyTemplate`, `channelId`, `hasBigPicture`)"
                )
            }
        }

        @Volatile
        private var INSTANCE: AppDatabase? = null

        fun getInstance(context: Context): AppDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    AppDatabase::class.java,
                    "liveglance.db"
                )
                    .addMigrations(MIGRATION_1_2, MIGRATION_2_3)
                    .build()
                    .also { INSTANCE = it }
            }
        }
    }
}
