package com.hongtian.seefox

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class CommentAdapter(
    private val items: MutableList<Map<String, String>>,
    private val showTitle: Boolean,
    private val onClick: ((Map<String, String>) -> Unit)? = null,
    private val onLongClick: ((Map<String, String>) -> Unit)? = null,
    private val onReply: ((Map<String, String>) -> Unit)? = null
) : RecyclerView.Adapter<CommentAdapter.VH>() {

    class VH(v: View) : RecyclerView.ViewHolder(v) {
        val content: TextView = v.findViewById(R.id.tvContent)
        val meta: TextView = v.findViewById(R.id.tvMeta)
        val reply: TextView = v.findViewById(R.id.replyBtn)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH =
        VH(LayoutInflater.from(parent.context).inflate(R.layout.item_comment, parent, false))

    override fun getItemCount(): Int = items.size

    override fun onBindViewHolder(h: VH, position: Int) {
        val c = items[position]
        val depth = c["depth"]?.toIntOrNull() ?: 0
        val dp = h.itemView.resources.displayMetrics.density
        val base = (16 * dp).toInt()
        val step = (20 * dp).toInt()
        // 缩进最多叠 4 级，再深就不再右移，避免窄屏把内容挤成一条
        h.itemView.setPadding(base + depth.coerceAtMost(4) * step, base, base, base)

        val replyTo = c["reply_to"] ?: ""
        h.content.text = if (depth > 0 && replyTo.isNotBlank())
            "回复 @$replyTo：${c["content"] ?: ""}" else (c["content"] ?: "")
        h.content.setTextColor(
            androidx.core.content.ContextCompat.getColor(
                h.itemView.context,
                if (depth > 0) R.color.text_secondary else R.color.text_primary
            )
        )
        val time = c["created_at"]?.toLongOrNull()?.let {
            SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.CHINA).format(Date(it))
        } ?: ""
        h.meta.text = if (showTitle) "${c["title"] ?: ""}  ·  $time"
                      else "${c["username"] ?: "我"}  ·  $time"
        onClick?.let { h.itemView.setOnClickListener { it(c) } }
        onLongClick?.let { h.itemView.setOnLongClickListener { it(c); true } }
        if (onReply != null) {
            h.reply.visibility = View.VISIBLE
            h.reply.setOnClickListener { onReply.invoke(c) }
        } else {
            h.reply.visibility = View.GONE
        }
    }

    fun submit(list: List<Map<String, String>>) {
        items.clear()
        items.addAll(list)
        notifyDataSetChanged()
    }
}

/** 单篇文章的评论区 */
class CommentsActivity : AppCompatActivity() {
    private lateinit var articleTitle: String
    private lateinit var adapter: CommentAdapter
    private lateinit var empty: TextView
    private lateinit var input: EditText
    private lateinit var replyHint: TextView
    private var replyKey: String = ""
    private var replyName: String = ""

    private fun clearReply() {
        replyKey = ""
        replyName = ""
        if (::replyHint.isInitialized) replyHint.visibility = View.GONE
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_comments)
        articleTitle = intent.getStringExtra("title") ?: ""
        findViewById<TextView>(R.id.backBtn).setOnClickListener { finish() }
        findViewById<TextView>(R.id.titleText).text = "评论 · " + articleTitle

        val recycler = findViewById<RecyclerView>(R.id.recycler)
        recycler.layoutManager = LinearLayoutManager(this)
        adapter = CommentAdapter(mutableListOf(), false, onReply = { c ->
            if ((getSharedPreferences("seefox_prefs", MODE_PRIVATE).getString("token", "") ?: "").isBlank()) {
                askLogin()
            } else {
                replyKey = c["key"] ?: ""
                replyName = c["username"] ?: "网友"
                replyHint.text = "正在回复 @" + replyName + "  ✕"
                replyHint.visibility = View.VISIBLE
                input.requestFocus()
            }
        })
        recycler.adapter = adapter
        empty = findViewById(R.id.emptyText)
        replyHint = findViewById(R.id.replyHint)
        replyHint.setOnClickListener { clearReply() }

