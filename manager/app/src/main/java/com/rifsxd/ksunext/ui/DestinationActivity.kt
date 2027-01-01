package com.rifsxd.ksunext.ui

import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.ViewModelProvider
import androidx.fragment.app.FragmentActivity
import com.rifsxd.ksunext.ksuApp
import com.rifsxd.ksunext.R
import com.rifsxd.ksunext.ui.navigation.AppDestination
import com.rifsxd.ksunext.ui.navigation.AppDestinationContent
import com.rifsxd.ksunext.ui.navigation.DestinationActivityHost
import com.rifsxd.ksunext.ui.navigation.DestinationsNavigator
import com.rifsxd.ksunext.ui.navigation.rememberAppNavigator
import com.rifsxd.ksunext.ui.theme.KernelSUTheme
import com.rifsxd.ksunext.ui.util.AppLockManager
import com.rifsxd.ksunext.ui.util.BiometricAuthenticator
import com.rifsxd.ksunext.ui.viewmodel.ModuleViewModel
import com.rifsxd.ksunext.ui.viewmodel.SuperUserViewModel

internal const val EXTRA_APP_DESTINATION = "app.destination"
internal const val EXTRA_EDITOR_RESULT = "app.editor_result"
private const val EDITOR_REQUEST_CODE = 42

open class DestinationActivity : FragmentActivity() {
    private val moduleViewModel: ModuleViewModel by lazy {
        ViewModelProvider(ksuApp)[ModuleViewModel::class.java]
    }
    private val superUserViewModel: SuperUserViewModel by lazy {
        ViewModelProvider(ksuApp)[SuperUserViewModel::class.java]
    }
    private var navigator: DestinationsNavigator? = null
    private val navBarEnabled = mutableStateOf(true)
    private val amoledMode = mutableStateOf(false)
    private val appLockState = mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            window.isNavigationBarContrastEnforced = false
        }

        val destination = initialDestination()
        if (destination == null) {
            finish()
            return
        }
        prepareDestination()

        val prefs = getSharedPreferences("settings", MODE_PRIVATE)
        syncUiPreferences()
        appLockState.value =
            prefs.getBoolean("enable_biometric_lock", false) && !AppLockManager.isUnlocked

        setContent {
            val activityHost = remember(this@DestinationActivity) {
                object : DestinationActivityHost {
                    override fun open(destination: AppDestination) {
                        @Suppress("DEPRECATION")
                        startActivityForResult(
                            Intent(this@DestinationActivity, DestinationActivity::class.java)
                                .putExtra(EXTRA_APP_DESTINATION, destination),
                            EDITOR_REQUEST_CODE,
                        )
                    }

                    override fun finish(result: Boolean?) {
                        if (result != null) {
                            setResult(
                                RESULT_OK,
                                Intent().putExtra(EXTRA_EDITOR_RESULT, result),
                            )
                        }
                        this@DestinationActivity.finish()
                    }
                }
            }
            val destinationNavigator = rememberAppNavigator(
                initialDestination = destination,
                activityHost = activityHost,
                finishActivityOnBack = true,
            )
            SideEffect { navigator = destinationNavigator }

            val isScrollingDown = remember { mutableStateOf(false) }
            val scrollOffset = remember { mutableStateOf(0f) }
            val previousScrollOffset = remember { mutableStateOf(0f) }
            var contentUnlocked by remember { mutableStateOf(!appLockState.value) }
            if (!appLockState.value) {
                SideEffect { contentUnlocked = true }
            }

            Box(Modifier.fillMaxSize()) {
                KernelSUTheme(amoledMode = amoledMode.value) {
                    Scaffold(contentWindowInsets = WindowInsets(0, 0, 0, 0)) { innerPadding ->
                        CompositionLocalProvider(
                            LocalScrollState provides ScrollState(
                                isScrollingDown = isScrollingDown,
                                scrollOffset = scrollOffset,
                                previousScrollOffset = previousScrollOffset,
                            ),
                            LocalNavBarEnabled provides navBarEnabled,
                            LocalAmoledModeEnabled provides amoledMode,
                        ) {
                            Box(
                                Modifier
                                    .fillMaxSize()
                                    .padding(innerPadding)
                            ) {
                                if (contentUnlocked || !appLockState.value) {
                                    AppDestinationContent(
                                        entry = destinationNavigator.currentEntry,
                                        navigator = destinationNavigator,
                                        superUserViewModel = superUserViewModel,
                                        moduleViewModel = moduleViewModel,
                                    )
                                }
                            }
                        }
                    }
                }
                AppLockOverlay()
            }
        }
    }

    protected open fun initialDestination(): AppDestination? = intent.getAppDestination()

    protected open fun prepareDestination() = Unit

    @androidx.compose.runtime.Composable
    private fun AppLockOverlay() {
        if (!appLockState.value) return
        KernelSUTheme(amoledMode = amoledMode.value) {
            Surface(Modifier.fillMaxSize()) {
                val lifecycleOwner = LocalLifecycleOwner.current
                var isPromptShowing by remember { mutableStateOf(false) }
                DisposableEffect(lifecycleOwner) {
                    val observer = LifecycleEventObserver { _, event ->
                        if (event == Lifecycle.Event.ON_RESUME) {
                            val prefs = getSharedPreferences("settings", MODE_PRIVATE)
                            val timeout = prefs.getLong("app_lock_timeout", 60000L)
                            if (!prefs.getBoolean("enable_biometric_lock", false) ||
                                !AppLockManager.shouldPrompt(timeout)
                            ) {
                                appLockState.value = false
                                return@LifecycleEventObserver
                            }

                            if (!isPromptShowing) {
                                isPromptShowing = true
                                BiometricAuthenticator(this@DestinationActivity).authenticate(
                                    title = getString(R.string.biometric_prompt_subtitle),
                                    subtitle = null,
                                    onSuccess = {
                                        isPromptShowing = false
                                        appLockState.value = false
                                        AppLockManager.unlock()
                                    },
                                    onError = {
                                        isPromptShowing = false
                                        Toast.makeText(
                                            this@DestinationActivity,
                                            getString(R.string.auth_failed, it),
                                            Toast.LENGTH_SHORT,
                                        ).show()
                                        finish()
                                    },
                                )
                            }
                        }
                    }
                    lifecycleOwner.lifecycle.addObserver(observer)
                    onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
                }
            }
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (
            requestCode == EDITOR_REQUEST_CODE &&
            resultCode == RESULT_OK &&
            data?.hasExtra(EXTRA_EDITOR_RESULT) == true
        ) {
            navigator?.recordEditorResult(data.getBooleanExtra(EXTRA_EDITOR_RESULT, false))
        }
    }

    override fun onStart() {
        super.onStart()
        AppLockManager.onActivityStart()
    }

    override fun onResume() {
        super.onResume()
        syncUiPreferences()
    }

    override fun onStop() {
        super.onStop()
        AppLockManager.onActivityStop(this)
        if (getSharedPreferences("settings", MODE_PRIVATE)
                .getBoolean("enable_biometric_lock", false)
        ) {
            appLockState.value = true
        }
    }

    private fun syncUiPreferences() {
        val prefs = getSharedPreferences("settings", MODE_PRIVATE)
        navBarEnabled.value = prefs.getBoolean("enable_navbar", true)
        amoledMode.value = prefs.getBoolean("enable_amoled", false)
    }
}

private fun Intent.getAppDestination(): AppDestination? =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        getParcelableExtra(EXTRA_APP_DESTINATION, AppDestination::class.java)
    } else {
        @Suppress("DEPRECATION")
        getParcelableExtra(EXTRA_APP_DESTINATION)
    }
