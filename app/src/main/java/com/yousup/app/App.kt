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
