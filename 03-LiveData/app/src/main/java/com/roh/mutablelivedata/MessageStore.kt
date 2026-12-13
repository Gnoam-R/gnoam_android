package com.roh.mutablelivedata

import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.map

/**
 * LiveData 를 가진 상태 보관 클래스.
 * 쓰기 가능한 MutableLiveData 는 private 으로 숨기고, 밖에는 읽기 전용 LiveData 만 노출한다(backing property).
 * 실제 앱에서는 이 역할을 ViewModel 이 맡는다 → 04-ViewModel-Factory.
 */
class MessageStore {

    private val _message = MutableLiveData<String>()
    val message: LiveData<String> = _message

    /** 다른 LiveData 에서 파생된 값. message 가 바뀔 때마다 다시 계산된다. */
    val length: LiveData<Int> = _message.map { it.length }

    /** 메인 스레드 전용. 즉시(동기) 값을 바꾸고 활성 observer 에게 바로 전달한다. */
    fun set(text: String) {
        _message.value = text
    }

    /** 어느 스레드에서나 호출 가능. 메인 스레드로 "예약"만 하므로, 실행 전에 여러 번 부르면 마지막 값만 전달된다. */
    fun post(text: String) {
        _message.postValue(text)
    }
}
