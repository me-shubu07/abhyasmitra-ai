package com.abhyasmitra.ai.data.local

import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import android.content.Context
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "documents")
data class DocumentEntity(
    @PrimaryKey val jobId: String,
    val fileName: String,
    val fileType: String,
    val sizeBytes: Long,
    val languageRequested: String,
    val languageActual: String,
    val status: String,
    val createdAtMillis: Long,
    val completedAtMillis: Long?,
    val errorMessage: String?,
    val resultJson: String?,
)

@Dao
interface DocumentDao {

    @Query("SELECT * FROM documents ORDER BY createdAtMillis DESC")
    fun observeAll(): Flow<List<DocumentEntity>>

    @Query("SELECT * FROM documents WHERE status = 'COMPLETED' ORDER BY createdAtMillis DESC")
    fun observeCompleted(): Flow<List<DocumentEntity>>

    @Query("SELECT * FROM documents WHERE status = 'COMPLETED' AND fileName LIKE '%' || :query || '%' ORDER BY createdAtMillis DESC")
    fun searchCompleted(query: String): Flow<List<DocumentEntity>>

    @Query("SELECT * FROM documents WHERE status = 'COMPLETED' ORDER BY createdAtMillis DESC LIMIT :limit")
    fun observeRecentCompleted(limit: Int): Flow<List<DocumentEntity>>

    @Query("SELECT * FROM documents WHERE jobId = :jobId LIMIT 1")
    suspend fun getById(jobId: String): DocumentEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(document: DocumentEntity)

    @Query("UPDATE documents SET status = :status, errorMessage = :error WHERE jobId = :jobId")
    suspend fun updateStatus(jobId: String, status: String, error: String?)

    @Query("DELETE FROM documents WHERE jobId = :jobId")
    suspend fun deleteById(jobId: String)

    @Query("DELETE FROM documents")
    suspend fun clearAll()

    @Query("SELECT COUNT(*) FROM documents WHERE status = 'COMPLETED'")
    fun observeCompletedCount(): Flow<Int>
}

@Database(entities = [DocumentEntity::class], version = 1, exportSchema = false)
abstract class AppDatabase : RoomDatabase() {
    abstract fun documentDao(): DocumentDao

    companion object {
        @Volatile private var instance: AppDatabase? = null

        fun get(context: Context): AppDatabase = instance ?: synchronized(this) {
            instance ?: Room.databaseBuilder(
                context.applicationContext,
                AppDatabase::class.java,
                "abhyasmitra.db",
            ).build().also { instance = it }
        }
    }
}
