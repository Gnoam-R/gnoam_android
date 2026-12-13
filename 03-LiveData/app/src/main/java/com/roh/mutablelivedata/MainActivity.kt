package com.roh.mutablelivedata

import android.os.Bundle
import android.util.Log
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.roh.mutablelivedata.databinding.ActivityMainBinding
import kotlin.concurrent.thread

class MainActivity : AppCompatActivity() {
    lateinit var binding: ActivityMainBinding

    // 예제를 단순하게 하려고 Activity 가 직접 들고 있다. 화면 회전 시 값이 사라지는 이유이기도 하다(→ ViewModel).
    private val store = MessageStore()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)
        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.main)) { v, insets ->
            val systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.setPadding(systemBars.left, systemBars.top, systemBars.right, systemBars.bottom)
            insets
        }

        // observe(LifecycleOwner): STARTED/RESUMED 일 때만 콜백이 오고, DESTROYED 되면 자동으로 해제된다.
        store.message.observe(this) {
            Log.d(TAG, "observer: $it")
            binding.tv1.text = it
            appendLog("observer ← $it")
        }
        store.length.observe(this) {
            binding.tvLength.text = "length: $it"
        }

        binding.bt1.setOnClickListener { store.post("onClicked button1") }
        binding.bt2.setOnClickListener { store.post("onClicked button2") }
        binding.bt3.setOnClickListener { store.post("onClicked button3") }

        binding.btPostBurst.setOnClickListener {
            binding.tvLog.text = ""
            thread {
                store.post("post A")
                store.post("post B")
                store.post("post C") // observer 에는 보통 C 하나만 도착한다
            }
        }
        binding.btSetBurst.setOnClickListener {
            binding.tvLog.text = ""
            store.set("set A")
            store.set("set B")
            store.set("set C") // A, B, C 모두 도착한다
        }
    }

    override fun onStop() {
        super.onStop()
        // 화면이 안 보이는 동안 값을 바꿔도 observer 는 호출되지 않는다. 다시 STARTED 가 되면 "최신 값" 하나만 받는다.
        store.post("onStop 중에 바뀐 값")
    }

    private fun appendLog(text: String) {
        binding.tvLog.text = "${binding.tvLog.text}\n$text".trim()
    }

    companion object {
        private const val TAG = "LiveDataExample"
    }
}
