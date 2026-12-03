package com.hongtian.seefox

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import com.bumptech.glide.Glide
import java.io.File
import java.util.concurrent.TimeUnit

class SettingsActivity : AppCompatActivity() {

    private lateinit var prefs: android.content.SharedPreferences
    private lateinit var swNotify: Switch
    private lateinit var cacheSize: TextView
    private var cacheByte = 0L

    private val requestNotify = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) {
            prefs.edit().putString("notify_enabled", "1").apply()
            swNotify.isChecked = true
            scheduleCheck()
        } else {
            prefs.edit().putString("notify_enabled", "0").apply()
            swNotify.isChecked = false
            Toast.makeText(this, "没有通知权限，无法推送新文章", Toast.LENGTH_SHORT).show()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_settings)
        prefs = getSharedPreferences("seefox_prefs", MODE_PRIVATE)
        findViewById<TextView>(R.id.backBtn).setOnClickListener { finish() }

        swNotify = findViewById(R.id.swNotify)
        swNotify.isChecked = prefs.getString("notify_enabled", "1") == "1"
        swNotify.setOnCheckedChangeListener { _, checked ->
            when {
                !checked -> {
                    prefs.edit().putString("notify_enabled", "0").apply()
                    WorkManager.getInstance(this).cancelUniqueWork("seefox_news_check_once")
                    WorkManager.getInstance(this).cancelUniqueWork("seefox_news_check")
                }
                Build.VERSION.SDK_INT >= 33 &&
                        ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS)
                        != PackageManager.PERMISSION_GRANTED -> {
                    requestNotify.launch(Manifest.permission.POST_NOTIFICATIONS)
                }
                else -> {
                    prefs.edit().putString("notify_enabled", "1").apply()
                    scheduleCheck()
                }
            }
        }

        cacheSize = findViewById(R.id.cacheSize)
        findViewById<TextView>(R.id.versionText).text = "极安 v" + versionName()
        findViewById<android.view.View>(R.id.rowCache).setOnClickListener { confirmClear() }
        calcCache()
    }

    override fun onResume() {
        super.onResume()
        calcCache()
    }

    private fun versionName(): String = try {
        packageManager.getPackageInfo(packageName, 0).versionName ?: "1.0"
    } catch (e: Exception) { "1.0" }

    private fun dataCacheFiles(): List<File> =
        (filesDir.listFiles() ?: emptyArray()).filter { it.name.endsWith(".cache") }

    private fun dirSize(f: File): Long = if (f.isDirectory) {
        (f.listFiles() ?: emptyArray()).sumOf { dirSize(it) }
    } else f.length()

    private fun calcCache() {
        Thread {
            var size = dataCacheFiles().sumOf { it.length() }
            val glideDir = File(cacheDir, "image_manager_disk_cache")
            if (glideDir.exists()) size += dirSize(glideDir)
            runOnUiThread {
                cacheByte = size
                cacheSize.text = if (size < 1024) "$size B" else "%.1f MB".format(size / 1024.0 / 1024.0)
            }
        }.start()
    }

    private fun confirmClear() {
        AlertDialog.Builder(this)
            .setTitle("清除缓存")
            .setMessage("会清掉文章缓存和图片缓存，不影响收藏、历史和评论。")
            .setPositiveButton("清除") { _, _ -> clearCache() }
            .setNegativeButton("取消", null)
            .show()
    }

    private fun clearCache() {
        dataCacheFiles().forEach { it.delete() }
        Thread {
            runCatching { Glide.get(this).clearDiskCache() }
            runOnUiThread {
                Glide.get(this).clearMemory()
                Toast.makeText(this, "缓存已清除", Toast.LENGTH_SHORT).show()
                calcCache()
            }
        }.start()
    }

    private fun scheduleCheck() {
        val constraints = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()
        val wm = WorkManager.getInstance(this)
        wm.enqueueUniqueWork("seefox_news_check_once", ExistingWorkPolicy.REPLACE,
            OneTimeWorkRequestBuilder<NewsCheckWorker>().setConstraints(constraints).build())
        wm.enqueueUniquePeriodicWork("seefox_news_check", ExistingPeriodicWorkPolicy.REPLACE,
            PeriodicWorkRequestBuilder<NewsCheckWorker>(30, TimeUnit.MINUTES)
                .setConstraints(constraints)
                .setBackoffCriteria(BackoffPolicy.LINEAR, 10, TimeUnit.MINUTES)
                .build())
    }
}
