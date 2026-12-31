package com.rifsxd.ksunext.ui.viewmodel

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.os.IBinder
import android.os.Parcelable
import android.os.SystemClock
import android.util.Log
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.edit
import android.graphics.drawable.Drawable
import androidx.lifecycle.ViewModel
import com.rifsxd.ksunext.IKsuInterface
import com.rifsxd.ksunext.Natives
import com.rifsxd.ksunext.ksuApp
import com.rifsxd.ksunext.ui.KsuService
import com.rifsxd.ksunext.ui.util.HanziToPinyin
import com.topjohnwu.superuser.ipc.RootService
import com.topjohnwu.superuser.Shell
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import kotlinx.parcelize.Parcelize
import java.text.Collator
import java.util.*

class SuperUserViewModel : ViewModel() {

    private var ksuConnection: ServiceConnection? = null

    companion object {
        private const val TAG = "SuperUserViewModel"
        const val WEBVIEW_ZYGOTE_UID = 1053
        const val WEBVIEW_ZYGOTE_PROFILE_KEY = "webview_zygote"

        var apps by mutableStateOf<List<AppInfo>>(emptyList())

        @JvmStatic
        fun getAppIconDrawable(context: Context, packageName: String): Drawable? {
            val appDetail = apps.find { it.packageName == packageName }
            return appDetail?.packageInfo?.applicationInfo?.loadIcon(context.packageManager)
        }
        private var profileOverrides by mutableStateOf<Map<String, Natives.Profile>>(emptyMap())
    }

    @Parcelize
    data class AppInfo(
        val label: String,
        val packageInfo: PackageInfo,
        val profile: Natives.Profile?,
        val profileKey: String = packageInfo.packageName ?: "",
        val special: Boolean = false,
    ) : Parcelable {
        val packageName: String
            get() = packageInfo.packageName ?: ""

        val displayIdentifier: String
            get() = if (special) profileKey else packageName

        val uid: Int
            get() = packageInfo.applicationInfo!!.uid

        val isWebViewZygote: Boolean
            get() = special && uid == WEBVIEW_ZYGOTE_UID

        val allowSu: Boolean
            get() = !isWebViewZygote && profile != null && profile.allowSu

        val hasCustomProfile: Boolean
            get() {
                if (profile == null) {
                    return false
                }

                return if (isWebViewZygote) {
                    !profile.nonRootUseDefault
                } else if (profile.allowSu) {
                    !profile.rootUseDefault
                } else {
                    !profile.nonRootUseDefault
                }
            }
    }

    private val prefs = ksuApp.getSharedPreferences("settings", Context.MODE_PRIVATE)!!

    var search by mutableStateOf("")
    var showSystemApps by mutableStateOf(prefs.getBoolean("show_system_apps", false))
        private set
    var isRefreshing by mutableStateOf(false)
        private set

    fun updateShowSystemApps(newValue: Boolean) {
        showSystemApps = newValue
        prefs.edit { putBoolean("show_system_apps", newValue) }
    }

    private val sortedList by derivedStateOf {
        val comparator = compareBy<AppInfo> {
            when {
                it.profile != null && it.profile.allowSu -> 0
                it.profile != null && (
                        if (it.profile.allowSu) !it.profile.rootUseDefault else !it.profile.nonRootUseDefault
                        ) -> 1

                else -> 2
            }
        }.then(compareBy(Collator.getInstance(Locale.getDefault()), AppInfo::label))
        apps.sortedWith(comparator)
    }

    val appList by derivedStateOf {
        sortedList.map { app ->
            profileOverrides[app.displayIdentifier]?.let { app.copy(profile = it) } ?: app
        }.filter {
            it.label.contains(search, true) || it.displayIdentifier.contains(
                search,
                true
            ) || HanziToPinyin.getInstance()
                .toPinyinString(it.label).contains(search, true)
        }.filter {
            it.uid == 2000 // Always show shell
                    || it.special
                    || showSystemApps || it.packageInfo.applicationInfo!!.flags.and(ApplicationInfo.FLAG_SYSTEM) == 0
        }
    }

    fun updateAppProfile(packageName: String, newProfile: Natives.Profile) {
        profileOverrides = profileOverrides.toMutableMap().apply {
            put(packageName, newProfile)
        }
    }

    private suspend inline fun connectKsuService(
        crossinline onDisconnect: () -> Unit = {}
    ): Pair<IBinder, ServiceConnection> {
        val result = CompletableDeferred<Pair<IBinder, ServiceConnection>>()
        val connection = object : ServiceConnection {
            override fun onServiceDisconnected(name: ComponentName?) {
                onDisconnect()
            }

            override fun onServiceConnected(name: ComponentName?, binder: IBinder?) {
                if (binder == null) {
                    result.completeExceptionally(IllegalStateException("KsuService returned a null binder"))
                } else {
                    result.complete(binder to this)
                }
            }
        }

        ksuConnection = connection

        val intent = Intent(ksuApp, KsuService::class.java)

        val task = RootService.bindOrTask(
            intent,
            Shell.EXECUTOR,
            connection,
        )
        if (task != null) {
            withContext(Dispatchers.IO) { Shell.getShell().execTask(task) }
        }
        return result.await()
    }

    private fun stopKsuService() {
        val intent = Intent(ksuApp, KsuService::class.java)
        ksuConnection?.let { RootService.unbind(it) }
        ksuConnection = null
        RootService.stop(intent)
    }

    val fetchMutex = Mutex()
    suspend fun fetchAppList() {
        fetchMutex.withLock {

            isRefreshing = true

            try {
                if (!withContext(Dispatchers.IO) { Shell.getShell().isRoot }) {
                    throw IllegalStateException("Root access is required")
                }

                val start = SystemClock.elapsedRealtime()

                val (binder, _) = connectKsuService {
                    Log.w(TAG, "KsuService disconnected")
                }

                withContext(Dispatchers.IO) {
                    val pm = ksuApp.packageManager
                    val allPackages = IKsuInterface.Stub.asInterface(binder).getPackages(0)


                    val packages = allPackages.list

                    apps = packages.filter {
                        val ai = it.applicationInfo ?: return@filter false
                        ai.uid != WEBVIEW_ZYGOTE_UID
                    }.map {
                        val appInfo = it.applicationInfo!!
                        val uid = appInfo.uid
                        val profile = Natives.getAppProfile(it.packageName, uid)
                        AppInfo(
                            label = appInfo.loadLabel(pm).toString(),
                            packageInfo = it,
                            profile = profile,
                        )
                    }.toMutableList().apply {
                        val systemInfo = ApplicationInfo(pm.getApplicationInfo("android", 0)).apply {
                            uid = WEBVIEW_ZYGOTE_UID
                        }
                        val placeholder = PackageInfo().apply {
                            packageName = ""
                            applicationInfo = systemInfo
                        }
                        add(
                            AppInfo(
                                label = "WebView Zygote",
                                packageInfo = placeholder,
                                profile = Natives.getAppProfile(
                                    WEBVIEW_ZYGOTE_PROFILE_KEY,
                                    WEBVIEW_ZYGOTE_UID
                                ),
                                profileKey = WEBVIEW_ZYGOTE_PROFILE_KEY,
                                special = true,
                            )
                        )
                    }
                }
                Log.i(TAG, "load cost: ${SystemClock.elapsedRealtime() - start}")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "fetchAppList failed", e)
            } finally {
                try {
                    withContext(NonCancellable + Dispatchers.Main) { stopKsuService() }
                } finally {
                    isRefreshing = false
                }
            }
        }
    }
}
