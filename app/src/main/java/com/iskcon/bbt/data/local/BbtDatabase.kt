package com.iskcon.bbt.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [
        BookEntity::class,
        StallEntity::class,
        StockEntity::class,
        SaleEntity::class,
        SaleLineEntity::class,
        TransferEntity::class,
        MovementEntity::class
    ],
    version = 1,
    exportSchema = true
)
abstract class BbtDatabase : RoomDatabase() {
    abstract fun bbtDao(): BbtDao

    companion object {
        @Volatile
        private var instance: BbtDatabase? = null

        fun get(context: Context): BbtDatabase =
            instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    BbtDatabase::class.java,
                    "bbt-local.db"
                ).build().also { instance = it }
            }
    }
}
