package com.yousup.app.player

import android.content.ComponentName
import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Handler
import android.os.Looper
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.text.TextOutput
import androidx.media3.exoplayer.text.TextRenderer
import androidx.media3.exoplayer.Renderer
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.google.common.util.concurrent.ListenableFuture
import com.yousup.app.data.Repo
import com.yousup.app.data.Store
import com.yousup.app.data.Video
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import org.schabi.newpipe.extractor.stream.StreamInfo
import java.util.ArrayList
import kotlin.random.Random

/** Status pemutaran yang sedang berjalan. */
data class NowPlaying(
    val video: Video,
    val info: StreamInfo?,
    val loading: Boolean,
    val error: String? = null,
    val height: Int = 0
)

/** Pusat pemutar: satu pemutar untuk layar video, popup, mini player, dan latar belakang. */
object PlayerHub {
    private lateinit var appContext: Context
    private var exo: ExoPlayer? = null
    val player: ExoPlayer get() = exo!!

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val handler = Handler(Looper.getMainLooper())
    private var loadJob: Job? = null
    private var controllerFuture: ListenableFuture<MediaController>? = null

    val now = MutableStateFlow<NowPlaying?>(null)
    val messages = MutableSharedFlow<String>(extraBufferCapacity = 4)
    val sleepState = MutableStateFlow<String?>(null)

    val queue = ArrayList<Video>()
    var index = 0
        private set
    var audioOnly = false
        private set
    var chosenHeight: Int? = null
        private set
    private var retried = false
    private var fetchedRelatedFor: String? = null

