package com.rifsxd.ksunext.ui.screen

import com.rifsxd.ksunext.ui.navigation.*

import android.app.Activity
import android.content.Context
import android.net.Uri
import android.os.Environment
import android.os.Parcelable
import android.util.Log
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Web
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.core.text.BidiFormatter
import androidx.lifecycle.compose.dropUnlessResumed
import com.rifsxd.ksunext.Natives
import com.rifsxd.ksunext.R
import com.rifsxd.ksunext.ui.component.ActionFab
import com.rifsxd.ksunext.ui.component.ConfirmResult
import com.rifsxd.ksunext.ui.component.ExpressiveSnackbarHost
import com.rifsxd.ksunext.ui.component.KeyEventBlocker
import com.rifsxd.ksunext.ui.component.LogOutput
import com.rifsxd.ksunext.ui.component.rememberConfirmDialog
import com.rifsxd.ksunext.ui.util.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.parcelize.Parcelize
import org.json.JSONArray
import java.io.BufferedInputStream
import java.io.File
import java.text.SimpleDateFormat
import java.util.*
import java.util.zip.ZipInputStream

enum class FlashingStatus {
    FLASHING,
    SUCCESS,
    FAILED
}

fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is android.content.ContextWrapper -> baseContext.findActivity()
    else -> null
}

// Lets you flash modules sequentially when mutiple zipUris are selected
fun flashModulesSequentially(
    uris: List<Uri>,
    onStdout: (String) -> Unit,
    onStderr: (String) -> Unit
): FlashResult {
    var needsReboot = false
    for (uri in uris) {
        flashModule(uri, onStdout, onStderr).apply {
            needsReboot = needsReboot || showReboot
            if (code != 0) {
                return FlashResult(code, err, needsReboot)
            }
        }
    }
    return FlashResult(0, "", needsReboot)
}

@Composable
fun ExternalZipScreen(navigator: DestinationsNavigator, uris: List<Uri>) {
    val context = LocalContext.current
    val result by produceState<Pair<FlashIt, String?>?>(initialValue = null, uris) {
        value = withContext(Dispatchers.IO) {
            val flashIt = if (uris.size == 1 && ZipUtils.isAnyKernel3Zip(context, uris.first())) {
                FlashIt.FlashAnyKernel(uris.first())
            } else {
                FlashIt.FlashModules(uris)
            }
            val fileName = if (uris.size == 1) {
                try {
                    uris.first().getFileName(context).takeIf { it.isNotBlank() }
                } catch (error: CancellationException) {
                    throw error
                } catch (error: Exception) {
                    Log.w("ExternalZipScreen", "Could not read ZIP display name", error)
                    null
                }
            } else {
                null
            }
            flashIt to fileName
        }
    }
    result?.let { (flashIt, fileName) ->
        LaunchedEffect(fileName) {
            if (fileName != null) {
                context.findActivity()?.setRecentsLabel("${context.getString(R.string.flashing)} | $fileName")
            }
        }
        FlashScreen(navigator, flashIt)
    }
}

