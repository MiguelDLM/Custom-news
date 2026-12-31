package com.museovirtualnacional.strogoff.ui.screens

import android.content.Context
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.museovirtualnacional.strogoff.R
import com.museovirtualnacional.strogoff.data.repository.SettingsRepository
import com.museovirtualnacional.strogoff.data.repository.AdBlocker
import com.museovirtualnacional.strogoff.data.repository.AppReleaseInfo
import com.museovirtualnacional.strogoff.data.repository.AppUpdater
import com.museovirtualnacional.strogoff.data.repository.NewsRepository
import com.museovirtualnacional.strogoff.data.repository.NotificationHelper
import com.museovirtualnacional.strogoff.data.repository.NotificationPermissionManager
import com.museovirtualnacional.strogoff.data.local.entity.FeedEntity
import com.museovirtualnacional.strogoff.worker.NewsNotificationScheduler
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.first
import java.io.BufferedReader
import java.io.InputStreamReader
import org.json.JSONArray
import org.json.JSONObject

enum class SettingsPage {
    MAIN,
    INTEREST_PROFILE,
    INTERFACE,
    NOTIFICATIONS,
    LANGUAGE,
    THEME,
    ADBLOCK,
    BACKUP,
    API_KEYS,
    ABOUT
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    settingsRepository: SettingsRepository,
    newsRepository: NewsRepository,
    onBack: () -> Unit,
    onScriptManagerClick: () -> Unit // Add navigation callback
) {
    var currentPage by remember { mutableStateOf(SettingsPage.MAIN) }

    BackHandler(enabled = currentPage != SettingsPage.MAIN) {
        currentPage = SettingsPage.MAIN
    }
    
    when (currentPage) {
        SettingsPage.MAIN -> MainSettingsMenu(onBack, { currentPage = it }, onScriptManagerClick)
        SettingsPage.INTEREST_PROFILE -> InterestProfileScreen(newsRepository) { currentPage = SettingsPage.MAIN }
        SettingsPage.INTERFACE -> InterfaceSettings(settingsRepository, newsRepository) { currentPage = SettingsPage.MAIN }
        SettingsPage.NOTIFICATIONS -> NotificationSettings(settingsRepository) { currentPage = SettingsPage.MAIN }
        SettingsPage.LANGUAGE -> LanguageSettings(settingsRepository) { currentPage = SettingsPage.MAIN }
        SettingsPage.THEME -> ThemeSettings(settingsRepository) { currentPage = SettingsPage.MAIN }
        SettingsPage.ADBLOCK -> AdBlockSettings(settingsRepository) { currentPage = SettingsPage.MAIN }
        SettingsPage.BACKUP -> BackupSettings(settingsRepository, newsRepository) { currentPage = SettingsPage.MAIN }
        SettingsPage.API_KEYS -> ApiKeysSettings(settingsRepository, newsRepository) { currentPage = SettingsPage.MAIN }
        SettingsPage.ABOUT -> AboutSettings(onBack = { currentPage = SettingsPage.MAIN })
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MainSettingsMenu(onBack: () -> Unit, onNavigate: (SettingsPage) -> Unit, onScriptManagerClick: () -> Unit) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.settings)) },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.Default.ArrowBack, "Back") } }
            )
        }
    ) { padding ->
        LazyColumn(modifier = Modifier.padding(padding)) {
            item {
                SettingsCategoryHeader("General")
                SettingsMenuItem(stringResource(R.string.interest_profile_title), Icons.Default.Insights, onClick = { onNavigate(SettingsPage.INTEREST_PROFILE) })
                SettingsMenuItem(stringResource(R.string.notifications), Icons.Default.Notifications, onClick = { onNavigate(SettingsPage.NOTIFICATIONS) })
                SettingsMenuItem("Language", Icons.Default.Language, onClick = { onNavigate(SettingsPage.LANGUAGE) })
                SettingsMenuItem(stringResource(R.string.theme), Icons.Default.DarkMode, onClick = { onNavigate(SettingsPage.THEME) })
                SettingsMenuItem("Interface & Reorder", Icons.Default.ViewQuilt, onClick = { onNavigate(SettingsPage.INTERFACE) })
            }
            item {
                SettingsCategoryHeader("Advanced")
                SettingsMenuItem("Script Manager", Icons.Default.Code, onClick = onScriptManagerClick)
                SettingsMenuItem("API Keys", Icons.Default.VpnKey, onClick = { onNavigate(SettingsPage.API_KEYS) })
            }
            item {
                SettingsCategoryHeader("Privacy & Security")

                SettingsMenuItem("AdBlocker", Icons.Default.Security, onClick = { onNavigate(SettingsPage.ADBLOCK) })
            }
            item {
                SettingsCategoryHeader("Data")
                SettingsMenuItem("Backup & Restore", Icons.Default.Save, onClick = { onNavigate(SettingsPage.BACKUP) })
            }
            item {
                SettingsCategoryHeader("Other")
                SettingsMenuItem("About", Icons.Default.Info, onClick = { onNavigate(SettingsPage.ABOUT) })
            }
        }
    }
}

