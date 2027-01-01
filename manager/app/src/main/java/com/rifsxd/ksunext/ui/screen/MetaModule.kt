package com.rifsxd.ksunext.ui.screen

import com.rifsxd.ksunext.ui.navigation.*

import android.content.Context
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.clickable
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.ui.graphics.Shape
import com.rifsxd.ksunext.ui.component.AppTopBar
import com.rifsxd.ksunext.ui.component.ExpressiveSnackbarHost
import com.rifsxd.ksunext.ui.component.stackShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.foundation.background
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.layout.ContentScale
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.rifsxd.ksunext.ui.LocalNavBarEnabled
import com.rifsxd.ksunext.ui.LocalScrollState
import com.rifsxd.ksunext.ui.rememberScrollConnection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.dropUnlessResumed
import com.rifsxd.ksunext.BuildConfig
import com.rifsxd.ksunext.Natives
import com.rifsxd.ksunext.R
import com.rifsxd.ksunext.ui.screen.FlashIt
import com.rifsxd.ksunext.ui.util.download
import com.rifsxd.ksunext.ui.util.DownloadListener
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import androidx.lifecycle.viewmodel.compose.viewModel
import com.rifsxd.ksunext.ui.component.LabelItem
import com.rifsxd.ksunext.ui.component.LabelItemDefaults
import com.rifsxd.ksunext.ui.viewmodel.ModuleViewModel
import com.rifsxd.ksunext.ui.component.ExpressivePullToRefreshBox
import org.json.JSONArray
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.URL
import android.content.Intent

private const val NET_CONNECT_TIMEOUT_MS = 15_000
private const val NET_READ_TIMEOUT_MS = 15_000
private const val MAX_PARALLEL_RELEASE_FETCHES = 4

data class MetaModule(
    val id: String,
    val name: String,
    val description: String,
    val author: String,
    val repoUrl: String,
    val bannerLink: String = "",
    val license: String = "",
    val visibility: Int = 1,
    val latestVersion: String = "",
    val downloadUrl: String = "",
    val stars: Int = -1,
    val isLoading: Boolean = true
)

sealed class MetaModuleState {
    object Loading : MetaModuleState()
    data class Success(val modules: List<MetaModule>) : MetaModuleState()
    data class Error(val message: String) : MetaModuleState()
}

