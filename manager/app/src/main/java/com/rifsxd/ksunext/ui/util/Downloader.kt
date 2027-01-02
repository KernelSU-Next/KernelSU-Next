package com.rifsxd.ksunext.ui.util

import android.annotation.SuppressLint
import android.app.DownloadManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.Uri
import android.os.Environment
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.core.content.ContextCompat
import androidx.core.net.toUri
import com.rifsxd.ksunext.ksuApp
import com.rifsxd.ksunext.ui.util.module.LatestVersionInfo

internal fun sanitizeDownloadFileName(fileName: String): String {
    val sanitized = fileName.map {
        if (it == '/' || it == '\\' || it.isISOControl()) '_' else it
    }.joinToString("")
    require(sanitized.isNotBlank() && sanitized != "." && sanitized != "..")
    return sanitized
}

/**
 * @author weishu
 * @date 2023/6/22.
 */
@SuppressLint("Range")
fun download(
    context: Context,
    url: String,
    fileName: String,
    description: String,
    onDownloading: () -> Unit = {},
    onDownloadStarted: (Long) -> Unit = {}
) {
    val safeFileName = sanitizeDownloadFileName(fileName)
    val downloadManager = context.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager

    val query = DownloadManager.Query()
    query.setFilterByStatus(
        DownloadManager.STATUS_RUNNING or
            DownloadManager.STATUS_PAUSED or
            DownloadManager.STATUS_PENDING
    )
    downloadManager.query(query)?.use { cursor ->
        while (cursor.moveToNext()) {
            val uri = cursor.getString(cursor.getColumnIndex(DownloadManager.COLUMN_URI))
            val status = cursor.getInt(cursor.getColumnIndex(DownloadManager.COLUMN_STATUS))
            val columnTitle = cursor.getString(cursor.getColumnIndex(DownloadManager.COLUMN_TITLE))
            if (url == uri || safeFileName == columnTitle) {
                if (
                    status == DownloadManager.STATUS_RUNNING ||
                    status == DownloadManager.STATUS_PAUSED ||
                    status == DownloadManager.STATUS_PENDING
                ) {
                    onDownloading()
                    onDownloadStarted(cursor.getLong(cursor.getColumnIndex(DownloadManager.COLUMN_ID)))
                    return
                }
            }
        }
    }

    val request = DownloadManager.Request(url.toUri())
        .setDestinationInExternalPublicDir(
            Environment.DIRECTORY_DOWNLOADS,
            safeFileName
        )
        .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
        .setMimeType("application/zip")
        .setTitle(safeFileName)
        .setDescription(description)

    onDownloadStarted(downloadManager.enqueue(request))
}

fun checkNewVersion(preferSpoofed: Boolean? = null): LatestVersionInfo {
    // Next version updates
    val url = "https://api.github.com/repos/KernelSU-Next/KernelSU-Next/releases/latest"
    // default null value if failed
    val defaultValue = LatestVersionInfo()
    runCatching {
        ksuApp.okhttpClient.newCall(okhttp3.Request.Builder().url(url).build()).execute()
            .use { response ->
                if (!response.isSuccessful) {
                    return defaultValue
                }
                val body = response.body?.string() ?: return defaultValue
                val json = org.json.JSONObject(body)
                val changelog = json.optString("body")
                val versionTag = json.optString("tag_name", "")

                val assets = json.getJSONArray("assets")

                val mainApk = mutableListOf<Triple<String, String, String>>()
                val spoofedApk = mutableListOf<Triple<String, String, String>>()
                
                for (i in 0 until assets.length()) {
                    val asset = assets.getJSONObject(i)
                    val name = asset.getString("name")
                    val isApk = name.endsWith(".apk")
                    if (!isApk) continue

                    val regex = Regex("v(.+?)_(\\d+)-")
                    val matchResult = regex.find(name) ?: continue
                    val versionName = matchResult.groupValues[1]
                    val versionCode = matchResult.groupValues[2]
                    val downloadUrl = asset.getString("browser_download_url")
                    
                    val isSpoofed = name.contains("spoofed", ignoreCase = true)
                    val apkInfo = Triple(versionName, versionCode, downloadUrl)
                    
                    if (isSpoofed) {
                        spoofedApk.add(apkInfo)
                    } else {
                        mainApk.add(apkInfo)
                    }
                }
                
                val selectedApk = when (preferSpoofed) {
                    true -> spoofedApk.firstOrNull() ?: mainApk.firstOrNull()
                    false -> mainApk.firstOrNull() ?: spoofedApk.firstOrNull()
                    null -> mainApk.firstOrNull() ?: spoofedApk.firstOrNull() // Default to main
                }
                
                if (selectedApk != null) {
                    val versionCode = selectedApk.second.toInt()
                    val downloadUrl = selectedApk.third
                    return LatestVersionInfo(
                        versionCode,
                        downloadUrl,
                        changelog,
                        versionTag
                    )
                }
            }
    }
    return defaultValue
}

@Composable
fun DownloadListener(
    context: Context,
    downloadId: Long?,
    onFailure: (Throwable) -> Unit = {},
    onDownloaded: (Uri) -> Unit
) {
    val currentDownloadId by androidx.compose.runtime.rememberUpdatedState(downloadId)
    val currentOnFailure by androidx.compose.runtime.rememberUpdatedState(onFailure)
    val currentOnDownloaded by androidx.compose.runtime.rememberUpdatedState(onDownloaded)

    DisposableEffect(context) {
        val receiver = object : BroadcastReceiver() {
            @SuppressLint("Range")
            override fun onReceive(context: Context?, intent: Intent?) {
                if (intent?.action == DownloadManager.ACTION_DOWNLOAD_COMPLETE) {
                    val id = intent.getLongExtra(
                        DownloadManager.EXTRA_DOWNLOAD_ID, -1L
                    )
                    if (id == -1L || id != currentDownloadId) return
                    val query = DownloadManager.Query().setFilterById(id)
                    val downloadManager =
                        context?.getSystemService(Context.DOWNLOAD_SERVICE) as? DownloadManager
                    if (downloadManager == null) {
                        currentOnFailure(IllegalStateException())
                        return
                    }
                    val cursor = try {
                        downloadManager.query(query)
                    } catch (error: Exception) {
                        currentOnFailure(error)
                        return
                    } ?: run {
                        currentOnFailure(IllegalStateException())
                        return
                    }
                    cursor.use { cursor ->
                        if (cursor.moveToFirst()) {
                            val status = cursor.getInt(
                                cursor.getColumnIndex(DownloadManager.COLUMN_STATUS)
                            )
                            when (status) {
                                DownloadManager.STATUS_SUCCESSFUL -> {
                                    val uri = downloadManager.getUriForDownloadedFile(id)
                                    if (uri != null) {
                                        currentOnDownloaded(uri)
                                    } else {
                                        currentOnFailure(IllegalStateException())
                                    }
                                }

                                DownloadManager.STATUS_FAILED -> {
                                    val reason = cursor.getInt(
                                        cursor.getColumnIndex(DownloadManager.COLUMN_REASON)
                                    )
                                    currentOnFailure(IllegalStateException(reason.toString()))
                                }
                            }
                        }
                    }
                }
            }
        }
        ContextCompat.registerReceiver(
            context,
            receiver,
            IntentFilter(DownloadManager.ACTION_DOWNLOAD_COMPLETE),
            ContextCompat.RECEIVER_EXPORTED
        )
        onDispose {
            try {
                context.unregisterReceiver(receiver)
            } catch (_: IllegalArgumentException) {
            }
        }
    }
}
