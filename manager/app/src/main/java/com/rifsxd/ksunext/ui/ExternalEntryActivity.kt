package com.rifsxd.ksunext.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.util.Log
import android.widget.Toast
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import com.rifsxd.ksunext.Natives
import com.rifsxd.ksunext.R
import com.rifsxd.ksunext.ui.navigation.AppDestination
import com.rifsxd.ksunext.ui.navigation.ExecuteModuleActionScreenDestination
import com.rifsxd.ksunext.ui.navigation.ExternalZipScreenDestination
import com.rifsxd.ksunext.ui.util.LocaleHelper
import com.rifsxd.ksunext.ui.util.install
import com.rifsxd.ksunext.ui.util.setRecentsLabel

class ExternalEntryActivity : DestinationActivity() {
    private var staleHistoryLaunch = false

    override fun attachBaseContext(newBase: Context?) {
        super.attachBaseContext(newBase?.let { LocaleHelper.applyLanguage(it) })
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen()
        staleHistoryLaunch = savedInstanceState == null &&
            intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0
        super.onCreate(savedInstanceState)
    }

    override fun finish() {
        if (isTaskRoot) {
            finishAndRemoveTask()
        } else {
            super.finish()
        }
    }

    override fun initialDestination(): AppDestination? {
        if (staleHistoryLaunch) {
            return null
        }

        if (intent.getStringExtra("shortcut_type") == "module_action") {
            val moduleId = intent.getStringExtra("module_id")
            if (!moduleId.isNullOrBlank()) {
                val moduleName = intent.getStringExtra("module_name")
                    ?.takeIf { it.isNotBlank() } ?: moduleId
                setRecentsLabel("${getString(R.string.action)} | $moduleName")
                return ExecuteModuleActionScreenDestination(moduleId)
            }
        } else if (intent.action == Intent.ACTION_VIEW) {
            val uris = intent.data?.let { arrayListOf(it) }
                ?: if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    intent.getParcelableArrayListExtra("uris", Uri::class.java)
                } else {
                    @Suppress("DEPRECATION")
                    intent.getParcelableArrayListExtra("uris")
                }
            if (!uris.isNullOrEmpty()) {
                setRecentsLabel(getString(R.string.flashing))
                return ExternalZipScreenDestination(uris)
            }
        }

        Log.w("ExternalEntryActivity", "Invalid external action or ZIP request")
        Toast.makeText(this, R.string.unknown_error, Toast.LENGTH_SHORT).show()
        return null
    }

    override fun prepareDestination() {
        if (Natives.isManager) {
            install()
        }
    }
}
