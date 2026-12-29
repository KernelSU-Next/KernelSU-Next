package com.rifsxd.ksunext.ui.util

import android.content.Context
import android.content.Intent
import androidx.core.net.toUri
import com.rifsxd.ksunext.ui.webui.WebUIActivity

fun moduleWebUiIntent(context: Context, id: String, name: String): Intent =
    Intent(context, WebUIActivity::class.java).apply {
        putExtra("is_internal_transition", true)
        setData("kernelsu://webui/$id".toUri())
        putExtra("id", id)
        putExtra("name", name)
    }