/**
 * @author rifsxd
 * @date 2026/1/29.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun MetaModuleScreen(navigator: DestinationsNavigator) {
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior(rememberTopAppBarState())
    // Bottom bar scroll tracking
    val bottomBarScrollState = LocalScrollState.current
    val bottomBarScrollConnection = if (bottomBarScrollState != null) {
        rememberScrollConnection(
            isScrollingDown = bottomBarScrollState.isScrollingDown,
            scrollOffset = bottomBarScrollState.scrollOffset,
            previousScrollOffset = bottomBarScrollState.previousScrollOffset,
            threshold = 30f
        )
    } else null
    val snackBarHost = remember { SnackbarHostState() }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val haptic = androidx.compose.ui.platform.LocalHapticFeedback.current

    val isManager = Natives.isManager
    val ksuVersion = if (isManager) Natives.version else null
    val scrollState = LocalScrollState.current
    val navBarEnabled = LocalNavBarEnabled.current
    val isNavBarHidden = (scrollState?.isScrollingDown?.value ?: false) || (navBarEnabled?.value == false)
    val navBarPadding = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + if (isNavBarHidden) 0.dp else 112.dp
    val modulesJsonUrl = "https://raw.githubusercontent.com/KernelSU-Next/KernelSU-Next-Modules-Repo/refs/heads/main/meta_modules.json"

    var moduleState by remember { mutableStateOf<MetaModuleState>(MetaModuleState.Loading) }
    var isRefreshing by remember { mutableStateOf(false) }
    var loadJob by remember { mutableStateOf<Job?>(null) }
    var loadVersion by remember { mutableIntStateOf(0) }
    var selectedModule by remember { mutableStateOf<MetaModule?>(null) }
    var downloadingModuleId by remember { mutableStateOf<String?>(null) }
    var activeDownloadId by remember { mutableStateOf<Long?>(null) }
    var expandedModuleId by rememberSaveable { mutableStateOf<String?>(null) }
    val developerOptionsEnabled = context.getSharedPreferences("settings", Context.MODE_PRIVATE)
        .getBoolean("enable_developer_options", false)
    var downloadedUri by remember { mutableStateOf<Uri?>(null) }

    val onModuleDownloaded: (Uri) -> Unit = { uri ->
        downloadedUri = uri
        downloadingModuleId = null
        activeDownloadId = null
        navigator.navigate(
            FlashScreenDestination(FlashIt.FlashModules(listOf(uri)))
        )
    }

    if (LocalNavigationTabActive.current) {
        DownloadListener(
            context,
            downloadId = activeDownloadId,
            onFailure = {
                downloadingModuleId = null
                activeDownloadId = null
            },
            onDownloaded = onModuleDownloaded
        )
    }

    val moduleViewModel = viewModel<ModuleViewModel>()

    suspend fun fetchMetaModulesFromJson(jsonUrl: String): List<MetaModule>? {
        return withContext(Dispatchers.IO) {
            try {
                val conn = URL(jsonUrl).openConnection() as java.net.HttpURLConnection
                conn.connectTimeout = NET_CONNECT_TIMEOUT_MS
                conn.readTimeout = NET_READ_TIMEOUT_MS
                conn.setRequestProperty("User-Agent", "KernelSU-Next/${BuildConfig.VERSION_CODE}")
                val text = BufferedReader(InputStreamReader(conn.inputStream)).use { it.readText() }
                conn.disconnect()

                val arr = JSONArray(text)
                val out = mutableListOf<MetaModule>()
                for (i in 0 until arr.length()) {
                    val obj = arr.getJSONObject(i)
                    out += MetaModule(
                        id = obj.optString("id"),
                        name = obj.optString("name"),
                        description = obj.optString("description"),
                        author = obj.optString("author"),
                        repoUrl = obj.optString("repoUrl"),
                        bannerLink = obj.optString("bannerUrl"),
                        license = obj.optString("license", ""),
                        visibility = obj.optInt("visibility", 1)
                    )
                }
                out
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                e.printStackTrace()
                null
            }
        }
    }

    suspend fun loadModules(keepContent: Boolean = false) {
        try {
            if (!keepContent) moduleState = MetaModuleState.Loading
            val baseList = withContext(Dispatchers.IO) { fetchMetaModulesFromJson(modulesJsonUrl) }

            if (baseList == null) {
                moduleState = MetaModuleState.Error(context.getString(R.string.metamodule_load_failed))
                return
            }

            // Filter out modules with visibility = 0
            val visibleModules = baseList.filter { it.visibility == 1 }

            moduleState = MetaModuleState.Success(
                visibleModules.map { it.copy(latestVersion = "", downloadUrl = "", stars = -1, isLoading = true) }
            )

            val fetchLimit = Semaphore(MAX_PARALLEL_RELEASE_FETCHES)
            kotlinx.coroutines.coroutineScope {
                visibleModules.forEach { baseModule ->
                    launch {
                        try {
                            val releaseInfo = fetchLimit.withPermit { fetchLatestReleaseInfo(baseModule.repoUrl) }
                            val updated = baseModule.copy(
                                latestVersion = releaseInfo?.version ?: "null",
                                downloadUrl = releaseInfo?.zipUrl ?: "",
                                stars = releaseInfo?.stars ?: -1,
                                isLoading = false
                            )

                            val current = moduleState
                            if (current is MetaModuleState.Success) {
                                val mutable = current.modules.toMutableList()
                                val idx = mutable.indexOfFirst { it.id == baseModule.id }
                                if (idx >= 0) mutable[idx] = updated else mutable.add(updated)
                                moduleState = MetaModuleState.Success(mutable)
                            }
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            val updated = baseModule.copy(latestVersion = "null", downloadUrl = "", stars = -1, isLoading = false)
                            val current = moduleState
                            if (current is MetaModuleState.Success) {
                                val mutable = current.modules.toMutableList()
                                val idx = mutable.indexOfFirst { it.id == baseModule.id }
                                if (idx >= 0) mutable[idx] = updated else mutable.add(updated)
                                moduleState = MetaModuleState.Success(mutable)
                            }
                        }
                    }
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            moduleState = MetaModuleState.Error(e.message ?: context.getString(R.string.unknown_error))
        }
    }

    fun requestLoad(keepContent: Boolean = false) {
        val version = ++loadVersion
        loadJob?.cancel()
        isRefreshing = true
        if (!keepContent) moduleState = MetaModuleState.Loading
        loadJob = scope.launch {
            try {
                loadModules(keepContent)
            } finally {
                if (loadVersion == version) isRefreshing = false
            }
        }
    }

    LaunchedEffect(Unit) {
        requestLoad()
    }

    Scaffold(
        topBar = {
            TopBar(
                onBack = dropUnlessResumed { navigator.popBackStack() },
                scrollBehavior = scrollBehavior
            )
        },
        snackbarHost = { ExpressiveSnackbarHost(snackBarHost, modifier = Modifier.padding(bottom = navBarPadding)) },
        contentWindowInsets = WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal)
    ) { paddingValues ->
        ExpressivePullToRefreshBox(
            modifier = Modifier.fillMaxSize().padding(paddingValues),
            isRefreshing = isRefreshing || moduleState is MetaModuleState.Loading,
            onRefresh = {
                haptic.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.LongPress)
                requestLoad(keepContent = moduleState is MetaModuleState.Success)
            }
        ) {
            when (val state = moduleState) {
                is MetaModuleState.Loading -> Unit
                is MetaModuleState.Success -> {
                    val installedIds = moduleViewModel.moduleList.map { it.id }

                    val hasInstalledMetaModule = state.modules.any { installedIds.contains(it.id) }

                    // Sort modules alphabetically by name (A to Z)
                    val sortedModules = state.modules.sortedBy { it.name.lowercase() }
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxSize()
                            .let { modifier ->
                                if (bottomBarScrollConnection != null) {
                                    modifier
                                        .nestedScroll(bottomBarScrollConnection)
                                        .nestedScroll(scrollBehavior.nestedScrollConnection)
                                } else {
                                    modifier.nestedScroll(scrollBehavior.nestedScrollConnection)
                                }
                            },
                        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 16.dp + navBarPadding),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        if (sortedModules.isEmpty()) {
                            item {
                                Box(
                                    modifier = Modifier.fillParentMaxSize(),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = stringResource(R.string.module_list_empty),
                                        style = MaterialTheme.typography.bodyLarge,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                        itemsIndexed(sortedModules) { index, module ->
                            val isInstalled = installedIds.contains(module.id)
                            val isThisModuleDownloading = downloadingModuleId == module.id
                            
                            val isInstallEnabled = when {
                                downloadingModuleId != null && !isThisModuleDownloading -> false
                                isInstalled -> true
                                hasInstalledMetaModule -> false
                                else -> true
                            }

                            MetaModuleCard(
                                module = module,
                                shape = stackShape(index, sortedModules.size),
                                isInstalled = isInstalled,
                                isInstallEnabled = isInstallEnabled,
                                isDownloading = isThisModuleDownloading,
                                expanded = developerOptionsEnabled || expandedModuleId == module.id,
                                onExpandToggle = {
                                    if (!developerOptionsEnabled) {
                                        expandedModuleId = if (expandedModuleId == module.id) null else module.id
                                    }
                                },
                                onOpenRepo = {
                                    val intent = Intent(Intent.ACTION_VIEW, Uri.parse(module.repoUrl))
                                    context.startActivity(intent)
                                },
                                onDownload = { selectedModule ->
                                    Toast.makeText(
                                        context,
                                        context.getString(
                                            R.string.module_start_downloading,
                                            selectedModule.name
                                        ),
                                        Toast.LENGTH_SHORT
                                    ).show()
                                    downloadingModuleId = selectedModule.id
                                    scope.launch {
                                        try {
                                            val fileName = "${selectedModule.name.replace(" ", "_")}_${selectedModule.latestVersion.replace("/", "_")}.zip"
                                            download(
                                                context,
                                                selectedModule.downloadUrl,
                                                fileName,
                                                context.getString(R.string.repo_download_progress, selectedModule.name),
                                                onDownloadStarted = { activeDownloadId = it }
                                            )
                                        } catch (e: Exception) {
                                            snackBarHost.showSnackbar(context.getString(R.string.repo_download_error, e.message.orEmpty()))
                                            downloadingModuleId = null
                                        }
                                    }
                                }
                            )
                        }
                    }
                }
                is MetaModuleState.Error -> {
                    LazyColumn(Modifier.fillMaxSize()) {
                        item {
                            Box(
                                modifier = Modifier.fillParentMaxSize().padding(16.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = stringResource(R.string.error_loading_modules),
                                    style = MaterialTheme.typography.titleMedium
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun MetaModuleCard(
    module: MetaModule,
    isInstalled: Boolean = false,
    isInstallEnabled: Boolean = true,
    isDownloading: Boolean = false,
    expanded: Boolean,
    onExpandToggle: () -> Unit,
    onOpenRepo: () -> Unit,
    onDownload: (MetaModule) -> Unit,
    modifier: Modifier = Modifier,
    shape: Shape = stackShape(isFirst = true, isLast = true)
) {
    Card(
        shape = shape,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .clickable { onExpandToggle() }
    ) {
        Box(modifier = Modifier.fillMaxWidth()) {
            val context = LocalContext.current
            val prefs = context.getSharedPreferences("settings", Context.MODE_PRIVATE)
            val useBanner = prefs.getBoolean("use_banner", true)

            if (useBanner && module.bannerLink.isNotEmpty()) {
                val fadeColor = MaterialTheme.colorScheme.surfaceContainerHigh

                Box(
                    modifier = Modifier
                        .matchParentSize(),
                    contentAlignment = Alignment.Center
                ) {
                    if (module.bannerLink.startsWith("http", true)) {
                        AsyncImage(
                            model = module.bannerLink,
                            contentDescription = null,
                            modifier = Modifier
                                .fillMaxWidth()
                                .fillMaxHeight(),
                            contentScale = ContentScale.Crop,
                            alpha = 0.18f
                        )
                    }

                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .fillMaxHeight()
                            .background(
                                Brush.verticalGradient(
                                    colors = listOf(
                                        fadeColor.copy(alpha = 0.0f),
                                        fadeColor.copy(alpha = 0.8f)
                                    ),
                                    startY = 0f,
                                    endY = Float.POSITIVE_INFINITY
                                )
                            )
                    )
                }
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(22.dp, 18.dp, 22.dp, 12.dp)
            ) {
                val hasLicense = module.license.isNotEmpty()
                val hasStars = !module.isLoading && module.stars >= 0

                Text(
                    text = module.name,
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold
                )
                val version = module.latestVersion.ifEmpty { stringResource(R.string.loading) }
                Text(
                    text = "${stringResource(R.string.module_version)}: $version",
                    style = MaterialTheme.typography.bodySmall
                )
                Text(
                    text = "${stringResource(R.string.module_author)}: ${module.author}",
                    style = MaterialTheme.typography.bodySmall
                )

                Text(
                    text = module.description,
                    style = MaterialTheme.typography.bodySmall,
                    overflow = TextOverflow.Ellipsis,
                    maxLines = 3,
                    modifier = Modifier.padding(top = 12.dp)
                )

                if (hasLicense || hasStars || isInstalled) {
                    Spacer(modifier = Modifier.height(8.dp))
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        if (hasLicense) {
                            LabelItem(
                                icon = {
                                    Icon(
                                        tint = LabelItemDefaults.style.contentColor,
                                        imageVector = Icons.Filled.LocalOffer,
                                        contentDescription = null
                                    )
                                },
                                text = {
                                    Text(
                                        text = module.license,
                                        style = LabelItemDefaults.style.textStyle.copy(
                                            color = LabelItemDefaults.style.contentColor,
                                        )
                                    )
                                }
                            )
                        }
                        if (isInstalled) {
                            LabelItem(
                                icon = {
                                    Icon(
                                        imageVector = Icons.Filled.Check,
                                        tint = MaterialTheme.colorScheme.onSecondaryContainer,
                                        contentDescription = null
                                    )
                                },
                                text = {
                                    Text(
                                        text = stringResource(R.string.installed),
                                        style = LabelItemDefaults.style.textStyle.copy(
                                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                                        )
                                    )
                                },
                                style = LabelItemDefaults.style.copy(
                                    containerColor = MaterialTheme.colorScheme.secondaryContainer
                                )
                            )
                        }
                        if (hasStars) {
                            val starsText = when {
                                module.stars >= 1_000 -> "${"%.1f".format(module.stars / 1000.0)}k"
                                else -> "${module.stars}"
                            }
                            LabelItem(
                                icon = {
                                    Icon(
                                        imageVector = Icons.Filled.Star,
                                        tint = MaterialTheme.colorScheme.onTertiaryContainer,
                                        contentDescription = null
                                    )
                                },
                                text = {
                                    Text(
                                        text = starsText,
                                        style = LabelItemDefaults.style.textStyle.copy(
                                            color = MaterialTheme.colorScheme.onTertiaryContainer,
                                        )
                                    )
                                },
                                style = LabelItemDefaults.style.copy(
                                    containerColor = MaterialTheme.colorScheme.tertiaryContainer
                                )
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(if (expanded) 12.dp else 2.dp))

                AnimatedVisibility(
                    visible = expanded,
                    enter = fadeIn() + expandVertically(),
                    exit = shrinkVertically() + fadeOut()
                ) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Button(
                            onClick = { onDownload(module) },
                            modifier = Modifier.heightIn(min = 48.dp),
                            enabled = module.downloadUrl.isNotEmpty() && isInstallEnabled,
                            shapes = ButtonDefaults.shapes(shape = ButtonDefaults.textShape),
                            contentPadding = ButtonDefaults.TextButtonContentPadding
                        ) {
                            if (isDownloading) {
                                LoadingIndicator(
                                    modifier = Modifier.size(20.dp),
                                    color = LocalContentColor.current
                                )
                            } else {
                                Icon(
                                    imageVector = Icons.Default.CloudDownload,
                                    contentDescription = null,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                            Text(
                                modifier = Modifier.padding(start = 7.dp),
                                text = if (isInstalled) stringResource(R.string.reinstall) else stringResource(R.string.install)
                            )
                        }

                        FilledTonalButton(
                            onClick = onOpenRepo,
                            modifier = Modifier.heightIn(min = 48.dp),
                            shapes = ButtonDefaults.shapes(),
                            contentPadding = ButtonDefaults.TextButtonContentPadding
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.OpenInNew,
                                contentDescription = null,
                                modifier = Modifier.size(20.dp)
                            )
                            Text(
                                modifier = Modifier.padding(start = 7.dp),
                                text = stringResource(R.string.open)
                            )
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TopBar(
    onBack: () -> Unit = {},
    scrollBehavior: TopAppBarScrollBehavior? = null
) {
    AppTopBar(
        title = {
            Text(
                text = stringResource(R.string.meta_module_screen),
                fontWeight = FontWeight.Black,
            )
        },
        navigationIcon = {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = null)
            }
        },
        scrollBehavior = scrollBehavior
    )
}

private suspend fun fetchLatestReleaseInfo(repoUrl: String): ReleaseInfo? {
    return withContext(Dispatchers.IO) {
        try {
            val stars = try {
                val htmlConn = URL(repoUrl).openConnection() as java.net.HttpURLConnection
                htmlConn.connectTimeout = NET_CONNECT_TIMEOUT_MS
                htmlConn.readTimeout = NET_READ_TIMEOUT_MS
                htmlConn.setRequestProperty("User-Agent", "KernelSU-Next/${BuildConfig.VERSION_CODE}")
                htmlConn.setRequestProperty("Accept", "text/html")
                // Read line by line so the rest of the large page is never downloaded into memory
                val starsRegex = """"stargazerCount":(\d+)""".toRegex()
                val match = htmlConn.inputStream.bufferedReader().useLines { lines ->
                    lines.firstNotNullOfOrNull { starsRegex.find(it) }
                }
                htmlConn.disconnect()
                match?.groupValues?.get(1)?.toIntOrNull() ?: -1
            } catch (e: Exception) {
                e.printStackTrace()
                -1
            }

            // ── Latest release ZIP ───────────────────────────────────────────
            val latestUrl = "$repoUrl/releases/latest"
            val connection = URL(latestUrl).openConnection() as java.net.HttpURLConnection
            connection.connectTimeout = NET_CONNECT_TIMEOUT_MS
            connection.readTimeout = NET_READ_TIMEOUT_MS
            connection.instanceFollowRedirects = false
            connection.setRequestProperty("User-Agent", "KernelSU-Next/${BuildConfig.VERSION_CODE}")

            val redirectUrl = connection.getHeaderField("Location")
            connection.disconnect()

            if (redirectUrl == null) return@withContext ReleaseInfo(
                version = "null",
                zipUrl = "",
                stars = stars
            )

            val tagMatch = """/tag/([^/?\s]+)""".toRegex()
                .find(redirectUrl)?.groupValues?.get(1)
                ?: return@withContext ReleaseInfo(version = "null", zipUrl = "", stars = stars)

            val releasePageUrl = "$repoUrl/releases/expanded_assets/$tagMatch"
            val pageConnection = URL(releasePageUrl).openConnection()
            pageConnection.connectTimeout = NET_CONNECT_TIMEOUT_MS
            pageConnection.readTimeout = NET_READ_TIMEOUT_MS
            pageConnection.setRequestProperty("User-Agent", "KernelSU-Next/${BuildConfig.VERSION_CODE}")

            val pageHtml = BufferedReader(InputStreamReader(pageConnection.getInputStream())).use {
                it.readText()
            }

            val zipUrlMatch = """href="(/[^"]+/releases/download/[^"]+\.zip)"""".toRegex()
                .find(pageHtml)?.groupValues?.get(1)

            ReleaseInfo(
                version = tagMatch,
                zipUrl = if (zipUrlMatch != null) "https://github.com$zipUrlMatch" else "",
                stars = stars
            )
        } catch (e: Exception) {
            e.printStackTrace()
            null
        }
    }
}

data class ReleaseInfo(
    val version: String,
    val zipUrl: String,
    val stars: Int = -1
)

@Preview
@Composable
private fun MetaModuleScreenPreview() {
    MetaModuleScreen(EmptyDestinationsNavigator)
}