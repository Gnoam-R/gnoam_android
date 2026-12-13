package com.gnoam.kotlin_flow.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.gnoam.kotlin_flow.data.local.entity.User

@Dao
interface UserDao {
    // suspend DAO 는 Room 이 자체 쿼리 스레드에서 실행하므로 메인에서 불러도 안전하다.
    @Query("SELECT * FROM user")
    suspend fun getAll(): List<User>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(users: List<User>)

    @Query("DELETE FROM user")
    suspend fun deleteAll()
}
