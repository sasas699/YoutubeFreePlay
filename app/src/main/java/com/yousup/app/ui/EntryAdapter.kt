package com.yousup.app.ui

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import coil.load
import coil.transform.CircleCropTransformation
import com.yousup.app.R
import com.yousup.app.data.ChannelEntry
import com.yousup.app.data.Entry
import com.yousup.app.data.PlaylistEntry
import com.yousup.app.data.Video

enum class Style { BIG, ROW, SHORT }

/** Daftar video / channel / playlist yang dipakai di semua layar. */
class EntryAdapter(
    private val style: Style,
    private val onClick: (Entry, Int) -> Unit,
    private val onMenu: ((Entry, View, Int) -> Unit)? = null
) : RecyclerView.Adapter<RecyclerView.ViewHolder>() {

    val items = mutableListOf<Entry>()
    var header: View? = null
        set(v) { field = v; notifyDataSetChanged() }
    var loadingMore = false
        set(v) {
            if (field == v) return
            field = v
            if (v) notifyItemInserted(itemCount - 1) else notifyItemRemoved(itemCount)
        }
    var highlightUrl: String? = null

    private val headerCount get() = if (header != null) 1 else 0

    fun set(list: List<Entry>) {
        items.clear(); items.addAll(list); notifyDataSetChanged()
    }

    fun add(list: List<Entry>) {
        val start = headerCount + items.size
        items.addAll(list)
        notifyItemRangeInserted(start, list.size)
    }

    fun entryIndex(position: Int) = position - headerCount

    override fun getItemCount() = headerCount + items.size + if (loadingMore) 1 else 0

    override fun getItemViewType(position: Int): Int {
        if (header != null && position == 0) return T_HEADER
        val i = position - headerCount
        if (i >= items.size) return T_LOADING
        return when (val e = items[i]) {
            is Video -> when {
                style == Style.SHORT -> T_SHORT
                style == Style.BIG && !e.isShort -> T_BIG
                else -> T_ROW
            }
            is ChannelEntry -> T_CHANNEL
            is PlaylistEntry -> T_PLAYLIST
        }
    }

    fun isFullSpan(position: Int) = getItemViewType(position).let { it != T_SHORT }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
        if (viewType == T_HEADER) {
            val h = header!!
            (h.parent as? ViewGroup)?.removeView(h)
            h.layoutParams = RecyclerView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            )
            return object : RecyclerView.ViewHolder(h) {}
        }
        val layout = when (viewType) {
            T_BIG -> R.layout.item_video_big
            T_ROW -> R.layout.item_video_row
            T_SHORT -> R.layout.item_short
            T_CHANNEL -> R.layout.item_channel
            T_PLAYLIST -> R.layout.item_playlist
            else -> R.layout.item_loading
        }
        val v = LayoutInflater.from(parent.context).inflate(layout, parent, false)
        return Holder(v)
    }

    override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
        if (holder !is Holder) return
        val i = position - headerCount
        val e = items.getOrNull(i) ?: return
        holder.bind(e)
        holder.itemView.setOnClickListener { onClick(e, i) }
        val more = holder.itemView.findViewById<View?>(R.id.more)
        if (onMenu != null) {
            more?.visibility = View.VISIBLE
            more?.setOnClickListener { onMenu.invoke(e, it, i) }
            holder.itemView.setOnLongClickListener { onMenu.invoke(e, more ?: it, i); true }
        } else {
            more?.visibility = View.GONE
        }
        holder.itemView.isActivated = e.url == highlightUrl
    }

    private class Holder(v: View) : RecyclerView.ViewHolder(v) {
        val thumb: ImageView? = v.findViewById(R.id.thumb)
        val avatar: ImageView? = v.findViewById(R.id.avatar)
        val title: TextView? = v.findViewById(R.id.title)
        val sub: TextView? = v.findViewById(R.id.subtitle)
        val badge: TextView? = v.findViewById(R.id.badge)

        fun bind(e: Entry) {
            title?.text = e.title
            when (e) {
                is Video -> {
                    thumb?.load(e.thumb) { crossfade(true); placeholder(R.color.placeholder) }
                    avatar?.let {
                        if (e.uploaderAvatar.isNotEmpty()) {
                            it.visibility = View.VISIBLE
                            it.load(e.uploaderAvatar) {
                                transformations(CircleCropTransformation()); placeholder(R.drawable.circle_placeholder)
                            }
                        } else it.setImageResource(R.drawable.circle_placeholder)
                    }
                    badge?.let {
                        val d = if (e.isLive) "LIVE" else Fmt.duration(e.duration)
                        it.text = d
                        it.visibility = if (d.isEmpty()) View.GONE else View.VISIBLE
                        it.setBackgroundResource(if (e.isLive) R.drawable.badge_live else R.drawable.badge)
                    }
                    sub?.text = if (itemViewType == T_ROW)
                        e.uploader + "\n" + Fmt.join(Fmt.views(e.views), e.date)
                    else if (itemViewType == T_SHORT) Fmt.views(e.views)
                    else Fmt.join(e.uploader, Fmt.views(e.views), e.date)
                }
                is ChannelEntry -> {
                    avatar?.load(e.avatar) {
                        transformations(CircleCropTransformation()); placeholder(R.drawable.circle_placeholder)
                    }
                    sub?.text = Fmt.join(Fmt.subs(e.subscribers), if (e.videos >= 0) "${Fmt.count(e.videos)} video" else null)
                }
                is PlaylistEntry -> {
                    thumb?.load(e.thumb) { crossfade(true); placeholder(R.color.placeholder) }
                    badge?.text = if (e.count >= 0) "${e.count} video" else "Playlist"
                    sub?.text = Fmt.join(e.uploader, "Playlist")
                }
            }
        }
    }

    companion object {
        const val T_HEADER = 0
        const val T_BIG = 1
        const val T_ROW = 2
        const val T_SHORT = 3
        const val T_CHANNEL = 4
        const val T_PLAYLIST = 5
        const val T_LOADING = 6
    }
}

/** Memuat halaman berikutnya otomatis saat daftar digulir ke bawah. */
fun RecyclerView.onNearEnd(block: () -> Unit) {
    addOnScrollListener(object : RecyclerView.OnScrollListener() {
        override fun onScrolled(rv: RecyclerView, dx: Int, dy: Int) {
            if (dy <= 0) return
            val lm = rv.layoutManager ?: return
            val last = when (lm) {
                is androidx.recyclerview.widget.LinearLayoutManager -> lm.findLastVisibleItemPosition()
                else -> return
            }
            if (last >= lm.itemCount - 5) block()
        }
    })
}
