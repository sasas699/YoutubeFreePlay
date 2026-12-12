package com.yousup.app.ui

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.view.View
import android.widget.EditText
import android.widget.Toast
import androidx.appcompat.widget.PopupMenu
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.yousup.app.data.ChannelEntry
import com.yousup.app.data.Entry
import com.yousup.app.data.PlaylistEntry
import com.yousup.app.data.Store
import com.yousup.app.data.Video
import com.yousup.app.player.PlayerHub
import com.yousup.app.player.PopupPlayer

object Actions {
    fun open(ctx: Context, e: Entry, list: List<Entry>? = null) {
        when (e) {
            is Video -> playVideo(ctx, e, list?.filterIsInstance<Video>())
            is ChannelEntry -> openChannel(ctx, e.url, e.title)
            is PlaylistEntry -> ctx.startActivity(
                Intent(ctx, ListActivity::class.java)
                    .putExtra(ListActivity.EXTRA_MODE, ListActivity.MODE_REMOTE)
                    .putExtra(ListActivity.EXTRA_ARG, e.url)
                    .putExtra(ListActivity.EXTRA_TITLE, e.title)
            )
        }
    }

    /** Buka halaman video. list != null berarti putar sebagai antrean (playlist). */
    fun playVideo(ctx: Context, v: Video, list: List<Video>? = null) {
        if (!PlayerHub.isCurrent(v.url) || list != null) PlayerHub.play(ctx, v, list)
        else if (PlayerHub.audioOnly) PlayerHub.setAudioOnly(false)
        PopupPlayer.hide()
        ctx.startActivity(Intent(ctx, VideoActivity::class.java))
    }

    fun openChannel(ctx: Context, url: String, name: String = "") {
        if (url.isBlank()) return
        ctx.startActivity(
            Intent(ctx, ChannelActivity::class.java)
                .putExtra(ChannelActivity.EXTRA_URL, url)
                .putExtra(ChannelActivity.EXTRA_NAME, name)
        )
    }

    fun playBackground(ctx: Context, v: Video, list: List<Video>? = null) {
        PlayerHub.play(ctx, v, list, audio = true)
        Toast.makeText(ctx, "Diputar di latar belakang", Toast.LENGTH_SHORT).show()
    }

    fun playPopup(ctx: Context, v: Video?, list: List<Video>? = null) {
        if (!PopupPlayer.canShow(ctx)) {
            MaterialAlertDialogBuilder(ctx)
                .setTitle("Izin popup")
                .setMessage("Izinkan Yousup tampil di atas aplikasi lain agar video bisa diputar di jendela mengambang.")
                .setPositiveButton("Izinkan") { _, _ ->
                    ctx.startActivity(
                        Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:" + ctx.packageName))
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    )
                }
                .setNegativeButton("Batal", null)
                .show()
            return
        }
        if (v != null && (!PlayerHub.isCurrent(v.url) || list != null)) PlayerHub.play(ctx, v, list)
        else if (PlayerHub.audioOnly) PlayerHub.setAudioOnly(false)
        PopupPlayer.show(ctx)
        if (ctx is VideoActivity) ctx.finish()
    }

    fun share(ctx: Context, title: String, url: String) {
        ctx.startActivity(
            Intent.createChooser(
                Intent(Intent.ACTION_SEND).setType("text/plain")
                    .putExtra(Intent.EXTRA_SUBJECT, title)
                    .putExtra(Intent.EXTRA_TEXT, url),
                "Bagikan"
            )
        )
    }

    fun toggleWatchLater(ctx: Context, v: Video) {
        val added = Store.toggleWatchLater(v)
        Toast.makeText(ctx, if (added) "Ditambahkan ke Tonton nanti" else "Dihapus dari Tonton nanti", Toast.LENGTH_SHORT).show()
    }

    fun addToPlaylist(ctx: Context, v: Video) {
        val lists = Store.playlists()
        val names = (listOf("+ Playlist baru") + lists.map { "${it.name}  (${it.items.size})" }).toTypedArray()
        MaterialAlertDialogBuilder(ctx)
            .setTitle("Simpan ke playlist")
            .setItems(names) { _, which ->
                if (which == 0) newPlaylist(ctx) { name ->
                    Store.addToPlaylist(name, v)
                    Toast.makeText(ctx, "Disimpan ke $name", Toast.LENGTH_SHORT).show()
                } else {
                    val name = lists[which - 1].name
                    Store.addToPlaylist(name, v)
                    Toast.makeText(ctx, "Disimpan ke $name", Toast.LENGTH_SHORT).show()
                }
            }
            .show()
    }

