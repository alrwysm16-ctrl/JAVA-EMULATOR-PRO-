package com.example.data

import androidx.room.Dao
import androidx.room.Database
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.RoomDatabase
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface GameDao {
    @Query("SELECT * FROM games ORDER BY addedAt DESC")
    fun observeAllGames(): Flow<List<GameEntity>>

    @Query("SELECT * FROM games WHERE id = :id")
    suspend fun getById(id: String): GameEntity?

    @Query("SELECT * FROM games")
    suspend fun getAllOnce(): List<GameEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(game: GameEntity)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertAllIgnore(games: List<GameEntity>)

    @Update
    suspend fun update(game: GameEntity)

    @Query("DELETE FROM games WHERE id = :id")
    suspend fun deleteById(id: String)

    @Query("UPDATE games SET isFavorite = :fav WHERE id = :id")
    suspend fun setFavorite(id: String, fav: Boolean)

    @Query("UPDATE games SET lastPlayedAt = :timestamp, playCount = playCount + 1 WHERE id = :id")
    suspend fun markPlayed(id: String, timestamp: Long)
}

@Dao
interface ExternalSiteDao {
    @Query("SELECT * FROM external_sites WHERE section = :section ORDER BY isBuiltIn DESC, name ASC")
    fun observeBySection(section: String): Flow<List<ExternalSiteEntity>>

    @Query("SELECT * FROM external_sites ORDER BY section ASC, name ASC")
    fun observeAll(): Flow<List<ExternalSiteEntity>>

    @Query("SELECT * FROM external_sites")
    suspend fun getAllOnce(): List<ExternalSiteEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(site: ExternalSiteEntity)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertAllIgnore(sites: List<ExternalSiteEntity>)

    @Query("DELETE FROM external_sites WHERE id = :id")
    suspend fun deleteById(id: String)
}

@Dao
interface OnlineCatalogDao {
    @Query("SELECT * FROM online_catalog_items ORDER BY title ASC")
    fun observeAll(): Flow<List<OnlineCatalogItem>>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertAllIgnore(items: List<OnlineCatalogItem>)

    @Query("UPDATE online_catalog_items SET isFavorite = :fav WHERE id = :id")
    suspend fun setFavorite(id: String, fav: Boolean)
}

@Dao
interface GameProfileDao {
    @Query("SELECT * FROM game_profiles ORDER BY updatedAt DESC")
    fun observeAll(): Flow<List<GameProfileEntity>>

    @Query("SELECT * FROM game_profiles WHERE gameId = :gameId")
    suspend fun getByGameId(gameId: String): GameProfileEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(profile: GameProfileEntity)

    @Query("DELETE FROM game_profiles WHERE gameId = :gameId")
    suspend fun deleteByGameId(gameId: String)
}

@Database(
    entities = [
        GameEntity::class,
        ExternalSiteEntity::class,
        OnlineCatalogItem::class,
        GameProfileEntity::class
    ],
    version = 2,
    exportSchema = false
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun gameDao(): GameDao
    abstract fun externalSiteDao(): ExternalSiteDao
    abstract fun onlineCatalogDao(): OnlineCatalogDao
    abstract fun gameProfileDao(): GameProfileDao

    companion object {
        val MIGRATION_1_2 = object : androidx.room.migration.Migration(1, 2) {
            override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `game_profiles` (
                        `gameId` TEXT NOT NULL,
                        `compatibilityProfileKey` TEXT NOT NULL DEFAULT 'auto',
                        `width` INTEGER NOT NULL DEFAULT 240,
                        `height` INTEGER NOT NULL DEFAULT 320,
                        `scalingMode` TEXT NOT NULL DEFAULT 'keep_aspect',
                        `fpsLimit` INTEGER NOT NULL DEFAULT 60,
                        `speedMultiplier` REAL NOT NULL DEFAULT 1.0,
                        `graphicsQualityKey` TEXT NOT NULL DEFAULT 'high',
                        `enable3d` INTEGER NOT NULL DEFAULT 1,
                        `enableMascot3d` INTEGER NOT NULL DEFAULT 1,
                        `soundEnabled` INTEGER NOT NULL DEFAULT 1,
                        `virtualMemoryMb` INTEGER NOT NULL DEFAULT 64,
                        `allowNetworking` INTEGER NOT NULL DEFAULT 0,
                        `useKeypadMode` INTEGER,
                        `updatedAt` INTEGER NOT NULL DEFAULT 0,
                        PRIMARY KEY(`gameId`)
                    )
                    """.trimIndent()
                )
            }
        }
    }
}

