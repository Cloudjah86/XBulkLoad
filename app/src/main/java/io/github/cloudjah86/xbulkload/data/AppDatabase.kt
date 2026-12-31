package io.github.cloudjah86.xbulkload.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [
        AccountEntity::class,
        MediaEntity::class,
        SeenTweetEntity::class,
        BatchEntity::class,
        BatchAccountEntity::class,
        RunEntity::class
    ],
    version = 1,
    exportSchema = false
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun accountDao(): AccountDao
    abstract fun mediaDao(): MediaDao
    abstract fun batchDao(): BatchDao
    abstract fun runDao(): RunDao

    companion object {
        fun create(context: Context): AppDatabase =
            Room.databaseBuilder(context.applicationContext, AppDatabase::class.java, "xbulkload.db")
                .build()
    }
}
