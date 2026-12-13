package com.roh.aidl.client

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.util.Log

/**
 * 버튼 → 브로드캐스트 → 이 Receiver → bind/unbind 요청.
 *
 * Context 를 생성자로 붙잡지 않고, 할 일을 람다로 받는다.
 * (원래 버전은 Activity Context 를 들고 있어 Activity 보다 오래 살면 누수가 생길 수 있었다.)
 */
class MyBroadCastReceiver(
    private val onBindRequested: () -> Unit,
    private val onUnbindRequested: () -> Unit,
) : BroadcastReceiver() {

    override fun onReceive(context: Context?, intent: Intent?) {
        when (intent?.action) {
            ACTION_BIND -> {
                Log.d(TAG, "onReceive BIND")
                onBindRequested()
            }
            ACTION_UNBIND -> {
                Log.d(TAG, "onReceive UNBIND")
                onUnbindRequested()
            }
            else -> Log.w(TAG, "unknown action=${intent?.action}")
        }
    }

    companion object {
        private const val TAG = "MyBroadCastReceiver"

        // 시스템 액션(android.intent.action.BOOT_COMPLETED)과 헷갈리지 않도록 앱 고유 이름을 쓴다.
        const val ACTION_BIND = "com.roh.aidl.client.action.BIND"
        const val ACTION_UNBIND = "com.roh.aidl.client.action.UNBIND"

        fun intentFilter() = IntentFilter().apply {
            addAction(ACTION_BIND)
            addAction(ACTION_UNBIND)
        }
    }
}
