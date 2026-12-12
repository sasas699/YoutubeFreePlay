package com.yousup.app.player

import android.net.Uri
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.ResolvingDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.dash.DashMediaSource
import androidx.media3.exoplayer.dash.manifest.DashManifestParser
import androidx.media3.exoplayer.hls.HlsMediaSource
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.MergingMediaSource
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import androidx.media3.exoplayer.source.SingleSampleMediaSource
import com.yousup.app.data.Video
import com.yousup.app.net.Net
import org.schabi.newpipe.extractor.MediaFormat
import org.schabi.newpipe.extractor.services.youtube.YoutubeParsingHelper
import org.schabi.newpipe.extractor.services.youtube.dashmanifestcreators.YoutubeOtfDashManifestCreator
import org.schabi.newpipe.extractor.services.youtube.dashmanifestcreators.YoutubeProgressiveDashManifestCreator
import org.schabi.newpipe.extractor.stream.AudioStream
import org.schabi.newpipe.extractor.stream.AudioTrackType
import org.schabi.newpipe.extractor.stream.DeliveryMethod
import org.schabi.newpipe.extractor.stream.Stream
import org.schabi.newpipe.extractor.stream.StreamInfo
import org.schabi.newpipe.extractor.stream.VideoStream
import java.io.ByteArrayInputStream
import java.util.concurrent.atomic.AtomicLong

/**
 * Membuat sumber media dari data stream YouTube, langsung dari server video
 * (tanpa iklan sama sekali, karena iklan tidak pernah diminta).
 */
object YtSources {
    private const val YT = "https://www.youtube.com"
    private val requestNumber = AtomicLong(0)
    private val postBody = byteArrayOf(0x78, 0)

    private val plainHttp: DataSource.Factory by lazy {
        OkHttpDataSource.Factory(Net.client).setUserAgent(Net.USER_AGENT)
    }

    private fun ytFactory(rangeParameter: Boolean): DataSource.Factory =
        ResolvingDataSource.Factory(plainHttp) { spec -> resolve(spec, rangeParameter) }

    private val dashFactory by lazy { ytFactory(true) }
    private val progressiveFactory by lazy { ytFactory(false) }

    private fun resolve(spec: DataSpec, rangeParameter: Boolean): DataSpec {
        val path = spec.uri.path ?: return spec
        if (!path.startsWith("/videoplayback")) return spec
        var url = spec.uri.toString()
        if (!url.contains("&rn=")) url += "&rn=" + requestNumber.getAndIncrement()
        val builder = spec.buildUpon()
        if (rangeParameter && (spec.position != 0L || spec.length != C.LENGTH_UNSET.toLong())) {
            url += "&range=" + spec.position + "-" +
                (if (spec.length != C.LENGTH_UNSET.toLong()) (spec.position + spec.length - 1).toString() else "")
            builder.setPosition(0).setLength(C.LENGTH_UNSET.toLong())
        }
        val headers = HashMap(spec.httpRequestHeaders)
        if (YoutubeParsingHelper.isWebStreamingUrl(url)) {
            headers["Origin"] = YT
            headers["Referer"] = YT
            headers["Sec-Fetch-Dest"] = "empty"
            headers["Sec-Fetch-Mode"] = "cors"
            headers["Sec-Fetch-Site"] = "cross-site"
        }
        headers["User-Agent"] = if (YoutubeParsingHelper.isVisionOsStreamingUrl(url)) {
            YoutubeParsingHelper.getVisionOsUserAgent(null)
        } else {
            Net.USER_AGENT
        }
        return builder
            .setUri(Uri.parse(url))
            .setHttpRequestHeaders(headers)
            .setHttpMethod(DataSpec.HTTP_METHOD_POST)
            .setHttpBody(postBody)
            .build()
    }

    // ---------------- Pemilihan kualitas ----------------

    private fun codecRank(v: VideoStream): Int {
        val c = (v.codec ?: "").lowercase()
        return when {
            c.startsWith("avc") -> 3
            c.startsWith("vp9") || c.startsWith("vp09") -> 2
            c.startsWith("av01") -> 0
            else -> 1
        }
    }

    private fun usable(v: VideoStream) = v.height > 0 && codecRank(v) > 0

    fun qualities(info: StreamInfo): List<Int> {
        val all = info.videoOnlyStreams.filter(::usable) + info.videoStreams.filter(::usable)
        return all.map { it.height }.distinct().sortedDescending()
    }

    fun label(info: StreamInfo, height: Int): String {
        val fps = (info.videoOnlyStreams + info.videoStreams)
            .filter { it.height == height }.maxOfOrNull { it.fps } ?: 30
        return if (fps > 30) "${height}p$fps" else "${height}p"
    }

    private fun pickVideo(list: List<VideoStream>, target: Int): VideoStream? {
        val ok = list.filter(::usable)
        if (ok.isEmpty()) return null
        val below = ok.filter { it.height <= target }
        val pool = if (below.isNotEmpty()) below else listOf(ok.minBy { it.height })
        val h = pool.maxOf { it.height }
        return pool.filter { it.height == h }
            .maxWith(compareBy<VideoStream>({ codecRank(it) }, { it.fps }, { it.bitrate }))
    }

