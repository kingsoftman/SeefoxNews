package com.hongtian.seefox

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL

/**
 * 站点后台接口（BadouCMS 自建，PHP + MySQL）。
 * 主域挂掉自动切备域，两域都失败时返回 false，调用方走本地暂存。
 */
object ApiClient {
    private const val HOST_MAIN = "https://seemoon.eu.org"
    private const val HOST_BACKUP = "https://seesun.eu.org"
    private val main = Handler(Looper.getMainLooper())

    fun deviceId(ctx: Context): String = try {
        Settings.Secure.getString(ctx.contentResolver, Settings.Secure.ANDROID_ID) ?: "unknown"
    } catch (e: Exception) {
        "unknown"
    }

    private fun post(path: String, body: JSONObject): Boolean {
        for (host in listOf(HOST_MAIN, HOST_BACKUP)) {
            try {
                val conn = URL("$host$path").openConnection() as HttpURLConnection
                conn.requestMethod = "POST"
                conn.connectTimeout = 5000
                conn.readTimeout = 8000
                conn.doOutput = true
                conn.setRequestProperty("Content-Type", "application/json; charset=utf-8")
                OutputStreamWriter(conn.outputStream, "UTF-8").use { it.write(body.toString()) }
                val code = conn.responseCode
                val text = runCatching {
                    (if (code in 200..299) conn.inputStream else conn.errorStream)
                        ?.use { s -> BufferedReader(InputStreamReader(s, "UTF-8")).readText() }
                }.getOrNull() ?: ""
                conn.disconnect()
                // 530/502 会返回 HTML 错误页，必须校验响应体确实是 JSON
                if (code in 200..299 && text.trimStart().startsWith("{")) return true
            } catch (e: Exception) {
                // 换下一个域名
            }
        }
        return false
    }

    /** 提交一条反馈，回调在主线程 */
    fun submitFeedback(ctx: Context, content: String, contact: String, cb: (Boolean) -> Unit) {
        Thread {
            val body = JSONObject().apply {
                put("device_id", deviceId(ctx))
                put("content", content)
                put("contact", contact)
                put("app_version", runCatching {
                    ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName
                }.getOrNull() ?: "")
            }
            val ok = post("/api_feedback.php", body)
            main.post { cb(ok) }
        }.start()
    }

    /** 把本地收藏整份同步到站点（按标题去重，服务端做 upsert） */
    fun syncFavorites(ctx: Context, list: List<SoftwareArticle>, cb: ((Boolean) -> Unit)? = null) {
        if (list.isEmpty()) return
        Thread {
            val arr = JSONArray()
            list.forEach {
                arr.put(JSONObject().apply {
                    put("title", it.title)
                    put("category", it.category)
                    put("date", it.date)
                    put("cover", it.cover)
                })
            }
            val body = JSONObject().apply {
                put("device_id", deviceId(ctx))
                put("favorites", arr)
            }
            val ok = post("/api_favorite.php", body)
            if (cb != null) main.post { cb(ok) }
        }.start()
    }
}
