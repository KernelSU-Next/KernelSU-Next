package com.rifsxd.ksunext.ui.util

import android.app.Activity
import android.app.ActivityManager
import android.os.Build

fun Activity.setRecentsLabel(label: String) {
    val description = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        ActivityManager.TaskDescription.Builder().setLabel(label).build()
    } else {
        @Suppress("DEPRECATION")
        ActivityManager.TaskDescription(label)
    }
    setTaskDescription(description)
}
