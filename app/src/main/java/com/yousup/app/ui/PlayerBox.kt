package com.yousup.app.ui

import android.content.Context
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.ViewConfiguration
import android.widget.FrameLayout
import kotlin.math.abs

/**
 * Wadah pemutar dengan gerakan geser: sisi kiri untuk kecerahan, sisi kanan untuk volume.
 * Ketukan biasa tetap diteruskan ke kontrol pemutar.
 */
class PlayerBox @JvmOverloads constructor(ctx: Context, attrs: AttributeSet? = null) :
    FrameLayout(ctx, attrs) {

    /** (sisiKiri, perubahan 0..1 relatif tinggi) */
    var onVerticalDrag: ((Boolean, Float) -> Unit)? = null
    var onDragEnd: (() -> Unit)? = null
    var gesturesEnabled = true

    private val slop = ViewConfiguration.get(ctx).scaledTouchSlop * 2
    private var downX = 0f
    private var downY = 0f
    private var lastY = 0f
    private var left = false
    private var dragging = false

    override fun onInterceptTouchEvent(ev: MotionEvent): Boolean {
        if (!gesturesEnabled) return false
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = ev.x; downY = ev.y; lastY = ev.y; dragging = false
                left = ev.x < width / 2f
            }
            MotionEvent.ACTION_MOVE -> {
                val dy = ev.y - downY
                val dx = ev.x - downX
                // Abaikan geseran di tepi atas/bawah (bilah status & bilah kemajuan)
                if (!dragging && abs(dy) > slop && abs(dy) > abs(dx) * 2 &&
                    downY > height * 0.12f && downY < height * 0.82f
                ) {
                    dragging = true
                    lastY = ev.y
                    return true
                }
            }
        }
        return false
    }

    override fun onTouchEvent(ev: MotionEvent): Boolean {
        if (!dragging) return super.onTouchEvent(ev)
        when (ev.actionMasked) {
            MotionEvent.ACTION_MOVE -> {
                val delta = (lastY - ev.y) / height.coerceAtLeast(1)
                lastY = ev.y
                onVerticalDrag?.invoke(left, delta)
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                dragging = false
                onDragEnd?.invoke()
            }
        }
        return true
    }
}
