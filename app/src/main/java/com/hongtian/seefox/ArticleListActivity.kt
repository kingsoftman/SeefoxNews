package com.hongtian.seefox

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView

/** 打开文章详情，统一带上完整内容，避免只传 id 导致空白页 */
object ArticleOpener {
    fun open(context: Context, a: SoftwareArticle) {
        context.startActivity(Intent(context, SoftwareDetailActivity::class.java).apply {
            putExtra("title", a.title)
            putExtra("category", a.category)
            putExtra("date", a.date)
            putExtra("html", a.htmlContent)
        })
    }
}

abstract class BaseArticleListActivity : AppCompatActivity() {
    protected abstract val pageTitle: String
    protected abstract val emptyHint: String
    protected abstract val actionText: String
    protected abstract fun loadItems(): List<SoftwareArticle>
    protected abstract fun onAction()
    protected open fun onItemLongClick(a: SoftwareArticle) {}

    private lateinit var adapter: ArticleListAdapter
    private lateinit var emptyText: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_article_list)
        findViewById<TextView>(R.id.backBtn).setOnClickListener { finish() }
        findViewById<TextView>(R.id.titleText).text = pageTitle
        val action = findViewById<TextView>(R.id.actionBtn)
        action.text = actionText
        action.setOnClickListener { onAction() }
        emptyText = findViewById(R.id.emptyText)
        emptyText.text = emptyHint

        val recycler = findViewById<RecyclerView>(R.id.recycler)
        recycler.layoutManager = LinearLayoutManager(this)
        adapter = ArticleListAdapter(loadItems().toMutableList(),
            onClick = { ArticleOpener.open(this, it) },
            onLongClick = { onItemLongClick(it) })
        recycler.adapter = adapter
        refreshEmpty()
    }

    protected fun refreshEmpty() {
        emptyText.visibility = if (adapter.itemCount == 0) android.view.View.VISIBLE else android.view.View.GONE
    }

    protected fun removeFromList(title: String) {
        adapter.removeAt(title)
        refreshEmpty()
    }

    /** 数据有变化（比如从服务端拉回来）时整体刷新列表 */
    protected fun reloadItems() {
        adapter.submit(loadItems())
        refreshEmpty()
    }

    protected fun confirm(title: String, message: String, onOk: () -> Unit) {
        AlertDialog.Builder(this).setTitle(title).setMessage(message)
            .setPositiveButton("确定") { _, _ -> onOk() }
            .setNegativeButton("取消", null)
            .show()
    }
}

class FavoritesActivity : BaseArticleListActivity() {
    override val pageTitle = "我的收藏"
    override val emptyHint = "还没有收藏，去列表里长按或点详情页的 ☆ 收藏"
    override val actionText = "清空"
    override fun loadItems() = DBHelper.getInstance(this).getFavorites()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        pullFromServer()
    }

    /** 从站点拉回这台设备的收藏，本地缺的补进来，再整体回传一次做双向对齐 */
    private fun pullFromServer() {
        ApiClient.fetchFavorites(this) { arr ->
            if (arr == null) return@fetchFavorites
            val db = DBHelper.getInstance(this)
            var changed = false
            for (i in 0 until arr.length()) {
                val title = arr.optJSONObject(i)?.optString("title") ?: continue
                if (title.isBlank() || db.isFavorite(title)) continue
                val article = SoftwareNewsData.getArticleByTitle(title) ?: continue
                db.toggleFavorite(article)
                changed = true
            }
            if (changed) {
                reloadItems()
                ApiClient.syncFavorites(this, db.getFavorites())
            }
        }
    }

    override fun onAction() {
        if (DBHelper.getInstance(this).countFavorites() == 0) {
            Toast.makeText(this, "还没有收藏", Toast.LENGTH_SHORT).show()
            return
        }
        confirm("清空收藏", "确定删除全部收藏吗？") {
            DBHelper.getInstance(this).clearFavorites()
            finish()
        }
    }

    override fun onItemLongClick(a: SoftwareArticle) {
        AlertDialog.Builder(this).setTitle(a.title)
            .setMessage("要取消收藏这篇文章吗？")
            .setPositiveButton("取消收藏") { _, _ ->
                DBHelper.getInstance(this).removeFavorite(a.title)
                removeFromList(a.title)
            }
            .setNegativeButton("返回", null)
            .show()
    }
}

class HistoryActivity : BaseArticleListActivity() {
    override val pageTitle = "浏览历史"
    override val emptyHint = "还没有浏览记录，打开一篇资讯就会自动记下"
    override val actionText = "清空"
    override fun loadItems() = DBHelper.getInstance(this).getHistory()

    override fun onAction() {
        if (DBHelper.getInstance(this).countHistory() == 0) {
            Toast.makeText(this, "还没有浏览记录", Toast.LENGTH_SHORT).show()
            return
        }
        confirm("清空浏览历史", "确定清空全部浏览记录吗？") {
            DBHelper.getInstance(this).clearHistory()
            finish()
        }
    }

    override fun onItemLongClick(a: SoftwareArticle) {
        AlertDialog.Builder(this).setTitle(a.title)
            .setMessage("删除这条浏览记录？")
            .setPositiveButton("删除") { _, _ ->
                DBHelper.getInstance(this).deleteHistory(a.title)
                removeFromList(a.title)
            }
            .setNegativeButton("返回", null)
            .show()
    }
}
