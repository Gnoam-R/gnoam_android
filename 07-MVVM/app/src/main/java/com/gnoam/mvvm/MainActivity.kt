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
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.IOException

/**
 * [리팩터링 전] 데이터 요청, 상태 보관, 즐겨찾기 규칙, 화면 그리기를 Activity 하나가 모두 한다.
 */
class MainActivity : AppCompatActivity() {

    private lateinit var progress: ProgressBar
    private lateinit var tvError: TextView
    private lateinit var listUsers: ListView
    private lateinit var adapter: ArrayAdapter<String>

    // 화면 상태가 Activity 필드에 흩어져 있다. Activity 가 재생성되면 모두 사라진다.
    private var users: List<Pair<Int, String>> = emptyList()
    private val favoriteIds = mutableSetOf<Int>()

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
            val id = users[position].first
            if (!favoriteIds.add(id)) favoriteIds.remove(id)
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
                users = fetchUsers(fail)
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
        adapter.addAll(users.map { (id, name) -> if (id in favoriteIds) "★ $name" else "☆ $name" })
    }

    /** 네트워크 요청을 흉내 낸다. */
    private suspend fun fetchUsers(fail: Boolean): List<Pair<Int, String>> {
        Log.d(TAG, "fetchUsers 요청 시작")
        delay(1_500)
        if (fail) throw IOException("서버 응답 없음")
        Log.d(TAG, "fetchUsers 응답")
        return listOf(1 to "김하늘", 2 to "이바다", 3 to "박구름", 4 to "최나무")
    }

    companion object {
        private const val TAG = "MVVM"
    }
}
