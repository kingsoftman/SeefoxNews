package com.hongtian.seefox

import android.content.Intent
import android.os.Bundle
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity

class SoftwareDetailActivity : AppCompatActivity() {

    private lateinit var db: DBHelper
    private var article: SoftwareArticle? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // 完全使用系统默认界面，不做任何全屏/隐藏状态栏操作
        setContentView(R.layout.activity_software_detail)
        db = DBHelper.getInstance(this)

        findViewById<TextView>(R.id.backBtn).setOnClickListener { finish() }

        // 优先用列表页直接传过来的文章内容，绝对不会文不对题；
        // 只传了 id 时回落到数据层查，避免出现空白详情页
        val directTitle = intent.getStringExtra("title") ?: ""
        val directCategory = intent.getStringExtra("category") ?: ""
        val directDate = intent.getStringExtra("date") ?: ""
        val directHtml = intent.getStringExtra("html") ?: ""

        val resolved = when {
            directHtml.isNotEmpty() -> SoftwareArticle(
                id = intent.getIntExtra("article_id", -1),
                title = directTitle,
                category = directCategory.ifEmpty { "资讯" },
                date = directDate,
                excerpt = "",
                coverSeed = "",
                cover = intent.getStringExtra("cover") ?: "",
                htmlContent = directHtml
            )
            else -> SoftwareNewsData.getArticleById(intent.getIntExtra("article_id", -1))
                ?: SoftwareNewsData.getArticleByTitle(directTitle)
        }
        article = resolved?.let { a ->
            if (a.cover.isEmpty()) {
                val fromData = SoftwareNewsData.getArticleByTitle(a.title)
                if (fromData != null) a.copy(cover = fromData.cover, id = if (a.id > 0) a.id else fromData.id) else a
            } else a
        }

