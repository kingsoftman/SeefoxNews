package com.hongtian.seefox

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import com.bumptech.glide.Glide

class ArticleListAdapter(
    private val items: MutableList<SoftwareArticle>,
    private val onClick: (SoftwareArticle) -> Unit,
    private val onLongClick: ((SoftwareArticle) -> Unit)? = null
) : RecyclerView.Adapter<ArticleListAdapter.VH>() {

    class VH(v: View) : RecyclerView.ViewHolder(v) {
        val thumb: ImageView = v.findViewById(R.id.imgThumb)
        val title: TextView = v.findViewById(R.id.tvTitle)
        val meta: TextView = v.findViewById(R.id.tvMeta)
        val close: TextView = v.findViewById(R.id.btnClose)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
        return VH(LayoutInflater.from(parent.context).inflate(R.layout.item_news, parent, false))
    }

    override fun getItemCount(): Int = items.size

    override fun onBindViewHolder(h: VH, position: Int) {
        val a = items[position]
        h.title.text = a.title
        h.meta.text = "${a.category} · ${a.date}"
        h.close.visibility = View.GONE
        Glide.with(h.itemView).load(a.cover)
            .override(240, 240)
            .placeholder(R.color.divider)
            .into(h.thumb)
        h.itemView.setOnClickListener { onClick(a) }
        h.itemView.setOnLongClickListener {
            onLongClick?.invoke(a)
            onLongClick != null
        }
    }

    fun removeAt(title: String) {
        val i = items.indexOfFirst { it.title == title }
        if (i >= 0) {
            items.removeAt(i)
            notifyItemRemoved(i)
        }
    }

    fun clear() {
        items.clear()
        notifyDataSetChanged()
    }

    fun submit(list: List<SoftwareArticle>) {
        items.clear()
        items.addAll(list)
        notifyDataSetChanged()
    }
}
