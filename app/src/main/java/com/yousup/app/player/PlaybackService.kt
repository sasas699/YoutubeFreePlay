package com.yousup.app.player

import android.app.PendingIntent
import android.content.Intent
import androidx.media3.common.ForwardingPlayer
import androidx.media3.common.Player
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import com.yousup.app.ui.VideoActivity

/** Layanan pemutaran latar belakang: notifikasi, layar kunci, tombol headset. */
class PlaybackService : MediaSessionService() {
    private var session: MediaSession? = null

    override fun onCreate() {
        super.onCreate()
        PlayerHub.init(this)
        val open = PendingIntent.getActivity(
            this, 1,
            Intent(this, VideoActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        session = MediaSession.Builder(this, QueuePlayer(PlayerHub.player))
            .setSessionActivity(open)
            .build()
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = session

    override fun onTaskRemoved(rootIntent: Intent?) {
        val p = PlayerHub.player
        if (!p.playWhenReady || p.mediaItemCount == 0) {
            PlayerHub.stop()
            stopSelf()
        }
    }

    override fun onDestroy() {
        session?.release()
        session = null
        super.onDestroy()
    }
}

/** Menambahkan tombol Berikutnya/Sebelumnya di notifikasi sesuai antrean Yousup. */
class QueuePlayer(player: Player) : ForwardingPlayer(player) {
    override fun getAvailableCommands(): Player.Commands =
        super.getAvailableCommands().buildUpon()
            .add(Player.COMMAND_SEEK_TO_NEXT)
            .add(Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM)
            .add(Player.COMMAND_SEEK_TO_PREVIOUS)
            .add(Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM)
            .build()

    override fun isCommandAvailable(command: Int): Boolean =
        availableCommands.contains(command)

    override fun hasNextMediaItem(): Boolean = PlayerHub.hasNext()
    override fun hasPreviousMediaItem(): Boolean = true

    override fun seekToNext() = PlayerHub.next()
    override fun seekToNextMediaItem() = PlayerHub.next()
    override fun seekToPrevious() = PlayerHub.previous()
    override fun seekToPreviousMediaItem() = PlayerHub.previous()
}
