package com.roh.aidl.server

import android.os.Bundle
import android.os.Process
import android.view.Gravity
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity

/** 서버 앱은 화면이 필요 없지만, 설치 확인과 pid 비교를 위해 최소한의 화면을 둔다. */
class MainActivity : AppCompatActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(TextView(this).apply {
            gravity = Gravity.CENTER
            textSize = 20f
            text = "AIDL Server\npid=${Process.myPid()}\n\n클라이언트 앱에서 bind 하세요"
        })
    }
}
