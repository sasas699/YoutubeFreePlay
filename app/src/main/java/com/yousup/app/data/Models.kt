package com.yousup.app.data

import org.json.JSONObject
import org.schabi.newpipe.extractor.Image
import org.schabi.newpipe.extractor.InfoItem
import org.schabi.newpipe.extractor.channel.ChannelInfoItem
import org.schabi.newpipe.extractor.playlist.PlaylistInfoItem
import org.schabi.newpipe.extractor.stream.StreamInfo
import org.schabi.newpipe.extractor.stream.StreamInfoItem
import org.schabi.newpipe.extractor.stream.StreamType

sealed class Entry {
    abstract val url: String
    abstract val title: String
}

data class Video(
    override val url: String,
    override val title: String,
    val uploader: String = "",
    val uploaderUrl: String = "",
    val thumb: String = "",
    val duration: Long = 0,
    val views: Long = -1,
    val date: String = "",
    val isShort: Boolean = false,
    val isLive: Boolean = false,
    val uploaderAvatar: String = "",
    val timestamp: Long = 0
) : Entry() {
    fun toJson(): JSONObject = JSONObject()
        .put("url", url).put("title", title).put("uploader", uploader)
        .put("uploaderUrl", uploaderUrl).put("thumb", thumb).put("duration", duration)
        .put("views", views).put("date", date).put("short", isShort).put("live", isLive)
        .put("avatar", uploaderAvatar).put("ts", timestamp)

    companion object {
        fun fromJson(o: JSONObject) = Video(
            url = o.optString("url"),
            title = o.optString("title"),
            uploader = o.optString("uploader"),
            uploaderUrl = o.optString("uploaderUrl"),
            thumb = o.optString("thumb"),
            duration = o.optLong("duration"),
            views = o.optLong("views", -1),
            date = o.optString("date"),
            isShort = o.optBoolean("short"),
            isLive = o.optBoolean("live"),
            uploaderAvatar = o.optString("avatar"),
            timestamp = o.optLong("ts")
        )

        fun from(i: StreamInfoItem) = Video(
            url = i.url,
            title = i.name,
            uploader = i.uploaderName ?: "",
            uploaderUrl = i.uploaderUrl ?: "",
            thumb = bestImage(i.thumbnails),
            duration = i.duration,
            views = i.viewCount,
            date = i.textualUploadDate ?: "",
            isShort = i.isShortFormContent || i.url.contains("/shorts/"),
            isLive = i.streamType == StreamType.LIVE_STREAM,
            uploaderAvatar = bestImage(i.uploaderAvatars, small = true),
            timestamp = try { i.uploadDate?.instant?.toEpochMilli() ?: 0 } catch (_: Throwable) { 0 }
        )

        fun from(i: StreamInfo) = Video(
            url = i.url,
            title = i.name,
            uploader = i.uploaderName ?: "",
            uploaderUrl = i.uploaderUrl ?: "",
            thumb = bestImage(i.thumbnails),
            duration = i.duration,
            views = i.viewCount,
            date = i.textualUploadDate ?: "",
            isLive = i.streamType == StreamType.LIVE_STREAM ||
                i.streamType == StreamType.AUDIO_LIVE_STREAM,
            uploaderAvatar = bestImage(i.uploaderAvatars, small = true)
        )
    }
}

data class ChannelEntry(
    override val url: String,
    override val title: String,
    val avatar: String = "",
    val subscribers: Long = -1,
    val videos: Long = -1
) : Entry() {
    fun toJson(): JSONObject = JSONObject()
        .put("url", url).put("title", title).put("avatar", avatar).put("subs", subscribers)

    companion object {
        fun fromJson(o: JSONObject) = ChannelEntry(
            o.optString("url"), o.optString("title"), o.optString("avatar"), o.optLong("subs", -1)
        )
    }
}

data class PlaylistEntry(
    override val url: String,
    override val title: String,
    val thumb: String = "",
    val uploader: String = "",
    val count: Long = -1
) : Entry()

/** Playlist buatan pengguna di Pustaka. */
data class LocalPlaylist(val name: String, val items: MutableList<Video>)

fun bestImage(list: List<Image>?, small: Boolean = false): String {
    if (list.isNullOrEmpty()) return ""
    val known = list.filter { it.height > 0 }
    if (known.isEmpty()) return list.last().url
    return if (small) {
        known.filter { it.height >= 88 }.minByOrNull { it.height }?.url ?: known.maxBy { it.height }.url
    } else {
        known.filter { it.height in 180..720 }.maxByOrNull { it.height }?.url
            ?: known.maxBy { it.height }.url
    }
}

fun InfoItem.toEntry(): Entry? = when (this) {
    is StreamInfoItem -> Video.from(this)
    is ChannelInfoItem -> ChannelEntry(
        url, name, bestImage(thumbnails, small = true), subscriberCount, streamCount
    )
    is PlaylistInfoItem -> PlaylistEntry(
        url, name, bestImage(thumbnails), uploaderName ?: "", streamCount
    )
    else -> null
}
