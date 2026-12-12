import okhttp3.OkHttpClient
import okhttp3.RequestBody.Companion.toRequestBody
import org.schabi.newpipe.extractor.NewPipe
import org.schabi.newpipe.extractor.ServiceList
import org.schabi.newpipe.extractor.downloader.Downloader
import org.schabi.newpipe.extractor.downloader.Request
import org.schabi.newpipe.extractor.downloader.Response
import org.schabi.newpipe.extractor.kiosk.KioskInfo
import org.schabi.newpipe.extractor.localization.ContentCountry
import org.schabi.newpipe.extractor.localization.Localization
import org.schabi.newpipe.extractor.search.SearchInfo
import org.schabi.newpipe.extractor.stream.StreamInfo

object D : Downloader() {
    val c = OkHttpClient()
    override fun execute(request: Request): Response {
        val b = okhttp3.Request.Builder().method(request.httpMethod(), request.dataToSend()?.toRequestBody())
            .url(request.url()).addHeader("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64; rv:140.0) Gecko/20100101 Firefox/140.0")
        request.headers().forEach { (k, v) -> b.removeHeader(k); v.forEach { b.addHeader(k, it) } }
        c.newCall(b.build()).execute().use { r ->
            return Response(r.code, r.message, r.headers.toMultimap(), r.body?.string(), r.request.url.toString())
        }
    }
}

fun main() {
    NewPipe.init(D, Localization("id", "ID"), ContentCountry("ID"))
    val yt = ServiceList.YouTube
    for (id in yt.kioskList.availableKiosks) {
        try {
            val e = yt.kioskList.getExtractorById(id, null); e.fetchPage()
            val info = KioskInfo.getInfo(e)
            println("KIOSK $id: ${info.relatedItems.size} items, types=${info.relatedItems.map { it.infoType }.distinct()}, errors=${info.errors.map { it.toString().take(200) }}")
            info.relatedItems.take(2).forEach { println("   - ${it.name} ${it.url}") }
        } catch (t: Throwable) { println("KIOSK $id FAIL: $t") }
    }
    try {
        val h = yt.searchQHFactory.fromQuery("lagu indonesia", listOf("videos"), "")
        val s = SearchInfo.getInfo(yt, h)
        println("SEARCH: ${s.relatedItems.size}, errors=${s.errors.size}")
        val url = s.relatedItems.first().url
        val st = StreamInfo.getInfo(yt, url)
        println("STREAM ${st.name}: videoOnly=${st.videoOnlyStreams.size} audio=${st.audioStreams.size} muxed=${st.videoStreams.size} related=${st.relatedItems.size}")
    } catch (t: Throwable) { println("SEARCH/STREAM FAIL: $t") }
}
