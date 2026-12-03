package com.hongtian.seefox

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

data class SoftwareArticle(
    val id: Int,
    val title: String,
    val category: String,
    val date: String,
    val excerpt: String,
    val coverSeed: String,
    val cover: String = "",
    val htmlContent: String
)

object SoftwareNewsData {
    // 主域 seemoon 与备域 seesun 指向同一站点、同一份内容；任一域名挂掉自动切另一个
    private const val HOT_DATA_URL = "https://seemoon.eu.org/news.json"
    private const val HOT_BACKUP_URL = "https://seesun.eu.org/news.json"
    private const val HOT_CATEGORY = "应用推荐"
    private const val LATEST_DATA_URL = "https://seemoon.eu.org/news.json"
    private const val LATEST_BACKUP_URL = "https://seesun.eu.org/news.json"
    // 接口里的封面图域名同步换成存活域名，见 parseArticleArray
    private const val DEAD_COVER_HOST = "seesun.eu.org"
    private const val LIVE_COVER_HOST = "seemoon.eu.org"
    private const val PREFS_NAME = "news_cache"
    private const val KEY_HOT_CACHE = "software_articles_json"
    private const val KEY_LEGACY_HOT_CACHE = "hot_articles_json"
    private const val KEY_LATEST_CACHE = "latest_articles_json"
    private const val KEY_ARTICLE_DETAIL_CACHE = "article_detail_"
    // 两个数据源 id 空间隔离：软件专区 2000+，最新发布 1000+，避免互相覆盖
    private const val HOT_ID_OFFSET = 2000
    private const val LATEST_ID_OFFSET = 1000

    private lateinit var appContext: Context

    @Volatile
    var hotArticles: List<SoftwareArticle> = emptyList()
        private set

    @Volatile
    var latestArticles: List<SoftwareArticle> = emptyList()
        private set

    private val articleMap = mutableMapOf<Int, SoftwareArticle>()

    // 初始化，在SplashActivity调用
    fun init(context: Context) {
        appContext = context.applicationContext
        // 两个源拿的是同一份 news.json，缓存只读一次、JSON 只解析一次，冷启动少一半解析开销
        val cached = readCache(KEY_LATEST_CACHE).ifEmpty { readCache(KEY_HOT_CACHE) }
        if (cached.isNotEmpty()) {
            try {
                val articles = JSONObject(cached).getJSONArray("articles")
                latestArticles = parseArticleArray(articles, LATEST_ID_OFFSET, null)
                hotArticles = parseArticleArray(articles, HOT_ID_OFFSET, HOT_CATEGORY)
            } catch (e: Exception) {
                e.printStackTrace()
                latestArticles = emptyList()
                hotArticles = emptyList()
            }
            // 缓存已经落到文件里，把旧版塞在 SharedPreferences 里的大字符串清掉，别拖慢每次启动的 XML 解析
            appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit()
                .remove(KEY_LATEST_CACHE).remove(KEY_HOT_CACHE).apply()
        }
        // 清掉旧版 github.io 静态源缓存，避免首屏显示过期内容
        appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit().remove(KEY_LEGACY_HOT_CACHE).apply()
        (hotArticles + latestArticles).forEach {
            articleMap[it.id] = it
        }
    }

    // 统一解析：id 加偏移，onlyCat 非空时只保留该栏目的文章
    private fun parseArticleArray(articlesArray: JSONArray, idOffset: Int, onlyCat: String?): List<SoftwareArticle> {
        val list = mutableListOf<SoftwareArticle>()
        for (i in 0 until articlesArray.length()) {
            val item = articlesArray.getJSONObject(i)
            if (onlyCat != null && item.optString("category", "") != onlyCat) continue
            // 站点接口里封面域名可能指向已挂的域名，统一换到存活域名，否则整屏都是灰块
            val rawCover = item.optString("cover", "")
            val cover = if (rawCover.contains(DEAD_COVER_HOST))
                rawCover.replace(DEAD_COVER_HOST, LIVE_COVER_HOST) else rawCover
            // 正文 HTML 里的 <img src> 同样全是死域名（553/571 张），详情页 WebView 会整屏图片空白
            val htmlContent = item.optString("htmlContent", "")
                .replace(DEAD_COVER_HOST, LIVE_COVER_HOST)
            val article = SoftwareArticle(
                id = idOffset + item.getInt("id"),
                title = item.getString("title"),
                category = item.optString("category", "资讯"),
                date = item.optString("date", ""),
                excerpt = item.optString("excerpt", ""),
                coverSeed = item.optString("coverSeed", "default"),
                cover = cover,
                htmlContent = htmlContent
            )
            list.add(article)
            articleMap[article.id] = article
        }
        return list
    }

    // 缓存改成写内部文件：800KB 的 JSON 塞进 SharedPreferences 会让冷启动解析 XML 变慢
    private fun cacheFile(key: String) = java.io.File(appContext.filesDir, "$key.cache")

    private fun readCache(key: String): String {
        val file = cacheFile(key)
        if (file.exists() && file.length() > 0) {
            return try {
                file.readText()
            } catch (e: Exception) {
                ""
            }
        }
        // 兼容旧版本写在 SharedPreferences 里的缓存，读到后迁移到文件并顺手清掉 prefs
        val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val legacy = prefs.getString(key, "") ?: ""
        if (legacy.isNotEmpty()) {
            writeCache(key, legacy)
            prefs.edit().remove(key).apply()
        }
        return legacy
    }

