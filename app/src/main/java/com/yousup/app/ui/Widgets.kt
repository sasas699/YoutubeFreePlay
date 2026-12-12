package com.yousup.app.ui

import android.content.Context
import android.util.AttributeSet
import androidx.appcompat.widget.AppCompatImageView

/** Gambar dengan perbandingan lebar:tinggi tetap (mis. 16:9 untuk thumbnail). */
class RatioImageView @JvmOverloads constructor(
    ctx: Context,
    attrs: AttributeSet? = null
) : AppCompatImageView(ctx, attrs) {
    var ratio: Float = 16f / 9f
        set(v) { field = v; requestLayout() }

    init {
        val tag = tag?.toString()
        if (tag != null && tag.contains(":")) {
            val (w, h) = tag.split(":").map { it.toFloatOrNull() ?: 1f }
            ratio = w / h
        }
        scaleType = ScaleType.CENTER_CROP
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec)
        setMeasuredDimension(w, (w / ratio).toInt())
    }
}
