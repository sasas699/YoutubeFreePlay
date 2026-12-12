package com.yousup.app.data

import android.content.Context
import android.content.SharedPreferences
import androidx.preference.PreferenceManager
import org.json.JSONArray
import org.json.JSONObject

/** Penyimpanan lokal: riwayat, tonton nanti, playlist, langganan, pengaturan. */
object Store {
    private lateinit var data: SharedPreferences
    private lateinit var settings: SharedPreferences

    fun init(ctx: Context) {
        data = ctx.getSharedPreferences("yousup_data", Context.MODE_PRIVATE)
        settings = PreferenceManager.getDefaultSharedPreferences(ctx)
    }

    // ---------- Pengaturan ----------
    val theme get() = settings.getString("theme", "dark") ?: "dark"
    val country get() = settings.getString("country", "ID") ?: "ID"
    val defaultQuality get() = settings.getString("quality", "720")?.toIntOrNull() ?: 720
    val mobileQuality get() = settings.getString("quality_mobile", "480")?.toIntOrNull() ?: 480
    val popupQuality get() = settings.getString("quality_popup", "480")?.toIntOrNull() ?: 480
    val autoBackground get() = settings.getBoolean("auto_background", true)
    val autoplayNext get() = settings.getBoolean("autoplay", true)
    val resumePlayback get() = settings.getBoolean("resume", true)
    val historyEnabled get() = settings.getBoolean("history", true)
    val searchHistoryEnabled get() = settings.getBoolean("search_history", true)
    val incognito get() = settings.getBoolean("incognito", false)
    val gestures get() = settings.getBoolean("gestures", true)

    var speed: Float
        get() = data.getFloat("speed", 1f)
        set(v) = data.edit().putFloat("speed", v).apply()
    var repeatMode: Int // 0 tidak, 1 semua, 2 satu
        get() = data.getInt("repeat", 0)
        set(v) = data.edit().putInt("repeat", v).apply()
    var shuffle: Boolean
        get() = data.getBoolean("shuffle", false)
        set(v) = data.edit().putBoolean("shuffle", v).apply()

    // ---------- Daftar video ----------
    private fun loadVideos(key: String): MutableList<Video> {
        val arr = JSONArray(data.getString(key, "[]"))
        return MutableList(arr.length()) { Video.fromJson(arr.getJSONObject(it)) }
    }

    private fun saveVideos(key: String, list: List<Video>) {
        val arr = JSONArray()
        list.forEach { arr.put(it.toJson()) }
        data.edit().putString(key, arr.toString()).apply()
    }

    fun history() = loadVideos("history")
    fun addHistory(v: Video) {
        if (!historyEnabled || incognito) return
        val list = history()
        list.removeAll { it.url == v.url }
        list.add(0, v)
        saveVideos("history", list.take(500))
    }
    fun removeHistory(url: String) = saveVideos("history", history().filter { it.url != url })
    fun clearHistory() = saveVideos("history", emptyList())

    fun watchLater() = loadVideos("watch_later")
    fun isWatchLater(url: String) = watchLater().any { it.url == url }
    fun toggleWatchLater(v: Video): Boolean {
        val list = watchLater()
        return if (list.any { it.url == v.url }) {
            saveVideos("watch_later", list.filter { it.url != v.url }); false
        } else {
            list.add(0, v); saveVideos("watch_later", list); true
        }
    }
    fun removeWatchLater(url: String) = saveVideos("watch_later", watchLater().filter { it.url != url })

    // ---------- Playlist lokal ----------
    fun playlists(): MutableList<LocalPlaylist> {
        val o = JSONArray(data.getString("playlists", "[]"))
        return MutableList(o.length()) {
            val p = o.getJSONObject(it)
            val items = p.optJSONArray("items") ?: JSONArray()
            LocalPlaylist(
                p.optString("name"),
                MutableList(items.length()) { i -> Video.fromJson(items.getJSONObject(i)) }
            )
        }
    }

