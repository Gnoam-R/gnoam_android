package com.gnoam.mvvm

import android.os.Bundle
import android.util.Log
import android.view.View
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.ListView
import android.widget.ProgressBar
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.gnoam.mvvm.data.FakeUserApi
import com.gnoam.mvvm.data.User
import com.gnoam.mvvm.data.UserRepository
import kotlinx.coroutines.launch
import java.io.IOException

/**
 * [중간 단계] 데이터 요청과 즐겨찾기 규칙은 Repository 로 옮겼다.
 * 하지만 상태를 Activity 가 들고 있어서 재생성되면 여전히 사라진다.
 */
class MainActivity : AppCompatActivity() {

    private lateinit var progress: ProgressBar
    private lateinit var tvError: TextView
    private lateinit var listUsers: ListView
    private lateinit var adapter: ArrayAdapter<String>

    // 화면 상태가 Activity 필드에 흩어져 있다. Activity 가 재생성되면 모두 사라진다.
    private val repository = UserRepository(FakeUserApi())
    private var users: List<User> = emptyList()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        Log.d(TAG, "onCreate Activity@${hashCode()}")

        progress = findViewById(R.id.progress)
        tvError = findViewById(R.id.tv_error)
        listUsers = findViewById(R.id.list_users)
        adapter = ArrayAdapter(this, android.R.layout.simple_list_item_1)
        listUsers.adapter = adapter

        findViewById<Button>(R.id.bt_refresh).setOnClickListener { load(fail = false) }
        findViewById<Button>(R.id.bt_refresh_fail).setOnClickListener { load(fail = true) }
        listUsers.setOnItemClickListener { _, _, position, _ ->
            users = repository.toggleFavorite(users[position].id)
            showUsers()
        }

        load(fail = false)
    }

    private fun load(fail: Boolean) {
        // 보이고 숨기는 조합을 호출하는 곳마다 직접 맞춰야 한다. 한 줄 빠뜨리면 로딩과 에러가 같이 보인다.
        progress.visibility = View.VISIBLE
        tvError.visibility = View.GONE
        listUsers.visibility = View.GONE
        lifecycleScope.launch {
            try {
                users = repository.loadUsers(fail)
                progress.visibility = View.GONE
                listUsers.visibility = View.VISIBLE
                showUsers()
            } catch (e: IOException) {
                progress.visibility = View.GONE
                tvError.visibility = View.VISIBLE
                tvError.text = "불러오지 못했습니다: ${e.message}"
            }
        }
    }

    private fun showUsers() {
        adapter.clear()
        adapter.addAll(users.map { if (it.isFavorite) "★ ${it.name}" else "☆ ${it.name}" })
    }

    companion object {
        private const val TAG = "MVVM"
    }
}
