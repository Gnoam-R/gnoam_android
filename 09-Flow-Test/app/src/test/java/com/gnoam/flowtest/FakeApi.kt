package com.gnoam.flowtest

import com.gnoam.flowtest.data.User
import com.gnoam.flowtest.data.UserApi
import kotlinx.coroutines.delay
import java.io.IOException

/** 요청을 기록하는 테스트용 API. 1초 걸린다(가상 시간). */
class FakeApi : UserApi {
    val started = mutableListOf<String>()
    val finished = mutableListOf<String>()

    /** 앞으로 몇 번을 실패시킬지. fail 인자와 상관없이 적용된다. */
    var failures = 0

    override suspend fun fetchUsers(query: String, fail: Boolean): List<User> {
        started += query
        delay(1_000)
        finished += query
        if (fail || failures-- > 0) throw IOException("boom")
        return listOf(A, B).filter { query in it.name }
    }

    companion object {
        val A = User(1, "a")
        val B = User(2, "b")
    }
}
