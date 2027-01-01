package com.gnoam.flowtest

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.gnoam.flowtest.data.FakeUserApi
import com.gnoam.flowtest.data.User
import com.gnoam.flowtest.data.UserRepository
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.io.IOException

/**
 * 입력(검색어, 새로고침)도 Flow 로 두고, 화면 상태를 "입력에서 계산되는 값"으로 선언한다.
 * 상태를 직접 바꾸는 코드(_uiState.value = ...)와 요청을 취소하는 코드(loadJob?.cancel())가 없다.
 */
@OptIn(ExperimentalCoroutinesApi::class, FlowPreview::class)
class UserViewModel(private val repository: UserRepository) : ViewModel() {

    /**
     * 새로고침 한 번. data class 로 만들면 안 된다. StateFlow 는 같은 값을 무시하므로
     * 초기값과 같은 Request(fail = false) 를 넣는 첫 새로고침부터 무시된다.
     */
    private class Request(private var fail: Boolean) {
        /** StateFlow 는 마지막 값을 계속 들고 있다. 한 번 쓰고 지우지 않으면 이후 검색도 모두 실패한다. */
        fun takeFail() = fail.also { fail = false }
    }

    private val query = MutableStateFlow("")
    private val request = MutableStateFlow(Request(fail = false))

    val uiState: StateFlow<UserUiState> =
        combine(
            // 입력이 300ms 멈추면 검색한다. 검색어를 비웠을 때는(처음 포함) 기다리지 않는다
            query.debounce { if (it.isEmpty()) 0L else 300L }.distinctUntilChanged(),
            request,
        ) { query, request -> loadUsers(query, request.takeFail()) }
            .flatMapLatest { it } // 새 입력이 오면 진행 중이던 요청을 취소하고 갈아탄다
            .stateIn(
                scope = viewModelScope,
                // 화면이 사라지고 5초가 지나면 수집을 멈춘다. 재생성은 보통 그보다 빨라 요청이 이어진다
                started = SharingStarted.WhileSubscribed(5_000),
                initialValue = UserUiState.Loading,
            )

    /**
     * 한 번만 보여 줄 메시지. replay = 0 이라 나중에 온 수집자에게 다시 주지 않는다(재생성 뒤 또 뜨지 않음).
     * 대신 수집자가 없을 때 보낸 메시지는 사라진다. 잃으면 안 되는 정보는 uiState 에 담아야 한다.
     */
    private val _messages = MutableSharedFlow<String>()
    val messages: SharedFlow<String> = _messages.asSharedFlow()

    /** catch 는 요청 하나 안에 둔다. 바깥(flatMapLatest 뒤)에 두면 한 번 실패한 뒤 전체 흐름이 끝나 새로고침이 먹지 않는다. */
    private fun loadUsers(query: String, fail: Boolean): Flow<UserUiState> =
        repository.users(query, fail)
            .map<_, UserUiState> { UserUiState.Success(it) }
            .onStart { emit(UserUiState.Loading) }
            .catch { e ->
                if (e !is IOException) throw e // 예상한 실패만 화면에 보인다. 버그는 숨기지 않는다
                emit(UserUiState.Error("불러오지 못했습니다: ${e.message}"))
            }

    fun setQuery(text: String) {
        query.value = text.trim()
    }

    fun refresh(fail: Boolean = false) {
        request.value = Request(fail)
    }

    fun toggleFavorite(user: User) {
        repository.toggleFavorite(user.id)
        viewModelScope.launch {
            _messages.emit("${user.name} 즐겨찾기 " + if (user.isFavorite) "해제" else "추가")
        }
    }

    companion object {
        val Factory = viewModelFactory {
            initializer { UserViewModel(UserRepository(FakeUserApi())) }
        }
    }
}