/**
 * @author weishu
 * @date 2023/1/1.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FlashScreen(
    navigator: DestinationsNavigator,
    flashIt: FlashIt,
) {

    var text by rememberSaveable { mutableStateOf("") }
    var tempText: String
    val logContent = rememberSaveable { StringBuilder() }
    var showFloatAction by rememberSaveable { mutableStateOf(false) }

    val snackBarHost = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val scrollState = rememberScrollState()
    val isButtonHidden = remember { mutableStateOf(false) }
    val scrollBehavior = TopAppBarDefaults.pinnedScrollBehavior(rememberTopAppBarState())
    var flashing by rememberSaveable {
        mutableStateOf(FlashingStatus.FLASHING)
    }
    val context = LocalContext.current

    val prefs = context.getSharedPreferences("settings", Context.MODE_PRIVATE)
    val developerOptionsEnabled = prefs.getBoolean("enable_developer_options", false)
    val softRebootAfterModuleFlash = prefs.getBoolean("soft_reboot_after_module_flash", false)

    val activity = context.findActivity()

    val view = LocalView.current
    DisposableEffect(flashing) {
        view.keepScreenOn = flashing == FlashingStatus.FLASHING
        onDispose {
            view.keepScreenOn = false
        }
    }

    BackHandler(enabled = flashing == FlashingStatus.FLASHING) {
        // Disable back button if flashing is running
    }

    BackHandler(enabled = flashing != FlashingStatus.FLASHING) {
        navigator.popBackStack()
    }

    val confirmDialog = rememberConfirmDialog()
    var confirmed by rememberSaveable { mutableStateOf(flashIt !is FlashIt.FlashModules && flashIt !is FlashIt.FlashAnyKernel) }
    var pendingFlashIt by rememberSaveable { mutableStateOf<FlashIt?>(null) }
    var hasFlashed by rememberSaveable { mutableStateOf(false) }
    var hotInstalledWebUiModuleId by rememberSaveable { mutableStateOf<String?>(null) }
    var hotInstalledWebUiModuleName by rememberSaveable { mutableStateOf<String?>(null) }
    val webUILauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { }

    LaunchedEffect(flashIt) {
        when {
            flashIt is FlashIt.FlashModules && !confirmed -> {
                val uris = flashIt.uris
                val modules = withContext(Dispatchers.IO) {
                    uris.map { uri -> uri.getModuleMetadata(context) }
                }
                val moduleDetails = modules.mapIndexed { index, module ->
                    buildString {
                        append("${index + 1}. ${module.fileName}\n")
                        append("- ${context.getString(R.string.module_id)}: ${module.id}\n")
                        append("- ${context.getString(R.string.module)}: ${module.name}\n")
                        append("- ${context.getString(R.string.module_version)}: ${module.version}\n")
                        append("- ${context.getString(R.string.module_author)}: ${module.author}\n")
                    }
                }.joinToString("\n\n")
                val confirmContent = moduleDetails
                val confirmTitle = context.getString(R.string.module)
                val result = confirmDialog.awaitConfirm(
                    title = confirmTitle,
                    content = confirmContent,
                    markdown = true
                )
                if (result == ConfirmResult.Confirmed) {
                    confirmed = true
                    pendingFlashIt = flashIt
                } else {
                    // User cancelled, go back
                    navigator.popBackStack()
                }
            }
            flashIt is FlashIt.FlashAnyKernel && !confirmed -> {
                val name = flashIt.uri.getFileName(context)
                val confirmContent =
                    context.getString(R.string.anykernel_flash_prompt, name)
                // reuse the existing label for title
                val confirmTitle = context.getString(R.string.flash_anykernel)
                val result = confirmDialog.awaitConfirm(
                    title = confirmTitle,
                    content = confirmContent,
                    markdown = true
                )
                if (result == ConfirmResult.Confirmed) {
                    confirmed = true
                    pendingFlashIt = flashIt
                } else {
                    navigator.popBackStack()
                }
            }
            else -> {
                confirmed = true
                pendingFlashIt = flashIt
            }
        }
    }

    LaunchedEffect(confirmed, pendingFlashIt) {
        if (!confirmed || pendingFlashIt == null || text.isNotEmpty() || hasFlashed) return@LaunchedEffect
        hasFlashed = true
        hotInstalledWebUiModuleId = null
        hotInstalledWebUiModuleName = null
        withContext(Dispatchers.IO) {
            val currentFlashIt = pendingFlashIt!!
            flashIt(currentFlashIt, onStdout = {
                tempText = "$it\n"
                if (tempText.startsWith("[H[J")) { // clear command
                    text = tempText.substring(6)
                } else {
                    text += tempText
                }
                logContent.append(it).append("\n")
            }, onStderr = {
                logContent.append(it).append("\n")
            }).apply {
                if (code != 0) {
                    text += context.getString(R.string.flash_error_output, code, err)
                }
                if (showReboot) {
                    text += "\n\n\n"
                    showFloatAction = true
                }
                flashing = if (code == 0) FlashingStatus.SUCCESS else FlashingStatus.FAILED
                if (code == 0 && !showReboot && currentFlashIt is FlashIt.FlashModules) {
                    val installedModules = currentFlashIt.uris.map {
                        it.getModuleMetadata(context)
                    }
                    val webUiModule = runCatching {
                        val moduleList = JSONArray(listModules())
                        installedModules.asReversed().firstOrNull { module ->
                            (0 until moduleList.length()).any { index ->
                                val moduleInfo = moduleList.getJSONObject(index)
                                moduleInfo.optString("id") == module.id &&
                                    moduleInfo.optBoolean("web")
                            }
                        }
                    }.getOrNull()
                    hotInstalledWebUiModuleId = webUiModule?.id
                    hotInstalledWebUiModuleName = webUiModule?.name
                }
            }
        }
    }

    Scaffold(
        topBar = {
            TopBar(
                flashing,
                onBack = dropUnlessResumed {
                    navigator.popBackStack()
                },
                onSave = {
                    scope.launch {
                        val format = SimpleDateFormat("yyyy-MM-dd-HH-mm-ss", Locale.getDefault())
                        val date = format.format(Date())
                        val file = File(
                            Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
                            "KernelSU_Next_install_log_${date}.log"
                        )
                        file.writeText(logContent.toString())
                        snackBarHost.showSnackbar(context.getString(R.string.log_saved_to, BidiFormatter.getInstance().unicodeWrap(file.absolutePath)))
                    }
                },
                scrollBehavior = scrollBehavior
            )
        },
        contentWindowInsets = WindowInsets.safeDrawing,
        // Sits above the console button, and drops down while there is none, like with the nav bar.
        snackbarHost = {
            val hasButton = flashing != FlashingStatus.FLASHING && !isButtonHidden.value
            ExpressiveSnackbarHost(hostState = snackBarHost, modifier = Modifier.padding(bottom = if (hasButton) 88.dp else 0.dp))
        }
    ) { innerPadding ->
        KeyEventBlocker {
            it.key == Key.VolumeDown || it.key == Key.VolumeUp
        }
        val currentText = text
        LogOutput(
            text = if (developerOptionsEnabled) logContent.toString() else currentText,
            scrollState = scrollState,
            isScrollingDown = isButtonHidden,
            modifier = Modifier
                .padding(innerPadding)
                .nestedScroll(scrollBehavior.nestedScrollConnection),
        ) {
            val closeButton = @Composable {
                ActionFab(Icons.Filled.Close, stringResource(R.string.close)) {
                    navigator.popBackStack()
                }
            }
            val rebootButton = @Composable { reason: String ->
                ActionFab(Icons.Filled.Refresh, stringResource(R.string.reboot)) {
                    scope.launch {
                        withContext(Dispatchers.IO) {
                            reboot(reason)
                        }
                    }
                }
            }

            if (flashing == FlashingStatus.FAILED) {
                closeButton()
            } else if (flashing == FlashingStatus.SUCCESS) {
                when (flashIt) {
                    is FlashIt.FlashModules -> {
                        val webUiModuleId = hotInstalledWebUiModuleId
                        val webUiModuleName = hotInstalledWebUiModuleName
                        if (showFloatAction) {
                            rebootButton(if (softRebootAfterModuleFlash) "soft-reboot" else "")
                        } else if (webUiModuleId != null && webUiModuleName != null) {
                            ActionFab(Icons.Filled.Web, stringResource(R.string.webui)) {
                                webUILauncher.launch(
                                    moduleWebUiIntent(context, webUiModuleId, webUiModuleName)
                                )
                            }
                        } else {
                            closeButton()
                        }
                    }

                    // A locally patched image has nothing to reboot into
                    is FlashIt.FlashBoot ->
                        if (flashIt.boot != null && !flashIt.ota) closeButton() else rebootButton("")

                    else -> rebootButton("")
                }
            }
        }
    }
}

data class ModuleMetadata(
    val id: String,
    val name: String,
    val version: String,
    val author: String,
    val fileName: String,
)

fun Uri.getModuleMetadata(context: Context): ModuleMetadata {
    val fileName = getFileName(context)
    val properties = mutableMapOf<String, String>()

    try {
        context.contentResolver.openInputStream(this)?.use { inputStream ->
            ZipInputStream(BufferedInputStream(inputStream)).use { zip ->
                var entry = zip.nextEntry
                while (entry != null) {
                    if (!entry.isDirectory && entry.name == "module.prop") {
                        zip.bufferedReader(Charsets.UTF_8).useLines { lines ->
                            lines.forEach { line ->
                                val trimmed = line.trim()
                                if (trimmed.isEmpty() || trimmed.startsWith("#") || !trimmed.contains("=")) return@forEach
                                val (key, value) = trimmed.split("=", limit = 2)
                                properties[key.trim()] = value.trim()
                            }
                        }
                        break
                    }
                    entry = zip.nextEntry
                }
            }
        }
    } catch (ignored: Exception) {
    }

    val id = properties["id"].takeUnless { it.isNullOrBlank() } ?: "unknown"
    val name = properties["name"].takeUnless { it.isNullOrBlank() } ?: "unknown"
    val version = properties["version"].takeUnless { it.isNullOrBlank() } ?: "unknown"
    val author = properties["author"].takeUnless { it.isNullOrBlank() } ?: "unknown"

    return ModuleMetadata(id = id, name = name, version = version, author = author, fileName = fileName)
}

fun Uri.getFileName(context: Context): String {
    val contentResolver = context.contentResolver
    val cursor = contentResolver.query(this, null, null, null, null)
    return cursor?.use {
        val nameIndex = it.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
        if (it.moveToFirst() && nameIndex != -1) {
            it.getString(nameIndex)
        } else {
            this.lastPathSegment ?: "unknown.zip"
        }
    } ?: (this.lastPathSegment ?: "unknown.zip")
}

@Parcelize
sealed class FlashIt : Parcelable {
    data class FlashBoot(
        val boot: Uri? = null,
        val lkm: LkmSelection,
        val ota: Boolean,
        val allowShell: Boolean = false,
        val enableAdb: Boolean = false
    ) : FlashIt()

    data class FlashModules(val uris: List<Uri>) : FlashIt()

    data class FlashAnyKernel(val uri: Uri) : FlashIt()

    data object FlashRestore : FlashIt()

    data object FlashUninstall : FlashIt()
}

fun flashIt(
    flashIt: FlashIt,
    onStdout: (String) -> Unit,
    onStderr: (String) -> Unit
): FlashResult {
    if (Natives.isLateLoadMode && (
            flashIt is FlashIt.FlashAnyKernel ||
                flashIt is FlashIt.FlashUninstall ||
                flashIt is FlashIt.FlashRestore ||
                flashIt is FlashIt.FlashBoot && (flashIt.boot == null || flashIt.ota)
            )
    ) {
        return FlashResult(1, "", false)
    }

    return when (flashIt) {
        is FlashIt.FlashBoot -> installBoot(
            flashIt.boot,
            flashIt.lkm,
            flashIt.ota,
            flashIt.allowShell,
            flashIt.enableAdb,
            onStdout,
            onStderr
        )

        is FlashIt.FlashAnyKernel -> flashAnyKernelZip(
            flashIt.uri,
            onStdout,
            onStderr
        )

        is FlashIt.FlashModules -> {
            flashModulesSequentially(flashIt.uris, onStdout, onStderr)
        }

        FlashIt.FlashRestore -> restoreBoot(onStdout, onStderr)

        FlashIt.FlashUninstall -> uninstallPermanently(onStdout, onStderr)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TopBar(
    status: FlashingStatus,
    onBack: () -> Unit = {},
    onSave: () -> Unit = {},
    scrollBehavior: TopAppBarScrollBehavior? = null
) {
    TopAppBar(
        title = {
            Text(
                stringResource(
                    when (status) {
                        FlashingStatus.FLASHING -> R.string.flashing
                        FlashingStatus.SUCCESS -> R.string.flash_success
                        FlashingStatus.FAILED -> R.string.flash_failed
                    }
                ),
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Black,
                color = when (status) {
                    FlashingStatus.FLASHING -> MaterialTheme.colorScheme.tertiary
                    FlashingStatus.SUCCESS -> MaterialTheme.colorScheme.primary
                    FlashingStatus.FAILED -> MaterialTheme.colorScheme.error
                }
            )
        },
        navigationIcon = {
            IconButton(
                onClick = { if (status != FlashingStatus.FLASHING) onBack() },
                enabled = status != FlashingStatus.FLASHING
            ) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = null) }
        },
        actions = {
            IconButton(
                onClick = { if (status != FlashingStatus.FLASHING) onSave() },
                enabled = status != FlashingStatus.FLASHING
            ) {
                Icon(
                    imageVector = Icons.Filled.Save,
                    contentDescription = null
                )
            }
        },
        windowInsets = WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal),
        scrollBehavior = scrollBehavior
    )
}

@Preview
@Composable
fun InstallPreview() {
    InstallScreen(EmptyDestinationsNavigator)
}
