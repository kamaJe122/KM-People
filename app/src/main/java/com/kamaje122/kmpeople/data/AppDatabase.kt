package com.kamaje122.kmpeople.data

import android.content.Context
import androidx.room.AutoMigration
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(entities = [Person::class, ChatRoom::class, Message::class], version = 2, exportSchema = true, autoMigrations = [AutoMigration(1, 2)])
abstract class AppDatabase : RoomDatabase() {
    abstract fun dao(): KmDao

    companion object {
        fun open(c: Context): AppDatabase = Room.databaseBuilder(c, AppDatabase::class.java, "km_people.db").build()
    }
}
