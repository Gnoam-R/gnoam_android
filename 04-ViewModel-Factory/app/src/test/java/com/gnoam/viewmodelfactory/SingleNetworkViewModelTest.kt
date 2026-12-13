package com.gnoam.viewmodelfactory

import androidx.arch.core.executor.testing.InstantTaskExecutorRule
import com.gnoam.viewmodelfactory.api.ApiHelper
import com.gnoam.viewmodelfactory.local.DatabaseHelper
import com.gnoam.viewmodelfactory.local.Entity.User
import com.gnoam.viewmodelfactory.network.SingleNetworkViewModel
import com.gnoam.viewmodelfactory.util.ApiUser
import com.gnoam.viewmodelfactory.util.Status
import com.gnoam.viewmodelfactory.util.ViewModelFactory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test

/**
 * 생성자 주입 덕분에 진짜 Retrofit/Room 없이 가짜(Fake) 구현으로 ViewModel 을 테스트할 수 있다.
 * 이것이 Factory 로 의존성을 넘기는 가장 큰 이점이다.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class SingleNetworkViewModelTest {

    @get:Rule
    val instantTaskExecutorRule = InstantTaskExecutorRule()

    @Before
    fun setUp() {
        // viewModelScope 는 Dispatchers.Main 을 쓴다. JVM 테스트에는 메인 Looper 가 없으므로 교체한다.
        Dispatchers.setMain(UnconfinedTestDispatcher())
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private val users = listOf(ApiUser(1, "roh", "roh@example.com", ""))

    private class FakeApiHelper(private val users: Flow<List<ApiUser>>) : ApiHelper {
        override fun getUsers() = users
        override fun getMoreUsers() = emptyFlow<List<ApiUser>>()
        override fun getUsersWithError() = emptyFlow<List<ApiUser>>()
    }

    private object FakeDbHelper : DatabaseHelper {
        override fun getUsers() = emptyFlow<List<User>>()
        override fun insertAll(users: List<User>) = flowOf(Unit)
    }

    @Test
    fun `성공하면 SUCCESS 와 데이터를 전달한다`() {
        val vm = SingleNetworkViewModel(FakeApiHelper(flowOf(users)), FakeDbHelper)

        val resource = vm.getUsers().value!!
        assertEquals(Status.SUCCESS, resource.status)
        assertEquals(users, resource.data)
    }

    @Test
    fun `예외가 나면 ERROR 로 바꿔 전달한다`() {
        val failing = flow<List<ApiUser>> { throw RuntimeException("boom") }
        val vm = SingleNetworkViewModel(FakeApiHelper(failing), FakeDbHelper)

        val resource = vm.getUsers().value!!
        assertEquals(Status.ERROR, resource.status)
        assertTrue(resource.message!!.contains("boom"))
    }

    @Test(expected = IllegalArgumentException::class)
    fun `Factory 는 모르는 ViewModel 클래스를 거부한다`() {
        ViewModelFactory(FakeApiHelper(emptyFlow()), FakeDbHelper)
            .create(UnknownViewModel::class.java)
    }

    class UnknownViewModel : androidx.lifecycle.ViewModel()
}
