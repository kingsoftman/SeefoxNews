package com.hongtian.seefox

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import android.widget.Toast
import androidx.fragment.app.Fragment
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** 消息中心：站点公告 + 本地提醒（新文章、我的评论同步结果等） */
class MessagesFragment : Fragment() {

    private lateinit var adapter: MsgAdapter
    private lateinit var empty: TextView

    private inner class MsgAdapter(val items: MutableList<Map<String, String>>) :
        RecyclerView.Adapter<MsgAdapter.VH>() {
        inner class VH(v: View) : RecyclerView.ViewHolder(v) {
            val title: TextView = v.findViewById(R.id.tvContent)
            val body: TextView = v.findViewById(R.id.tvMeta)
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH =
            VH(LayoutInflater.from(parent.context).inflate(R.layout.item_comment, parent, false))

        override fun getItemCount() = items.size

        override fun onBindViewHolder(h: VH, position: Int) {
            val n = items[position]
            val unread = n["is_read"] == "0"
            h.title.text = (if (unread) "● " else "") + (n["title"] ?: "")
            val time = n["created_at"]?.toLongOrNull()?.let {
                SimpleDateFormat("MM-dd HH:mm", Locale.CHINA).format(Date(it))
            } ?: ""
            h.body.text = listOfNotNull(n["content"]?.takeIf { it.isNotBlank() }, time)
                .joinToString("  ·  ")
            h.itemView.setOnClickListener { openNotice(n) }
        }

        fun submit(list: List<Map<String, String>>) {
            items.clear(); items.addAll(list); notifyDataSetChanged()
        }
    }

    override fun onCreateView(i: LayoutInflater, c: ViewGroup?, s: Bundle?): View {
        val v = i.inflate(R.layout.fragment_messages, c, false)
        empty = v.findViewById(R.id.emptyText)
        val recycler = v.findViewById<RecyclerView>(R.id.recycler)
        recycler.layoutManager = LinearLayoutManager(requireContext())
        adapter = MsgAdapter(mutableListOf())
        recycler.adapter = adapter
        load()
        return v
    }

    private fun load() {
        show(DBHelper.getInstance(requireContext()).getNotices())
        ApiClient.fetchNotices { arr ->
            if (!isAdded || arr == null) return@fetchNotices
            val remote = mutableListOf<Map<String, String>>()
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                remote.add(mapOf(
                    "id" to "r" + o.optLong("id"),
                    "title" to o.optString("title"),
                    "content" to o.optString("content"),
                    "link" to o.optString("link"),
                    "type" to "site",
                    "created_at" to o.optLong("created_at").toString(),
                    "is_read" to "1"
                ))
            }
            show(remote + DBHelper.getInstance(requireContext()).getNotices())
        }
    }

    private fun show(list: List<Map<String, String>>) {
        adapter.submit(list)
        empty.visibility = if (list.isEmpty()) View.VISIBLE else View.GONE
        if (list.isNotEmpty()) DBHelper.getInstance(requireContext()).markNoticesRead()
    }

    private fun openNotice(n: Map<String, String>) {
        val link = n["link"].orEmpty()
        if (link.isBlank()) return
        val article = SoftwareNewsData.getArticleByTitle(link)
        if (article != null) {
            ArticleOpener.open(requireContext(), article)
        } else if (link.startsWith("http")) {
            runCatching { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(link))) }
        } else {
            Toast.makeText(context, "这条消息没有可打开的内容", Toast.LENGTH_SHORT).show()
        }
    }
}