        val webView = findViewById<WebView>(R.id.webContent)
        webView.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            // 禁止双指缩放，详情页固定缩放比例
            setSupportZoom(false)
            builtInZoomControls = false
            displayZoomControls = false
            useWideViewPort = true
            loadWithOverviewMode = true
        }
        // 禁止横向滚动条，解决内容超宽横向滑动的问题
        webView.isHorizontalScrollBarEnabled = false
        webView.isVerticalScrollBarEnabled = true
        webView.webViewClient = WebViewClient()

        // 构建完整HTML，适配深浅模式
        val isDark = (resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK) ==
                android.content.res.Configuration.UI_MODE_NIGHT_YES

        val bgColor = if (isDark) "#1a1a1a" else "#ffffff"
        val textColor = if (isDark) "#e0e0e0" else "#333333"
        val linkColor = if (isDark) "#7c6ff0" else "#6c5ce7"

        fun renderHtml(title: String, category: String, date: String, content: String) {
            val html = """
                <!DOCTYPE html>
                <html>
                <head>
                <meta charset="UTF-8">
                <meta name="viewport" content="width=device-width, initial-scale=1.0, maximum-scale=1.0, user-scalable=no">
                <style>
                    body {
                        background-color: $bgColor;
                        color: $textColor;
                        font-family: -apple-system, "PingFang SC", "Microsoft YaHei", sans-serif;
                        font-size: 16px;
                        line-height: 1.8;
                        padding: 20px;
                        margin: 0;
                    }
                    h1, h2, h3 {
                        color: ${if (isDark) "#ffffff" else "#1a1a1a"};
                        margin-top: 24px;
                        margin-bottom: 12px;
                        line-height: 1.4;
                    }
                    h3 { font-size: 18px; }
                    p { margin-bottom: 16px; }
                    ul, ol { margin: 12px 0 16px 24px; }
                    li { margin-bottom: 8px; }
                    code {
                        background-color: ${if (isDark) "#333" else "#f5f5f7"};
                        padding: 2px 6px;
                        border-radius: 4px;
                        font-size: 14px;
                        color: $linkColor;
                    }
                    table {
                        width: 100%;
                        border-collapse: collapse;
                        margin: 16px 0;
                        font-size: 14px;
                    }
                    th, td {
                        border: 1px solid ${if (isDark) "#444" else "#e0e0e0"};
                        padding: 8px 12px;
                        text-align: left;
                    }
                    th {
                        background-color: ${if (isDark) "#2a2a2a" else "#f5f5f7"};
                    }
                    strong { color: ${if (isDark) "#ffffff" else "#1a1a1a"}; }
                    a { color: $linkColor; }
                    img {
                        max-width: 100%;
                        height: auto;
                        border-radius: 8px;
                        margin: 12px 0;
                    }
                    body {
                        overflow-x: hidden;
                        word-wrap: break-word;
                        word-break: break-all;
                    }
                    p, div, span {
                        word-break: break-all;
                    }
                </style>
                </head>
                <body>
                <h1 style="font-size:22px;margin-top:0;margin-bottom:8px;">$title</h1>
                <p style="color:${if (isDark) "#999" else "#999"};font-size:13px;margin-bottom:24px;">$category · $date</p>
                $content
                </body>
                </html>
            """.trimIndent()
            webView.loadDataWithBaseURL(null, html, "text/html", "UTF-8", null)
        }

        val shown = article
        if (shown != null) {
            renderHtml(shown.title, shown.category, shown.date, shown.htmlContent)
            // 打开就算浏览过，供「我的 - 浏览历史」使用
            db.recordHistory(shown)
            // 点进来也算一次热度
            SoftwareNewsData.recordArticleClick(shown.id)
        } else {
            renderHtml(directTitle.ifEmpty { "文章详情" }, directCategory, directDate, directHtml)
        }

        setupActions()
    }

    private fun setupActions() {
        val a = article
        val title = a?.title ?: intent.getStringExtra("title") ?: ""
        val favIcon = findViewById<TextView>(R.id.favIcon)
        val favLabel = findViewById<TextView>(R.id.favLabel)
        val commentLabel = findViewById<TextView>(R.id.commentLabel)

        fun refreshFav() {
            if (title.isEmpty()) return
            val fav = db.isFavorite(title)
            favIcon.text = if (fav) "★" else "☆"
            favLabel.text = if (fav) " 已收藏" else " 收藏"
            findViewById<TextView>(R.id.btnFav).text = if (fav) "★" else "☆"
        }
        refreshFav()

        fun toggleFav() {
            if (a == null || title.isEmpty()) {
                Toast.makeText(this, "文章数据还没加载好", Toast.LENGTH_SHORT).show()
                return
            }
            val added = db.toggleFavorite(a)
            refreshFav()
            Toast.makeText(this, if (added) "已加入收藏" else "已取消收藏", Toast.LENGTH_SHORT).show()
            // 收藏变动后同步一份到站点后台（离线时不影响本地状态）
            if (added) ApiClient.syncFavorites(this, db.getFavorites())
        }

        findViewById<TextView>(R.id.btnFav).setOnClickListener { toggleFav() }
        findViewById<android.view.View>(R.id.btnFavorite).setOnClickListener { toggleFav() }
        findViewById<android.view.View>(R.id.btnComment).setOnClickListener {
            if (title.isEmpty()) return@setOnClickListener
            startActivity(Intent(this, CommentsActivity::class.java).putExtra("title", title))
        }
        findViewById<android.view.View>(R.id.btnShare).setOnClickListener {
            val t = article?.title ?: title
            if (t.isEmpty()) return@setOnClickListener
            val send = Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_SUBJECT, t)
                putExtra(Intent.EXTRA_TEXT, "$t\n来自极安 · ${EnvConfig.host}")
            }
            startActivity(Intent.createChooser(send, "分享到"))
        }

        val count = if (title.isEmpty()) 0 else db.getComments(title).size
        commentLabel.text = if (count > 0) "评论 $count" else "评论"
    }

    override fun onResume() {
        super.onResume()
        // 从评论页回来刷新评论数
        val title = article?.title ?: intent.getStringExtra("title") ?: ""
        if (title.isNotEmpty()) {
            val count = db.getComments(title).size
            findViewById<TextView>(R.id.commentLabel)?.text = if (count > 0) "评论 $count" else "评论"
        }
    }
}