    private fun pickAudio(info: StreamInfo): AudioStream? {
        val all = info.audioStreams.filter { it.deliveryMethod != DeliveryMethod.TORRENT }
        if (all.isEmpty()) return null
        val original = all.filter {
            it.audioTrackType == null || it.audioTrackType == AudioTrackType.ORIGINAL
        }.ifEmpty { all }
        return original.maxBy { if (it.averageBitrate > 0) it.averageBitrate else it.bitrate }
    }

    class Built(val source: MediaSource, val height: Int)

    fun build(info: StreamInfo, video: Video, targetHeight: Int, audioOnly: Boolean): Built {
        val item = mediaItem(info, video)

        // Siaran langsung
        if (!info.hlsUrl.isNullOrEmpty() && (video.isLive || info.videoOnlyStreams.isEmpty())) {
            val hls = HlsMediaSource.Factory(progressiveFactory)
                .createMediaSource(item.buildUpon().setUri(info.hlsUrl).build())
            return Built(hls, 0)
        }

        val audio = pickAudio(info)
        if (audioOnly && audio != null) {
            return Built(streamSource(audio, info, item), 0)
        }

        val subs = subtitleSources(info)
        val videoOnly = pickVideo(info.videoOnlyStreams, targetHeight)
        val muxed = pickVideo(info.videoStreams, targetHeight)

        if (videoOnly != null && audio != null &&
            (muxed == null || videoOnly.height >= muxed.height)
        ) {
            val sources = mutableListOf(streamSource(videoOnly, info, item), streamSource(audio, info, item))
            sources += subs
            return Built(MergingMediaSource(true, *sources.toTypedArray()), videoOnly.height)
        }
        if (muxed != null) {
            val main = streamSource(muxed, info, item)
            val src = if (subs.isEmpty()) main else MergingMediaSource(true, main, *subs.toTypedArray())
            return Built(src, muxed.height)
        }
        if (audio != null) return Built(streamSource(audio, info, item), 0)
        if (!info.hlsUrl.isNullOrEmpty()) {
            return Built(
                HlsMediaSource.Factory(progressiveFactory)
                    .createMediaSource(item.buildUpon().setUri(info.hlsUrl).build()), 0
            )
        }
        throw IllegalStateException("Tidak ada stream yang bisa diputar")
    }

    private fun mediaItem(info: StreamInfo, video: Video): MediaItem {
        val meta = androidx.media3.common.MediaMetadata.Builder()
            .setTitle(info.name)
            .setArtist(info.uploaderName)
            .setDisplayTitle(info.name)
            .setArtworkUri(video.thumb.takeIf { it.isNotEmpty() }?.let { Uri.parse(it) })
            .build()
        return MediaItem.Builder()
            .setMediaId(info.url)
            .setUri(info.url)
            .setMediaMetadata(meta)
            .build()
    }

    private fun streamSource(stream: Stream, info: StreamInfo, item: MediaItem): MediaSource {
        val isSeparate = (stream is VideoStream && stream.isVideoOnly) || stream is AudioStream
        return when (stream.deliveryMethod) {
            DeliveryMethod.PROGRESSIVE_HTTP -> {
                if (isSeparate && stream.itagItem != null) {
                    try {
                        val mpd = YoutubeProgressiveDashManifestCreator.fromProgressiveStreamingUrl(
                            stream.content, stream.itagItem!!, info.duration
                        )
                        dash(mpd, stream, item)
                    } catch (e: Exception) {
                        progressive(stream, item)
                    }
                } else {
                    progressive(stream, item)
                }
            }
            DeliveryMethod.DASH -> {
                val mpd = YoutubeOtfDashManifestCreator.fromOtfStreamingUrl(
                    stream.content, stream.itagItem!!, info.duration
                )
                dash(mpd, stream, item)
            }
            DeliveryMethod.HLS -> HlsMediaSource.Factory(progressiveFactory)
                .createMediaSource(item.buildUpon().setUri(stream.content).build())
            else -> progressive(stream, item)
        }
    }

    private fun progressive(stream: Stream, item: MediaItem): MediaSource =
        ProgressiveMediaSource.Factory(progressiveFactory)
            .createMediaSource(item.buildUpon().setUri(stream.content).build())

    private fun dash(mpd: String, stream: Stream, item: MediaItem): MediaSource {
        val uri = Uri.parse(stream.content)
        val manifest = DashManifestParser().parse(uri, ByteArrayInputStream(mpd.toByteArray()))
        return DashMediaSource.Factory(dashFactory)
            .createMediaSource(manifest, item.buildUpon().setUri(uri).build())
    }

    private fun subtitleSources(info: StreamInfo): List<MediaSource> {
        val factory = SingleSampleMediaSource.Factory(plainHttp)
        return info.subtitles
            .filter { it.isUrl && it.format == MediaFormat.VTT }
            .sortedBy { it.isAutoGenerated }
            .take(12)
            .mapNotNull { s ->
                try {
                    val cfg = MediaItem.SubtitleConfiguration.Builder(Uri.parse(s.content))
                        .setMimeType(MimeTypes.TEXT_VTT)
                        .setLanguage(s.languageTag)
                        .setLabel(s.displayLanguageName + if (s.isAutoGenerated) " (otomatis)" else "")
                        .setSelectionFlags(0)
                        .build()
                    factory.createMediaSource(cfg, C.TIME_UNSET)
                } catch (_: Exception) {
                    null
                }
            }
    }
}