    private fun savePlaylists(list: List<LocalPlaylist>) {
        val arr = JSONArray()
        list.forEach { p ->
            val items = JSONArray()
            p.items.forEach { items.put(it.toJson()) }
            arr.put(JSONObject().put("name", p.name).put("items", items))
        }
        data.edit().putString("playlists", arr.toString()).apply()
    }

    fun createPlaylist(name: String): Boolean {
        val list = playlists()
        if (name.isBlank() || list.any { it.name == name }) return false
        list.add(LocalPlaylist(name, mutableListOf()))
        savePlaylists(list)
        return true
    }

    fun deletePlaylist(name: String) = savePlaylists(playlists().filter { it.name != name })

    fun renamePlaylist(old: String, new: String) {
        val list = playlists()
        if (new.isBlank() || list.any { it.name == new }) return
        savePlaylists(list.map { if (it.name == old) LocalPlaylist(new, it.items) else it })
    }

    fun addToPlaylist(name: String, v: Video) {
        val list = playlists()
        val p = list.firstOrNull { it.name == name } ?: return
        p.items.removeAll { it.url == v.url }
        p.items.add(v)
        savePlaylists(list)
    }

    fun removeFromPlaylist(name: String, url: String) {
        val list = playlists()
        list.firstOrNull { it.name == name }?.items?.removeAll { it.url == url }
        savePlaylists(list)
    }

    fun playlist(name: String) = playlists().firstOrNull { it.name == name }

    // ---------- Langganan ----------
    fun subscriptions(): MutableList<ChannelEntry> {
        val arr = JSONArray(data.getString("subs", "[]"))
        return MutableList(arr.length()) { ChannelEntry.fromJson(arr.getJSONObject(it)) }
    }

    fun isSubscribed(url: String) = subscriptions().any { sameChannel(it.url, url) }

    fun toggleSubscription(c: ChannelEntry): Boolean {
        val list = subscriptions()
        val now = if (list.any { sameChannel(it.url, c.url) }) {
            list.removeAll { sameChannel(it.url, c.url) }; false
        } else {
            list.add(0, c); true
        }
        val arr = JSONArray()
        list.forEach { arr.put(it.toJson()) }
        data.edit().putString("subs", arr.toString()).apply()
        return now
    }

    private fun sameChannel(a: String, b: String) =
        a.trimEnd('/').substringAfterLast("/") == b.trimEnd('/').substringAfterLast("/")

    // ---------- Riwayat pencarian ----------
    fun searchHistory(): MutableList<String> {
        val arr = JSONArray(data.getString("search_history", "[]"))
        return MutableList(arr.length()) { arr.getString(it) }
    }

    fun addSearch(q: String) {
        if (!searchHistoryEnabled || incognito || q.isBlank()) return
        val list = searchHistory()
        list.remove(q)
        list.add(0, q)
        data.edit().putString("search_history", JSONArray(list.take(50)).toString()).apply()
    }

    fun removeSearch(q: String) {
        val list = searchHistory()
        list.remove(q)
        data.edit().putString("search_history", JSONArray(list).toString()).apply()
    }

    fun clearSearchHistory() = data.edit().putString("search_history", "[]").apply()

    // ---------- Posisi terakhir ----------
    fun savePosition(url: String, ms: Long) {
        if (!resumePlayback || incognito) return
        val o = JSONObject(data.getString("positions", "{}"))
        o.put(url, ms)
        if (o.length() > 400) {
            val keys = o.keys().asSequence().toList()
            keys.take(100).forEach { o.remove(it) }
        }
        data.edit().putString("positions", o.toString()).apply()
    }

    fun position(url: String): Long =
        if (!resumePlayback) 0 else JSONObject(data.getString("positions", "{}")).optLong(url, 0)

    fun clearPositions() = data.edit().putString("positions", "{}").apply()

    // ---------- Statistik ----------
    fun addBlockedAds(n: Int) = data.edit().putInt("blocked", blockedAds + n).apply()
    val blockedAds get() = data.getInt("blocked", 0)
}
