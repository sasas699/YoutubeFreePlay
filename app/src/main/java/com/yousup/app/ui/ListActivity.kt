package com.yousup.app.ui

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.widget.PopupMenu
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.yousup.app.R
import com.yousup.app.data.Entry
import com.yousup.app.data.PageResult
import com.yousup.app.data.Repo
import com.yousup.app.data.Store
import com.yousup.app.data.Video
import com.yousup.app.player.PlayerHub
import kotlinx.coroutines.launch

/** Riwayat, Tonton nanti, playlist lokal, playlist YouTube, dan daftar langganan. */
class ListActivity : AppCompatActivity() {
    private lateinit var adapter: EntryAdapter
    private lateinit var list: RecyclerView
    private lateinit var refresh: SwipeRefreshLayout
    private lateinit var empty: TextView
    private lateinit var header: View
    private lateinit var mode: String
    private var arg: String = ""
    private var next: (suspend () -> PageResult)? = null
    private var loadingMore = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_list)
        mode = intent.getStringExtra(EXTRA_MODE) ?: MODE_HISTORY
        arg = intent.getStringExtra(EXTRA_ARG) ?: ""
        findViewById<TextView>(R.id.screenTitle).text = intent.getStringExtra(EXTRA_TITLE) ?: ""
        findViewById<View>(R.id.btnBack).setOnClickListener { finish() }
        list = findViewById(R.id.list)
        refresh = findViewById(R.id.refresh)
        empty = findViewById(R.id.empty)
        refresh.setColorSchemeResources(R.color.accent)
        refresh.isEnabled = mode == MODE_REMOTE

        adapter = EntryAdapter(Style.ROW, { e, _ ->
            if (e is Video && mode != MODE_HISTORY) Actions.open(this, e, adapter.items)
            else Actions.open(this, e)
        }) { e, anchor, _ ->
            val remove: (() -> Unit)? = when (mode) {
                MODE_HISTORY -> ({ Store.removeHistory(e.url); reloadLocal() })
                MODE_WATCH_LATER -> ({ Store.removeWatchLater(e.url); reloadLocal() })
                MODE_LOCAL -> ({ Store.removeFromPlaylist(arg, e.url); reloadLocal() })
                else -> null
            }
            Actions.menu(this, e, anchor, if (mode == MODE_HISTORY) null else adapter.items, remove)
        }
        list.layoutManager = LinearLayoutManager(this)
        header = LayoutInflater.from(this).inflate(R.layout.list_header, list, false)
        if (mode != MODE_SUBSCRIPTIONS) adapter.header = header
        header.findViewById<View>(R.id.btnPlayAll).setOnClickListener { playAll(false, false) }
        header.findViewById<View>(R.id.btnShuffle).setOnClickListener { playAll(true, false) }
        header.findViewById<View>(R.id.btnBg).setOnClickListener { playAll(false, true) }

        list.layoutManager = LinearLayoutManager(this)
        list.adapter = adapter
        list.onNearEnd { loadMore() }

        val action = findViewById<View>(R.id.btnAction)
        if (mode == MODE_HISTORY || mode == MODE_LOCAL || mode == MODE_REMOTE) {
            action.visibility = View.VISIBLE
            action.setOnClickListener { showMenu(it) }
        }

        if (mode == MODE_REMOTE) {
            refresh.setOnRefreshListener { loadRemote() }
            loadRemote()
        }
    }

    override fun onResume() {
        super.onResume()
        if (mode != MODE_REMOTE) reloadLocal()
    }

    private fun showMenu(anchor: View) {
        val pm = PopupMenu(this, anchor)
        when (mode) {
            MODE_HISTORY -> pm.menu.add(0, 1, 0, "Hapus semua riwayat")
            MODE_LOCAL -> { pm.menu.add(0, 2, 0, "Hapus playlist") }
            MODE_REMOTE -> { pm.menu.add(0, 3, 0, "Bagikan") }
        }
        pm.setOnMenuItemClickListener {
            when (it.itemId) {
                1 -> MaterialAlertDialogBuilder(this)
                    .setTitle("Hapus semua riwayat tontonan?")
                    .setPositiveButton("Hapus") { _, _ -> Store.clearHistory(); reloadLocal() }
                    .setNegativeButton("Batal", null).show()
                2 -> MaterialAlertDialogBuilder(this)
                    .setTitle("Hapus playlist \"$arg\"?")
                    .setPositiveButton("Hapus") { _, _ -> Store.deletePlaylist(arg); finish() }
                    .setNegativeButton("Batal", null).show()
                3 -> Actions.share(this, findViewById<TextView>(R.id.screenTitle).text.toString(), arg)
            }
            true
        }
        pm.show()
    }

    private fun localItems(): List<Entry> = when (mode) {
        MODE_HISTORY -> Store.history()
        MODE_WATCH_LATER -> Store.watchLater()
        MODE_LOCAL -> Store.playlist(arg)?.items ?: emptyList()
        MODE_SUBSCRIPTIONS -> Store.subscriptions()
        else -> emptyList()
    }

    private fun reloadLocal() {
        val items = localItems()
        adapter.set(items)
        header.findViewById<TextView>(R.id.hInfo).text = "${items.size} video"
        empty.text = when (mode) {
            MODE_HISTORY -> "Belum ada riwayat tontonan."
            MODE_WATCH_LATER -> "Belum ada video. Simpan video dari menu ⋮ → Simpan ke Tonton nanti."
            MODE_SUBSCRIPTIONS -> "Belum ada langganan."
            else -> "Playlist ini masih kosong."
        }
        empty.visibility = if (items.isEmpty()) View.VISIBLE else View.GONE
    }

    private fun loadRemote() {
        refresh.isRefreshing = true
        lifecycleScope.launch {
            try {
                val (info, page) = Repo.playlist(arg)
                findViewById<TextView>(R.id.screenTitle).text = info.name
                header.findViewById<TextView>(R.id.hInfo).text =
                    Fmt.join(info.uploaderName, if (info.streamCount >= 0) "${info.streamCount} video" else null)
                adapter.set(page.items)
                next = page.next
                if (intent.getBooleanExtra(EXTRA_AUTOPLAY_BG, false)) {
                    intent.removeExtra(EXTRA_AUTOPLAY_BG)
                    playAll(false, true)
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                empty.text = "Gagal memuat playlist."
                empty.visibility = View.VISIBLE
            } finally {
                refresh.isRefreshing = false
            }
        }
    }

    private fun loadMore() {
        val n = next ?: return
        if (loadingMore) return
        loadingMore = true
        adapter.loadingMore = true
        lifecycleScope.launch {
            try {
                val page = n()
                next = page.next
                adapter.loadingMore = false
                adapter.add(page.items.filter { p -> adapter.items.none { it.url == p.url } })
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (_: Exception) {
                adapter.loadingMore = false
            } finally {
                loadingMore = false
            }
        }
    }

    private fun playAll(shuffle: Boolean, background: Boolean) {
        val videos = adapter.items.filterIsInstance<Video>()
        if (videos.isEmpty()) return
        val ordered = if (shuffle) videos.shuffled() else videos
        if (background) Actions.playBackground(this, ordered.first(), ordered)
        else Actions.playVideo(this, ordered.first(), ordered)
        if (shuffle && !Store.shuffle) PlayerHub.toggleShuffle()
    }

    companion object {
        const val EXTRA_MODE = "mode"
        const val EXTRA_ARG = "arg"
        const val EXTRA_TITLE = "title"
        const val EXTRA_AUTOPLAY_BG = "autoplay_bg"
        const val MODE_HISTORY = "history"
        const val MODE_WATCH_LATER = "watch_later"
        const val MODE_LOCAL = "local"
        const val MODE_REMOTE = "remote"
        const val MODE_SUBSCRIPTIONS = "subs"
    }
}