        input = findViewById(R.id.commentInput)
        val prefs = getSharedPreferences("seefox_prefs", MODE_PRIVATE)
        if ((prefs.getString("token", "") ?: "").isBlank()) {
            input.hint = "登录账号后才能评论，点击输入框去登录"
            input.isFocusable = false
            input.isFocusableInTouchMode = false
            input.setOnClickListener { askLogin() }
        }
        findViewById<TextView>(R.id.sendBtn).setOnClickListener {
            if ((prefs.getString("token", "") ?: "").isBlank()) {
                askLogin()
                return@setOnClickListener
            }
            val text = input.text.toString().trim()
            if (text.isEmpty()) {
                Toast.makeText(this, "写点内容再发吧", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            val name = prefs.getString("nickname", "小书包") ?: "小书包"
            val pk = replyKey
            val localId = DBHelper.getInstance(this).addComment(articleTitle, text, name, pk)
            input.setText("")
            clearReply()
            load()
            Toast.makeText(this, "评论已发布", Toast.LENGTH_SHORT).show()
            // 同步到站点，失败就留在本地等下次补传
            ApiClient.postComment(this, articleTitle, text, name, pk) { remoteId ->
                if (remoteId > 0) {
                    DBHelper.getInstance(this).markCommentSynced(localId, remoteId)
                    loadRemote()
                }
            }
        }

        load()
        loadRemote()
        // 从「我的评论」点回复进来：预置回复对象
        val rk = intent.getStringExtra("reply_key").orEmpty()
        if (rk.isNotBlank()) {
            replyKey = rk
            replyName = intent.getStringExtra("reply_name").orEmpty().ifBlank { "我" }
            replyHint.text = "正在回复 @" + replyName + "  ✕"
            replyHint.visibility = View.VISIBLE
            input.requestFocus()
        }
    }

    private fun askLogin() {
        AlertDialog.Builder(this)
            .setTitle("登录后才能评论")
            .setMessage("评论会同时显示在网站文章页，需要绑定一个账号。")
            .setPositiveButton("去登录") { _, _ ->
                startActivity(android.content.Intent(this, AuthActivity::class.java))
            }
            .setNegativeButton("取消", null)
            .show()
    }

    private fun load() {
        // 本地评论也按楼层压平，离线时楼层结构同样成立
        val flat = flattenTree(DBHelper.getInstance(this).getComments(articleTitle))
        adapter.submit(flat)
        empty.visibility = if (flat.isEmpty()) View.VISIBLE else View.GONE
    }

    /** 拉站点评论（含网页评论）+ 本地待同步，按楼层压平成列表 */
    private fun loadRemote() {
        ApiClient.fetchComments(articleTitle) { arr ->
            if (arr == null) return@fetchComments
            val nodes = mutableListOf<Map<String, String>>()
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                nodes.add(mapOf(
                    "key" to o.optString("key"),
                    "parent_key" to o.optString("parent_key"),
                    "content" to o.optString("content"),
                    "username" to o.optString("nickname").ifBlank { "网友" },
                    "created_at" to o.optLong("created_at").toString()
                ))
            }
            val pending = DBHelper.getInstance(this).getUnsyncedComments()
                .filter { it["title"] == articleTitle }
                .map {
                    mapOf(
                        "key" to ("a" + (it["id"] ?: "0")),
                        "parent_key" to (it["parent_key"] ?: ""),
                        "content" to (it["content"] ?: ""),
                        "username" to (getSharedPreferences("seefox_prefs", MODE_PRIVATE)
                            .getString("nickname", "小书包") ?: "小书包") + "（待同步）",
                        "created_at" to System.currentTimeMillis().toString()
                    )
                }
            val flat = flattenTree(nodes + pending)
            adapter.submit(flat)
            empty.visibility = if (flat.isEmpty()) View.VISIBLE else View.GONE
        }
    }

