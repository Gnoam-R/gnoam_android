package com.gnoam.flowtest.data

import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import java.io.IOException

interface UserApi {
    /** @param fail 데모용. true 면 IOException 을 던진다 */
    suspend fun fetchUsers(query: String, fail: Boolean): List<User>
}

/** 서버 검색을 흉내 낸다. 실제 앱이라면 Retrofit 구현이 이 자리에 온다. */
class FakeUserApi : UserApi {

    private val all = listOf(
        User(1, "김하늘 (haneul)"), User(2, "이바다 (bada)"), User(3, "박구름 (gureum)"), User(4, "최나무 (namu)"),
    )

    override suspend fun fetchUsers(query: String, fail: Boolean): List<User> {
        Log.d(TAG, "요청 시작 query='$query'")
        try {
            delay(1_500)
        } catch (e: CancellationException) {
            Log.d(TAG, "요청 취소 query='$query'")
            throw e // 삼키면 취소가 전달되지 않는다
        }
        if (fail) {
            Log.d(TAG, "요청 실패 query='$query'")
            throw IOException("서버 응답 없음")
        }
        Log.d(TAG, "응답 query='$query'")
        return all.filter { query in it.name }
    }

    private companion object {
        const val TAG = "FlowTestDemo"
    }
}