    fun init(ctx: Context) {
        if (exo != null) return
        appContext = ctx.applicationContext
        val renderers = object : DefaultRenderersFactory(appContext) {
            override fun buildTextRenderers(
                context: Context,
                output: TextOutput,
                outputLooper: Looper,
                extensionRendererMode: Int,
                out: ArrayList<Renderer>
            ) {
                val r = TextRenderer(output, outputLooper)
                r.experimentalSetLegacyDecodingEnabled(true)
                out.add(r)
            }
        }.setEnableDecoderFallback(true)
        exo = ExoPlayer.Builder(appContext, renderers)
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(C.USAGE_MEDIA)
                    .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
                    .build(),
                true
            )
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_NETWORK)
            .setSeekBackIncrementMs(10_000)
            .setSeekForwardIncrementMs(10_000)
            .build()
        player.playbackParameters = PlaybackParameters(Store.speed)
        player.addListener(object : Player.Listener {
            override fun onPlaybackStateChanged(state: Int) {
                if (state == Player.STATE_ENDED) onEnded()
                if (state == Player.STATE_READY) retried = false
            }

            override fun onPlayerError(error: PlaybackException) = onError(error)

            override fun onIsPlayingChanged(isPlaying: Boolean) {
                if (!isPlaying) savePosition()
            }
        })
        tick()
    }

    /** Menyalakan layanan latar belakang (notifikasi + layar kunci). */
    private fun ensureService() {
        if (controllerFuture != null) return
        val token = SessionToken(appContext, ComponentName(appContext, PlaybackService::class.java))
        controllerFuture = MediaController.Builder(appContext, token).buildAsync()
    }

    private fun tick() {
        handler.postDelayed({
            savePosition()
            checkSleep()
            tick()
        }, 5000)
    }

    private fun savePosition() {
        val np = now.value ?: return
        val p = exo ?: return
        if (np.video.isLive || p.duration <= 0) return
        val pos = p.currentPosition
        val keep = if (pos > p.duration - 10_000) 0 else pos
        Store.savePosition(np.video.url, keep)
    }

    // ---------------- Antrean ----------------

    fun play(ctx: Context, video: Video, list: List<Video>? = null, audio: Boolean = false) {
        init(ctx)
        audioOnly = audio
        enableVideo(!audio)
        queue.clear()
        if (list.isNullOrEmpty()) {
            queue.add(video)
            index = 0
            fetchedRelatedFor = null
        } else {
            queue.addAll(list)
            index = list.indexOfFirst { it.url == video.url }.coerceAtLeast(0)
            fetchedRelatedFor = "list"
        }
        load()
    }

    fun playAt(i: Int) {
        if (i !in queue.indices) return
        index = i
        load()
    }

    val isListQueue get() = fetchedRelatedFor == "list"

    fun isCurrent(url: String) = now.value?.video?.url == url

    fun hasNext() = index < queue.size - 1 || Store.repeatMode == 1 || Store.shuffle
    fun hasPrevious() = index > 0

    fun next() {
        if (queue.isEmpty()) return
        index = when {
            Store.shuffle && queue.size > 1 -> {
                var r: Int
                do { r = Random.nextInt(queue.size) } while (r == index)
                r
            }
            index < queue.size - 1 -> index + 1
            Store.repeatMode == 1 -> 0
            else -> return
        }
        load()
    }

    fun previous() {
        if (player.currentPosition > 5000 || index == 0) {
            player.seekTo(0)
            return
        }
        index -= 1
        load()
    }

    private fun onEnded() {
        when {
            Store.repeatMode == 2 -> { player.seekTo(0); player.play() }
            sleepEndOfVideo -> { sleepEndOfVideo = false; sleepState.value = null; player.pause() }
            Store.autoplayNext || fetchedRelatedFor == "list" -> next()
        }
    }

    private fun isMobileData(): Boolean {
        val cm = appContext.getSystemService(ConnectivityManager::class.java) ?: return false
        val caps = cm.getNetworkCapabilities(cm.activeNetwork) ?: return false
        return caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) &&
            !caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
    }

    private fun targetHeight(): Int =
        chosenHeight ?: if (isMobileData()) Store.mobileQuality else Store.defaultQuality

    private fun load(startAt: Long? = null, forceRefresh: Boolean = false) {
        ensureService()
        val video = queue.getOrNull(index) ?: return
        savePosition()
        loadJob?.cancel()
        now.value = NowPlaying(video, null, true)
        player.stop()
        loadJob = scope.launch {
            try {
                val info = Repo.stream(video.url, forceRefresh)
                val full = Video.from(info).let {
                    it.copy(thumb = video.thumb.ifEmpty { it.thumb }, isShort = video.isShort)
                }
                queue[index] = full
                val built = YtSources.build(info, full, targetHeight(), audioOnly)
                val resume = startAt ?: Store.position(full.url).takeIf {
                    it > 5000 && (info.duration <= 0 || it < info.duration * 1000 - 10_000)
                } ?: 0L
                player.setMediaSource(built.source, resume)
                player.playbackParameters = PlaybackParameters(Store.speed)
                player.prepare()
                player.playWhenReady = true
                now.value = NowPlaying(full, info, false, null, built.height)
                Store.addHistory(full)
                addRelated(info)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Throwable) {
                android.util.Log.e("Yousup", "load", e)
                now.value = NowPlaying(video, null, false, friendlyError(e))
            }
        }
    }

    private fun addRelated(info: StreamInfo) {
        if (fetchedRelatedFor == "list") return
        if (fetchedRelatedFor == info.url) return
        fetchedRelatedFor = info.url
        // Hanya video berikutnya yang otomatis ditambahkan ke antrean
        if (index == queue.size - 1) {
            val related = info.relatedItems.mapNotNull {
                (it as? org.schabi.newpipe.extractor.stream.StreamInfoItem)?.let(Video::from)
            }.filter { r -> queue.none { it.url == r.url } }
            queue.addAll(related.take(20))
        }
    }

    private fun onError(error: PlaybackException) {
        val np = now.value ?: return
        if (!retried) {
            // Tautan video kedaluwarsa/ditolak: ambil ulang lalu lanjutkan dari posisi terakhir
            retried = true
            load(player.currentPosition, forceRefresh = true)
            return
        }
        now.value = np.copy(loading = false, error = "Gagal memutar video. Coba lagi.")
    }

    private fun friendlyError(e: Throwable): String {
        val n = e.javaClass.simpleName
        return when {
            n.contains("AgeRestricted") -> "Video ini dibatasi usia."
            n.contains("Geographic") -> "Video ini tidak tersedia di negaramu."
            n.contains("Private") -> "Video ini privat."
            n.contains("ReCaptcha") -> "YouTube meminta verifikasi. Coba lagi nanti."
            n.contains("Unavailable") || n.contains("ContentNotAvailable") -> "Video tidak tersedia."
            e is java.io.IOException -> "Tidak ada koneksi internet."
            else -> "Gagal memuat video:\n$n: ${e.message ?: ""}".take(300)
        }
    }

    fun retry() = load(player.currentPosition.takeIf { it > 0 }, forceRefresh = true)

    // ---------------- Pengaturan pemutaran ----------------

    fun setQuality(height: Int) {
        chosenHeight = height
        if (audioOnly) audioOnly = false
        reloadKeepingPosition()
    }

    fun setAudioOnly(on: Boolean) {
        if (audioOnly == on) return
        audioOnly = on
        reloadKeepingPosition()
    }

    private fun reloadKeepingPosition() {
        val pos = player.currentPosition
        val wasPlaying = player.playWhenReady
        load(pos)
        if (!wasPlaying) handler.postDelayed({ player.pause() }, 1500)
    }

    fun enableVideo(on: Boolean) {
        val p = exo ?: return
        p.trackSelectionParameters = p.trackSelectionParameters.buildUpon()
            .setTrackTypeDisabled(C.TRACK_TYPE_VIDEO, !on)
            .build()
    }

    fun setSpeed(speed: Float) {
        Store.speed = speed
        player.playbackParameters = PlaybackParameters(speed)
    }

    fun cycleRepeat(): Int {
        Store.repeatMode = (Store.repeatMode + 1) % 3
        return Store.repeatMode
    }

    fun toggleShuffle(): Boolean {
        Store.shuffle = !Store.shuffle
        return Store.shuffle
    }

    fun togglePlay() {
        val p = exo ?: return
        if (p.playbackState == Player.STATE_ENDED) p.seekTo(0)
        if (p.playbackState == Player.STATE_IDLE && now.value != null) {
            retry(); return
        }
        p.playWhenReady = !p.playWhenReady
    }

    fun stop() {
        savePosition()
        loadJob?.cancel()
        exo?.stop()
        exo?.clearMediaItems()
        now.value = null
        queue.clear()
        cancelSleep()
        PopupPlayer.hide()
        controllerFuture?.let { MediaController.releaseFuture(it) }
        controllerFuture = null
    }

    // ---------------- Timer tidur ----------------

    private var sleepAt = 0L
    private var sleepEndOfVideo = false

    fun setSleepTimer(minutes: Int) {
        if (minutes <= 0) { cancelSleep(); return }
        sleepEndOfVideo = false
        sleepAt = System.currentTimeMillis() + minutes * 60_000L
        sleepState.value = "$minutes menit"
    }

    fun setSleepEndOfVideo() {
        sleepAt = 0
        sleepEndOfVideo = true
        sleepState.value = "Akhir video"
    }

    fun cancelSleep() {
        sleepAt = 0
        sleepEndOfVideo = false
        sleepState.value = null
    }

    fun sleepRemaining(): Long = if (sleepAt > 0) sleepAt - System.currentTimeMillis() else 0

    private fun checkSleep() {
        if (sleepAt > 0 && System.currentTimeMillis() >= sleepAt) {
            sleepAt = 0
            sleepState.value = null
            exo?.pause()
            messages.tryEmit("Timer selesai, pemutaran dihentikan")
        }
    }
}