    /** 按 parent_key 组成楼层，深度优先压平 */
    private fun flattenTree(nodes: List<Map<String, String>>): List<Map<String, String>> =
        flattenCommentTree(nodes)
}

/** 按 parent_key 组成楼层，深度优先压平；depth 用于缩进，reply_to 用于「回复 @谁」 */
fun flattenCommentTree(nodes: List<Map<String, String>>): List<Map<String, String>> {
    val byKey = nodes.filter { it["key"].orEmpty().isNotBlank() }.associateBy { it["key"]!! }
    val children = mutableMapOf<String, MutableList<Map<String, String>>>()
    val roots = mutableListOf<Map<String, String>>()
    for (n in nodes) {
        val p = n["parent_key"].orEmpty()
        if (p.isBlank() || !byKey.containsKey(p)) roots.add(n)
        else children.getOrPut(p) { mutableListOf() }.add(n)
    }
    val out = mutableListOf<Map<String, String>>()
    fun walk(n: Map<String, String>, depth: Int, replyTo: String) {
        if (depth > 9) return
        out.add(n + mapOf("depth" to depth.toString(), "reply_to" to replyTo))
        val kids = children[n["key"]].orEmpty().sortedBy { it["created_at"]?.toLongOrNull() ?: 0L }
        for (k in kids) walk(k, depth + 1, n["username"] ?: "")
    }
    for (r in roots.sortedBy { it["created_at"]?.toLongOrNull() ?: 0L }) walk(r, 0, "")
    return out
}

/** 「我的」页里的我的评论汇总 */
class MyCommentsActivity : AppCompatActivity() {
    private lateinit var adapter: CommentAdapter
    private lateinit var empty: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_comments)
        findViewById<TextView>(R.id.backBtn).setOnClickListener { finish() }
        findViewById<TextView>(R.id.titleText).text = "我的评论"
        findViewById<View>(R.id.inputBar).visibility = View.GONE

        val recycler = findViewById<RecyclerView>(R.id.recycler)
        recycler.layoutManager = LinearLayoutManager(this)
        empty = findViewById(R.id.emptyText)
        empty.text = "还没发过评论，打开文章底部就能写"

        adapter = CommentAdapter(
            mutableListOf(), true,
            onClick = { c ->
                val article = SoftwareNewsData.getArticleByTitle(c["title"] ?: "")
                if (article != null) {
                    ArticleOpener.open(this, article)
                } else {
                    Toast.makeText(this, "这篇已经不在当前列表里了", Toast.LENGTH_SHORT).show()
                }
            },
            onLongClick = { c ->
                AlertDialog.Builder(this)
                    .setMessage("删除这条评论？")
                    .setPositiveButton("删除") { _, _ ->
                        c["id"]?.toLongOrNull()?.let { DBHelper.getInstance(this).deleteComment(it) }
                        load()
                    }
                    .setNegativeButton("取消", null)
                    .show()
            },
            // 回复：回到这篇文章的评论区，并预置「正在回复 @谁」
            onReply = { c ->
                val title = c["title"] ?: ""
                if (title.isBlank()) {
                    Toast.makeText(this, "这条评论找不到所属文章", Toast.LENGTH_SHORT).show()
                } else {
                    startActivity(android.content.Intent(this, CommentsActivity::class.java).apply {
                        putExtra("title", title)
                        putExtra("reply_key", c["key"] ?: "")
                        putExtra("reply_name", c["username"] ?: "我")
                    })
                }
            }
        )
        recycler.adapter = adapter
        load()
    }

    private fun load() {
        val all = DBHelper.getInstance(this).getAllComments()
        if (all.isEmpty()) {
            adapter.submit(emptyList())
            empty.visibility = View.VISIBLE
            return
        }
        // 按文章分组，组内还原楼层；没有父节点的评论自然落到组内根层
        val flat = all.groupBy { it["title"] ?: "" }
            .toSortedMap()
            .flatMap { (_, group) -> flattenCommentTree(group) }
        adapter.submit(flat)
        empty.visibility = if (flat.isEmpty()) View.VISIBLE else View.GONE
    }
}
