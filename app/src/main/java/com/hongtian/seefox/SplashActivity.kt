package com.hongtian.seefox

import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.widget.ImageView
import androidx.appcompat.app.AppCompatActivity

class SplashActivity : AppCompatActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_splash)
        // 启动时先初始化本地缓存，冷启动直接读缓存不白屏
        SoftwareNewsData.init(this)

        val startAt = android.os.SystemClock.elapsedRealtime()
        val jumped = java.util.concurrent.atomic.AtomicBoolean(false)
        fun jump() {
            if (!jumped.compareAndSet(false, true)) return
            startActivity(Intent(this, MainActivity::class.java))
            finish()
        }
        // 两路数据都回来就立刻进首页；最迟 1200ms 也走，绝不在开屏干等
        var waiting = 2
        fun onLoaded() {
            if (waiting > 0) waiting--
            if (waiting <= 0) {
                val used = android.os.SystemClock.elapsedRealtime() - startAt
                Handler(Looper.getMainLooper()).postDelayed({ jump() }, (350L - used).coerceAtLeast(0L))
            }
        }
        SoftwareNewsData.loadHotArticles { onLoaded() }
        SoftwareNewsData.loadLatestArticles { onLoaded() }
        Handler(Looper.getMainLooper()).postDelayed({ jump() }, 1200)
    }
}
