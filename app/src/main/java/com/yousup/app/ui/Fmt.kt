package com.yousup.app.ui

import java.util.Locale

object Fmt {
    fun count(n: Long): String = when {
        n < 0 -> ""
        n < 1_000 -> n.toString()
        n < 1_000_000 -> trim(n / 1_000.0) + " rb"
        n < 1_000_000_000 -> trim(n / 1_000_000.0) + " jt"
        else -> trim(n / 1_000_000_000.0) + " M"
    }

    private fun trim(d: Double): String {
        val s = if (d < 10) String.format(Locale("id"), "%.1f", d) else d.toLong().toString()
        return s.removeSuffix(",0")
    }

    fun views(n: Long) = if (n < 0) "" else count(n) + " x ditonton"
    fun subs(n: Long) = if (n < 0) "" else count(n) + " subscriber"

    fun duration(sec: Long): String {
        if (sec <= 0) return ""
        val h = sec / 3600
        val m = (sec % 3600) / 60
        val s = sec % 60
        return if (h > 0) String.format(Locale.US, "%d:%02d:%02d", h, m, s)
        else String.format(Locale.US, "%d:%02d", m, s)
    }

    fun join(vararg parts: String?) = parts.filter { !it.isNullOrBlank() }.joinToString(" • ")
}
