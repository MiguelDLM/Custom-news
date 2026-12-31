package com.museovirtualnacional.strogoff.ui.screens

import android.content.Context
import android.content.Intent
import android.webkit.WebView
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.BookmarkBorder
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.TextFields
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import com.museovirtualnacional.strogoff.NewsApplication
import com.museovirtualnacional.strogoff.R
import com.museovirtualnacional.strogoff.data.repository.NewsRepository
import com.museovirtualnacional.strogoff.data.repository.ScriptRepository
import com.museovirtualnacional.strogoff.ui.components.ScriptableWebView
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.net.URI

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReaderScreen(
    url: String,
    scriptRepository: ScriptRepository,
    newsRepository: NewsRepository,
    onBack: () -> Unit,
    onManageScripts: (String) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val domain = try { URI(url).host ?: "" } catch (_: Exception) { "" }

    // Reader Mode State
    var isReaderMode by remember { mutableStateOf(true) }
    var readabilityScript by remember { mutableStateOf("") }
    var cachedHtml by remember(url) { mutableStateOf<String?>(null) }

    // Typography State
    val prefs = remember { context.getSharedPreferences("reader_prefs", Context.MODE_PRIVATE) }
    var readerFont by remember {
        mutableStateOf(prefs.getString("reader_font", "serif") ?: "serif")
    }
    var showFontMenu by remember { mutableStateOf(false) }

    // WebView navigation state
    var webViewRef by remember { mutableStateOf<WebView?>(null) }
    var canGoBack by remember { mutableStateOf(false) }

    BackHandler(enabled = canGoBack) {
        webViewRef?.goBack()
    }

    // Reading session & bookmark state
    val enterTimeMillis = remember(url) { System.currentTimeMillis() }
    var isSaved by remember(url) { mutableStateOf(false) }

    LaunchedEffect(url) {
        newsRepository.recordArticleOpen(url)
        val article = newsRepository.getArticleByLink(url)
        isSaved = article?.isSaved ?: false
        cachedHtml = article?.cachedHtml
    }

    DisposableEffect(url) {
        onDispose {
            val dwellMs = System.currentTimeMillis() - enterTimeMillis
            CoroutineScope(Dispatchers.IO).launch {
                newsRepository.recordArticleReadSession(url, dwellMs)
            }
        }
    }

    LaunchedEffect(Unit) {
        withContext(Dispatchers.IO) {
            try {
                readabilityScript =
                    context.assets.open("readability.js").bufferedReader().use { it.readText() }
            } catch (e: Exception) {
                e.printStackTrace()
            }
        }
    }

    val isDarkTheme = MaterialTheme.colorScheme.background.luminance() < 0.5f

    Scaffold(
        topBar = {
            TopAppBar(
                title = {},
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.Default.ArrowBack, "Back") }
                },
                actions = {
                    if (isReaderMode) {
                        Box {
                            IconButton(onClick = { showFontMenu = true }) {
                                Icon(Icons.Default.TextFields, contentDescription = "Typography")
                            }
                            DropdownMenu(
                                expanded = showFontMenu,
                                onDismissRequest = { showFontMenu = false }
                            ) {
                                listOf(
                                    "serif" to R.string.font_serif,
                                    "sans-serif" to R.string.font_sans,
                                    "monospace" to R.string.font_mono
                                ).forEach { (fontKey, labelRes) ->
                                    DropdownMenuItem(
                                        text = { Text(stringResource(labelRes)) },
                                        onClick = {
                                            readerFont = fontKey
                                            prefs.edit().putString("reader_font", fontKey).apply()
                                            showFontMenu = false
                                        },
                                        trailingIcon = if (readerFont == fontKey) {
                                            { Icon(Icons.Default.Check, contentDescription = null) }
                                        } else null
                                    )
                                }
                            }
                        }
                    }

                    IconButton(onClick = { isReaderMode = !isReaderMode }) {
                        Icon(
                            if (isReaderMode) Icons.Default.Public else Icons.Default.Description,
                            contentDescription = if (isReaderMode) "View Original" else "Reader Mode"
                        )
                    }

                    IconButton(onClick = {
                        scope.launch {
                            isSaved = newsRepository.toggleSaveArticleByLink(url)
                        }
                    }) {
                        Icon(
                            imageVector = if (isSaved) Icons.Default.Bookmark else Icons.Default.BookmarkBorder,
                            contentDescription = stringResource(
                                if (isSaved) R.string.unsave_article else R.string.save_article
                            ),
                            tint = if (isSaved) MaterialTheme.colorScheme.primary else LocalContentColor.current
                        )
                    }

                    IconButton(onClick = {
                        scope.launch {
                            newsRepository.recordShareArticle(url)
                        }
                        val sendIntent = Intent().apply {
                            action = Intent.ACTION_SEND
                            putExtra(Intent.EXTRA_TEXT, url)
                            type = "text/plain"
                        }
                        context.startActivity(Intent.createChooser(sendIntent, null))
                    }) { Icon(Icons.Default.Share, "Share") }

                    IconButton(onClick = { onManageScripts(domain) }) {
                        Icon(Icons.Default.Code, "Scripts")
                    }
                }
            )
        }
    ) { padding ->
        Box(modifier = Modifier.padding(padding).fillMaxSize()) {
            ScriptableWebView(
                url = url,
                scriptRepository = scriptRepository,
                isReaderMode = isReaderMode,
                readabilityScript = readabilityScript,
                isDarkTheme = isDarkTheme,
                readerFont = readerFont,
                cachedHtml = cachedHtml,
                onCanGoBackChanged = { canGoBack = it },
                onWebViewCreated = { webViewRef = it },
                onContentExtracted = { html ->
                    cachedHtml = html
                    scope.launch(Dispatchers.IO) {
                        try {
                            (context.applicationContext as? NewsApplication)
                                ?.database
                                ?.articleDao()
                                ?.updateCachedHtml(url, html)
                        } catch (_: Exception) {}
                    }
                }
            )
        }
    }
}
