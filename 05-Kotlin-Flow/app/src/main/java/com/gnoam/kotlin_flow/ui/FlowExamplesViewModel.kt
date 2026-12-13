package com.gnoam.kotlin_flow.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.gnoam.kotlin_flow.api.ApiHelper
import com.gnoam.kotlin_flow.api.ApiHelperImpl
import com.gnoam.kotlin_flow.api.RetrofitBuilder
import com.gnoam.kotlin_flow.data.local.DatabaseBuilder
import com.gnoam.kotlin_flow.data.local.DatabaseHelper
import com.gnoam.kotlin_flow.data.local.DatabaseHelperImpl
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.flatMapConcat
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.zip
import kotlinx.coroutines.launch

/**
 * Flow 연산자 예제를 한 ViewModel 에 모았다. 모든 예제는 결국 "Flow 를 만들어 run() 에 넘기는 것" 이다.
 *
 * - 화면에는 hot 스트림인 StateFlow 하나만 노출한다(항상 최신 상태 하나를 가진다).
 * - 데이터 소스(ApiHelper, DatabaseHelper)는 cold Flow 다(collect 할 때마다 처음부터 실행).
 */
@OptIn(ExperimentalCoroutinesApi::class)
class FlowExamplesViewModel(
    private val apiHelper: ApiHelper,
    private val dbHelper: DatabaseHelper,
) : ViewModel() {

    private val _uiState = MutableStateFlow<UiState>(UiState.Idle)
    val uiState: StateFlow<UiState> = _uiState.asStateFlow()

    private var loadJob: Job? = null

    /** 1. 요청 하나 */
    fun loadSingle() = run(apiHelper.getUsers().map { UiState.Success(it, "network: users") })

    /** 2. zip: 두 요청을 "동시에" 시작하고, 둘 다 오면 합친다 */
    fun loadParallel() = run(
        apiHelper.getUsers().zip(apiHelper.getMoreUsers()) { users, more ->
            UiState.Success(users + more, "network: zip(users, more-users)")
        }
    )

    /** 3. flatMapConcat: 첫 요청이 끝난 "뒤에" 두 번째 요청 (앞 결과가 필요할 때) */
    fun loadSeries() = run(
        apiHelper.getUsers().flatMapConcat { users ->
            apiHelper.getMoreUsers().map { more ->
                UiState.Success(users + more, "network: users → more-users")
            }
        }
    )

    /** 4. 로컬 캐시 우선: DB 가 비었으면 네트워크에서 받아 저장하고, 있으면 DB 값을 쓴다 */
    fun loadWithRoomCache() = run(
        dbHelper.getUsers().flatMapConcat { cached ->
            if (cached.isEmpty()) {
                apiHelper.getUsers().flatMapConcat { remote ->
                    dbHelper.insertAll(remote.map { it.toEntity() })
                        .map { UiState.Success(remote, "network → DB 저장") }
                }
            } else {
                flowOf(UiState.Success(cached.map { it.toApiUser() }, "DB 캐시"))
            }
        }
    )

    /** 5. 에러: 404 응답(HttpException)이 catch 로 들어간다 */
    fun loadWithError() = run(apiHelper.getUsersWithError().map { UiState.Success(it, "network: error") })

    fun clearCache() {
        viewModelScope.launch {
            dbHelper.clear().collect { _uiState.value = UiState.Idle }
        }
    }

    /**
     * 공통 처리: 이전 요청 취소 → 시작 시 Loading → 실패 시 Error → 값이 오면 그 상태.
     * catch 는 "자기보다 위(upstream)"의 예외만 잡는다. 그래서 collect 앞에 둔다.
     */
    private fun run(source: Flow<UiState>) {
        loadJob?.cancel()
        loadJob = viewModelScope.launch {
            source
                .onStart { emit(UiState.Loading) }
                .catch { e -> emit(UiState.Error(e.message ?: e.toString())) }
                .collect { _uiState.value = it }
        }
    }

    companion object {
        /**
         * 04 의 수동 ViewModelProvider.Factory 대신 lifecycle 2.5+ 의 viewModelFactory DSL.
         * CreationExtras 에서 Application 을 꺼내 의존성을 만든다.
         */
        val Factory = viewModelFactory {
            initializer {
                val app = checkNotNull(this[APPLICATION_KEY])
                FlowExamplesViewModel(
                    ApiHelperImpl(RetrofitBuilder.apiService),
                    DatabaseHelperImpl(DatabaseBuilder.getInstance(app)),
                )
            }
        }
    }
}

