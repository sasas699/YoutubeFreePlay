package com.yousup.app.ui

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.view.View
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.preference.ListPreference
import androidx.preference.Preference
import androidx.preference.PreferenceFragmentCompat
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.yousup.app.App
import com.yousup.app.BuildConfig
import com.yousup.app.R
import com.yousup.app.data.Store

class SettingsActivity : AppCompatActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_settings)
        findViewById<TextView>(R.id.screenTitle).text = "Pengaturan"
        findViewById<View>(R.id.btnBack).setOnClickListener { finish() }
        if (savedInstanceState == null) {
            supportFragmentManager.beginTransaction()
                .replace(R.id.settingsContent, SettingsFragment())
                .commit()
        }
    }

    class SettingsFragment : PreferenceFragmentCompat() {
        override fun onCreatePreferences(savedInstanceState: Bundle?, rootKey: String?) {
            setPreferencesFromResource(R.xml.preferences, rootKey)
            findPreference<ListPreference>("theme")?.setOnPreferenceChangeListener { _, _ ->
                view?.post { App.applyTheme() }
                true
            }
            findPreference<ListPreference>("country")?.setOnPreferenceChangeListener { _, _ ->
                Toast.makeText(requireContext(), "Berlaku setelah aplikasi dibuka ulang", Toast.LENGTH_SHORT).show()
                true
            }
            click("clear_history") {
                confirm("Hapus semua riwayat tontonan?") { Store.clearHistory(); Store.clearPositions() }
            }
            click("clear_search") {
                confirm("Hapus semua riwayat pencarian?") { Store.clearSearchHistory() }
            }
            click("battery") {
                try {
                    startActivity(
                        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + requireContext().packageName))
                    )
                } catch (_: Exception) { }
            }
            click("overlay") {
                try {
                    startActivity(
                        Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:" + requireContext().packageName))
                    )
                } catch (_: Exception) { }
            }
            findPreference<Preference>("about")?.summary =
                "Versi ${BuildConfig.VERSION_NAME} • Tanpa iklan, tanpa pelacak"
        }

        private fun click(key: String, block: () -> Unit) {
            findPreference<Preference>(key)?.setOnPreferenceClickListener { block(); true }
        }

        private fun confirm(title: String, block: () -> Unit) {
            MaterialAlertDialogBuilder(requireContext())
                .setTitle(title)
                .setPositiveButton("Hapus") { _, _ ->
                    block()
                    Toast.makeText(requireContext(), "Dihapus", Toast.LENGTH_SHORT).show()
                }
                .setNegativeButton("Batal", null)
                .show()
        }
    }
}