@Composable
fun SettingsCategoryHeader(title: String) {
    Text(
        text = title,
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(start = 16.dp, top = 24.dp, bottom = 8.dp)
    )
}

@Composable
fun SettingsMenuItem(title: String, icon: androidx.compose.ui.graphics.vector.ImageVector, onClick: () -> Unit) {
    ListItem(
        headlineContent = { Text(title) },
        leadingContent = { Icon(icon, null) },
        modifier = Modifier.clickable(onClick = onClick)
    )
}

// --- Sub Screens ---

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NotificationSettings(repository: SettingsRepository, onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val morningEnabled by repository.notifMorningEnabled.collectAsState(initial = true)
    val morningHour by repository.notifMorningHour.collectAsState(initial = 8)
    val viralEnabled by repository.notifViralEnabled.collectAsState(initial = true)
    val topicsEnabled by repository.notifTopicsEnabled.collectAsState(initial = true)
    val wifiOnly by repository.notifWifiOnly.collectAsState(initial = true)
    val hasPermission = remember { mutableStateOf(NotificationHelper(context).hasPermission()) }
    val lifecycleOwner = LocalLifecycleOwner.current

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                hasPermission.value = NotificationHelper(context).hasPermission()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    fun updateAndReschedule(block: suspend () -> Unit) {
        scope.launch {
            block()
            NewsNotificationScheduler.reschedule(context, repository)
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.notifications)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.Default.ArrowBack, "Back")
                    }
                }
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            if (!hasPermission.value) {
                Card(
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.errorContainer
                    )
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            stringResource(R.string.notif_permission_disabled),
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.weight(1f)
                        )
                        TextButton(onClick = {
                            NotificationPermissionManager.requestPermission()
                            hasPermission.value = NotificationHelper(context).hasPermission()
                        }) {
                            Text(stringResource(R.string.allow))
                        }
                    }
                }
            }

            ListItem(
                headlineContent = { Text(stringResource(R.string.notif_morning_title)) },
                supportingContent = { Text(stringResource(R.string.notif_morning_desc)) },
                trailingContent = {
                    Switch(
                        checked = morningEnabled,
                        onCheckedChange = { checked ->
                            updateAndReschedule { repository.setNotifMorningEnabled(checked) }
                        }
                    )
                }
            )

            if (morningEnabled) {
                Row(
                    modifier = Modifier.padding(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    listOf(7, 8, 9, 10).forEach { hour ->
                        FilterChip(
                            selected = morningHour == hour,
                            onClick = {
                                updateAndReschedule { repository.setNotifMorningHour(hour) }
                            },
                            label = { Text(String.format("%02d:00", hour)) }
                        )
                    }
                }
            }

            Divider()

            ListItem(
                headlineContent = { Text(stringResource(R.string.notif_viral_title)) },
                supportingContent = { Text(stringResource(R.string.notif_viral_desc)) },
                trailingContent = {
                    Switch(
                        checked = viralEnabled,
                        onCheckedChange = { checked ->
                            updateAndReschedule { repository.setNotifViralEnabled(checked) }
                        }
                    )
                }
            )

            ListItem(
                headlineContent = { Text(stringResource(R.string.notif_topics_title)) },
                supportingContent = { Text(stringResource(R.string.notif_topics_desc)) },
                trailingContent = {
                    Switch(
                        checked = topicsEnabled,
                        onCheckedChange = { checked ->
                            updateAndReschedule { repository.setNotifTopicsEnabled(checked) }
                        }
                    )
                }
            )

            Divider()

            ListItem(
                headlineContent = { Text(stringResource(R.string.notif_wifi_only_title)) },
                supportingContent = { Text(stringResource(R.string.notif_wifi_only_desc)) },
                trailingContent = {
                    Switch(
                        checked = wifiOnly,
                        onCheckedChange = { checked ->
                            updateAndReschedule { repository.setNotifWifiOnly(checked) }
                        }
                    )
                }
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AdBlockSettings(repository: SettingsRepository, onBack: () -> Unit) {
    val enabledLists by repository.adBlockEnabledLists.collectAsState(initial = emptySet())
    val customLists by repository.adBlockCustomLists.collectAsState(initial = emptySet())
    val scope = rememberCoroutineScope()
    var showAddDialog by remember { mutableStateOf(false) }

    Scaffold(
        topBar = {
            TopAppBar(title = { Text("AdBlocker") }, navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.Default.ArrowBack, "Back") } })
        },
        floatingActionButton = {
            FloatingActionButton(onClick = { showAddDialog = true }) {
                Icon(Icons.Default.Add, "Add List")
            }
        }
    ) { padding ->
        LazyColumn(modifier = Modifier.padding(padding)) {
            item {
                SettingsCategoryHeader("Default Lists")
            }
            items(AdBlocker.PREDEFINED_LISTS.toList()) { (url, name) ->
                val isEnabled = enabledLists.contains(url)
                ListItem(
                    headlineContent = { Text(name) },
                    supportingContent = { Text(url, maxLines = 1) },
                    trailingContent = {
                        Switch(checked = isEnabled, onCheckedChange = { checked ->
                            val newSet = if (checked) enabledLists + url else enabledLists - url
                            scope.launch { 
                                repository.setAdBlockEnabledLists(newSet)
                                AdBlocker.reload(newSet, customLists)
                            }
                        })
                    }
                )
            }

            item {
                SettingsCategoryHeader("Custom Lists")
            }
            if (customLists.isEmpty()) {
                item { Text("No custom lists added", modifier = Modifier.padding(16.dp), style = MaterialTheme.typography.bodyMedium) }
            }
            items(customLists.toList()) { url ->
                ListItem(
                    headlineContent = { Text(url) },
                    trailingContent = {
                        IconButton(onClick = {
                            val newSet = customLists - url
                            scope.launch { 
                                repository.setAdBlockCustomLists(newSet)
                                AdBlocker.reload(enabledLists, newSet)
                            }
                        }) {
                            Icon(Icons.Default.Delete, "Delete")
                        }
                    }
                )
            }
        }
    }

    if (showAddDialog) {
        var newUrl by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showAddDialog = false },
            title = { Text("Add Host List URL") },
            text = {
                OutlinedTextField(value = newUrl, onValueChange = { newUrl = it }, label = { Text("URL") })
            },
            confirmButton = {
                Button(onClick = {
                    if (newUrl.isNotBlank()) {
                        val newSet = customLists + newUrl.trim()
                        scope.launch { 
                            repository.setAdBlockCustomLists(newSet) 
                            AdBlocker.reload(enabledLists, newSet)
                        }
                        showAddDialog = false
                    }
                }) { Text("Add") }
            },
            dismissButton = { TextButton(onClick = { showAddDialog = false }) { Text("Cancel") } }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun InterfaceSettings(
    repository: SettingsRepository,
    newsRepository: NewsRepository,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val refreshInterval by repository.refreshInterval.collectAsState(initial = "30_min")
    val textSize by repository.textSize.collectAsState(initial = 1.0f)
    val whitelist by repository.keywordWhitelist.collectAsState(initial = emptySet())
    val blacklist by repository.keywordBlacklist.collectAsState(initial = emptySet())
    val tabOrder by repository.tabOrder.collectAsState(initial = emptyList())
    val hiddenCategories by repository.hiddenCategories.collectAsState(initial = emptySet())
    val feeds by newsRepository.allFeeds.collectAsState(initial = emptyList())
    val focusMode by repository.feedFocusMode.collectAsState(initial = "balanced")
    val scope = rememberCoroutineScope()
    var showReorderDialog by remember { mutableStateOf(false) }

    val availableCategories = remember(feeds, tabOrder) {
        val raw = listOf("Top Stories", "For You", "Saved") +
            feeds.flatMap { it.categories }.distinct().sorted()
        if (tabOrder.isNotEmpty()) {
            tabOrder.filter { raw.contains(it) } + raw.filter { !tabOrder.contains(it) }
        } else {
            raw
        }
    }

    Scaffold(
        topBar = { TopAppBar(title = { Text("Interface") }, navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.Default.ArrowBack, "Back") } }) }
    ) { padding ->
        Column(modifier = Modifier.padding(padding).verticalScroll(rememberScrollState()).padding(16.dp)) {
            
            Text("Tabs", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
            Button(onClick = { showReorderDialog = true }, modifier = Modifier.fillMaxWidth()) { Text("Reorder Categories") }
            Spacer(modifier = Modifier.height(24.dp))

            Text("Text Size: ${(textSize * 100).toInt()}%", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
            Slider(
                value = textSize,
                onValueChange = { scope.launch { repository.setTextSize(it) } },
                valueRange = 0.5f..2.0f,
                steps = 15 // approx every 10%
            )
            Spacer(modifier = Modifier.height(24.dp))

            Text(stringResource(R.string.refresh_interval), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
            val refreshOptions = listOf("15_min" to stringResource(R.string.every_15_min), "30_min" to stringResource(R.string.every_30_min), "1_hour" to stringResource(R.string.every_hour), "daily" to stringResource(R.string.every_day))
            refreshOptions.forEach { (key, label) ->
                Row(
                    Modifier.fillMaxWidth().height(48.dp).selectable(
                        selected = (refreshInterval == key),
                        onClick = {
                            scope.launch {
                                repository.setRefreshInterval(key)
                                NewsNotificationScheduler.reschedule(context, repository)
                            }
                        },
                        role = Role.RadioButton
                    ),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    RadioButton(selected = (refreshInterval == key), onClick = null)
                    Text(text = label, modifier = Modifier.padding(start = 16.dp))
                }
            }
            Spacer(modifier = Modifier.height(24.dp))

            Text(stringResource(R.string.for_you_mode_title), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
            val focusOptions = listOf(
                Triple("focus", stringResource(R.string.focus_mode_focus), stringResource(R.string.focus_mode_focus_desc)),
                Triple("balanced", stringResource(R.string.focus_mode_balanced), stringResource(R.string.focus_mode_balanced_desc)),
                Triple("all", stringResource(R.string.focus_mode_all), stringResource(R.string.focus_mode_all_desc))
            )
            focusOptions.forEach { (key, label, desc) ->
                Row(
                    Modifier
                        .fillMaxWidth()
                        .selectable(
                            selected = (focusMode == key),
                            onClick = { scope.launch { repository.setFeedFocusMode(key) } },
                            role = Role.RadioButton
                        )
                        .padding(vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    RadioButton(selected = (focusMode == key), onClick = null)
                    Column(modifier = Modifier.padding(start = 16.dp)) {
                        Text(text = label, style = MaterialTheme.typography.bodyLarge)
                        Text(
                            text = desc,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
            Spacer(modifier = Modifier.height(24.dp))

            KeywordSection(stringResource(R.string.interests), whitelist, { scope.launch { repository.setKeywordWhitelist(whitelist + it) } }, { scope.launch { repository.setKeywordWhitelist(whitelist - it) } })
            Spacer(modifier = Modifier.height(24.dp))
            KeywordSection(stringResource(R.string.hidden_topics), blacklist, { scope.launch { repository.setKeywordBlacklist(blacklist + it) } }, { scope.launch { repository.setKeywordBlacklist(blacklist - it) } })
        }
    }
    
    if (showReorderDialog) {
        ReorderDialog(
            categories = availableCategories,
            hiddenCategories = hiddenCategories,
            onSave = { newOrder, newHidden ->
                scope.launch {
                    repository.setTabOrder(newOrder)
                    repository.setHiddenCategories(newHidden)
                }
                showReorderDialog = false
            },
            onDismiss = { showReorderDialog = false }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LanguageSettings(repository: SettingsRepository, onBack: () -> Unit) {
    val language by repository.language.collectAsState(initial = "en")
    val scope = rememberCoroutineScope()
    Scaffold(topBar = { TopAppBar(title = { Text(stringResource(R.string.language)) }, navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.Default.ArrowBack, "Back") } }) }) { padding ->
        Column(modifier = Modifier.padding(padding).padding(16.dp)) {
            val languageOptions = listOf("en" to "English", "es" to "Español")
            languageOptions.forEach { (key, label) ->
                Row(Modifier.fillMaxWidth().height(56.dp).selectable(selected = (language == key), onClick = { scope.launch { repository.setLanguage(key) } }, role = Role.RadioButton), verticalAlignment = Alignment.CenterVertically) {
                    RadioButton(selected = (language == key), onClick = null)
                    Text(text = label, modifier = Modifier.padding(start = 16.dp))
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ThemeSettings(repository: SettingsRepository, onBack: () -> Unit) {
    val theme by repository.theme.collectAsState(initial = "system")
    val scope = rememberCoroutineScope()
    Scaffold(topBar = { TopAppBar(title = { Text(stringResource(R.string.theme)) }, navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.Default.ArrowBack, "Back") } }) }) { padding ->
        Column(modifier = Modifier.padding(padding).padding(16.dp)) {
            val themeOptions = listOf("light" to stringResource(R.string.theme_light), "dark" to stringResource(R.string.theme_dark), "system" to stringResource(R.string.theme_system))
            themeOptions.forEach { (key, label) ->
                Row(Modifier.fillMaxWidth().height(56.dp).selectable(selected = (theme == key), onClick = { scope.launch { repository.setTheme(key) } }, role = Role.RadioButton), verticalAlignment = Alignment.CenterVertically) {
                    RadioButton(selected = (theme == key), onClick = null)
                    Text(text = label, modifier = Modifier.padding(start = 16.dp))
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BackupSettings(repository: SettingsRepository, newsRepository: NewsRepository, onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }
    val exportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        uri?.let {
            scope.launch {
                exportSettings(context, repository, newsRepository, it)
                    .onSuccess { snackbarHostState.showSnackbar("Export successful") }
                    .onFailure { err ->
                        snackbarHostState.showSnackbar("Export failed: ${err.localizedMessage ?: "Unknown error"}")
                    }
            }
        }
    }
    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        uri?.let {
            scope.launch {
                importSettings(context, repository, newsRepository, it)
                    .onSuccess { snackbarHostState.showSnackbar("Import successful") }
                    .onFailure { err ->
                        snackbarHostState.showSnackbar("Import failed: ${err.localizedMessage ?: "Unknown error"}")
                    }
            }
        }
    }
    val importOpmlLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let {
            scope.launch {
                try {
                    val content = context.contentResolver.openInputStream(it)?.bufferedReader()?.use { r ->
                        r.readText()
                    } ?: error("Unable to open file")
                    val count = newsRepository.importOpml(content)
                    snackbarHostState.showSnackbar(context.getString(R.string.opml_import_success, count))
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    snackbarHostState.showSnackbar(
                        context.getString(R.string.opml_error, e.localizedMessage ?: "Unknown error")
                    )
                }
            }
        }
    }
    val exportOpmlLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/x-opml")) { uri ->
        uri?.let {
            scope.launch {
                try {
                    val opml = newsRepository.exportOpml()
                    context.contentResolver.openOutputStream(it)?.use { out ->
                        out.write(opml.toByteArray())
                    } ?: error("Unable to open file")
                    snackbarHostState.showSnackbar(context.getString(R.string.opml_export_success))
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    snackbarHostState.showSnackbar(
                        context.getString(R.string.opml_error, e.localizedMessage ?: "Unknown error")
                    )
                }
            }
        }
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = { TopAppBar(title = { Text("Backup & Restore") }, navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.Default.ArrowBack, "Back") } }) }
    ) { padding ->
        Column(modifier = Modifier.padding(padding).padding(16.dp)) {
            Button(onClick = { exportLauncher.launch("news_settings_backup.json") }, modifier = Modifier.fillMaxWidth()) { Text("Export Settings & Feeds") }
            Spacer(modifier = Modifier.height(16.dp))
            OutlinedButton(onClick = { importLauncher.launch("application/json") }, modifier = Modifier.fillMaxWidth()) { Text("Import Settings & Feeds") }
            Spacer(modifier = Modifier.height(24.dp))
            Button(onClick = { exportOpmlLauncher.launch("strogoff_feeds.opml") }, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.export_opml))
            }
            Spacer(modifier = Modifier.height(16.dp))
            OutlinedButton(onClick = { importOpmlLauncher.launch(arrayOf("*/*")) }, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.import_opml))
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ApiKeysSettings(repository: SettingsRepository, newsRepository: NewsRepository, onBack: () -> Unit) {
    val feedspotToken by repository.feedspotToken.collectAsState(initial = "")
    var tokenInput by remember(feedspotToken) { mutableStateOf(feedspotToken) }
    val scope = rememberCoroutineScope()
    var isVerifying by remember { mutableStateOf(false) }
    val snackbarHostState = remember { SnackbarHostState() }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = { TopAppBar(title = { Text("API Keys") }, navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.Default.ArrowBack, "Back") } }) }
    ) { padding ->
        Column(modifier = Modifier.padding(padding).padding(16.dp)) {
            Text("Feedspot API Token", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
            Spacer(modifier = Modifier.height(8.dp))
            OutlinedTextField(
                value = tokenInput,
                onValueChange = { tokenInput = it },
                modifier = Modifier.fillMaxWidth(),
                label = { Text("Access Token") },
                placeholder = { Text("Enter Feedspot Access Token") },
                singleLine = true
            )
            Spacer(modifier = Modifier.height(8.dp))
            Button(
                onClick = { 
                    isVerifying = true
                    scope.launch { 
                        if (tokenInput.isNotBlank()) {
                            val testResults = newsRepository.searchFeedspot("test", tokenInput)
                            if (testResults.isNotEmpty()) {
                                snackbarHostState.showSnackbar("Token Validated Successfully!")
                                repository.setFeedspotToken(tokenInput) 
                            } else {
                                snackbarHostState.showSnackbar("Error: Invalid Token or Unable to reach Feedspot.")
                            }
                        } else {
                            repository.setFeedspotToken(tokenInput)
                            snackbarHostState.showSnackbar("Token Cleared")
                        }
                        isVerifying = false
                    } 
                },
                modifier = Modifier.align(Alignment.End),
                enabled = !isVerifying
            ) {
                if (isVerifying) {
                    CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                } else {
                    Text(stringResource(R.string.save))
                }
            }
            Spacer(modifier = Modifier.height(16.dp))
            Text("A token is required to search for new feeds through Feedspot's API.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

// Reused Components

@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
@Composable
fun KeywordSection(title: String, keywords: Set<String>, onAdd: (String) -> Unit, onRemove: (String) -> Unit) {
    var newKeyword by remember { mutableStateOf("") }
    Column {
        Text(title, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(value = newKeyword, onValueChange = { newKeyword = it }, label = { Text(stringResource(R.string.add_keyword)) }, modifier = Modifier.weight(1f), singleLine = true)
            IconButton(onClick = { if (newKeyword.isNotBlank()) { onAdd(newKeyword.trim()); newKeyword = "" } }) { Icon(Icons.Default.Add, "Add") }
        }
        FlowRow(modifier = Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            keywords.forEach { keyword ->
                InputChip(selected = false, onClick = {}, label = { Text(keyword) }, trailingIcon = { Icon(Icons.Default.Close, "Remove", Modifier.size(InputChipDefaults.IconSize).clickable { onRemove(keyword) }) })
            }
        }
    }
}

@Composable
fun ReorderDialog(
    categories: List<String>,
    hiddenCategories: Set<String>,
    onSave: (List<String>, Set<String>) -> Unit,
    onDismiss: () -> Unit
) {
    var list by remember(categories) { mutableStateOf(categories) }
    var hidden by remember(hiddenCategories) { mutableStateOf(hiddenCategories) }
    val pinned = setOf("Top Stories", "For You", "Saved")

    Dialog(onDismissRequest = onDismiss) {
        Card(modifier = Modifier.fillMaxWidth().height(480.dp)) {
            Column(modifier = Modifier.padding(16.dp)) {
                Text("Order & Visibility", style = MaterialTheme.typography.titleLarge)
                Spacer(modifier = Modifier.height(8.dp))
                LazyColumn(modifier = Modifier.weight(1f)) {
                    itemsIndexed(list, key = { _, it -> it }) { index, item ->
                        val isHidden = hidden.any { it.equals(item, ignoreCase = true) }
                        val canHide = item !in pinned
                        ReorderableItem(
                            item = item,
                            index = index,
                            isHidden = isHidden,
                            canHide = canHide,
                            onToggleHidden = {
                                hidden = if (isHidden) {
                                    hidden.filterNot { it.equals(item, ignoreCase = true) }.toSet()
                                } else {
                                    hidden + item
                                }
                            },
                            onMoveUp = {
                                if (index > 0) {
                                    val m = list.toMutableList()
                                    val t = m[index - 1]
                                    m[index - 1] = m[index]
                                    m[index] = t
                                    list = m
                                }
                            },
                            onMoveDown = {
                                if (index < list.size - 1) {
                                    val m = list.toMutableList()
                                    val t = m[index + 1]
                                    m[index + 1] = m[index]
                                    m[index] = t
                                    list = m
                                }
                            }
                        )
                    }
                }
                Row(horizontalArrangement = Arrangement.End, modifier = Modifier.fillMaxWidth()) {
                    TextButton(onClick = onDismiss) { Text("Cancel") }
                    Button(onClick = { onSave(list, hidden) }) { Text("Save") }
                }
            }
        }
    }
}

@Composable
fun ReorderableItem(
    item: String,
    @Suppress("UNUSED_PARAMETER") index: Int,
    isHidden: Boolean,
    canHide: Boolean,
    onToggleHidden: () -> Unit,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit
) {
    var dragging by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(if (dragging) 1.02f else 1f)
    Card(modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp).graphicsLayer { scaleX = scale; scaleY = scale }) {
        val thresholdPx = with(LocalDensity.current) { 36.dp.toPx() }
        var accumulated by remember { mutableStateOf(0f) }
        var pendingMove by remember { mutableStateOf(0) }
        Row(
            modifier = Modifier
                .padding(horizontal = 12.dp, vertical = 8.dp)
                .pointerInput(Unit) {
                    detectDragGesturesAfterLongPress(
                        onDragStart = { dragging = true },
                        onDragEnd = {
                            dragging = false
                            when (pendingMove) {
                                -1 -> onMoveUp()
                                1 -> onMoveDown()
                            }
                            pendingMove = 0
                            accumulated = 0f
                        },
                        onDragCancel = {
                            dragging = false
                            pendingMove = 0
                            accumulated = 0f
                        }
                    ) { change, dragAmount ->
                        accumulated += dragAmount.y
                        if (accumulated < -thresholdPx) {
                            pendingMove = -1
                            accumulated = 0f
                        } else if (accumulated > thresholdPx) {
                            pendingMove = 1
                            accumulated = 0f
                        }
                        change.consume()
                    }
                },
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(Icons.Default.DragHandle, null)
            Spacer(modifier = Modifier.width(12.dp))
            Text(
                item,
                modifier = Modifier.weight(1f),
                color = if (isHidden) MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f)
                else MaterialTheme.colorScheme.onSurface
            )
            if (canHide) {
                IconButton(onClick = onToggleHidden) {
                    Icon(
                        if (isHidden) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                        contentDescription = if (isHidden) "Show category" else "Hide category",
                        tint = if (isHidden) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.primary
                    )
                }
            }
            IconButton(onClick = onMoveUp) { Icon(Icons.Default.KeyboardArrowUp, "Up") }
            IconButton(onClick = onMoveDown) { Icon(Icons.Default.KeyboardArrowDown, "Down") }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AboutSettings(onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val pkgInfo = remember(context) {
        try {
            context.packageManager.getPackageInfo(context.packageName, 0)
        } catch (_: Exception) {
            null
        }
    }
    val versionName = pkgInfo?.versionName ?: "Unknown"
    val installedDateText = remember(pkgInfo) {
        val ts = pkgInfo?.lastUpdateTime ?: 0L
        if (ts > 0L) {
            java.text.SimpleDateFormat("d MMM yyyy", java.util.Locale.getDefault())
                .format(java.util.Date(ts))
        } else {
            ""
        }
    }
    val appIconBitmap = remember(context) {
        try {
            val drawable = context.packageManager.getApplicationIcon(context.packageName)
            val w = drawable.intrinsicWidth.coerceAtLeast(128)
            val h = drawable.intrinsicHeight.coerceAtLeast(128)
            val bmp = android.graphics.Bitmap.createBitmap(w, h, android.graphics.Bitmap.Config.ARGB_8888)
            val canvas = android.graphics.Canvas(bmp)
            drawable.setBounds(0, 0, canvas.width, canvas.height)
            drawable.draw(canvas)
            bmp.asImageBitmap()
        } catch (_: Exception) {
            null
        }
    }

    var checking by remember { mutableStateOf(false) }
    var latestRelease by remember { mutableStateOf<AppReleaseInfo?>(null) }
    var updateStatus by remember { mutableStateOf<String?>(null) }
    var downloadProgress by remember { mutableStateOf<Float?>(null) }

    LaunchedEffect(Unit) {
        checking = true
        val res = AppUpdater.checkLatestRelease()
        checking = false
        res.onSuccess { info ->
            latestRelease = info
            if (!info.isNewerThan(versionName)) {
                updateStatus = "Ya tienes la versión más reciente ($versionName)."
            }
        }.onFailure { err ->
            updateStatus = "No se pudo consultar el repo: ${err.message}"
        }
    }

    val hasUpdate = latestRelease?.isNewerThan(versionName) == true

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("About") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.Default.ArrowBack, "Back")
                    }
                }
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp)
                .fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // App icon header
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                if (appIconBitmap != null) {
                    androidx.compose.foundation.Image(
                        bitmap = appIconBitmap,
                        contentDescription = "Strogoff icon",
                        modifier = Modifier
                            .size(80.dp)
                            .clip(androidx.compose.foundation.shape.RoundedCornerShape(18.dp))
                    )
                } else {
                    Icon(
                        Icons.Default.Article,
                        contentDescription = null,
                        modifier = Modifier.size(64.dp),
                        tint = MaterialTheme.colorScheme.primary
                    )
                }
                Spacer(modifier = Modifier.height(12.dp))
                Text(
                    text = "Strogoff",
                    style = MaterialTheme.typography.headlineMedium,
                    fontWeight = androidx.compose.ui.text.font.FontWeight.Bold
                )
                Text(
                    text = if (installedDateText.isNotBlank()) {
                        "Versión $versionName · $installedDateText"
                    } else {
                        "Versión $versionName"
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            // Updates card
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(text = "Actualizaciones", style = MaterialTheme.typography.titleMedium)
                    val rel = latestRelease
                    if (hasUpdate && rel != null) {
                        Text(
                            text = "Nueva versión disponible: ${rel.version}",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.primary
                        )
                        val progress = downloadProgress
                        if (progress != null) {
                            LinearProgressIndicator(
                                progress = progress,
                                modifier = Modifier.fillMaxWidth()
                            )
                        } else {
                            Button(
                                onClick = {
                                    val asset = rel.pickApk(preferArm64 = AppUpdater.prefersArm64())
                                    if (asset == null) {
                                        updateStatus = "El release no contiene un archivo APK."
                                        return@Button
                                    }
                                    scope.launch {
                                        downloadProgress = 0f
                                        updateStatus = null
                                        val res = AppUpdater.downloadAndVerifyApk(context, asset) { p ->
                                            downloadProgress = p
                                        }
                                        downloadProgress = null
                                        res.onSuccess { file ->
                                            AppUpdater.installApk(context, file)
                                        }.onFailure { err ->
                                            updateStatus = "Error al descargar: ${err.message}"
                                        }
                                    }
                                },
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text("Descargar e instalar")
                            }
                        }
                    } else {
                        Button(
                            enabled = !checking,
                            onClick = {
                                checking = true
                                updateStatus = null
                                scope.launch {
                                    val res = AppUpdater.checkLatestRelease()
                                    checking = false
                                    res.onSuccess { info ->
                                        latestRelease = info
                                        if (!info.isNewerThan(versionName)) {
                                            updateStatus = "Ya tienes la versión más reciente ($versionName)."
                                        }
                                    }.onFailure { err ->
                                        updateStatus = "No se pudo comprobar: ${err.message}"
                                    }
                                }
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            if (checking) {
                                CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                                Spacer(modifier = Modifier.width(8.dp))
                            }
                            Text("Buscar actualizaciones")
                        }
                    }
                    if (!updateStatus.isNullOrBlank()) {
                        Text(
                            text = updateStatus!!,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            // Latest changelog from repo
            val notes = latestRelease?.notes?.takeIf { it.isNotBlank() }
            if (notes != null) {
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            text = "Último changelog (${latestRelease!!.version})",
                            style = MaterialTheme.typography.titleMedium
                        )
                        Text(
                            text = notes.take(900),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            // Developer credits card
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable {
                        val intent = android.content.Intent(
                            android.content.Intent.ACTION_VIEW,
                            Uri.parse("https://github.com/MiguelDLM/strogoff")
                        )
                        context.startActivity(intent)
                    }
            ) {
                ListItem(
                    leadingContent = {
                        Icon(
                            Icons.Default.Code,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary
                        )
                    },
                    headlineContent = { Text("Desarrollado por MiguelDLM") },
                    supportingContent = { Text("github.com/MiguelDLM/strogoff") },
                    trailingContent = {
                        Icon(
                            Icons.Default.OpenInNew,
                            contentDescription = "Open GitHub",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                )
            }
        }
    }
}

suspend fun exportSettings(context: Context, repository: SettingsRepository, newsRepository: NewsRepository, uri: Uri): Result<Unit> {
    return try {
        val json = JSONObject()
        json.put("theme", repository.theme.first())
        json.put("language", repository.language.first())
        json.put("refreshInterval", repository.refreshInterval.first())
        json.put("whitelist", JSONArray(repository.keywordWhitelist.first()))
        json.put("blacklist", JSONArray(repository.keywordBlacklist.first()))
        json.put("tabOrder", JSONArray(repository.tabOrder.first()))
        json.put("feedspotToken", repository.feedspotToken.first())
        json.put("textSize", repository.textSize.first().toDouble())
        json.put("feedFocusMode", repository.feedFocusMode.first())
        json.put("readerFont", repository.readerFont.first())
        json.put("unreadOnly", repository.unreadOnly.first())
        json.put("adBlockEnabledLists", JSONArray(repository.adBlockEnabledLists.first()))
        json.put("adBlockCustomLists", JSONArray(repository.adBlockCustomLists.first()))
        
        val feedsArray = JSONArray()
        newsRepository.allFeeds.first().forEach { feed ->
            val f = JSONObject()
            f.put("url", feed.url)
            f.put("title", feed.title)
            val catsArr = JSONArray()
            feed.categories.forEach { catsArr.put(it) }
            f.put("categories", catsArr)
            f.put("country", feed.country)
            feedsArray.put(f)
        }
        json.put("subscriptions", feedsArray)
        
        context.contentResolver.openOutputStream(uri)?.use {
            it.write(json.toString(4).toByteArray())
        } ?: error("Unable to open output stream")
        Result.success(Unit)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        e.printStackTrace()
        Result.failure(e)
    }
}

suspend fun importSettings(context: Context, repository: SettingsRepository, newsRepository: NewsRepository, uri: Uri): Result<Unit> {
    return try {
        val content = context.contentResolver.openInputStream(uri)?.use { stream ->
            BufferedReader(InputStreamReader(stream)).use { it.readText() }
        } ?: error("Unable to open input stream")
        val json = JSONObject(content)
        if (json.has("theme")) repository.setTheme(json.getString("theme"))
        if (json.has("language")) repository.setLanguage(json.getString("language"))
        if (json.has("refreshInterval")) repository.setRefreshInterval(json.getString("refreshInterval"))
        if (json.has("whitelist")) { val arr = json.getJSONArray("whitelist"); val set = mutableSetOf<String>(); for(i in 0 until arr.length()) set.add(arr.getString(i)); repository.setKeywordWhitelist(set) }
        if (json.has("blacklist")) { val arr = json.getJSONArray("blacklist"); val set = mutableSetOf<String>(); for(i in 0 until arr.length()) set.add(arr.getString(i)); repository.setKeywordBlacklist(set) }
        if (json.has("tabOrder")) { val arr = json.getJSONArray("tabOrder"); val list = mutableListOf<String>(); for(i in 0 until arr.length()) list.add(arr.getString(i)); repository.setTabOrder(list) }
        if (json.has("feedspotToken")) repository.setFeedspotToken(json.getString("feedspotToken"))
        if (json.has("textSize")) repository.setTextSize(json.getDouble("textSize").toFloat())
        if (json.has("feedFocusMode")) repository.setFeedFocusMode(json.getString("feedFocusMode"))
        if (json.has("readerFont")) repository.setReaderFont(json.getString("readerFont"))
        if (json.has("unreadOnly")) repository.setUnreadOnly(json.getBoolean("unreadOnly"))
        if (json.has("adBlockEnabledLists")) {
            val arr = json.getJSONArray("adBlockEnabledLists")
            val set = mutableSetOf<String>()
            for (i in 0 until arr.length()) set.add(arr.getString(i))
            repository.setAdBlockEnabledLists(set)
        }
        if (json.has("adBlockCustomLists")) {
            val arr = json.getJSONArray("adBlockCustomLists")
            val set = mutableSetOf<String>()
            for (i in 0 until arr.length()) set.add(arr.getString(i))
            repository.setAdBlockCustomLists(set)
        }
        if (json.has("adBlockEnabledLists") || json.has("adBlockCustomLists")) {
            AdBlocker.reload(repository.adBlockEnabledLists.first(), repository.adBlockCustomLists.first())
        }
        
        if (json.has("subscriptions")) {
            val arr = json.getJSONArray("subscriptions")
            for(i in 0 until arr.length()) {
                val f = arr.getJSONObject(i)
                val cats = mutableListOf<String>()
                if (f.has("categories")) {
                    val catArr = f.getJSONArray("categories")
                    for(j in 0 until catArr.length()) {
                        cats.add(catArr.getString(j))
                    }
                }
                newsRepository.insertFeedDirect(
                    url = f.getString("url"),
                    title = f.getString("title"),
                    categories = cats,
                    country = f.optString("country", "Global")
                )
            }
            if (arr.length() > 0) {
                newsRepository.syncFeeds()
            }
        }
        Result.success(Unit)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        e.printStackTrace()
        Result.failure(e)
    }
}
