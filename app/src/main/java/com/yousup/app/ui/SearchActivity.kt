package com.yousup.app.ui

import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.KeyEvent
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.ImageView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.chip.Chip
import com.google.android.material.chip.ChipGroup
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.yousup.app.R
import com.yousup.app.data.PageResult
import com.yousup.app.data.Repo
import com.yousup.app.data.Store
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

class SearchActivity : AppCompatActivity() {
    private lateinit var query: EditText
    private lateinit var results: RecyclerView
    private lateinit var suggestions: RecyclerView
    private lateinit var loading: View
    private lateinit var empty: TextView
    private lateinit var adapter: EntryAdapter
    private val suggestAdapter = SuggestAdapter()
    private var suggestJob: Job? = null
    private var searchJob: Job? = null
    private var next: (suspend () -> PageResult)? = null
    private var loadingMore = false
    private var filter = "all"
    private var lastQuery = ""
    private var ignoreText = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_search)
        query = findViewById(R.id.query)
        results = findViewById(R.id.results)
        suggestions = findViewById(R.id.suggestions)
        loading = findViewById(R.id.loading)
        empty = findViewById(R.id.empty)

        findViewById<View>(R.id.btnBack).setOnClickListener { finish() }
        findViewById<View>(R.id.btnClear).setOnClickListener {
            query.setText("")
            showSuggestions()
            showKeyboard()
        }

        adapter = EntryAdapter(Style.ROW, { e, _ -> Actions.open(this, e) }) { e, anchor, _ ->
            Actions.menu(this, e, anchor, adapter.items)
        }
        results.layoutManager = LinearLayoutManager(this)
        results.adapter = adapter
        results.onNearEnd { loadMore() }

        suggestions.layoutManager = LinearLayoutManager(this)
        suggestions.adapter = suggestAdapter

        val group = findViewById<ChipGroup>(R.id.filters)
        listOf("all" to "Semua", "videos" to "Video", "channels" to "Channel", "playlists" to "Playlist")
            .forEachIndexed { i, (key, label) ->
                val chip = Chip(this).apply {
                    text = label; isCheckable = true; isCheckedIconVisible = false
                    id = View.generateViewId()
                    setOnClickListener { filter = key; search(lastQuery) }
                }
                group.addView(chip)
                if (i == 0) chip.isChecked = true
            }

        query.setOnEditorActionListener { _, actionId, event ->
            if (actionId == EditorInfo.IME_ACTION_SEARCH ||
                (event != null && event.keyCode == KeyEvent.KEYCODE_ENTER && event.action == KeyEvent.ACTION_DOWN)
            ) {
                search(query.text.toString().trim()); true
            } else false
        }
        query.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) {
                if (ignoreText) return
                showSuggestions()
            }
        })
        query.setOnClickListener { if (results.visibility == View.VISIBLE) showSuggestions() }

        val initial = intent.getStringExtra("q")
        if (!initial.isNullOrBlank()) {
            setQueryText(initial); search(initial)
        } else {
            showSuggestions()
            showKeyboard()
        }
    }

    private fun setQueryText(t: String) {
        ignoreText = true
        query.setText(t)
        query.setSelection(t.length)
        ignoreText = false
    }

    private fun showKeyboard() {
        query.requestFocus()
        query.post {
            (getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager)
                .showSoftInput(query, InputMethodManager.SHOW_IMPLICIT)
        }
    }

    private fun hideKeyboard() {
        (getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager)
            .hideSoftInputFromWindow(query.windowToken, 0)
        query.clearFocus()
    }

    private fun showSuggestions() {
        suggestions.visibility = View.VISIBLE
        results.visibility = View.GONE
        empty.visibility = View.GONE
        findViewById<View>(R.id.filterScroll).visibility = View.GONE
        val text = query.text.toString().trim()
        val history = Store.searchHistory().filter { text.isEmpty() || it.contains(text, true) }.take(8)
        suggestAdapter.set(history.map { it to true })
        suggestJob?.cancel()
        if (text.isEmpty()) return
        suggestJob = lifecycleScope.launch {
            delay(200)
            val remote = Repo.suggestions(text).filter { s -> history.none { it.equals(s, true) } }
            suggestAdapter.set(history.map { it to true } + remote.map { it to false })
        }
    }

    private fun search(q: String) {
        if (q.isBlank()) return
        lastQuery = q
        setQueryText(q)
        Store.addSearch(q)
        hideKeyboard()
        suggestJob?.cancel()
        searchJob?.cancel()
        suggestions.visibility = View.GONE
        results.visibility = View.VISIBLE
        findViewById<View>(R.id.filterScroll).visibility = View.VISIBLE
        empty.visibility = View.GONE
        loading.visibility = View.VISIBLE
        adapter.set(emptyList())
        next = null
        searchJob = lifecycleScope.launch {
            try {
                val page = Repo.search(q, filter)
                adapter.set(page.items)
                next = page.next
                if (page.items.isEmpty()) { empty.text = "Tidak ada hasil untuk \"$q\""; empty.visibility = View.VISIBLE }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                empty.text = "Gagal mencari. Periksa koneksi internet."
                empty.visibility = View.VISIBLE
            } finally {
                loading.visibility = View.GONE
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

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (suggestions.visibility == View.VISIBLE && lastQuery.isNotEmpty()) {
            setQueryText(lastQuery)
            suggestions.visibility = View.GONE
            results.visibility = View.VISIBLE
            findViewById<View>(R.id.filterScroll).visibility = View.VISIBLE
            hideKeyboard()
        } else {
            @Suppress("DEPRECATION")
            super.onBackPressed()
        }
    }

    private inner class SuggestAdapter : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
        private val items = mutableListOf<Pair<String, Boolean>>()

        fun set(list: List<Pair<String, Boolean>>) {
            items.clear(); items.addAll(list); notifyDataSetChanged()
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder =
            object : RecyclerView.ViewHolder(
                LayoutInflater.from(parent.context).inflate(R.layout.item_suggestion, parent, false)
            ) {}

        override fun getItemCount() = items.size

        override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
            val (text, isHistory) = items[position]
            val v = holder.itemView
            v.findViewById<ImageView>(R.id.icon).setImageResource(if (isHistory) R.drawable.ic_history else R.drawable.ic_search)
            v.findViewById<TextView>(R.id.text).text = text
            v.setOnClickListener { search(text) }
            v.findViewById<View>(R.id.fill).setOnClickListener {
                query.setText(text); query.setSelection(text.length)
            }
            v.setOnLongClickListener {
                if (isHistory) {
                    MaterialAlertDialogBuilder(this@SearchActivity)
                        .setTitle(text)
                        .setMessage("Hapus dari riwayat pencarian?")
                        .setPositiveButton("Hapus") { _, _ -> Store.removeSearch(text); showSuggestions() }
                        .setNegativeButton("Batal", null)
                        .show()
                }
                true
            }
        }
    }
}
