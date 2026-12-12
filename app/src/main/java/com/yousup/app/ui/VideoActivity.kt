package com.yousup.app.ui

import android.annotation.SuppressLint
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.media.AudioManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.method.LinkMovementMethod
import android.text.util.Linkify
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatActivity
import androidx.core.text.HtmlCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.ui.PlayerView
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import coil.load
import coil.transform.CircleCropTransformation
import com.google.android.material.button.MaterialButton
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.materialswitch.MaterialSwitch
import com.yousup.app.R
import com.yousup.app.data.ChannelEntry
import com.yousup.app.data.Store
import com.yousup.app.data.Video
import com.yousup.app.data.bestImage
import com.yousup.app.player.NowPlaying
import com.yousup.app.player.PlayerHub
import com.yousup.app.player.PopupPlayer
import com.yousup.app.player.QueuePlayer
import com.yousup.app.player.YtSources
import kotlinx.coroutines.launch
import org.schabi.newpipe.extractor.stream.Description
import org.schabi.newpipe.extractor.stream.StreamInfoItem

class VideoActivity : AppCompatActivity() {
    private lateinit var box: PlayerBox
    private lateinit var playerView: PlayerView
    private lateinit var top: View
    private lateinit var loading: View
    private lateinit var errorBox: View
    private lateinit var errorText: TextView
    private lateinit var list: RecyclerView
    private lateinit var adapter: EntryAdapter
    private lateinit var details: View
    private lateinit var btnQuality: TextView
    private lateinit var btnSpeed: TextView
    private lateinit var btnRepeat: ImageButton
    private lateinit var btnAudio: ImageButton
    private lateinit var btnTimer: ImageButton
    private lateinit var gestureInfo: TextView
    private lateinit var audioThumb: ImageView
    private val handler = Handler(Looper.getMainLooper())
    private var fullscreen = false
    private var shownUrl: String? = null
    private var descExpanded = false
    private var listener: Player.Listener? = null
    private val queuePlayer by lazy { QueuePlayer(PlayerHub.player) }
    private var brightness = -1f

