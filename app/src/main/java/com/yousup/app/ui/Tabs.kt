package com.yousup.app.ui

import android.content.Intent
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import coil.load
import coil.transform.CircleCropTransformation
import com.yousup.app.R
import com.yousup.app.data.PageResult
import com.yousup.app.data.Repo
import com.yousup.app.data.Store

class HomeFragment : FeedFragment() {
    override val chips = Repo.kiosks
    override suspend fun load(key: String?) = Repo.kiosk(key ?: Repo.kiosks.first().first)
}

class ShortsFragment : FeedFragment() {
    override val style = Style.SHORT
    override val chips = listOf(
        "#shorts" to "Untukmu",
        "#shorts musik" to "Musik",
        "#shorts lucu" to "Lucu",
        "#shorts game" to "Game",
        "#shorts masak" to "Masakan",
        "#shorts sepak bola" to "Olahraga",
        "#shorts viral" to "Viral"
    )

    override suspend fun load(key: String?): PageResult {
        val page = Repo.search(key ?: "#shorts", "videos")
        return PageResult(page.items.map { if (it is com.yousup.app.data.Video) it.copy(isShort = true) else it }, page.next)
    }
}

class SubsFragment : FeedFragment() {
    override val style = Style.BIG
    override val emptyMessage =
        "Belum ada langganan.\nBuka sebuah channel lalu tekan SUBSCRIBE untuk melihat video terbarunya di sini."
    private var row: LinearLayout? = null
    private var shownSubs = ""

    override fun setupHeader() {
        val scroll = HorizontalScrollView(requireContext()).apply { isHorizontalScrollBarEnabled = false }
        row = LinearLayout(requireContext()).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(12, 12, 12, 12)
        }
        scroll.addView(row)
        adapter.header = scroll
        fillRow()
    }

    private fun fillRow() {
        val r = row ?: return
        r.removeAllViews()
        val subs = Store.subscriptions()
        shownSubs = subs.joinToString { it.url }
        (r.parent as? View)?.visibility = if (subs.isEmpty()) View.GONE else View.VISIBLE
        val d = resources.displayMetrics.density
        subs.forEach { c ->
            val item = LinearLayout(requireContext()).apply {
                orientation = LinearLayout.VERTICAL
                gravity = android.view.Gravity.CENTER_HORIZONTAL
                layoutParams = LinearLayout.LayoutParams((72 * d).toInt(), ViewGroup.LayoutParams.WRAP_CONTENT)
                setOnClickListener { Actions.openChannel(requireContext(), c.url, c.title) }
            }
            val img = ImageView(requireContext()).apply {
                layoutParams = LinearLayout.LayoutParams((54 * d).toInt(), (54 * d).toInt())
                load(c.avatar) { transformations(CircleCropTransformation()); placeholder(R.drawable.circle_placeholder) }
            }
            val name = TextView(requireContext()).apply {
                text = c.title
                textSize = 11f
                maxLines = 1
                ellipsize = android.text.TextUtils.TruncateAt.END
                setTextColor(resources.getColor(R.color.text2, null))
                gravity = android.view.Gravity.CENTER
            }
            item.addView(img); item.addView(name)
            r.addView(item)
        }
    }

    override fun onResume() {
        super.onResume()
        checkChanged()
    }

    override fun onHiddenChanged(hidden: Boolean) {
        super.onHiddenChanged(hidden)
        if (!hidden) checkChanged()
    }

    private fun checkChanged() {
        if (row != null && view != null && Store.subscriptions().joinToString { it.url } != shownSubs) {
            fillRow(); reload()
        }
    }

    override suspend fun load(key: String?): PageResult {
        val subs = Store.subscriptions()
        if (subs.isEmpty()) return PageResult(emptyList(), null)
        return PageResult(Repo.subscriptionFeed(subs), null)
    }
}

