package com.yousup.app.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.View
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.ProgressBar
import android.widget.TextView
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.fragment.app.Fragment
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.media3.common.Player
import coil.load
import com.google.android.material.bottomnavigation.BottomNavigationView
import com.yousup.app.R
import com.yousup.app.player.PlayerHub
import kotlinx.coroutines.launch

class MainActivity : AppCompatActivity() {
    private val fragments = mutableMapOf<Int, Fragment>()
    private var current = R.id.nav_home
    private lateinit var nav: BottomNavigationView
    private val handler = Handler(Looper.getMainLooper())
    private var playerListener: Player.Listener? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        PlayerHub.init(this)

        nav = findViewById(R.id.nav)
        findViewById<View>(R.id.btnSearch).setOnClickListener {
            startActivity(Intent(this, SearchActivity::class.java))
        }
        findViewById<View>(R.id.btnSettings).setOnClickListener {
            startActivity(Intent(this, SettingsActivity::class.java))
        }

        // Pulihkan fragmen setelah rotasi/proses dibuat ulang
        listOf(R.id.nav_home, R.id.nav_shorts, R.id.nav_subs, R.id.nav_library).forEach { id ->
            supportFragmentManager.findFragmentByTag("tab$id")?.let { fragments[id] = it }
        }
        current = savedInstanceState?.getInt("tab") ?: R.id.nav_home
        show(current)
        nav.selectedItemId = current
        nav.setOnItemSelectedListener { show(it.itemId); true }
        nav.setOnItemReselectedListener { item ->
            (fragments[item.itemId] as? FeedFragment)?.reload()
        }

        setupMini()
        askNotificationPermission()

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (current != R.id.nav_home) {
                    nav.selectedItemId = R.id.nav_home
                } else {
                    // Tetap putar di latar belakang
                    moveTaskToBack(true)
                }
            }
        })

        if (savedInstanceState == null) handleIntent(intent)
        showLastCrash()
    }

    private fun showLastCrash() {
        val f = java.io.File(filesDir, "crash.txt")
        if (!f.exists()) return
        val text = f.readText()
        f.delete()
        val tv = TextView(this).apply {
            this.text = text
            textSize = 11f
            setTextIsSelectable(true)
            setPadding(40, 20, 40, 20)
        }
        val scroll = android.widget.ScrollView(this).apply { addView(tv) }
        com.google.android.material.dialog.MaterialAlertDialogBuilder(this)
            .setTitle("Yousup sempat tertutup")
            .setMessage("Salin teks ini lalu kirim ke Claude agar bisa diperbaiki.")
            .setView(scroll)
            .setPositiveButton("Salin") { _, _ ->
                val cm = getSystemService(android.content.ClipboardManager::class.java)
                cm.setPrimaryClip(android.content.ClipData.newPlainText("crash", text))
                android.widget.Toast.makeText(this, "Disalin", android.widget.Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton("Tutup", null)
            .show()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIntent(intent)
    }

    private fun handleIntent(intent: Intent?) {
        intent ?: return
        val raw = when (intent.action) {
            Intent.ACTION_VIEW -> intent.dataString
            Intent.ACTION_SEND -> intent.getStringExtra(Intent.EXTRA_TEXT)
            else -> null
        } ?: return
        Actions.handleLink(this, raw)
    }

    private fun show(id: Int) {
        val tx = supportFragmentManager.beginTransaction()
        fragments.values.forEach { tx.hide(it) }
        val f = fragments[id] ?: when (id) {
            R.id.nav_shorts -> ShortsFragment()
            R.id.nav_subs -> SubsFragment()
            R.id.nav_library -> LibraryFragment()
            else -> HomeFragment()
        }.also {
            fragments[id] = it
            tx.add(R.id.content, it, "tab$id")
        }
        tx.show(f)
        tx.commitNowAllowingStateLoss()
        current = id
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putInt("tab", current)
    }

    // ---------------- Mini player ----------------

    private fun setupMini() {
        val mini = findViewById<View>(R.id.mini)
        val thumb = findViewById<ImageView>(R.id.miniThumb)
        val title = findViewById<TextView>(R.id.miniTitle)
        val sub = findViewById<TextView>(R.id.miniSub)
        val play = findViewById<ImageButton>(R.id.miniPlay)
        val progress = findViewById<ProgressBar>(R.id.miniProgress)
        mini.setOnClickListener { startActivity(Intent(this, VideoActivity::class.java)) }
        play.setOnClickListener { PlayerHub.togglePlay() }
        findViewById<View>(R.id.miniNext).setOnClickListener { PlayerHub.next() }
        findViewById<View>(R.id.miniClose).setOnClickListener { PlayerHub.stop() }

        fun updatePlayIcon() {
            play.setImageResource(if (PlayerHub.player.playWhenReady) R.drawable.ic_pause else R.drawable.ic_play)
        }
        playerListener = object : Player.Listener {
            override fun onEvents(player: Player, events: Player.Events) = updatePlayIcon()
        }
        PlayerHub.player.addListener(playerListener!!)

        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                PlayerHub.now.collect { np ->
                    if (np == null) {
                        mini.visibility = View.GONE
                    } else {
                        mini.visibility = View.VISIBLE
                        title.text = np.video.title.ifEmpty { "Memuat…" }
                        sub.text = when {
                            np.error != null -> np.error
                            np.loading -> "Memuat…"
                            else -> np.video.uploader
                        }
                        thumb.load(np.video.thumb) { placeholder(R.color.placeholder) }
                        updatePlayIcon()
                    }
                }
            }
        }
        val tick = object : Runnable {
            override fun run() {
                val p = PlayerHub.player
                if (mini.visibility == View.VISIBLE && p.duration > 0) {
                    progress.progress = (p.currentPosition * 1000 / p.duration).toInt()
                } else progress.progress = 0
                handler.postDelayed(this, 500)
            }
        }
        handler.post(tick)
    }

    private fun askNotificationPermission() {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            ActivityCompat.requestPermissions(this, arrayOf(Manifest.permission.POST_NOTIFICATIONS), 7)
        }
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        playerListener?.let { PlayerHub.player.removeListener(it) }
        super.onDestroy()
    }
}
