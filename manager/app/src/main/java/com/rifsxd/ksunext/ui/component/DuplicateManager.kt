package com.rifsxd.ksunext.ui.component

import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.core.net.toUri
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.rifsxd.ksunext.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.ConcurrentHashMap

// keyed by APK path, which changes whenever an app is updated or reinstalled
private val signatureCache = ConcurrentHashMap<String, String>()

@Composable
fun DuplicateManager() {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val confirmDialog = rememberConfirmDialog()
    val title = stringResource(R.string.duplicate_manager_title)
    val message = stringResource(R.string.duplicate_manager_message)
    val uninstall = stringResource(R.string.uninstall)
    var dismissed by rememberSaveable { mutableStateOf(false) }

    // rescan on every resume, including after returning from the uninstall prompt
    LaunchedEffect(lifecycleOwner) {
        lifecycleOwner.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            if (dismissed) return@repeatOnLifecycle
            val app = findDuplicateManager(context) ?: return@repeatOnLifecycle

            val result = confirmDialog.awaitConfirm(
                title = title,
                content = message,
                confirm = uninstall,
                app = app,
            )
            if (result == ConfirmResult.Confirmed) {
                context.startActivity(
                    Intent(Intent.ACTION_DELETE, "package:${app.packageName}".toUri())
                )
            } else {
                dismissed = true
            }
        }
    }
}

private suspend fun findDuplicateManager(context: Context): PackageInfo? =
    withContext(Dispatchers.IO) {
        val ownSignature = apkSignature(context, context.applicationInfo.sourceDir)
            ?: return@withContext null

        context.packageManager.getInstalledPackages(0).firstOrNull {
            ensureActive()
            val app = it.applicationInfo ?: return@firstOrNull false
            it.packageName != context.packageName &&
                    app.flags and ApplicationInfo.FLAG_SYSTEM == 0 &&
                    apkSignature(context, app.sourceDir) == ownSignature
        }
    }

// we can just read the hash/size from ksud for the duplicate check
private fun apkSignature(context: Context, apk: String): String? {
    signatureCache[apk]?.let { return it.ifEmpty { null } }

    return runCatching {
        val ksud = File(context.applicationInfo.nativeLibraryDir, "libksud.so").path
        val process = ProcessBuilder(ksud, "debug", "get-sign", apk).start()
        val output = process.inputStream.bufferedReader().use { it.readText().trim() }
        val result = if (process.waitFor() == 0) output else ""
        signatureCache[apk] = result
        result.ifEmpty { null }
    }.getOrNull()
}
