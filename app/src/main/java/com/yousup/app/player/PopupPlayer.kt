package com.yousup.app.player

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.graphics.PixelFormat
import android.os.Build
import android.provider.Settings
import android.view.Gravity
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.ImageButton
import androidx.media3.ui.PlayerView
import com.yousup.app.R
import com.yousup.app.ui.VideoActivity
import kotlin.math.abs

/** Pemutar mengambang (popup) di atas aplikasi lain. */
@SuppressLint("StaticFieldLeak")
object PopupPlayer {
    private var root: View? = null
    private var wm: WindowManager? = null
    private var params: WindowManager.LayoutParams? = null

    val isShowing get() = root != null

    fun canShow(ctx: Context) =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.M || Settings.canDrawOverlays(ctx)

    @SuppressLint("ClickableViewAccessibility", "InflateParams")
    fun show(ctx: Context) {
        val app = ctx.applicationContext
        if (!canShow(app)) return
        if (root != null) return
        val windowManager = app.getSystemService(Context.WINDOW_SERVICE) as WindowManager
        val metrics = app.resources.displayMetrics
        val width = (minOf(metrics.widthPixels, metrics.heightPixels) * 0.62f).toInt()
        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O)
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        else @Suppress("DEPRECATION") WindowManager.LayoutParams.TYPE_PHONE
        val lp = WindowManager.LayoutParams(
            width, width * 9 / 16, type,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = metrics.widthPixels - width - 24
            y = metrics.heightPixels / 2
        }
        val view = LayoutInflater.from(android.view.ContextThemeWrapper(app, R.style.AppTheme))
            .inflate(R.layout.popup_player, null)
        val frame = view as DragFrame
        val playerView = view.findViewById<PlayerView>(R.id.popupPlayerView)
        PlayerHub.enableVideo(true)
        playerView.player = QueuePlayer(PlayerHub.player)
        view.findViewById<ImageButton>(R.id.popupClose).setOnClickListener {
            PlayerHub.player.pause()
            hide()
        }
        view.findViewById<ImageButton>(R.id.popupExpand).setOnClickListener {
            hide()
            app.startActivity(
                Intent(app, VideoActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            )
        }
        frame.onMove = { dx, dy ->
            lp.x += dx.toInt(); lp.y += dy.toInt()
            windowManager.updateViewLayout(view, lp)
        }
        frame.onScale = { f ->
            val w = (lp.width * f).toInt().coerceIn(metrics.widthPixels / 3, metrics.widthPixels)
            lp.width = w; lp.height = w * 9 / 16
            windowManager.updateViewLayout(view, lp)
        }
        windowManager.addView(view, lp)
        root = view; wm = windowManager; params = lp
    }

    fun hide() {
        val v = root ?: return
        v.findViewById<PlayerView>(R.id.popupPlayerView)?.player = null
        try { wm?.removeView(v) } catch (_: Exception) { }
        root = null; wm = null; params = null
    }
}

/** Bingkai popup yang bisa digeser dan diperbesar/diperkecil dengan dua jari. */
class DragFrame @JvmOverloads constructor(
    ctx: Context,
    attrs: android.util.AttributeSet? = null
) : FrameLayout(ctx, attrs) {
    var onMove: ((Float, Float) -> Unit)? = null
    var onScale: ((Float) -> Unit)? = null
    private val slop = ViewConfiguration.get(ctx).scaledTouchSlop
    private var downX = 0f
    private var downY = 0f
    private var lastX = 0f
    private var lastY = 0f
    private var dragging = false
    private val scaler = ScaleGestureDetector(ctx, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
        override fun onScale(detector: ScaleGestureDetector): Boolean {
            onScale?.invoke(detector.scaleFactor)
            return true
        }
    })

    override fun onInterceptTouchEvent(ev: MotionEvent): Boolean {
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = ev.rawX; downY = ev.rawY; lastX = ev.rawX; lastY = ev.rawY; dragging = false
            }
            MotionEvent.ACTION_POINTER_DOWN -> return true
            MotionEvent.ACTION_MOVE -> {
                if (abs(ev.rawX - downX) > slop || abs(ev.rawY - downY) > slop) {
                    dragging = true
                    return true
                }
            }
        }
        return false
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(ev: MotionEvent): Boolean {
        scaler.onTouchEvent(ev)
        if (ev.pointerCount > 1) return true
        when (ev.actionMasked) {
            MotionEvent.ACTION_MOVE -> {
                if (!scaler.isInProgress) onMove?.invoke(ev.rawX - lastX, ev.rawY - lastY)
                lastX = ev.rawX; lastY = ev.rawY
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> dragging = false
        }
        return true
    }
}
