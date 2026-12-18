package de.herzchronik.data

import androidx.room.Dao
import androidx.room.Database
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.RoomDatabase
import androidx.room.Update
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import kotlinx.coroutines.flow.Flow

@Dao
interface MeasurementDao {
    @Query("SELECT * FROM measurements ORDER BY measuredAt DESC")
    fun observeAll(): Flow<List<Measurement>>

    @Query("SELECT * FROM measurements ORDER BY measuredAt ASC")
    suspend fun getAll(): List<Measurement>

    @Query("SELECT * FROM measurements WHERE syncedToHc = 0")
    suspend fun getUnsynced(): List<Measurement>

    @Query("SELECT COUNT(*) FROM measurements WHERE fingerprint = :fingerprint")
    suspend fun countByFingerprint(fingerprint: String): Int

    /** Gibt -1 zurück, wenn der Fingerprint schon existiert (Duplikat). */
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insert(m: Measurement): Long

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertAll(list: List<Measurement>): List<Long>

    @Update
    suspend fun update(m: Measurement)

    @Delete
    suspend fun delete(m: Measurement)

    @Query("UPDATE measurements SET syncedToHc = 1 WHERE id IN (:ids)")
    suspend fun markSynced(ids: List<Long>)
}

@Database(entities = [Measurement::class], version = 4, exportSchema = false)
abstract class AppDatabase : RoomDatabase() {
    abstract fun measurementDao(): MeasurementDao

    companion object {
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE measurements ADD COLUMN weightKg REAL")
            }
        }

        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE measurements ADD COLUMN medication TEXT")
                db.execSQL("ALTER TABLE measurements ADD COLUMN medicationTaken INTEGER NOT NULL DEFAULT 0")
            }
        }

        val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE measurements ADD COLUMN note TEXT")
            }
        }
    }
}
