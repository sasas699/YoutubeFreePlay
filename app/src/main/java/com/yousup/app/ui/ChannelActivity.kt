package com.yousup.app.ui

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.widget.ImageView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout
import coil.load
import coil.transform.CircleCropTransformation
import com.google.android.material.button.MaterialButton
import com.google.android.material.chip.Chip
import com.google.android.material.chip.ChipGroup
import com.yousup.app.R
import com.yousup.app.data.ChannelEntry
import com.yousup.app.data.PageResult
import com.yousup.app.data.Repo
import com.yousup.app.data.Store
import com.yousup.app.data.bestImage
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import org.schabi.newpipe.extractor.channel.ChannelInfo
import org.schabi.newpipe.extractor.linkhandler.ListLinkHandler

class ChannelActivity : AppCompatActivity() {
    private lateinit var adapter: EntryAdapter
    private lateinit var list: RecyclerView
    private lateinit var refresh: SwipeRefreshLayout
    private lateinit var header: View
    private var info: ChannelInfo? = null
    private var tab: ListLinkHandler? = null
    private var next: (suspend () -> PageResult)? = null
    private var loadingMore = false
    private var tabJob: Job? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_list)
        val url = intent.getStringExtra(EXTRA_URL) ?: run { finish(); return }
        findViewById<TextView>(R.id.screenTitle).text = intent.getStringExtra(EXTRA_NAME) ?: ""
        findViewById<View>(R.id.btnBack).setOnClickListener { finish() }
        list = findViewById(R.id.list)
        refresh = findViewById(R.id.refresh)
        refresh.setColorSchemeResources(R.color.accent)
        list.layoutManager = LinearLayoutManager(this)
        header = LayoutInflater.from(this).inflate(R.layout.channel_header, list, false)
        adapter = EntryAdapter(Style.ROW, { e, _ -> Actions.open(this, e, null) }) { e, anchor, _ ->
            Actions.menu(this, e, anchor, adapter.items)
        }
        adapter.header = header
        list.layoutManager = LinearLayoutManager(this)
        list.adapter = adapter
        list.onNearEnd { loadMore() }
        refresh.setOnRefreshListener { load(url) }
        header.visibility = View.INVISIBLE
        val action = findViewById<View>(R.id.btnAction)
        action.visibility = View.VISIBLE
        action.setOnClickListener { Actions.share(this, info?.name ?: "", url) }
        load(url)
    }

    private fun load(url: String) {
        refresh.isRefreshing = true
        lifecycleScope.launch {
            try {
                val c = Repo.channel(url)
                info = c
                showHeader(c)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                val empty = findViewById<TextView>(R.id.empty)
                empty.text = "Gagal memuat channel."
                empty.visibility = View.VISIBLE
            } finally {
                refresh.isRefreshing = false
            }
        }
    }

    private fun showHeader(c: ChannelInfo) {
        header.visibility = View.VISIBLE
        findViewById<TextView>(R.id.screenTitle).text = c.name
        header.findViewById<TextView>(R.id.cName).text = c.name
        header.findViewById<TextView>(R.id.cSubs).text = Fmt.subs(c.subscriberCount)
        header.findViewById<TextView>(R.id.cDesc).apply {
            text = c.description ?: ""
            visibility = if (c.description.isNullOrBlank()) View.GONE else View.VISIBLE
            setOnClickListener { maxLines = if (maxLines == 2) 40 else 2 }
        }
        val avatar = bestImage(c.avatars, small = true)
        header.findViewById<ImageView>(R.id.cAvatar).load(avatar) {
            transformations(CircleCropTransformation()); placeholder(R.drawable.circle_placeholder)
        }
        val banner = bestImage(c.banners)
        header.findViewById<ImageView>(R.id.banner).apply {
            visibility = if (banner.isEmpty()) View.GONE else View.VISIBLE
            load(banner)
        }
        val entry = ChannelEntry(c.url, c.name, avatar, c.subscriberCount)
        val sub = header.findViewById<MaterialButton>(R.id.cSubscribe)
        fun paint() {
            val on = Store.isSubscribed(c.url)
            sub.text = if (on) "Disubscribe" else "Subscribe"
            sub.alpha = if (on) 0.6f else 1f
        }
        paint()
        sub.setOnClickListener { Store.toggleSubscription(entry); paint() }

        val group = header.findViewById<ChipGroup>(R.id.cTabs)
        group.removeAllViews()
        val names = mapOf(
            "videos" to "Video", "shorts" to "Shorts", "livestreams" to "Live",
            "playlists" to "Playlist", "podcasts" to "Podcast", "albums" to "Album", "tracks" to "Lagu"
        )
        val tabs = c.tabs.filter { names.containsKey(it.contentFilters.firstOrNull()) }
        tabs.forEachIndexed { i, t ->
            val chip = Chip(this).apply {
                text = names[t.contentFilters.first()]
                isCheckable = true; isCheckedIconVisible = false
                id = View.generateViewId()
                setOnClickListener { openTab(t) }
            }
            group.addView(chip)
            if (i == 0) chip.isChecked = true
        }
        tabs.firstOrNull()?.let { openTab(it) }
    }

    private fun openTab(t: ListLinkHandler) {
        tab = t
        tabJob?.cancel()
        next = null
        adapter.set(emptyList())
        adapter.loadingMore = true
        tabJob = lifecycleScope.launch {
            try {
                val page = Repo.channelTab(t)
                adapter.loadingMore = false
                val isShorts = t.contentFilters.firstOrNull() == "shorts"
                adapter.set(page.items.map { if (isShorts && it is com.yousup.app.data.Video) it.copy(isShort = true) else it })
                next = page.next
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (_: Exception) {
                adapter.loadingMore = false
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

    companion object {
        const val EXTRA_URL = "url"
        const val EXTRA_NAME = "name"
    }
}
