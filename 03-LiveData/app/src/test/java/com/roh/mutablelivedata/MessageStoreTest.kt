package com.roh.mutablelivedata

import androidx.arch.core.executor.testing.InstantTaskExecutorRule
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

/**
 * InstantTaskExecutorRule: LiveData 내부의 "메인 스레드" 실행기를 테스트 스레드에서 즉시 실행하도록 바꾼다.
 * 이 규칙이 없으면 JVM 단위 테스트에서 Looper 가 없어 setValue 가 실패한다.
 */
class MessageStoreTest {

    @get:Rule
    val instantTaskExecutorRule = InstantTaskExecutorRule()

    @Test
    fun `setValue 는 observer 에게 매번 전달된다`() {
        val store = MessageStore()
        val received = mutableListOf<String>()
        store.message.observeForever { received += it }

        store.set("A")
        store.set("B")

        assertEquals(listOf("A", "B"), received)
    }

    @Test
    fun `map 으로 파생한 LiveData 가 같이 갱신된다`() {
        val store = MessageStore()
        val lengths = mutableListOf<Int>()
        store.length.observeForever { lengths += it }

        store.set("abc")
        store.post("hello") // 이 규칙 아래에선 post 도 즉시 실행된다

        assertEquals(listOf(3, 5), lengths)
    }
}