class LibraryFragment : androidx.fragment.app.Fragment() {
    private lateinit var box: LinearLayout

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        val scroll = androidx.core.widget.NestedScrollView(requireContext())
        box = LinearLayout(requireContext()).apply { orientation = LinearLayout.VERTICAL }
        scroll.addView(box)
        return scroll
    }

    override fun onResume() {
        super.onResume()
        build()
    }

    override fun onHiddenChanged(hidden: Boolean) {
        super.onHiddenChanged(hidden)
        if (!hidden && view != null) build()
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private fun build() {
        box.removeAllViews()
        val ctx = requireContext()
        val history = Store.history()

        box.addView(sectionTitle("Riwayat", "Lihat semua") { openList(ListActivity.MODE_HISTORY, "Riwayat") })
        if (history.isEmpty()) {
            box.addView(note("Video yang kamu tonton akan muncul di sini."))
        } else {
            val rv = RecyclerView(ctx).apply {
                layoutManager = LinearLayoutManager(ctx, LinearLayoutManager.HORIZONTAL, false)
                setPadding(dp(8), 0, dp(8), 0)
                clipToPadding = false
            }
            rv.adapter = SmallAdapter(history.take(15)) { v ->
                Actions.playVideo(ctx, v)
            }
            box.addView(rv)
        }
        box.addView(divider())
        box.addView(row(R.drawable.ic_history, "Riwayat", "${history.size} video") {
            openList(ListActivity.MODE_HISTORY, "Riwayat")
        })
        box.addView(row(R.drawable.ic_watch_later, "Tonton nanti", "${Store.watchLater().size} video") {
            openList(ListActivity.MODE_WATCH_LATER, "Tonton nanti")
        })
        box.addView(row(R.drawable.ic_subs, "Langganan", "${Store.subscriptions().size} channel") {
            startActivity(Intent(ctx, ListActivity::class.java).putExtra(ListActivity.EXTRA_MODE, ListActivity.MODE_SUBSCRIPTIONS).putExtra(ListActivity.EXTRA_TITLE, "Langganan"))
        })
        box.addView(divider())
        box.addView(sectionTitle("Playlist", "+ Playlist baru") {
            Actions.newPlaylist(ctx) { build() }
        })
        val playlists = Store.playlists()
        if (playlists.isEmpty()) box.addView(note("Belum ada playlist. Simpan video ke playlist dari menu ⋮ pada video."))
        playlists.forEach { p ->
            val r = row(R.drawable.ic_playlist_add, p.name, "${p.items.size} video") {
                startActivity(
                    Intent(ctx, ListActivity::class.java)
                        .putExtra(ListActivity.EXTRA_MODE, ListActivity.MODE_LOCAL)
                        .putExtra(ListActivity.EXTRA_ARG, p.name)
                        .putExtra(ListActivity.EXTRA_TITLE, p.name)
                )
            }
            r.setOnLongClickListener {
                com.google.android.material.dialog.MaterialAlertDialogBuilder(ctx)
                    .setTitle(p.name)
                    .setItems(arrayOf("Ganti nama", "Hapus playlist")) { _, w ->
                        if (w == 0) renamePlaylist(p.name) else {
                            Store.deletePlaylist(p.name); build()
                        }
                    }.show()
                true
            }
            box.addView(r)
        }
        box.addView(View(ctx).apply { layoutParams = LinearLayout.LayoutParams(1, dp(24)) })
    }

    private fun renamePlaylist(old: String) {
        val ctx = requireContext()
        val input = android.widget.EditText(ctx).apply { setText(old); setSingleLine() }
        val wrap = android.widget.FrameLayout(ctx).apply { setPadding(dp(20), dp(8), dp(20), 0); addView(input) }
        com.google.android.material.dialog.MaterialAlertDialogBuilder(ctx)
            .setTitle("Ganti nama")
            .setView(wrap)
            .setPositiveButton("Simpan") { _, _ -> Store.renamePlaylist(old, input.text.toString().trim()); build() }
            .setNegativeButton("Batal", null)
            .show()
    }

    private fun openList(mode: String, title: String) {
        startActivity(
            Intent(requireContext(), ListActivity::class.java)
                .putExtra(ListActivity.EXTRA_MODE, mode)
                .putExtra(ListActivity.EXTRA_TITLE, title)
        )
    }

    private fun sectionTitle(title: String, action: String, onAction: () -> Unit): View {
        val ctx = requireContext()
        return LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = android.view.Gravity.CENTER_VERTICAL
            setPadding(dp(16), dp(14), dp(8), dp(8))
            addView(TextView(ctx).apply {
                text = title; textSize = 18f
                setTypeface(typeface, android.graphics.Typeface.BOLD)
                setTextColor(resources.getColor(R.color.text, null))
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            })
            addView(TextView(ctx).apply {
                text = action; textSize = 14f
                setTextColor(resources.getColor(R.color.accent, null))
                setPadding(dp(10), dp(6), dp(10), dp(6))
                setOnClickListener { onAction() }
            })
        }
    }

    private fun note(text: String) = TextView(requireContext()).apply {
        this.text = text; textSize = 13f
        setTextColor(resources.getColor(R.color.text2, null))
        setPadding(dp(16), 0, dp(16), dp(8))
    }

    private fun divider() = View(requireContext()).apply {
        setBackgroundColor(resources.getColor(R.color.placeholder, null))
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 1).apply { topMargin = dp(8); bottomMargin = dp(4) }
    }

    private fun row(icon: Int, title: String, sub: String, onClick: () -> Unit): View {
        val v = layoutInflater.inflate(R.layout.item_library_row, box, false)
        v.findViewById<ImageView>(R.id.icon).setImageResource(icon)
        v.findViewById<TextView>(R.id.title).text = title
        v.findViewById<TextView>(R.id.subtitle).text = sub
        v.setOnClickListener { onClick() }
        return v
    }
}

/** Kartu kecil horizontal untuk riwayat di Pustaka. */
class SmallAdapter(
    private val items: List<com.yousup.app.data.Video>,
    private val onClick: (com.yousup.app.data.Video) -> Unit
) : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder =
        object : RecyclerView.ViewHolder(
            LayoutInflater.from(parent.context).inflate(R.layout.item_video_small, parent, false)
        ) {}

    override fun getItemCount() = items.size

    override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
        val v = items[position]
        val iv = holder.itemView
        iv.findViewById<ImageView>(R.id.thumb).load(v.thumb) { placeholder(R.color.placeholder) }
        iv.findViewById<TextView>(R.id.title).text = v.title
        iv.findViewById<TextView>(R.id.subtitle).text = v.uploader
        iv.findViewById<TextView>(R.id.badge).text = Fmt.duration(v.duration)
        iv.setOnClickListener { onClick(v) }
    }
}
