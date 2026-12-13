package com.gnoam.kotlin_flow.data.local

import androidx.room.Database
import androidx.room.RoomDatabase
import com.gnoam.kotlin_flow.data.local.entity.User

@Database(entities = [User::class], version = 1, exportSchema = false)
abstract class AppDatabase : RoomDatabase() {
    abstract fun userDao(): UserDao
}
