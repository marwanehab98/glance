package com.liveglance.app

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.doublePreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.liveglance.app.core.data.ActivityLogEntity
import com.liveglance.app.core.data.AndroidKeystoreCipher
import com.liveglance.app.core.data.AppDatabase
import com.liveglance.app.core.data.NotificationRuleEntity
import com.liveglance.app.core.data.PreferencesStore
import com.liveglance.app.core.data.WatchedAppEntity
import com.liveglance.app.engine.ai.LocalLlmCatalog
import com.liveglance.app.engine.ai.LocalLlmModelManager
import com.liveglance.app.engine.ai.LocalLlmModelSpec
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.io.IOException

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37])
class RoomMigrationAndSecurityTest {

    @Test
    fun migration1To2PreservesWatchedAppsAndAllowsCompositeCategoryKeys() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val dbName = "migration_test_${System.nanoTime()}.db"
        val dbFile = context.getDatabasePath(dbName)
        dbFile.parentFile?.mkdirs()

        // 1. Create authentic v1 SQLite schema matching schemas/.../1.json
        val sqLiteDb = SQLiteDatabase.openOrCreateDatabase(dbFile, null)
        try {
            sqLiteDb.execSQL("CREATE TABLE IF NOT EXISTS `sports_teams` (`id` TEXT NOT NULL, `sport` TEXT NOT NULL, `league` TEXT NOT NULL, `espnTeamId` TEXT NOT NULL, `displayName` TEXT NOT NULL, `abbreviation` TEXT NOT NULL, PRIMARY KEY(`id`))")
            sqLiteDb.execSQL("CREATE TABLE IF NOT EXISTS `finance_tickers` (`symbol` TEXT NOT NULL, `displayName` TEXT NOT NULL, `lastPrice` REAL NOT NULL, `lastChangePercent` REAL NOT NULL, `lastUpdatedMs` INTEGER NOT NULL, PRIMARY KEY(`symbol`))")
            sqLiteDb.execSQL("CREATE TABLE IF NOT EXISTS `watched_apps` (`packageName` TEXT NOT NULL, `appName` TEXT NOT NULL, `category` TEXT NOT NULL, PRIMARY KEY(`packageName`))")
            sqLiteDb.execSQL("CREATE TABLE IF NOT EXISTS `tracked_flights` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `flightNumber` TEXT NOT NULL, `origin` TEXT NOT NULL, `destination` TEXT NOT NULL, `departureEpochMs` INTEGER NOT NULL, `arrivalEpochMs` INTEGER NOT NULL, `gate` TEXT NOT NULL, `terminal` TEXT NOT NULL, `status` TEXT NOT NULL, `source` TEXT NOT NULL)")
            sqLiteDb.execSQL("CREATE TABLE IF NOT EXISTS `activity_logs` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `moduleKey` TEXT NOT NULL, `title` TEXT NOT NULL, `body` TEXT NOT NULL, `chipText` TEXT NOT NULL, `templateType` TEXT NOT NULL, `sourceApp` TEXT NOT NULL, `timestampMs` INTEGER NOT NULL, `active` INTEGER NOT NULL, `notificationId` INTEGER NOT NULL)")
            sqLiteDb.execSQL("CREATE TABLE IF NOT EXISTS `dismissed_alerts` (`dedupKey` TEXT NOT NULL, `dismissedAtMs` INTEGER NOT NULL, `expiresAtMs` INTEGER NOT NULL, PRIMARY KEY(`dedupKey`))")
            sqLiteDb.execSQL("INSERT INTO `watched_apps` (`packageName`, `appName`, `category`) VALUES ('com.amazon.mShop', 'Amazon', 'FOOD')")
            sqLiteDb.version = 1
        } finally {
            sqLiteDb.close()
        }

