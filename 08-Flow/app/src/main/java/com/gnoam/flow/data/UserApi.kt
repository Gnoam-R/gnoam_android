package com.gnoam.flow.data

import android.util.Log
import kotlinx.coroutines.delay
import java.io.IOException

interface UserApi {
    /** @param fail 데모용. true 면 IOException 을 던진다 */
    suspend fun fetchUsers(fail: Boolean): List<User>
}

/** 네트워크 요청을 흉내 낸다. 실제 앱이라면 Retrofit 구현이 이 자리에 온다. */
class FakeUserApi : UserApi {
    override suspend fun fetchUsers(fail: Boolean): List<User> {
        Log.d("FlowDemo", "fetchUsers 요청 시작")
        delay(1_500)
        if (fail) throw IOException("서버 응답 없음")
        Log.d("FlowDemo", "fetchUsers 응답")
        return listOf(User(1, "김하늘"), User(2, "이바다"), User(3, "박구름"), User(4, "최나무"))
    }
}
