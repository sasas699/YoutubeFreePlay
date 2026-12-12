package com.yousup.app.ui

import android.os.Bundle
import android.view.View
import android.widget.TextView
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout
import com.google.android.material.chip.Chip
import com.google.android.material.chip.ChipGroup
import com.yousup.app.R
import com.yousup.app.data.PageResult
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** Kerangka layar daftar: chip kategori di atas, daftar bergulir tak terbatas di bawah. */
abstract class FeedFragment : Fragment(R.layout.fragment_feed) {
    open val style = Style.BIG
    open val chips: List<Pair<String, String>> = emptyList()
    open val emptyMessage = "Tidak ada video."

    abstract suspend fun load(key: String?): PageResult

    protected lateinit var adapter: EntryAdapter
    protected lateinit var list: RecyclerView
    private lateinit var refresh: SwipeRefreshLayout
    private lateinit var empty: TextView
    private var next: (suspend () -> PageResult)? = null
    private var job: Job? = null
    private var loadingMore = false
    protected var currentKey: String? = null
    private var loadedOnce = false

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        list = view.findViewById(R.id.list)
        refresh = view.findViewById(R.id.refresh)
        empty = view.findViewById(R.id.empty)
        refresh.setColorSchemeResources(R.color.accent)
        adapter = EntryAdapter(style, { e, _ -> Actions.open(requireContext(), e) }) { e, anchor, i ->
            Actions.menu(requireContext(), e, anchor, adapter.items)
        }
        if (style == Style.SHORT) {
            val glm = GridLayoutManager(requireContext(), 2)
            glm.spanSizeLookup = object : GridLayoutManager.SpanSizeLookup() {
                override fun getSpanSize(position: Int) = if (adapter.isFullSpan(position)) 2 else 1
            }
            list.layoutManager = glm
            list.setPadding(6, 0, 6, 8)
        } else {
            list.layoutManager = LinearLayoutManager(requireContext())
        }
        list.adapter = adapter
        list.onNearEnd { loadMore() }
        refresh.setOnRefreshListener { reload() }

        val group = view.findViewById<ChipGroup>(R.id.chips)
        if (chips.isEmpty()) {
            view.findViewById<View>(R.id.chipScroll).visibility = View.GONE
        } else {
            chips.forEachIndexed { i, (key, label) ->
                val chip = Chip(requireContext()).apply {
                    text = label
                    isCheckable = true
                    isCheckedIconVisible = false
                    id = View.generateViewId()
                    setOnClickListener { currentKey = key; reload() }
                }
                group.addView(chip)
                if (i == 0) { chip.isChecked = true; currentKey = key }
            }
        }
        setupHeader()
        reload()
    }

    open fun setupHeader() {}

    fun reload() {
        job?.cancel()
        loadingMore = false
        adapter.loadingMore = false
        next = null
        refresh.isRefreshing = true
        empty.visibility = View.GONE
        job = viewLifecycleOwner.lifecycleScope.launch {
            try {
                val page = load(currentKey)
                adapter.set(page.items)
                next = page.next
                loadedOnce = true
                if (page.items.isEmpty()) showEmpty(emptyMessage)
                list.scrollToPosition(0)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                adapter.set(emptyList())
                showEmpty("Gagal memuat. Periksa koneksi internet lalu tarik ke bawah untuk mencoba lagi.")
            } finally {
                refresh.isRefreshing = false
            }
        }
    }

    protected fun showEmpty(msg: String) {
        empty.text = msg
        empty.visibility = View.VISIBLE
    }

    private fun loadMore() {
        val n = next ?: return
        if (loadingMore) return
        loadingMore = true
        adapter.loadingMore = true
        viewLifecycleOwner.lifecycleScope.launch {
            try {
                val page = n()
                next = page.next
                adapter.loadingMore = false
                val fresh = page.items.filter { p -> adapter.items.none { it.url == p.url } }
                adapter.add(fresh)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (_: Exception) {
                adapter.loadingMore = false
            } finally {
                loadingMore = false
            }
        }
    }
}