    fun newPlaylist(ctx: Context, done: (String) -> Unit) {
        val input = EditText(ctx).apply { hint = "Nama playlist"; setSingleLine() }
        val pad = (20 * ctx.resources.displayMetrics.density).toInt()
        val box = android.widget.FrameLayout(ctx).apply { setPadding(pad, pad / 2, pad, 0); addView(input) }
        MaterialAlertDialogBuilder(ctx)
            .setTitle("Playlist baru")
            .setView(box)
            .setPositiveButton("Buat") { _, _ ->
                val name = input.text.toString().trim()
                if (Store.createPlaylist(name)) done(name)
                else Toast.makeText(ctx, "Nama kosong atau sudah dipakai", Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton("Batal", null)
            .show()
    }

    /** Menu titik tiga pada setiap item. */
    fun menu(
        ctx: Context,
        e: Entry,
        anchor: View,
        list: List<Entry>? = null,
        onRemove: (() -> Unit)? = null,
        removeLabel: String = "Hapus dari daftar"
    ) {
        val pm = PopupMenu(ctx, anchor)
        val m = pm.menu
        when (e) {
            is Video -> {
                m.add(0, 1, 0, "Putar di latar belakang")
                m.add(0, 2, 0, "Putar di popup")
                m.add(0, 3, 0, if (Store.isWatchLater(e.url)) "Hapus dari Tonton nanti" else "Simpan ke Tonton nanti")
                m.add(0, 4, 0, "Simpan ke playlist")
                if (e.uploaderUrl.isNotEmpty()) m.add(0, 5, 0, "Buka channel")
                m.add(0, 6, 0, "Bagikan")
            }
            is ChannelEntry -> {
                m.add(0, 7, 0, if (Store.isSubscribed(e.url)) "Berhenti subscribe" else "Subscribe")
                m.add(0, 6, 0, "Bagikan")
            }
            is PlaylistEntry -> {
                m.add(0, 8, 0, "Putar semua di latar belakang")
                m.add(0, 6, 0, "Bagikan")
            }
        }
        if (onRemove != null) m.add(0, 9, 0, removeLabel)
        val videos = list?.filterIsInstance<Video>()
        pm.setOnMenuItemClickListener { item ->
            when (item.itemId) {
                1 -> playBackground(ctx, e as Video, videos)
                2 -> playPopup(ctx, e as Video, videos)
                3 -> toggleWatchLater(ctx, e as Video)
                4 -> addToPlaylist(ctx, e as Video)
                5 -> (e as Video).let { openChannel(ctx, it.uploaderUrl, it.uploader) }
                6 -> share(ctx, e.title, e.url)
                7 -> {
                    val on = Store.toggleSubscription(e as ChannelEntry)
                    Toast.makeText(ctx, if (on) "Berhasil subscribe" else "Berhenti subscribe", Toast.LENGTH_SHORT).show()
                }
                8 -> ctx.startActivity(
                    Intent(ctx, ListActivity::class.java)
                        .putExtra(ListActivity.EXTRA_MODE, ListActivity.MODE_REMOTE)
                        .putExtra(ListActivity.EXTRA_ARG, e.url)
                        .putExtra(ListActivity.EXTRA_TITLE, e.title)
                        .putExtra(ListActivity.EXTRA_AUTOPLAY_BG, true)
                )
                9 -> onRemove?.invoke()
            }
            true
        }
        pm.show()
    }

    /** Membuka tautan YouTube (dari aplikasi lain / tombol Bagikan). */
    fun handleLink(act: Activity, raw: String): Boolean {
        val url = Regex("https?://\\S+").find(raw)?.value ?: return false
        if (!url.contains("youtu")) return false
        val u = Uri.parse(url)
        return when {
            u.getQueryParameter("list") != null && u.getQueryParameter("v") == null -> {
                act.startActivity(
                    Intent(act, ListActivity::class.java)
                        .putExtra(ListActivity.EXTRA_MODE, ListActivity.MODE_REMOTE)
                        .putExtra(ListActivity.EXTRA_ARG, url)
                ); true
            }
            u.path?.let { it.startsWith("/channel/") || it.startsWith("/@") || it.startsWith("/c/") || it.startsWith("/user/") } == true -> {
                openChannel(act, url); true
            }
            else -> {
                playVideo(act, Video(url = url, title = "")); true
            }
        }
    }
}
