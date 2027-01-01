package com.rifsxd.ksunext.ui.screen

import com.rifsxd.ksunext.ui.navigation.*

import android.content.Context
import android.content.SharedPreferences
import android.net.Uri
import android.widget.Toast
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
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import com.rifsxd.ksunext.ui.component.LabelItem
import com.rifsxd.ksunext.ui.component.LabelItemDefaults
import com.rifsxd.ksunext.ui.component.SearchAppBar
import com.rifsxd.ksunext.ui.component.ExpressivePullToRefreshBox
import com.rifsxd.ksunext.ui.component.ExpressiveSwitch
import org.json.JSONArray
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.URL
import android.content.Intent

data class ModuleRepo(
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

sealed class ModuleRepoState {
    object Loading : ModuleRepoState()
    data class Success(val modules: List<ModuleRepo>) : ModuleRepoState()
    data class Error(val message: String) : ModuleRepoState()
}

// SharedPreferences helper functions
private const val PREFS_NAME = "module_repo_prefs"
private const val KEY_JSON_URLS = "json_urls"
private const val KEY_NON_FREE_ENABLED = "non_free_enabled"
private const val DEFAULT_JSON_URL = "https://raw.githubusercontent.com/KernelSU-Next/KernelSU-Next-Modules-Repo/refs/heads/main/modules.json"
private const val NON_FREE_JSON_URL = "https://raw.githubusercontent.com/KernelSU-Next/KernelSU-Next-Modules-Repo/refs/heads/main/non_free_modules.json"
private const val URL_SEPARATOR = "|||"
private const val NET_CONNECT_TIMEOUT_MS = 15_000
private const val NET_READ_TIMEOUT_MS = 15_000
private const val MAX_PARALLEL_RELEASE_FETCHES = 4

private fun getModuleRepoPrefs(context: Context): SharedPreferences {
    return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
}

private fun saveJsonUrls(context: Context, urls: List<String>) {
    val joined = urls.joinToString(URL_SEPARATOR)
    getModuleRepoPrefs(context).edit().putString(KEY_JSON_URLS, joined).apply()
}

private fun loadJsonUrls(context: Context): List<String> {
    val raw = getModuleRepoPrefs(context).getString(KEY_JSON_URLS, null)
    return if (raw.isNullOrBlank()) {
        listOf(DEFAULT_JSON_URL)
    } else {
        raw.split(URL_SEPARATOR).filter { it.isNotBlank() }
    }
}

private fun saveNonFreeEnabled(context: Context, enabled: Boolean) {
    getModuleRepoPrefs(context).edit().putBoolean(KEY_NON_FREE_ENABLED, enabled).apply()
}

private fun loadNonFreeEnabled(context: Context): Boolean {
    return getModuleRepoPrefs(context).getBoolean(KEY_NON_FREE_ENABLED, false)
}

/**
 * @author rifsxd
 * @date 2026/1/29.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun ModuleRepoScreen(navigator: DestinationsNavigator) {
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior(rememberTopAppBarState())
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

    val isManager = Natives.isManager
    val ksuVersion = if (isManager) Natives.version else null
    val scrollState = LocalScrollState.current
    val navBarEnabled = LocalNavBarEnabled.current
    val haptic = androidx.compose.ui.platform.LocalHapticFeedback.current
    val isNavBarHidden = (scrollState?.isScrollingDown?.value ?: false) || (navBarEnabled?.value == false)
    val navBarPadding = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + if (isNavBarHidden) 0.dp else 112.dp

    var jsonUrls by remember { mutableStateOf(loadJsonUrls(context)) }
    var nonFreeEnabled by remember { mutableStateOf(loadNonFreeEnabled(context)) }

    // Repo manager dialog
    var showRepoManagerDialog by remember { mutableStateOf(false) }
    // Add/edit URL dialog — editingIndex == null means adding new
    var showAddEditDialog by remember { mutableStateOf(false) }
    var editingIndex by remember { mutableStateOf<Int?>(null) }
    var pendingUrl by remember { mutableStateOf("") }

    var searchText by remember { mutableStateOf("") }
    var moduleState by remember { mutableStateOf<ModuleRepoState>(ModuleRepoState.Loading) }
    var isRefreshing by remember { mutableStateOf(false) }
    var loadJob by remember { mutableStateOf<Job?>(null) }
    var loadVersion by remember { mutableIntStateOf(0) }
    var downloadingModuleName by remember { mutableStateOf<String?>(null) }
    var activeDownloadId by remember { mutableStateOf<Long?>(null) }
    var downloadedUri by remember { mutableStateOf<Uri?>(null) }
    val prefs = context.getSharedPreferences("settings", Context.MODE_PRIVATE)
    var expandedRepoUrl by rememberSaveable { mutableStateOf<String?>(null) }
    val developerOptionsEnabled = prefs.getBoolean("enable_developer_options", false)
    var sortAToZ by remember { mutableStateOf(prefs.getBoolean("module_sort_a_to_z", true)) }
    var sortZToA by remember { mutableStateOf(prefs.getBoolean("module_sort_z_to_a", false)) }
    var sortStarsLowToHigh by remember { mutableStateOf(prefs.getBoolean("module_sort_stars_low_to_high", false)) }
    var sortStarsHighToLow by remember { mutableStateOf(prefs.getBoolean("module_sort_stars_high_to_low", false)) }

    val onModuleDownloaded: (Uri) -> Unit = { uri ->
        downloadedUri = uri
        downloadingModuleName = null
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
                downloadingModuleName = null
                activeDownloadId = null
            },
            onDownloaded = onModuleDownloaded
        )
    }

    suspend fun fetchModuleReposFromJson(jsonUrl: String): List<ModuleRepo>? {
        return withContext(Dispatchers.IO) {
            try {
                val conn = URL(jsonUrl).openConnection() as java.net.HttpURLConnection
                conn.connectTimeout = NET_CONNECT_TIMEOUT_MS
                conn.readTimeout = NET_READ_TIMEOUT_MS
                conn.setRequestProperty("User-Agent", "KernelSU-Next/${BuildConfig.VERSION_CODE}")
                val text = BufferedReader(InputStreamReader(conn.inputStream)).use { it.readText() }
                conn.disconnect()

                val arr = JSONArray(text)
                val out = mutableListOf<ModuleRepo>()
                for (i in 0 until arr.length()) {
                    val obj = arr.getJSONObject(i)
                    out += ModuleRepo(
                        name = obj.optString("name"),
                        description = obj.optString("description"),
                        author = obj.optString("author"),
                        repoUrl = obj.optString("repoUrl"),
                        bannerLink = obj.optString("bannerUrl", ""),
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
            if (!keepContent) moduleState = ModuleRepoState.Loading
            // Fetch all repo JSONs in parallel then merge
            val effectiveUrls = if (nonFreeEnabled) jsonUrls + NON_FREE_JSON_URL else jsonUrls
            val repoResults = withContext(Dispatchers.IO) {
                effectiveUrls.map { url -> async { fetchModuleReposFromJson(url) } }
                    .awaitAll()
            }
            val allModules = repoResults.filterNotNull().flatten()

            // Deduplicate by (name + repoUrl), keep first occurrence
            val seen = mutableSetOf<String>()
            val visibleModules = allModules
                .filter { it.visibility == 1 }
                .filter { module -> seen.add("${module.name}||${module.repoUrl}") }

            if (visibleModules.isEmpty()) {
                moduleState = if (repoResults.any { it == null }) {
                    ModuleRepoState.Error(context.getString(R.string.unknown_error))
                } else {
                    ModuleRepoState.Success(emptyList())
                }
                return
            }

            moduleState = ModuleRepoState.Success(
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
                            if (current is ModuleRepoState.Success) {
                                val mutable = current.modules.toMutableList()
                                val idx = mutable.indexOfFirst { it.name == baseModule.name && it.repoUrl == baseModule.repoUrl }
                                if (idx >= 0) mutable[idx] = updated else mutable.add(updated)
                                moduleState = ModuleRepoState.Success(mutable)
                            }
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            val updated = baseModule.copy(latestVersion = "null", downloadUrl = "", stars = -1, isLoading = false)
                            val current = moduleState
                            if (current is ModuleRepoState.Success) {
                                val mutable = current.modules.toMutableList()
                                val idx = mutable.indexOfFirst { it.name == baseModule.name && it.repoUrl == baseModule.repoUrl }
                                if (idx >= 0) mutable[idx] = updated else mutable.add(updated)
                                moduleState = ModuleRepoState.Success(mutable)
                            }
                        }
                    }
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            moduleState = ModuleRepoState.Error(e.message ?: context.getString(R.string.unknown_error))
        }
    }

    fun requestLoad(keepContent: Boolean = false) {
        val version = ++loadVersion
        loadJob?.cancel()
        isRefreshing = true
        if (!keepContent) moduleState = ModuleRepoState.Loading
        loadJob = scope.launch {
            try {
                loadModules(keepContent)
            } finally {
                if (loadVersion == version) isRefreshing = false
            }
        }
    }

    LaunchedEffect(jsonUrls, nonFreeEnabled) {
        requestLoad()
    }

    if (showRepoManagerDialog) {
        AlertDialog(
            onDismissRequest = { showRepoManagerDialog = false },
            title = { Text(stringResource(R.string.manage_repositories)) },
            text = {
                Column(modifier = Modifier.fillMaxWidth()) {
                    // Non-free repo toggle
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 4.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = stringResource(R.string.non_free_repo),
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = stringResource(R.string.non_free_repo_summary),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        ExpressiveSwitch(
                            checked = nonFreeEnabled,
                            onCheckedChange = { enabled ->
                                nonFreeEnabled = enabled
                                saveNonFreeEnabled(context, enabled)
                            }
                        )
                    }

                    HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))

                    if (jsonUrls.isEmpty()) {
                        Text(
                            text = stringResource(R.string.no_repositories_configured),
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.padding(bottom = 8.dp)
                        )
                    } else {
                        jsonUrls.forEachIndexed { index, url ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = url,
                                    style = MaterialTheme.typography.bodySmall,
                                    modifier = Modifier.weight(1f),
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                                IconButton(
                                    onClick = {
                                        editingIndex = index
                                        pendingUrl = url
                                        showAddEditDialog = true
                                    }
                                ) {
                                    Icon(Icons.Default.Edit, contentDescription = null)
                                }
                                // Prevent deletion of the last remaining repo
                                IconButton(
                                    onClick = {
                                        val updated = jsonUrls.toMutableList().also { it.removeAt(index) }
                                        jsonUrls = updated
                                        saveJsonUrls(context, updated)
                                    },
                                    enabled = jsonUrls.size > 1
                                ) {
                                    Icon(Icons.Default.Delete, contentDescription = null)
                                }
                            }
                            if (index < jsonUrls.lastIndex) {
                                HorizontalDivider()
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(8.dp))

                    OutlinedButton(
                        shapes = ButtonDefaults.shapes(),
                        onClick = {
                            editingIndex = null
                            pendingUrl = ""
                            showAddEditDialog = true
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(stringResource(R.string.add_repository))
                    }

                    TextButton(
                        shapes = ButtonDefaults.shapes(),
                        contentPadding = ButtonDefaults.TextButtonContentPadding,
                        onClick = {
                            jsonUrls = listOf(DEFAULT_JSON_URL)
                            saveJsonUrls(context, listOf(DEFAULT_JSON_URL))
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(stringResource(R.string.reset_to_default))
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = { showRepoManagerDialog = false },
                    shapes = ButtonDefaults.shapes(),
                    contentPadding = ButtonDefaults.TextButtonContentPadding
                ) {
                    Text(stringResource(R.string.close))
                }
            }
        )
    }

    if (showAddEditDialog) {
        AlertDialog(
            onDismissRequest = {
                showAddEditDialog = false
                pendingUrl = ""
            },
            title = { Text(stringResource(if (editingIndex == null) R.string.add_repository else R.string.repo_edit_title)) },
            text = {
                Column {
                    Text(
                        text = stringResource(R.string.repo_enter_json_url),
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.padding(bottom = 8.dp)
                    )
                    OutlinedTextField(
                        value = pendingUrl,
                        onValueChange = { pendingUrl = it },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = false,
                        maxLines = 3,
                        shape = MaterialTheme.shapes.large,
                        placeholder = { Text("https://...") }
                    )
                }
            },
            confirmButton = {
                TextButton(
                    shapes = ButtonDefaults.shapes(),
                    contentPadding = ButtonDefaults.TextButtonContentPadding,
                    onClick = {
                        val trimmed = pendingUrl.trim()
                        if (trimmed.isNotBlank()) {
                            val updated = jsonUrls.toMutableList()
                            val idx = editingIndex
                            if (idx == null) updated.add(trimmed) else updated[idx] = trimmed
                            jsonUrls = updated
                            saveJsonUrls(context, updated)
                            showAddEditDialog = false
                            pendingUrl = ""
                        }
                    }
                ) {
                    Text(stringResource(if (editingIndex == null) R.string.add_repository else R.string.repo_apply))
                }
            },
            dismissButton = {
                TextButton(
                    shapes = ButtonDefaults.shapes(),
                    contentPadding = ButtonDefaults.TextButtonContentPadding,
                    onClick = {
                        showAddEditDialog = false
                        pendingUrl = ""
                    }
                ) {
                    Text(stringResource(R.string.cancel))
                }
            }
        )
    }

    Scaffold(
        topBar = {
            SearchAppBar(
                title = {
                    Text(
                        text = stringResource(R.string.module_repo_screen),
                        fontWeight = FontWeight.Black,
                    )
                },
                searchText = searchText,
                onSearchTextChange = { searchText = it },
                onClearClick = { searchText = "" },
                onBackClick = dropUnlessResumed { navigator.popBackStack() },
                actionsContent = {
                    IconButton(onClick = { showRepoManagerDialog = true }) {
                        Icon(
                            imageVector = Icons.Filled.Edit,
                            contentDescription = null
                        )
                    }
                    IconButton(onClick = { navigator.navigate(MetaModuleScreenDestination) }) {
                        Icon(
                            imageVector = Icons.Filled.SettingsSuggest,
                            contentDescription = stringResource(id = R.string.module_repo_screen)
                        )
                    }
                },
                dropdownContent = {
                    var showDropdown by remember { mutableStateOf(false) }
                    IconButton(
                        onClick = { showDropdown = true },
                    ) {
                        Icon(
                            imageVector = Icons.Filled.MoreVert,
                            contentDescription = stringResource(id = R.string.settings)
                        )
                        DropdownMenu(
                            expanded = showDropdown,
                            onDismissRequest = {
                                showDropdown = false
                            }
                        ) {
                            DropdownMenuItem(
                                text = {
                                    Text(stringResource(R.string.module_sort_a_to_z))
                                },
                                trailingIcon = {
                                    Checkbox(checked = sortAToZ, onCheckedChange = null)
                                },
                                onClick = {
                                    sortAToZ = !sortAToZ
                                    sortZToA = false
                                    sortStarsLowToHigh = false
                                    sortStarsHighToLow = false
                                    prefs.edit().putBoolean("module_sort_a_to_z", sortAToZ).apply()
                                    prefs.edit().putBoolean("module_sort_z_to_a", false).apply()
                                    prefs.edit().putBoolean("module_sort_stars_low_to_high", false).apply()
                                    prefs.edit().putBoolean("module_sort_stars_high_to_low", false).apply()
                                }
                            )

                            DropdownMenuItem(
                                text = {
                                    Text(stringResource(R.string.module_sort_z_to_a))
                                },
                                trailingIcon = {
                                    Checkbox(checked = sortZToA, onCheckedChange = null)
                                },
                                onClick = {
                                    sortZToA = !sortZToA
                                    sortAToZ = false
                                    sortStarsLowToHigh = false
                                    sortStarsHighToLow = false
                                    prefs.edit().putBoolean("module_sort_z_to_a", sortZToA).apply()
                                    prefs.edit().putBoolean("module_sort_a_to_z", false).apply()
                                    prefs.edit().putBoolean("module_sort_stars_low_to_high", false).apply()
                                    prefs.edit().putBoolean("module_sort_stars_high_to_low", false).apply()
                                }
                            )
                            DropdownMenuItem(
                                text = {
                                    Text(stringResource(R.string.module_sort_stars_low_to_high))
                                },
                                trailingIcon = {
                                    Checkbox(checked = sortStarsLowToHigh, onCheckedChange = null)
                                },
                                onClick = {
                                    sortStarsLowToHigh = !sortStarsLowToHigh
                                    sortStarsHighToLow = false
                                    sortAToZ = false
                                    sortZToA = false
                                    prefs.edit().putBoolean("module_sort_stars_low_to_high", sortStarsLowToHigh).apply()
                                    prefs.edit().putBoolean("module_sort_stars_high_to_low", false).apply()
                                    prefs.edit().putBoolean("module_sort_a_to_z", false).apply()
                                    prefs.edit().putBoolean("module_sort_z_to_a", false).apply()
                                }
                            )

                            DropdownMenuItem(
                                text = {
                                    Text(stringResource(R.string.module_sort_stars_high_to_low))
                                },
                                trailingIcon = {
                                    Checkbox(checked = sortStarsHighToLow, onCheckedChange = null)
                                },
                                onClick = {
                                    sortStarsHighToLow = !sortStarsHighToLow
                                    sortStarsLowToHigh = false
                                    sortAToZ = false
                                    sortZToA = false
                                    prefs.edit().putBoolean("module_sort_stars_high_to_low", sortStarsHighToLow).apply()
                                    prefs.edit().putBoolean("module_sort_stars_low_to_high", false).apply()
                                    prefs.edit().putBoolean("module_sort_a_to_z", false).apply()
                                    prefs.edit().putBoolean("module_sort_z_to_a", false).apply()
                                }
                            )
                        }
                    }
                },
                scrollBehavior = scrollBehavior
            )
        },
        snackbarHost = { ExpressiveSnackbarHost(snackBarHost, modifier = Modifier.padding(bottom = navBarPadding)) },
        contentWindowInsets = WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal)
    ) { paddingValues ->
        ExpressivePullToRefreshBox(
            modifier = Modifier.fillMaxSize().padding(paddingValues),
            isRefreshing = isRefreshing || moduleState is ModuleRepoState.Loading,
            onRefresh = {
                haptic.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.LongPress)
                requestLoad(keepContent = moduleState is ModuleRepoState.Success)
            }
        ) {
            when (val state = moduleState) {
                is ModuleRepoState.Loading -> Unit
                is ModuleRepoState.Success -> {
                    val filteredModules = if (searchText.isBlank()) {
                        state.modules
                    } else {
                        state.modules.filter { module ->
                            module.name.contains(searchText, ignoreCase = true) ||
                            module.description.contains(searchText, ignoreCase = true) ||
                            module.author.contains(searchText, ignoreCase = true)
                        }
                    }

                    val sortedModules = when {
                        sortAToZ -> filteredModules.sortedBy { it.name.lowercase() }
                        sortZToA -> filteredModules.sortedByDescending { it.name.lowercase() }
                        sortStarsLowToHigh -> filteredModules.sortedWith(compareBy { if (it.stars < 0) Int.MAX_VALUE else it.stars })
                        sortStarsHighToLow -> filteredModules.sortedWith(compareByDescending { if (it.stars < 0) Int.MIN_VALUE else it.stars })
                        else -> filteredModules
                    }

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
                            val isThisModuleDownloading = downloadingModuleName == module.name

                            val isInstallEnabled = when {
                                downloadingModuleName != null && !isThisModuleDownloading -> false
                                else -> true
                            }

                            ModuleRepoCard(
                                module = module,
                                shape = stackShape(index, sortedModules.size),
                                isInstallEnabled = isInstallEnabled,
                                isDownloading = isThisModuleDownloading,
                                expanded = developerOptionsEnabled || expandedRepoUrl == module.repoUrl,
                                onExpandToggle = {
                                    if (!developerOptionsEnabled) {
                                        expandedRepoUrl = if (expandedRepoUrl == module.repoUrl) null else module.repoUrl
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
                                    downloadingModuleName = selectedModule.name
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
                                            downloadingModuleName = null
                                        }
                                    }
                                }
                            )
                        }
                    }
                }
                is ModuleRepoState.Error -> {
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
private fun ModuleRepoCard(
    module: ModuleRepo,
    isInstallEnabled: Boolean = true,
    isDownloading: Boolean = false,
    expanded: Boolean,
    onExpandToggle: () -> Unit,
    onOpenRepo: () -> Unit,
    onDownload: (ModuleRepo) -> Unit,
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

                val hasLicense = module.license.isNotEmpty()
                val hasStars = !module.isLoading && module.stars >= 0

                if (hasLicense || hasStars) {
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
                                text = stringResource(R.string.install)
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
    onMetaModuleClick: () -> Unit = {},
    onManageRepos: () -> Unit = {},
    scrollBehavior: TopAppBarScrollBehavior? = null
) {
    AppTopBar(
        title = {
            Text(
                text = stringResource(R.string.module_repo_screen),
                fontWeight = FontWeight.Black,
            )
        },
        navigationIcon = {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = null)
            }
        },
        actions = {
            IconButton(onClick = onManageRepos) {
                Icon(Icons.Filled.Edit, contentDescription = null)
            }
            IconButton(onClick = onMetaModuleClick) {
                Icon(Icons.Filled.SettingsSuggest, contentDescription = null)
            }
        },
        scrollBehavior = scrollBehavior
    )
}

private suspend fun fetchLatestReleaseInfo(repoUrl: String): ReleaseInfoModuleRepo? {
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

            val latestUrl = "$repoUrl/releases/latest"
            val connection = URL(latestUrl).openConnection() as java.net.HttpURLConnection
            connection.connectTimeout = NET_CONNECT_TIMEOUT_MS
            connection.readTimeout = NET_READ_TIMEOUT_MS
            connection.instanceFollowRedirects = false
            connection.setRequestProperty("User-Agent", "KernelSU-Next/${BuildConfig.VERSION_CODE}")

            val redirectUrl = connection.getHeaderField("Location")
            connection.disconnect()

            if (redirectUrl == null) return@withContext ReleaseInfoModuleRepo(
                version = "null",
                zipUrl = "",
                stars = stars
            )

            val tagMatch = """/tag/([^/?\s]+)""".toRegex()
                .find(redirectUrl)?.groupValues?.get(1)
                ?: return@withContext ReleaseInfoModuleRepo(version = "null", zipUrl = "", stars = stars)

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

            ReleaseInfoModuleRepo(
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

data class ReleaseInfoModuleRepo(
    val version: String,
    val zipUrl: String,
    val stars: Int = -1
)

@Preview
@Composable
private fun ModuleRepoScreenPreview() {
    ModuleRepoScreen(EmptyDestinationsNavigator)
}