package com.yousup.app

import android.app.Application
import androidx.appcompat.app.AppCompatDelegate
import com.yousup.app.data.Store
import com.yousup.app.net.OkDownloader
import org.schabi.newpipe.extractor.NewPipe
import org.schabi.newpipe.extractor.localization.ContentCountry
import org.schabi.newpipe.extractor.localization.Localization

class App : Application() {
    override fun onCreate() {
        super.onCreate()
        instance = this
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { t, e ->
            try {
                val sw = java.io.StringWriter()
                e.printStackTrace(java.io.PrintWriter(sw))
                java.io.File(filesDir, "crash.txt").writeText(
                    "Yousup ${BuildConfig.VERSION_NAME} • Android ${android.os.Build.VERSION.RELEASE} • ${android.os.Build.MODEL}\n" +
                        "Thread: ${t.name}\n\n" + sw.toString().take(6000)
                )
            } catch (_: Throwable) { }
            previous?.uncaughtException(t, e)
        }
        Store.init(this)
        applyTheme()
        NewPipe.init(OkDownloader, Localization("id", "ID"), ContentCountry(Store.country))
    }

    companion object {
        lateinit var instance: App
            private set

        fun applyTheme() {
            AppCompatDelegate.setDefaultNightMode(
                when (Store.theme) {
                    "light" -> AppCompatDelegate.MODE_NIGHT_NO
                    "system" -> AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM
                    else -> AppCompatDelegate.MODE_NIGHT_YES
                }
            )
        }
    }
}
