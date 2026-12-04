package com.hongtian.seefox

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** 「我的」页的下载记录（目前记录壁纸 / 相册图片的保存） */
class DownloadsActivity : AppCompatActivity() {

    private class VH(v: View) : RecyclerView.ViewHolder(v) {
        val content: TextView = v.findViewById(R.id.tvContent)
        val meta: TextView = v.findViewById(R.id.tvMeta)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_comments)
        findViewById<TextView>(R.id.backBtn).setOnClickListener { finish() }
        findViewById<TextView>(R.id.titleText).text = "下载记录"
        findViewById<View>(R.id.inputBar).visibility = View.GONE

        val empty = findViewById<TextView>(R.id.emptyText)
        empty.text = "还没有下载记录，在娱乐页长按图片保存后会记在这里"

        val items = DBHelper.getInstance(this).getDownloads()
        val recycler = findViewById<RecyclerView>(R.id.recycler)
        recycler.layoutManager = LinearLayoutManager(this)
        recycler.adapter = object : RecyclerView.Adapter<VH>() {
            override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH =
                VH(LayoutInflater.from(parent.context).inflate(R.layout.item_comment, parent, false))

            override fun getItemCount() = items.size

            override fun onBindViewHolder(h: VH, position: Int) {
                val d = items[position]
                h.content.text = d["title"] ?: d["url"].orEmpty()
                val time = d["created_at"]?.toLongOrNull()?.let {
                    SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.CHINA).format(Date(it))
                } ?: ""
                h.meta.text = "已保存  ·  $time"
            }
        }
        empty.visibility = if (items.isEmpty()) View.VISIBLE else View.GONE
    }
}
