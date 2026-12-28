package com.museovirtualnacional.strogoff.ui.screens

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.museovirtualnacional.strogoff.R
import com.museovirtualnacional.strogoff.data.repository.GreasyForkScriptSummary
import com.museovirtualnacional.strogoff.data.repository.ScriptRepository
import com.museovirtualnacional.strogoff.data.repository.StoreScriptItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ScriptManagerScreen(
    scriptRepository: ScriptRepository,
    initialDomain: String? = null,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val scripts by scriptRepository.allScripts.collectAsState(initial = emptyList())
    var showAddDialog by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    var selectedTab by remember { mutableIntStateOf(if (initialDomain.isNullOrBlank()) 1 else 0) }
    var newDomain by remember { mutableStateOf(initialDomain ?: "") }
    var newCode by remember { mutableStateOf("") }
    var foundScripts by remember { mutableStateOf<List<GreasyForkScriptSummary>>(emptyList()) }
    var storeScripts by remember { mutableStateOf<List<StoreScriptItem>>(emptyList()) }
    var storeLoading by remember { mutableStateOf(false) }
    var installingId by remember { mutableStateOf<String?>(null) }

    fun loadStore() {
        storeLoading = true
        scope.launch {
            val loaded = withContext(Dispatchers.IO) {
                scriptRepository.fetchScriptStore(context)
            }
            storeScripts = loaded
            storeLoading = false
        }
    }

    LaunchedEffect(Unit) {
        loadStore()
    }

    LaunchedEffect(initialDomain) {
        if (!initialDomain.isNullOrBlank()) {
            val results = withContext(Dispatchers.IO) {
                scriptRepository.searchGreasyForkForDomain(initialDomain.trim())
            }
            foundScripts = results
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(if (!initialDomain.isNullOrBlank()) "Scripts for $initialDomain" else "Script Manager") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.Default.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    if (selectedTab == 1) {
                        IconButton(onClick = { if (!storeLoading) loadStore() }) {
                            Icon(Icons.Default.Refresh, contentDescription = "Refresh store")
                        }
                    }
                }
            )
        },
        floatingActionButton = {
            if (selectedTab == 0) {
                FloatingActionButton(onClick = {
                    newDomain = initialDomain ?: ""
                    newCode = ""
                    showAddDialog = true
                }) {
                    Icon(Icons.Default.Add, contentDescription = "Add Script")
                }
            }
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .padding(padding)
                .fillMaxSize()
        ) {
            TabRow(selectedTabIndex = selectedTab) {
                Tab(
                    selected = selectedTab == 0,
                    onClick = { selectedTab = 0 },
                    text = { Text(stringResource(R.string.script_tab_installed)) }
                )
                Tab(
                    selected = selectedTab == 1,
                    onClick = { selectedTab = 1 },
                    text = { Text(stringResource(R.string.script_tab_store)) }
                )
            }

            if (selectedTab == 0) {
                LazyColumn(modifier = Modifier.weight(1f)) {
                    if (foundScripts.isNotEmpty()) {
                        item {
                            Text(
                                "GreasyFork Results",
                                style = MaterialTheme.typography.titleMedium,
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
                            )
                        }
                        items(foundScripts) { fs ->
                            ListItem(
                                headlineContent = { Text(fs.name) },
                                supportingContent = {
                                    Column {
                                        Text("v${fs.version} • ${fs.authors} • ${fs.updatedAt}", style = MaterialTheme.typography.labelSmall)
                                        Spacer(Modifier.height(4.dp))
                                        Text(fs.description, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                    }
                                },
                                trailingContent = {
                                    var isLoading by remember { mutableStateOf(false) }
                                    var isInstalled by remember { mutableStateOf(false) }

                                    if (isLoading) {
                                        CircularProgressIndicator(modifier = Modifier.size(24.dp))
                                    } else if (isInstalled) {
                                        Icon(Icons.Default.Check, contentDescription = "Installed", tint = MaterialTheme.colorScheme.primary)
                                    } else {
                                        IconButton(onClick = {
                                            isLoading = true
                                            scope.launch {
                                                val code = withContext(Dispatchers.IO) { scriptRepository.fetchGreasyForkScriptCode(fs) }
                                                if (!code.isNullOrBlank()) {
                                                    withContext(Dispatchers.IO) { scriptRepository.addOrUpdateScript(initialDomain ?: newDomain.trim(), code) }
                                                    isInstalled = true
                                                }
                                                isLoading = false
                                            }
                                        }) { Icon(Icons.Default.Add, contentDescription = "Add") }
                                    }
                                }
                            )
                            Divider()
                        }
                        item { Spacer(modifier = Modifier.height(16.dp)) }
                    }

                    item {
                        Text(
                            stringResource(R.string.script_tab_installed),
                            style = MaterialTheme.typography.titleMedium,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
                        )
                    }

                    if (scripts.isEmpty()) {
                        item {
                            Text("No scripts installed", modifier = Modifier.padding(16.dp))
                        }
                    } else {
                        items(scripts) { script ->
                            ListItem(
                                headlineContent = { Text(script.domainMatch) },
                                supportingContent = { Text(script.jsCode.take(60).replace("\n", " ") + "...") },
                                trailingContent = {
                                    IconButton(onClick = {
                                        scope.launch { scriptRepository.deleteScript(script) }
                                    }) {
                                        Icon(Icons.Default.Delete, contentDescription = "Delete")
                                    }
                                }
                            )
                            Divider()
                        }
                    }
                }
            } else {
                if (storeLoading && storeScripts.isEmpty()) {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator()
                    }
                } else if (storeScripts.isEmpty()) {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text(stringResource(R.string.script_store_empty))
                    }
                } else {
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(storeScripts, key = { it.id }) { item ->
                            val existing = scripts.firstOrNull {
                                it.domainMatch.equals(item.domain, ignoreCase = true)
                            }
                            val isSameCode = existing != null && (
                                item.code.isBlank() ||
                                    existing.jsCode.trim() == item.code.trim()
                                )
                            val isInstalling = installingId == item.id

                            Card(modifier = Modifier.fillMaxWidth()) {
                                ListItem(
                                    headlineContent = { Text(item.name) },
                                    supportingContent = {
                                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                            Text(
                                                "${item.domain} • v${item.version}",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.primary
                                            )
                                            if (item.description.isNotBlank()) {
                                                Text(item.description, style = MaterialTheme.typography.bodySmall)
                                            }
                                        }
                                    },
                                    trailingContent = {
                                        if (isInstalling) {
                                            CircularProgressIndicator(modifier = Modifier.size(24.dp))
                                        } else if (isSameCode) {
                                            Icon(
                                                Icons.Default.Check,
                                                contentDescription = "Installed",
                                                tint = MaterialTheme.colorScheme.primary
                                            )
                                        } else {
                                            Button(onClick = {
                                                installingId = item.id
                                                scope.launch {
                                                    withContext(Dispatchers.IO) {
                                                        scriptRepository.installStoreScript(item)
                                                    }
                                                    installingId = null
                                                }
                                            }) {
                                                Text(
                                                    if (existing != null) stringResource(R.string.script_update)
                                                    else stringResource(R.string.script_install)
                                                )
                                            }
                                        }
                                    }
                                )
                            }
                        }
                    }
                }
            }
        }

        if (showAddDialog) {
            AlertDialog(
                onDismissRequest = { showAddDialog = false },
                title = { Text("Add JS Script") },
                text = {
                    Column {
                        TextField(
                            value = newDomain,
                            onValueChange = { newDomain = it },
                            label = { Text("Domain (e.g., google.com)") },
                            modifier = Modifier.fillMaxWidth()
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        TextField(
                            value = newCode,
                            onValueChange = { newCode = it },
                            label = { Text("JavaScript Code") },
                            modifier = Modifier.fillMaxWidth(),
                            minLines = 3,
                            maxLines = 5
                        )
                        Text("Example: document.body.style.background = 'black';", style = MaterialTheme.typography.bodySmall)
                    }
                },
                confirmButton = {
                    Button(onClick = {
                        if (newDomain.isNotBlank() && newCode.isNotBlank()) {
                            scope.launch {
                                scriptRepository.addScript(newDomain, newCode)
                                showAddDialog = false
                            }
                        }
                    }) {
                        Text("Save")
                    }
                },
                dismissButton = {
                    TextButton(onClick = { showAddDialog = false }) {
                        Text("Cancel")
                    }
                }
            )
        }
    }
}