    override fun onCreate(savedInstanceState: Bundle?) {
        setTheme(R.style.VideoTheme)
        super.onCreate(savedInstanceState)
        if (PlayerHub.now.value == null) { finish(); return }
        setContentView(R.layout.activity_video)
        bindViews()
        setupPlayer()
        setupList()

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (fullscreen) setFullscreen(false) else finish()
            }
        })

        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch { PlayerHub.now.collect { render(it) } }
                launch { PlayerHub.messages.collect { Toast.makeText(this@VideoActivity, it, Toast.LENGTH_SHORT).show() } }
                launch { PlayerHub.sleepState.collect { btnTimer.alpha = if (it == null) 0.85f else 1f; btnTimer.isActivated = it != null } }
            }
        }
        if (resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE) setFullscreen(true)
        else layoutPlayerBox()
    }

    private fun bindViews() {
        box = findViewById(R.id.playerBox)
        playerView = findViewById(R.id.playerView)
        top = findViewById(R.id.topControls)
        loading = findViewById(R.id.loading)
        errorBox = findViewById(R.id.errorBox)
        errorText = findViewById(R.id.errorText)
        list = findViewById(R.id.list)
        btnQuality = findViewById(R.id.btnQuality)
        btnSpeed = findViewById(R.id.btnSpeed)
        btnRepeat = findViewById(R.id.btnRepeat)
        btnAudio = findViewById(R.id.btnAudio)
        btnTimer = findViewById(R.id.btnTimer)
        gestureInfo = findViewById(R.id.gestureInfo)
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun setupPlayer() {
        playerView.player = queuePlayer
        playerView.keepScreenOn = true
        playerView.setShowSubtitleButton(true)
        playerView.setFullscreenButtonClickListener { setFullscreen(!fullscreen) }
        playerView.setControllerVisibilityListener(PlayerView.ControllerVisibilityListener { vis ->
            top.visibility = vis
        })
        audioThumb = ImageView(this).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            alpha = 0.55f
            visibility = View.GONE
        }
        playerView.overlayFrameLayout?.addView(
            audioThumb, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        )

        findViewById<View>(R.id.btnCollapse).setOnClickListener {
            if (fullscreen) setFullscreen(false) else finish()
        }
        findViewById<View>(R.id.btnRetry).setOnClickListener { PlayerHub.retry() }
        findViewById<View>(R.id.btnPopup).setOnClickListener { Actions.playPopup(this, null) }
        btnAudio.setOnClickListener {
            PlayerHub.setAudioOnly(!PlayerHub.audioOnly)
            Toast.makeText(this, if (PlayerHub.audioOnly) "Mode musik: hanya suara (hemat kuota)" else "Mode video", Toast.LENGTH_SHORT).show()
        }
        btnQuality.setOnClickListener { chooseQuality() }
        btnSpeed.setOnClickListener { chooseSpeed() }
        btnTimer.setOnClickListener { chooseTimer() }
        btnRepeat.setOnClickListener {
            val m = PlayerHub.cycleRepeat()
            Toast.makeText(this, arrayOf("Ulangi: mati", "Ulangi semua", "Ulangi satu video")[m], Toast.LENGTH_SHORT).show()
            updateButtons()
        }

        box.gesturesEnabled = Store.gestures
        val audio = getSystemService(AUDIO_SERVICE) as AudioManager
        var volAcc = 0f
        box.onVerticalDrag = { leftSide, delta ->
            if (leftSide) {
                if (brightness < 0) {
                    brightness = window.attributes.screenBrightness.takeIf { it >= 0 } ?: 0.5f
                }
                brightness = (brightness + delta).coerceIn(0.01f, 1f)
                window.attributes = window.attributes.apply { screenBrightness = brightness }
                showGesture("☀ ${(brightness * 100).toInt()}%")
            } else {
                val max = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
                volAcc += delta * max * 1.2f
                val steps = volAcc.toInt()
                if (steps != 0) {
                    volAcc -= steps
                    val v = (audio.getStreamVolume(AudioManager.STREAM_MUSIC) + steps).coerceIn(0, max)
                    audio.setStreamVolume(AudioManager.STREAM_MUSIC, v, 0)
                }
                val cur = audio.getStreamVolume(AudioManager.STREAM_MUSIC)
                showGesture("🔊 ${cur * 100 / max.coerceAtLeast(1)}%")
            }
        }
        box.onDragEnd = { handler.postDelayed(hideGesture, 600) }

        listener = object : Player.Listener {
            override fun onPlaybackStateChanged(state: Int) = updateLoading()
            override fun onVideoSizeChanged(videoSize: VideoSize) {
                if (!fullscreen) layoutPlayerBox()
            }
            override fun onPlaybackParametersChanged(p: androidx.media3.common.PlaybackParameters) = updateButtons()
        }
        PlayerHub.player.addListener(listener!!)
        updateButtons()
    }

    private val hideGesture = Runnable { gestureInfo.visibility = View.GONE }

    private fun showGesture(text: String) {
        handler.removeCallbacks(hideGesture)
        gestureInfo.text = text
        gestureInfo.visibility = View.VISIBLE
    }

    private fun setupList() {
        list.layoutManager = LinearLayoutManager(this)
        details = LayoutInflater.from(this).inflate(R.layout.video_details, list, false)
        adapter = EntryAdapter(Style.ROW, { e, i ->
            val np = PlayerHub.now.value
            if (e is Video && fromQueue()) {
                PlayerHub.playAt(PlayerHub.queue.indexOfFirst { it.url == e.url })
            } else if (e is Video) {
                PlayerHub.play(this, e)
            } else {
                Actions.open(this, e)
            }
                if (np != null) list.scrollToPosition(0)
        }) { e, anchor, _ -> Actions.menu(this, e, anchor, null) }
        adapter.header = details
        list.layoutManager = LinearLayoutManager(this)
        list.adapter = adapter

        val sw = details.findViewById<MaterialSwitch>(R.id.autoplaySwitch)
        sw.isChecked = Store.autoplayNext
        sw.setOnCheckedChangeListener { _, on ->
            androidx.preference.PreferenceManager.getDefaultSharedPreferences(this).edit().putBoolean("autoplay", on).apply()
        }
        details.findViewById<TextView>(R.id.shuffleBtn).setOnClickListener {
            val on = PlayerHub.toggleShuffle()
            Toast.makeText(this, if (on) "Acak: nyala" else "Acak: mati", Toast.LENGTH_SHORT).show()
            updateButtons()
        }
        details.findViewById<View>(R.id.titleBox).setOnClickListener { toggleDescription() }
        details.findViewById<TextView>(R.id.vDesc).setOnClickListener { toggleDescription() }
    }

    private fun fromQueue() = PlayerHub.isListQueue

    private fun toggleDescription() {
        descExpanded = !descExpanded
        val d = details.findViewById<TextView>(R.id.vDesc)
        d.maxLines = if (descExpanded) Int.MAX_VALUE else 3
        details.findViewById<TextView>(R.id.vTitle).maxLines = if (descExpanded) 10 else 3
    }

    private fun render(np: NowPlaying?) {
        if (np == null) { finish(); return }
        updateLoading()
        errorBox.visibility = if (np.error != null) View.VISIBLE else View.GONE
        errorText.text = np.error ?: ""
        val v = np.video
        findViewById<TextView>(R.id.fsTitle).text = v.title
        details.findViewById<TextView>(R.id.vTitle).text = v.title.ifEmpty { "Memuat…" }
        audioThumb.visibility = if (PlayerHub.audioOnly) View.VISIBLE else View.GONE
        if (PlayerHub.audioOnly) audioThumb.load(v.thumb)
        updateButtons()

        val info = np.info ?: return
        if (shownUrl == info.url) return
        shownUrl = info.url
        descExpanded = false
        details.findViewById<TextView>(R.id.vMeta).text =
            Fmt.join(Fmt.views(info.viewCount), info.textualUploadDate)
        details.findViewById<TextView>(R.id.vChannel).text = info.uploaderName
        details.findViewById<TextView>(R.id.vSubs).text = Fmt.subs(info.uploaderSubscriberCount)
        details.findViewById<ImageView>(R.id.vAvatar).load(bestImage(info.uploaderAvatars, small = true)) {
            transformations(CircleCropTransformation()); placeholder(R.drawable.circle_placeholder)
        }
        details.findViewById<View>(R.id.channelRow).setOnClickListener {
            Actions.openChannel(this, info.uploaderUrl ?: "", info.uploaderName ?: "")
        }
        val channel = ChannelEntry(
            info.uploaderUrl ?: "", info.uploaderName ?: "",
            bestImage(info.uploaderAvatars, small = true), info.uploaderSubscriberCount
        )
        val sub = details.findViewById<MaterialButton>(R.id.btnSubscribe)
        fun paintSub() {
            val on = Store.isSubscribed(channel.url)
            sub.text = if (on) "Disubscribe" else "Subscribe"
            sub.alpha = if (on) 0.6f else 1f
        }
        paintSub()
        sub.setOnClickListener { Store.toggleSubscription(channel); paintSub() }

        val desc = details.findViewById<TextView>(R.id.vDesc)
        val d: Description? = info.description
        val text = d?.content() ?: ""
        desc.text = if (d?.type() == Description.Type.HTML) HtmlCompat.fromHtml(text, HtmlCompat.FROM_HTML_MODE_COMPACT) else text
        if (d?.type() != Description.Type.HTML) Linkify.addLinks(desc, Linkify.WEB_URLS)
        desc.movementMethod = LinkMovementMethod.getInstance()
        desc.maxLines = 3
        desc.visibility = if (text.isBlank()) View.GONE else View.VISIBLE

        buildActions(v, info.likeCount)

        if (PlayerHub.isListQueue) {
            adapter.set(PlayerHub.queue.toList())
        } else {
            adapter.set(info.relatedItems.mapNotNull { (it as? StreamInfoItem)?.let(Video::from) })
        }
        adapter.highlightUrl = info.url
        details.findViewById<TextView>(R.id.nextLabel).text = if (fromQueue()) "Antrean (${PlayerHub.queue.size})" else "Berikutnya"
        list.scrollToPosition(0)
    }

    private fun buildActions(v: Video, likes: Long) {
        val row = details.findViewById<LinearLayout>(R.id.actions)
        row.removeAllViews()
        fun add(icon: Int, label: String, click: (View) -> Unit) {
            val b = LayoutInflater.from(this).inflate(R.layout.action_button, row, false)
            b.findViewById<ImageView>(R.id.aIcon).setImageResource(icon)
            b.findViewById<TextView>(R.id.aLabel).text = label
            b.setOnClickListener(click)
            row.addView(b)
        }
        add(R.drawable.ic_like, if (likes > 0) Fmt.count(likes) else "Suka") {
            Toast.makeText(this, "Suka hanya tersimpan di YouTube saat login di aplikasi YouTube", Toast.LENGTH_SHORT).show()
        }
        add(R.drawable.ic_headphones, "Latar belakang") {
            PlayerHub.setAudioOnly(true)
            Toast.makeText(this, "Diputar di latar belakang. Kamu bisa menutup aplikasi.", Toast.LENGTH_SHORT).show()
            moveTaskToBack(true)
        }
        add(R.drawable.ic_popup, "Popup") { Actions.playPopup(this, null) }
        add(R.drawable.ic_watch_later, if (Store.isWatchLater(v.url)) "Tersimpan" else "Tonton nanti") {
            Actions.toggleWatchLater(this, v); buildActions(v, likes)
        }
        add(R.drawable.ic_playlist_add, "Simpan") { Actions.addToPlaylist(this, v) }
        add(R.drawable.ic_share, "Bagikan") { Actions.share(this, v.title, v.url) }
        add(R.drawable.ic_timer, "Timer") { chooseTimer() }
    }

    private fun updateLoading() {
        val np = PlayerHub.now.value
        loading.visibility = if (np?.loading == true ||
            (np?.error == null && PlayerHub.player.playbackState == Player.STATE_BUFFERING)
        ) View.VISIBLE else View.GONE
    }

    private fun updateButtons() {
        val np = PlayerHub.now.value
        btnQuality.text = when {
            PlayerHub.audioOnly -> "Audio"
            np?.info != null && np.height > 0 -> YtSources.label(np.info, np.height)
            else -> "Auto"
        }
        val s = PlayerHub.player.playbackParameters.speed
        btnSpeed.text = (if (s == s.toInt().toFloat()) s.toInt().toString() else s.toString()) + "x"
        btnRepeat.setImageResource(if (Store.repeatMode == 2) R.drawable.ic_repeat_one else R.drawable.ic_repeat)
        btnRepeat.alpha = if (Store.repeatMode == 0) 0.45f else 1f
        btnAudio.alpha = if (PlayerHub.audioOnly) 1f else 0.85f
        btnAudio.setColorFilter(if (PlayerHub.audioOnly) getColor(R.color.accent) else 0xFFFFFFFF.toInt())
        if (::details.isInitialized) {
            details.findViewById<TextView>(R.id.shuffleBtn).setTextColor(
                if (Store.shuffle) getColor(R.color.accent) else getColor(R.color.text2)
            )
        }
    }

    private fun chooseQuality() {
        val info = PlayerHub.now.value?.info ?: return
        val heights = YtSources.qualities(info)
        val labels = heights.map { YtSources.label(info, it) } + "Hanya audio (mode musik)"
        val current = if (PlayerHub.audioOnly) labels.size - 1 else heights.indexOf(PlayerHub.now.value?.height ?: -1)
        MaterialAlertDialogBuilder(this)
            .setTitle("Kualitas video")
            .setSingleChoiceItems(labels.toTypedArray(), current) { dlg, which ->
                if (which == labels.size - 1) PlayerHub.setAudioOnly(true)
                else PlayerHub.setQuality(heights[which])
                dlg.dismiss()
            }
            .show()
    }

    private fun chooseSpeed() {
        val speeds = floatArrayOf(0.25f, 0.5f, 0.75f, 1f, 1.25f, 1.5f, 1.75f, 2f, 3f)
        val labels = speeds.map { if (it == 1f) "Normal" else "${it}x" }.toTypedArray()
        val cur = speeds.indexOfFirst { it == PlayerHub.player.playbackParameters.speed }
        MaterialAlertDialogBuilder(this)
            .setTitle("Kecepatan putar")
            .setSingleChoiceItems(labels, cur) { dlg, which ->
                PlayerHub.setSpeed(speeds[which]); updateButtons(); dlg.dismiss()
            }
            .show()
    }

    private fun chooseTimer() {
        val mins = intArrayOf(0, 10, 15, 30, 45, 60, 90, 120)
        val labels = mins.map { if (it == 0) "Matikan timer" else "$it menit" } + "Setelah video ini selesai"
        val rem = PlayerHub.sleepRemaining()
        val title = if (rem > 0) "Timer tidur (sisa ${rem / 60000 + 1} menit)"
        else if (PlayerHub.sleepState.value != null) "Timer tidur (${PlayerHub.sleepState.value})" else "Timer tidur"
        MaterialAlertDialogBuilder(this)
            .setTitle(title)
            .setItems(labels.toTypedArray()) { _, which ->
                if (which == labels.size - 1) {
                    PlayerHub.setSleepEndOfVideo()
                    Toast.makeText(this, "Berhenti setelah video ini", Toast.LENGTH_SHORT).show()
                } else {
                    PlayerHub.setSleepTimer(mins[which])
                    Toast.makeText(this, if (mins[which] == 0) "Timer dimatikan" else "Berhenti dalam ${mins[which]} menit", Toast.LENGTH_SHORT).show()
                }
            }
            .show()
    }

    // ---------------- Layar penuh ----------------

    private fun layoutPlayerBox() {
        val w = resources.displayMetrics.widthPixels
        val h = resources.displayMetrics.heightPixels
        val size = PlayerHub.player.videoSize
        val vertical = size.height > size.width && size.width > 0
        val height = if (vertical) minOf(w * 16 / 9, (h * 0.62f).toInt()) else w * 9 / 16
        box.layoutParams = box.layoutParams.apply { this.height = height }
    }

    private fun setFullscreen(on: Boolean) {
        fullscreen = on
        val ctrl = WindowCompat.getInsetsController(window, window.decorView)
        if (on) {
            list.visibility = View.GONE
            box.layoutParams = box.layoutParams.apply { height = ViewGroup.LayoutParams.MATCH_PARENT }
            (box.layoutParams as LinearLayout.LayoutParams).weight = 1f
            ctrl.hide(WindowInsetsCompat.Type.systemBars())
            ctrl.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            if (android.os.Build.VERSION.SDK_INT >= 28) {
                window.attributes = window.attributes.apply {
                    layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
                }
            }
            val size = PlayerHub.player.videoSize
            if (resources.configuration.orientation != Configuration.ORIENTATION_LANDSCAPE) {
                requestedOrientation = if (size.height > size.width) ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT
                else ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            }
        } else {
            list.visibility = View.VISIBLE
            (box.layoutParams as LinearLayout.LayoutParams).weight = 0f
            ctrl.show(WindowInsetsCompat.Type.systemBars())
            requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
            handler.postDelayed({ requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED }, 2500)
            layoutPlayerBox()
        }
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        if (newConfig.orientation == Configuration.ORIENTATION_LANDSCAPE && !fullscreen) setFullscreen(true)
        else if (newConfig.orientation == Configuration.ORIENTATION_PORTRAIT && fullscreen &&
            requestedOrientation == ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        ) setFullscreen(false)
        else if (!fullscreen) layoutPlayerBox()
    }

    // ---------------- Siklus hidup ----------------

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        shownUrl = null
        PlayerHub.now.value?.let { render(it) }
    }

    override fun onStart() {
        super.onStart()
        if (PopupPlayer.isShowing) PopupPlayer.hide()
        playerView.player = null
        playerView.player = queuePlayer
        setVideoTrackEnabled(true)
    }

    override fun onStop() {
        super.onStop()
        if (isFinishing || PopupPlayer.isShowing) return
        if (!Store.autoBackground && !isChangingConfigurations) {
            PlayerHub.player.pause()
        } else {
            // Di latar belakang hanya suara yang diproses agar hemat baterai
            setVideoTrackEnabled(false)
        }
    }

    private fun setVideoTrackEnabled(on: Boolean) = PlayerHub.enableVideo(on)

    override fun onDestroy() {
        listener?.let { PlayerHub.player.removeListener(it) }
        if (::playerView.isInitialized && playerView.player === queuePlayer) playerView.player = null
        handler.removeCallbacksAndMessages(null)
        if (isFinishing && !PopupPlayer.isShowing && PlayerHub.now.value != null) setVideoTrackEnabled(false)
        super.onDestroy()
    }
}
