package com.hongtian.seefox

import android.content.Context
import androidx.work.Worker
import androidx.work.WorkerParameters
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/**
 * 定时检查站点是否有新文章，有则发状态栏图文通知
 * 数据源跟随 EnvConfig：测试 seesun、正式 seemoon
 */
class NewsCheckWorker(appContext: Context, params: WorkerParameters) : Worker(appContext, params) {

    data class SimpleArticle(
        val id: Int,
        val title: String,
        val category: String,
        val date: String,
        val excerpt: String,
        val cover: String,
        val html: String
    )

    companion object {
        private val LATEST_URL get() = EnvConfig.newsJson
        private val DEAD_COVER_HOST get() = EnvConfig.otherHostName
        private val LIVE_COVER_HOST get() = EnvConfig.hostName
        private const val PREFS = "seefox_prefs"
        private const val KEY_LAST_ID = "last_notified_article_id"
    }

    override fun doWork(): Result {
        return try {
            val prefs = applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            val list = fetchArticles()
            android.util.Log.i("SeefoxWorker", "fetched=${list.size}")
            // 两个域名都没拿到数据就安静收工，不写基线，等下次再试
            if (list.isEmpty()) return Result.success()

            val maxId = list.maxOf { it.id }
            val lastId = prefs.getInt(KEY_LAST_ID, -1)
            android.util.Log.i("SeefoxWorker", "maxId=$maxId lastId=$lastId")

            // 首次运行只记录基线，不打扰用户
            if (lastId <= 0) {
                prefs.edit().putInt(KEY_LAST_ID, maxId).apply()
                android.util.Log.i("SeefoxWorker", "baseline saved")
                return Result.success()
            }

            if (maxId > lastId) {
                val fresh = list.filter { it.id > lastId }.sortedByDescending { it.id }
                val top = fresh.first()
                // 只在有封面时用大图样式，没封面就走纯文本通知
                NewsNotify.show(applicationContext, top, fresh.size - 1)
                DBHelper.getInstance(applicationContext).addNotice(
                    "新文章 · ${top.title}",
                    if (fresh.size > 1) "还有 ${fresh.size - 1} 篇新文章" else "刚刚发布",
                    top.title,
                    "article"
                )
                prefs.edit().putInt(KEY_LAST_ID, maxId).apply()
                android.util.Log.i("SeefoxWorker", "notified id=${top.id} title=${top.title}")
            }
            Result.success()
        } catch (e: Exception) {
            android.util.Log.e("SeefoxWorker", "error", e)
            Result.retry()
        }
    }

    private fun fetchArticles(): List<SimpleArticle> {
        // 只取当前环境域名，取不到就返回空列表，等下次再试
        val jsonText = fetchJson(LATEST_URL) ?: return emptyList()

        val arr = JSONObject(jsonText).getJSONArray("articles")
        val list = mutableListOf<SimpleArticle>()
        for (i in 0 until arr.length()) {
            val item = arr.getJSONObject(i)
            // 封面域名同步换成存活域名，否则通知大图拉不到
            val rawCover = item.optString("cover", "")
            val cover = if (rawCover.contains(DEAD_COVER_HOST))
                rawCover.replace(DEAD_COVER_HOST, LIVE_COVER_HOST) else rawCover
            list.add(
                SimpleArticle(
                    id = item.getInt("id"),
                    title = item.optString("title", ""),
                    category = item.optString("category", "资讯"),
                    date = item.optString("date", ""),
                    excerpt = item.optString("excerpt", ""),
                    cover = cover,
                    html = item.optString("htmlContent", "")
                )
            )
        }
        return list
    }

    // 返回 null 表示这次没拿到可用内容（超时/非 200/纯文本错误页）
    private fun fetchJson(urlText: String): String? {
        return try {
            val conn = (URL(urlText).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 5000
                readTimeout = 8000
            }
            val code = conn.responseCode
            val body = if (code == 200) conn.inputStream.bufferedReader().use { it.readText() } else null
            conn.disconnect()
            if (body != null && body.trimStart().startsWith("{")) body else null
        } catch (e: Exception) {
            android.util.Log.w("SeefoxWorker", "fetch failed: $urlText", e)
            null
        }
    }
}
