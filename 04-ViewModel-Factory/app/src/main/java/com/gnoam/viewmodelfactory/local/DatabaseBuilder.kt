package com.gnoam.viewmodelfactory.local

import android.content.Context
import androidx.room.Room

object DatabaseBuilder {

    // @Volatile: 다른 스레드가 만든 인스턴스를 바로 볼 수 있게 한다
    @Volatile
    private var INSTANCE: AppDatabase? = null

    fun getInstance(context: Context): AppDatabase =
        INSTANCE ?: synchronized(this) {
            // 락을 얻은 뒤 한 번 더 확인해야 두 스레드가 동시에 만들지 않는다 (double-checked locking)
            INSTANCE ?: buildRoomDB(context).also { INSTANCE = it }
        }

    private fun buildRoomDB(context: Context) =
        Room.databaseBuilder(
            context.applicationContext,
            AppDatabase::class.java,
            "mindorks-example-coroutines"
        ).build()

}
