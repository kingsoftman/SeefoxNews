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
    private val onLongClick: ((Map<String, String>) -> Unit)? = null
) : RecyclerView.Adapter<CommentAdapter.VH>() {

    class VH(v: View) : RecyclerView.ViewHolder(v) {
        val content: TextView = v.findViewById(R.id.tvContent)
        val meta: TextView = v.findViewById(R.id.tvMeta)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH =
        VH(LayoutInflater.from(parent.context).inflate(R.layout.item_comment, parent, false))

    override fun getItemCount(): Int = items.size

    override fun onBindViewHolder(h: VH, position: Int) {
        val c = items[position]
        h.content.text = c["content"] ?: ""
        val time = c["created_at"]?.toLongOrNull()?.let {
            SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.CHINA).format(Date(it))
        } ?: ""
        h.meta.text = if (showTitle) "${c["title"] ?: ""}  ·  $time" else "${c["username"] ?: "我"}  ·  $time"
        onClick?.let { h.itemView.setOnClickListener { it(c) } }
        onLongClick?.let { h.itemView.setOnLongClickListener { it(c); true } }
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

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_comments)
        articleTitle = intent.getStringExtra("title") ?: ""
        findViewById<TextView>(R.id.backBtn).setOnClickListener { finish() }
        findViewById<TextView>(R.id.titleText).text = "评论 · " + articleTitle

        val recycler = findViewById<RecyclerView>(R.id.recycler)
        recycler.layoutManager = LinearLayoutManager(this)
        adapter = CommentAdapter(mutableListOf(), false)
        recycler.adapter = adapter
        empty = findViewById(R.id.emptyText)

        input = findViewById(R.id.commentInput)
        findViewById<TextView>(R.id.sendBtn).setOnClickListener {
            val text = input.text.toString().trim()
            if (text.isEmpty()) {
                Toast.makeText(this, "写点内容再发吧", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            val name = getSharedPreferences("seefox_prefs", MODE_PRIVATE).getString("nickname", "小书包") ?: "小书包"
            DBHelper.getInstance(this).addComment(articleTitle, text, name)
            input.setText("")
            load()
            Toast.makeText(this, "评论已发布", Toast.LENGTH_SHORT).show()
        }

        load()
    }

    private fun load() {
        val list = DBHelper.getInstance(this).getComments(articleTitle)
        adapter.submit(list)
        empty.visibility = if (list.isEmpty()) View.VISIBLE else View.GONE
    }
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
            }
        )
        recycler.adapter = adapter
        load()
    }

    private fun load() {
        val list = DBHelper.getInstance(this).getAllComments()
        adapter.submit(list)
        empty.visibility = if (list.isEmpty()) View.VISIBLE else View.GONE
    }
}