        // 2. Open with the current Room schema via MIGRATION_1_2 + MIGRATION_2_3
        val roomDb = Room.databaseBuilder(context, AppDatabase::class.java, dbName)
            .addMigrations(AppDatabase.MIGRATION_1_2, AppDatabase.MIGRATION_2_3)
            .allowMainThreadQueries()
            .build()
        try {
            val migrated = roomDb.watchedAppDao().findByPackage("com.amazon.mShop")
            assertEquals(1, migrated.size)
            assertEquals("FOOD", migrated.first().category)

            // 3. Adding same package under PACKAGE must NOT overwrite FOOD
            roomDb.watchedAppDao().upsert(WatchedAppEntity("com.amazon.mShop", "Amazon", "PACKAGE"))
            val both = roomDb.watchedAppDao().findByPackage("com.amazon.mShop")
            assertEquals(2, both.size)
            assertEquals(setOf("FOOD", "PACKAGE"), both.map { it.category }.toSet())

            // 4. Deleting one category preserves the other
            roomDb.watchedAppDao().deleteByPackageAndCategory("com.amazon.mShop", "FOOD")
            val remaining = roomDb.watchedAppDao().findByPackage("com.amazon.mShop")
            assertEquals(1, remaining.size)
            assertEquals("PACKAGE", remaining.first().category)
        } finally {
            roomDb.close()
            dbFile.delete()
        }
    }

    private fun exportedSchema(version: Int): JsonObject {
        val file = File("schemas/com.liveglance.app.core.data.AppDatabase/$version.json")
        return Json.parseToJsonElement(file.readText()).jsonObject["database"]!!.jsonObject
    }

    /** Every `CREATE TABLE` / `CREATE INDEX` statement Room exported for [version], with the table name substituted. */
    private fun exportedDdl(version: Int, tableFilter: (String) -> Boolean = { true }): List<String> =
        exportedSchema(version)["entities"]!!.jsonArray.map { it.jsonObject }
            .filter { tableFilter(it["tableName"]!!.jsonPrimitive.content) }
            .flatMap { entity ->
                val table = entity["tableName"]!!.jsonPrimitive.content
                val indices = entity["indices"]?.jsonArray.orEmpty().map { it.jsonObject["createSql"]!!.jsonPrimitive.content }
                (listOf(entity["createSql"]!!.jsonPrimitive.content) + indices).map { it.replace("\${TABLE_NAME}", table) }
            }

    private fun withoutIfNotExists(sql: String) = sql.replace("IF NOT EXISTS ", "")

    @Test
    fun migration2To3CreatesNotificationRulesTableAndPreservesExistingData() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val dbName = "migration_2_3_${System.nanoTime()}.db"
        val dbFile = context.getDatabasePath(dbName)
        dbFile.parentFile?.mkdirs()

        // 1. Create the authentic v2 schema straight from Room's exported schemas/.../2.json
        val sqLiteDb = SQLiteDatabase.openOrCreateDatabase(dbFile, null)
        try {
            exportedDdl(2).forEach(sqLiteDb::execSQL)
            sqLiteDb.execSQL("INSERT INTO `watched_apps` (`packageName`, `appName`, `category`) VALUES ('com.talabat', 'talabat', 'FOOD')")
            sqLiteDb.execSQL("INSERT INTO `watched_apps` (`packageName`, `appName`, `category`) VALUES ('com.talabat', 'talabat', 'PACKAGE')")
            sqLiteDb.version = 2
        } finally {
            sqLiteDb.close()
        }

        // 2. Open with Room v3 + MIGRATION_2_3 (Room validates the migrated schema against its entities on open)
        val roomDb = Room.databaseBuilder(context, AppDatabase::class.java, dbName)
            .addMigrations(AppDatabase.MIGRATION_1_2, AppDatabase.MIGRATION_2_3)
            .allowMainThreadQueries()
            .build()
        try {
            val watched = roomDb.watchedAppDao().findByPackage("com.talabat")
            assertEquals(setOf("FOOD", "PACKAGE"), watched.map { it.category }.toSet())

            // 3. MIGRATION_2_3 DDL must match Room's generated 3.json table & index DDL verbatim
            val expected = exportedDdl(3) { it == "notification_rules" }.map(::withoutIfNotExists).toSet()
            val actual = mutableSetOf<String>()
            roomDb.openHelper.readableDatabase
                .query("SELECT sql FROM sqlite_master WHERE tbl_name = 'notification_rules' AND sql IS NOT NULL")
                .use { cursor -> while (cursor.moveToNext()) actual += withoutIfNotExists(cursor.getString(0)) }
            assertEquals(3, expected.size)
            assertEquals(expected, actual)

            // 4. CRUD, unique template constraint (REPLACE) and per-app lookups work on the migrated table
            val dao = roomDb.notificationRuleDao()
            val rule = NotificationRuleEntity(
                packageName = "com.talabat",
                appName = "talabat",
                category = "FOOD",
                isLiveUpdate = true,
                stage = "ON_THE_WAY",
                titleTemplate = "talabat",
                bodyTemplate = "Your order arrives in {eta} min",
                createdAtMs = 1_000L
            )
            val firstId = dao.upsert(rule)
            dao.upsert(rule.copy(stage = "ARRIVING", createdAtMs = 2_000L))
            val rows = dao.getAllForApp("com.talabat", "FOOD")
            assertEquals(1, rows.size)
            assertEquals("ARRIVING", rows.single().stage)
            assertNotEquals(firstId, rows.single().id)
            assertNotNull(dao.observeAll().first().singleOrNull { it.bodyTemplate == "Your order arrives in {eta} min" })

            dao.recordHit(rows.single().id, 5_000L)
            dao.setEnabled(rows.single().id, false)
            assertTrue(dao.getEnabledForApp("com.talabat", "FOOD").isEmpty())
            assertEquals(1L, dao.observeAll().first().single().hitCount)
            dao.deleteForApp("com.talabat", "FOOD")
            assertTrue(dao.observeAll().first().isEmpty())
        } finally {
            roomDb.close()
            dbFile.delete()
        }
    }

    @Test
    fun activityLogPruneCapsRowsAt500() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        try {
            repeat(520) { i ->
                db.activityLogDao().insert(
                    ActivityLogEntity(
                        moduleKey = "weather",
                        title = "Log $i",
                        body = "Body $i",
                        chipText = "16°C",
                        templateType = "STANDARD",
                        timestampMs = 1_000L + i,
                        active = false,
                        notificationId = 1100
                    )
                )
            }
            db.activityLogDao().pruneOld()
            val recent = db.activityLogDao().observeRecent().first()
            assertEquals(200, recent.size)
            // Newest row is #519
            assertEquals("Log 519", recent.first().title)
        } finally {
            db.close()
        }
    }

    @Test
    fun preferencesStoreEncryptsApiKeysMigratesLegacyPlaintextAndRecoversFromIoError() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val tmpDir = File(context.cacheDir, "prefs_sec_${System.nanoTime()}").apply { mkdirs() }
        val mainDs = PreferenceDataStoreFactory.create(produceFile = { File(tmpDir, "main.preferences_pb") })
        val secretsDs = PreferenceDataStoreFactory.create(produceFile = { File(tmpDir, "secrets.preferences_pb") })
        val localDs = PreferenceDataStoreFactory.create(produceFile = { File(tmpDir, "local.preferences_pb") })

        // Seed legacy plaintext key in main DataStore
        val legacyKey = stringPreferencesKey("weather_api_key")
        mainDs.edit { it[legacyKey] = "my-secret-weather-key" }

        val store = PreferencesStore(mainDs, secretsDs, localDs, AndroidKeystoreCipher("test_alias"))
        val settings = store.currentSettings()
        assertEquals("my-secret-weather-key", settings.weatherApiKey)

        // Legacy plaintext must be removed from main DataStore
        val mainPrefsAfter = mainDs.data.first()
        assertFalse(mainPrefsAfter.contains(legacyKey))

        // Stored value in secrets DataStore must be AES-GCM ciphertext, not plaintext
        val encValue = secretsDs.data.first()[stringPreferencesKey("enc_weather_api_key")].orEmpty()
        assertTrue(encValue.startsWith(AndroidKeystoreCipher.PREFIX))
        assertNotEquals("my-secret-weather-key", encValue)
        assertFalse(encValue.contains("my-secret-weather-key"))

        // IOException recovery test
        val failingDataStore = object : DataStore<Preferences> {
            override val data: Flow<Preferences> = flow { throw IOException("Corrupt disk") }
            override suspend fun updateData(transform: suspend (t: Preferences) -> Preferences): Preferences =
                throw IOException("Corrupt disk")
        }
        val resilientStore = PreferencesStore(failingDataStore, secretsDs, localDs, AndroidKeystoreCipher("test_alias"))
        val recovered = resilientStore.settingsFlow.first()
        assertTrue(recovered.enabledModules.isEmpty())
    }

    @Test
    fun llmModelManagerUsesNoBackupDirMigratesLegacyResumesRangeAndVerifiesSha256(): Unit = runBlocking {
        // Production presets must be pinned to commit URLs with 64-char hex SHA-256 digests
        val shaRegex = Regex("^[0-9a-f]{64}$")
        LocalLlmCatalog.presets.forEach { preset ->
            assertFalse("Preset ${preset.id} must not use mutable /resolve/main/", preset.downloadUrl.contains("/resolve/main/"))
            val digest = preset.expectedSha256.orEmpty()
            assertTrue("Preset ${preset.id} must pin SHA-256", shaRegex.matches(digest))
        }

        val context = ApplicationProvider.getApplicationContext<Context>()
        val modelsDir = LocalLlmModelManager.modelsDir(context)
        assertTrue(modelsDir.absolutePath.contains(context.noBackupFilesDir.absolutePath))

        // Seed legacy file in filesDir/llm_models, an orphan .part file, and a resumable catalog .part file
        val legacyDir = LocalLlmModelManager.legacyModelsDir(context).apply { mkdirs() }
        val legacyModel = File(legacyDir, "legacy_custom.litertlm").apply { writeBytes(ByteArray(32)) }
        val orphanPart = File(modelsDir, "orphan.litertlm.part").apply { writeBytes(ByteArray(16)) }
        val catalogPart = File(modelsDir, "${LocalLlmCatalog.QWEN3_0_6B.fileName}.part").apply { writeBytes(ByteArray(16)) }

        LocalLlmModelManager.refreshInstalled(context)
        assertTrue(File(modelsDir, "legacy_custom.litertlm").exists())
        assertFalse(legacyModel.exists())
        assertFalse(orphanPart.exists())
        assertTrue("Resumable catalog .part must be preserved across refreshInstalled()", catalogPart.exists())
        File(modelsDir, "legacy_custom.litertlm").delete()
        catalogPart.delete()

        val server = MockWebServer()
        server.start()
        try {
            // 1. SHA-256 mismatch rejection test
            server.enqueue(MockResponse().setBody("hello-model-payload"))
            val badSpec = LocalLlmModelSpec(
                id = "test-model",
                displayName = "Test Model",
                subtitle = "Test",
                license = "Apache 2.0",
                fileName = "test_sha.litertlm",
                downloadUrl = server.url("/test_sha.litertlm").toString(),
                expectedSizeBytes = 19L,
                minValidBytes = 10L,
                expectedSha256 = "0000000000000000000000000000000000000000000000000000000000000000"
            )
            val ok = LocalLlmModelManager.downloadModelSuspending(context, badSpec, OkHttpClient())
            assertFalse(ok)
            assertFalse(File(modelsDir, "test_sha.litertlm").exists())
            assertFalse(File(modelsDir, "test_sha.litertlm.part").exists())
            server.takeRequest()

            // 2. HTTP Range resume + valid SHA-256 completion test
            val fullPayload = "hello-world-model"
            val expectedSha = java.security.MessageDigest.getInstance("SHA-256")
                .digest(fullPayload.toByteArray(Charsets.UTF_8))
                .joinToString("") { "%02x".format(java.util.Locale.ROOT, it) }
            val resumePart = File(modelsDir, "test_resume.litertlm.part").apply {
                writeText("hello-")
            }
            server.enqueue(MockResponse().setResponseCode(206).setBody("world-model"))
            val resumeSpec = LocalLlmModelSpec(
                id = "test-resume",
                displayName = "Resume Model",
                subtitle = "Test",
                license = "Apache 2.0",
                fileName = "test_resume.litertlm",
                downloadUrl = server.url("/test_resume.litertlm").toString(),
                expectedSizeBytes = fullPayload.length.toLong(),
                minValidBytes = 10L,
                expectedSha256 = expectedSha
            )
            val resumedOk = LocalLlmModelManager.downloadModelSuspending(context, resumeSpec, OkHttpClient())
            assertTrue(resumedOk)
            val rangeReq = server.takeRequest()
            assertEquals("bytes=6-", rangeReq.getHeader("Range"))
            val finalFile = File(modelsDir, "test_resume.litertlm")
            assertTrue(finalFile.exists())
            assertFalse(resumePart.exists())
            assertEquals(fullPayload, finalFile.readText())
            finalFile.delete()
        } finally {
            server.shutdown()
            LocalLlmModelManager.clearDownloadError()
        }
    }

    @Test
    fun preferencesStoreMovesLastLocationOutOfCloudBackedPrefsIntoLocalStore() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val tmpDir = File(context.cacheDir, "prefs_loc_${System.nanoTime()}").apply { mkdirs() }
        val mainDs = PreferenceDataStoreFactory.create(produceFile = { File(tmpDir, "main.preferences_pb") })
        val secretsDs = PreferenceDataStoreFactory.create(produceFile = { File(tmpDir, "secrets.preferences_pb") })
        val localDs = PreferenceDataStoreFactory.create(produceFile = { File(tmpDir, "local.preferences_pb") })

        // Seed legacy coordinates in the cloud-backed main DataStore
        val latKey = doublePreferencesKey("last_lat")
        val lonKey = doublePreferencesKey("last_lon")
        mainDs.edit {
            it[latKey] = 30.04
            it[lonKey] = 31.23
        }

        val store = PreferencesStore(mainDs, secretsDs, localDs, AndroidKeystoreCipher("test_alias"))
        val settings = store.currentSettings()
        assertEquals(30.04, settings.lastLat!!, 0.0001)
        assertEquals(31.23, settings.lastLon!!, 0.0001)

        // Coordinates must be removed from the backed-up store and live only in liveglance_local
        val mainAfter = mainDs.data.first()
        assertFalse(mainAfter.contains(latKey))
        assertFalse(mainAfter.contains(lonKey))
        val localAfter = localDs.data.first()
        assertEquals(30.04, localAfter[latKey]!!, 0.0001)
        assertEquals(31.23, localAfter[lonKey]!!, 0.0001)

        // New fixes are written exclusively to the local store
        store.saveLastLocation(51.5, -0.12)
        assertFalse(mainDs.data.first().contains(latKey))
        assertEquals(51.5, localDs.data.first()[latKey]!!, 0.0001)
        assertEquals(51.5, store.fastCurrentSettings().lastLat!!, 0.0001)
    }
}
