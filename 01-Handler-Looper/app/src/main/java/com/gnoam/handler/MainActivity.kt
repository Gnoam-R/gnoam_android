package com.gnoam.handler

import android.os.Bundle
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.os.Message
import android.util.Log
import android.widget.Button
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity

data class User(val id: String, val name: String)

/**
 * Handler / Looper / MessageQueue 예제.
 *
 * - Looper    : 스레드 하나에 하나. MessageQueue 에서 메시지를 꺼내 처리하는 무한 루프.
 * - Handler   : 특정 Looper 의 큐에 Runnable / Message 를 넣고(post/send), 그 Looper 스레드에서 처리한다.
 * - UI 는 메인(UI) 스레드에서만 변경할 수 있으므로, 백그라운드 결과는 "메인 Looper 의 Handler" 로 넘긴다.
 */
class MainActivity : AppCompatActivity() {

    private lateinit var tvMain: TextView
    private lateinit var tvLog: TextView

    // 메인 스레드의 Looper 에 연결된 Handler
    private val mainHandler = Handler(Looper.getMainLooper())

    // 자체 Looper 를 가진 백그라운드 스레드. start() 를 호출해야 looper 가 생긴다.
    private val workerThread = HandlerThread("myThread").apply { start() }
    private val workerHandler = Handler(workerThread.looper)

    // Message 를 처리하는 Handler: handleMessage 는 이 Handler 의 Looper(메인) 스레드에서 실행된다.
    private val messageHandler = object : Handler(Looper.getMainLooper()) {
        override fun handleMessage(msg: Message) {
            when (msg.what) {
                MSG_USER -> {
                    val user = msg.obj as User
                    log("handleMessage what=MSG_USER obj=$user (thread=${threadName()})")
                    tvMain.text = "Message: ${user.name}"
                }
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        tvMain = findViewById(R.id.tv_main)
        tvLog = findViewById(R.id.tv_log)

        findViewById<Button>(R.id.bt_post).setOnClickListener { testPost() }
        findViewById<Button>(R.id.bt_handler_thread).setOnClickListener { testHandlerThread() }
        findViewById<Button>(R.id.bt_wrong_thread).setOnClickListener { testWrongThread() }
        findViewById<Button>(R.id.bt_message).setOnClickListener { testMessage() }
    }

    override fun onDestroy() {
        // 큐에 남은 작업이 Activity 를 붙잡지 않도록 정리하고, Looper 를 종료한다.
        mainHandler.removeCallbacksAndMessages(null)
        messageHandler.removeCallbacksAndMessages(null)
        workerThread.quitSafely()
        super.onDestroy()
    }

    /** test1: 메인 Looper 에 Runnable 을 넣는다. 현재 클릭 처리가 끝난 "다음"에 실행된다. */
    private fun testPost() {
        log("post 전 (thread=${threadName()})")
        mainHandler.post {
            tvMain.text = "use handler"
            log("post 된 Runnable 실행 (thread=${threadName()})")
        }
        log("post 후 — Runnable 은 아직 실행 전")
    }

    /** test2: 무거운 작업은 HandlerThread 에서, UI 변경은 mainHandler 로 넘겨서. */
    private fun testHandlerThread() {
        workerHandler.post {
            log("작업 시작 (thread=${threadName()})")
            Thread.sleep(1_000) // 무거운 작업 흉내
            val result = "worker 결과"
            mainHandler.post {
                tvMain.text = result
                log("UI 반영 (thread=${threadName()})")
            }
        }
    }

    /**
     * test2-1: 백그라운드 스레드에서 View 를 직접 바꾸면 CalledFromWrongThreadException.
     * 스레드 검사는 requestLayout() 경로(ViewRootImpl.checkThread)에서 일어난다. tv_main 이 wrap_content 라
     * 글자 수가 바뀌면 크기가 바뀌어 requestLayout 이 불리고 예외가 난다. 크기가 고정된 View 라면 검사를
     * "운 좋게" 통과할 수 있지만 그래도 스레드 안전하지 않은 코드다.
     */
    private fun testWrongThread() {
        workerHandler.post {
            try {
                tvMain.text = "백그라운드에서 변경 시도 ${System.currentTimeMillis()}"
                log("예외 없이 지나감 — requestLayout 이 안 불리면 검사에 안 걸린다(그래도 잘못된 코드)")
            } catch (e: RuntimeException) {
                log("${e.javaClass.simpleName}: ${e.message}")
            }
        }
    }

    /** test3: Message.obtain 으로 재사용 풀에서 메시지를 받아 what/obj 를 실어 보낸다. */
    private fun testMessage() {
        val message = messageHandler.obtainMessage(MSG_USER, User("1", "roh"))
        log("sendMessageDelayed(500ms) 전")
        messageHandler.sendMessageDelayed(message, 500)
        log("sendMessageDelayed 후 — 바로 반환")
    }

    private fun threadName() = Thread.currentThread().name

    // 어느 스레드에서 불려도 로그 TextView 갱신은 메인에서
    private fun log(text: String) {
        Log.d(TAG, text)
        if (Looper.myLooper() == Looper.getMainLooper()) appendLog(text) else mainHandler.post { appendLog(text) }
    }

    private fun appendLog(text: String) {
        tvLog.text = "${tvLog.text}\n$text".trim()
    }

    companion object {
        private const val TAG = "HandlerExample"
        private const val MSG_USER = 1
    }
}