    private fun writeCache(key: String, jsonText: String) {
        try {
            cacheFile(key).writeText(jsonText)
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    // 两路数据内容完全一样，一次刷新只落盘一次，省掉一遍 800KB 写盘
    @Volatile
    private var diskJson: String? = null
    private fun writeCacheOnce(jsonText: String) {
        if (jsonText == diskJson) return
        writeCache(KEY_LATEST_CACHE, jsonText)
        diskJson = jsonText
    }

    // 统一抓取：非 200、空响应、超时、返回 HTML/纯文本错误页（如 530 upstream connect error）
    // 一律返回 null，交给备用域名重试，避免把错误正文当 JSON 解析
    private val fetchLock = Any()
    @Volatile
    private var lastFetchJson: String? = null
    @Volatile
    private var lastFetchAt = 0L

    private fun fetchJson(urlText: String): String? {
        // 最新发布和软件专区指向同一个 news.json，启动时两路并发只真正下载一次，
        // 后到的一路等锁后在 10 秒内直接复用结果，省掉一次 800KB 流量
        synchronized(fetchLock) {
            val cached = lastFetchJson
            if (cached != null && System.currentTimeMillis() - lastFetchAt < 10_000L) return cached
            val fetched = fetchJsonRaw(urlText)
            if (fetched != null) {
                lastFetchJson = fetched
                lastFetchAt = System.currentTimeMillis()
            }
            return fetched
        }
    }

    private fun fetchJsonRaw(urlText: String): String? {
        return try {
            val conn = URL(urlText).openConnection() as HttpURLConnection
            // 800KB 的 JSON 在弱网下 3 秒读不完，读超时放宽到 8 秒，避免白白丢一次请求
            conn.connectTimeout = 4000
            conn.readTimeout = 8000
            conn.requestMethod = "GET"
            val code = conn.responseCode
            val body = if (code == 200) {
                // 让系统自动处理gzip，不手动解压，避免重复解压拖慢速度
                conn.inputStream.bufferedReader().use { it.readText() }
            } else null
            conn.disconnect()
            if (body != null && body.trimStart().startsWith("{")) body else null
        } catch (e: Exception) {
            null
        }
    }

    fun loadHotArticles(callback: (() -> Unit)? = null) {
        Thread {
            // 主域拿不到就换备域；两个都失败则保留旧数据，不清空列表
            val jsonText = fetchJson(HOT_DATA_URL) ?: fetchJson(HOT_BACKUP_URL)
            try {
                if (jsonText != null) {
                    val jsonObj = JSONObject(jsonText)
                    // 只保留「应用推荐」栏目，id 加偏移与最新发布区分
                    hotArticles = parseArticleArray(
                        jsonObj.getJSONArray("articles"), HOT_ID_OFFSET, HOT_CATEGORY
                    ).toMutableList()
                    writeCacheOnce(jsonText)
                }
            } catch (e: Exception) {
                e.printStackTrace()
            }
            android.os.Handler(android.os.Looper.getMainLooper()).post { callback?.invoke() }
        }.start()
    }

    fun loadLatestArticles(callback: (() -> Unit)? = null) {
        Thread {
            val jsonText = fetchJson(LATEST_DATA_URL) ?: fetchJson(LATEST_BACKUP_URL)
            try {
                if (jsonText != null) {
                    val jsonObj = JSONObject(jsonText)
                    latestArticles = parseArticleArray(
                        jsonObj.getJSONArray("articles"), LATEST_ID_OFFSET, null
                    ).toMutableList()
                    writeCacheOnce(jsonText)
                }
            } catch (e: Exception) {
                e.printStackTrace()
            }
            android.os.Handler(android.os.Looper.getMainLooper()).post { callback?.invoke() }
        }.start()
    }

    fun getArticleById(id: Int): SoftwareArticle? {
        return articleMap[id]
    }

    // 按标题查文章，收藏/历史/评论都用标题做稳定键
    fun getArticleByTitle(title: String): SoftwareArticle? {
        return (latestArticles + hotArticles).firstOrNull { it.title == title }
    }

    // 记录文章点击次数，热点条自动按点击数排序
    fun recordArticleClick(articleId: Int) {
        val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val currentCount = prefs.getInt("click_count_$articleId", 0)
        prefs.edit().putInt("click_count_$articleId", currentCount + 1).apply()
    }

    // 获取点击次数最高的前5篇文章（同一篇文章可能同时存在于两个源，按标题去重）
    fun getTopClickedArticles(): List<SoftwareArticle> {
        val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val seen = mutableSetOf<String>()
        return (latestArticles + hotArticles)
            .sortedByDescending { prefs.getInt("click_count_${it.id}", 0) }
            .filter { seen.add(it.title) }
            .take(5)
    }

    // 按分类过滤文章，直接用首页已经加载好的全量数据本地过滤，秒开不用重复请求网络
    fun loadArticlesByCat(catName: String, callback: (List<SoftwareArticle>) -> Unit) {
        // 严格和你网站目录1:1对应
        val matchMap = mapOf(
            "android" to listOf("安卓刷机"),
            "phone" to listOf("手机数码"),
            "app" to listOf("应用推荐"),
            "tutorial" to listOf("搞机教程"),
            "resource" to listOf("资源下载")
        )
        val allowedCats = matchMap[catName] ?: listOf(catName)
        // 直接从已经加载好的全量最新文章里本地过滤，不用重新请求网络，立刻返回结果
        val filtered = latestArticles.filter { it.category in allowedCats }
        android.os.Handler(android.os.Looper.getMainLooper()).post { callback(filtered) }
    }
}
