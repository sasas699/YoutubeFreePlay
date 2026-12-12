package com.yousup.app.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import org.schabi.newpipe.extractor.InfoItem
import org.schabi.newpipe.extractor.Page
import org.schabi.newpipe.extractor.ServiceList
import org.schabi.newpipe.extractor.channel.ChannelInfo
import org.schabi.newpipe.extractor.channel.tabs.ChannelTabInfo
import org.schabi.newpipe.extractor.feed.FeedInfo
import org.schabi.newpipe.extractor.kiosk.KioskInfo
import org.schabi.newpipe.extractor.linkhandler.ListLinkHandler
import org.schabi.newpipe.extractor.playlist.PlaylistInfo
import org.schabi.newpipe.extractor.search.SearchInfo
import org.schabi.newpipe.extractor.stream.StreamInfo
import java.util.concurrent.ConcurrentHashMap

/** Satu halaman hasil beserta cara memuat halaman berikutnya. */
class PageResult(val items: List<Entry>, val next: (suspend () -> PageResult)?)

object Repo {
    private val yt get() = ServiceList.YouTube
    private val streamCache = ConcurrentHashMap<String, Pair<Long, StreamInfo>>()

    /** Kategori Beranda. "k:" = daftar trending YouTube, "s:" = hasil pencarian. */
    val homeChips = listOf(
        "foryou" to "Untukmu",
        "s:lagu indonesia terbaru" to "Musik",
        "k:trending_gaming" to "Game",
        "k:trending_podcasts_episodes" to "Podcast",
        "s:trailer film terbaru" to "Film",
        "k:live" to "Live",
        "s:berita terkini hari ini" to "Berita",
        "s:resep masakan" to "Masakan",
        "s:highlight sepak bola" to "Olahraga",
        "s:video lucu" to "Komedi"
    )

    suspend fun home(key: String): PageResult = when {
        key.startsWith("k:") -> {
            val page = try { kiosk(key.removePrefix("k:")) } catch (e: Exception) { PageResult(emptyList(), null) }
            if (page.items.isNotEmpty()) page
            else search(homeChips.first { it.first == key }.second + " terbaru", "videos")
        }
        key.startsWith("s:") -> search(key.removePrefix("s:"), "videos")
        else -> forYou()
    }

    /** Rekomendasi dari video yang terakhir ditonton; jika belum ada riwayat, video populer. */
    private suspend fun forYou(): PageResult {
        val recent = Store.history().take(3)
        for (v in recent) {
            try {
                val related = stream(v.url).relatedItems.entries()
                    .filter { e -> recent.none { it.url == e.url } }
                if (related.isNotEmpty()) return PageResult(related, null)
            } catch (_: Exception) { }
        }
        return search("video populer indonesia", "videos")
    }

    private fun List<InfoItem>.entries() = mapNotNull { it.toEntry() }

    suspend fun kiosk(id: String): PageResult = withContext(Dispatchers.IO) {
        val extractor = yt.kioskList.getExtractorById(id, null)
        extractor.fetchPage()
        val info = KioskInfo.getInfo(extractor)
        PageResult(info.relatedItems.entries(), nextKiosk(info.url, info.nextPage))
    }

    private fun nextKiosk(url: String, page: Page?): (suspend () -> PageResult)? {
        if (!Page.isValid(page)) return null
        return {
            withContext(Dispatchers.IO) {
                val p = KioskInfo.getMoreItems(yt, url, page)
                PageResult(p.items.entries(), nextKiosk(url, p.nextPage))
            }
        }
    }

    /** filter: "all", "videos", "channels", "playlists" */
    suspend fun search(query: String, filter: String = "all"): PageResult =
        withContext(Dispatchers.IO) {
            val handler = yt.searchQHFactory.fromQuery(
                query, if (filter == "all") emptyList() else listOf(filter), ""
            )
            val info = SearchInfo.getInfo(yt, handler)
            PageResult(info.relatedItems.entries(), nextSearch(handler, info.nextPage))
        }

    private fun nextSearch(
        handler: org.schabi.newpipe.extractor.linkhandler.SearchQueryHandler,
        page: Page?
    ): (suspend () -> PageResult)? {
        if (!Page.isValid(page)) return null
        return {
            withContext(Dispatchers.IO) {
                val p = SearchInfo.getMoreItems(yt, handler, page)
                PageResult(p.items.entries(), nextSearch(handler, p.nextPage))
            }
        }
    }

    suspend fun suggestions(query: String): List<String> = withContext(Dispatchers.IO) {
        try { yt.suggestionExtractor.suggestionList(query) } catch (_: Exception) { emptyList() }
    }

    suspend fun stream(url: String, force: Boolean = false): StreamInfo = withContext(Dispatchers.IO) {
        val cached = streamCache[url]
        if (!force && cached != null && System.currentTimeMillis() - cached.first < 2 * 60 * 60 * 1000) {
            return@withContext cached.second
        }
        val info = StreamInfo.getInfo(yt, url)
        streamCache[url] = System.currentTimeMillis() to info
        info
    }

    suspend fun channel(url: String): ChannelInfo = withContext(Dispatchers.IO) {
        ChannelInfo.getInfo(yt, url)
    }

    suspend fun channelTab(tab: ListLinkHandler): PageResult = withContext(Dispatchers.IO) {
        val info = ChannelTabInfo.getInfo(yt, tab)
        PageResult(info.relatedItems.entries(), nextTab(tab, info.nextPage))
    }

    private fun nextTab(tab: ListLinkHandler, page: Page?): (suspend () -> PageResult)? {
        if (!Page.isValid(page)) return null
        return {
            withContext(Dispatchers.IO) {
                val p = ChannelTabInfo.getMoreItems(yt, tab, page!!)
                PageResult(p.items.entries(), nextTab(tab, p.nextPage))
            }
        }
    }

    suspend fun playlist(url: String): Pair<PlaylistInfo, PageResult> = withContext(Dispatchers.IO) {
        val info = PlaylistInfo.getInfo(yt, url)
        info to PageResult(info.relatedItems.entries(), nextPlaylist(url, info.nextPage))
    }

    private fun nextPlaylist(url: String, page: Page?): (suspend () -> PageResult)? {
        if (!Page.isValid(page)) return null
        return {
            withContext(Dispatchers.IO) {
                val p = PlaylistInfo.getMoreItems(yt, url, page)
                PageResult(p.items.entries(), nextPlaylist(url, p.nextPage))
            }
        }
    }

    /** Video terbaru dari semua channel yang dilanggan (lewat RSS, cepat). */
    suspend fun subscriptionFeed(channels: List<ChannelEntry>): List<Video> = coroutineScope {
        val gate = Semaphore(6)
        channels.map { c ->
            async(Dispatchers.IO) {
                gate.withPermit {
                    try {
                        FeedInfo.getInfo(yt, c.url).relatedItems.mapNotNull {
                            (it.toEntry() as? Video)?.let { v ->
                                if (v.uploaderAvatar.isEmpty()) v.copy(uploaderAvatar = c.avatar) else v
                            }
                        }
                    } catch (_: Exception) {
                        emptyList()
                    }
                }
            }
        }.awaitAll().flatten().sortedByDescending { it.timestamp }
    }
}
