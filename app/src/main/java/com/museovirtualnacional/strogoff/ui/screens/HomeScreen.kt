package com.museovirtualnacional.strogoff.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.ExperimentalMaterialApi
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.BookmarkBorder
import androidx.compose.material.icons.filled.ThumbDown
import androidx.compose.material.icons.filled.ThumbUp
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DynamicFeed
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Sort
import androidx.compose.material.pullrefresh.PullRefreshIndicator
import androidx.compose.material.pullrefresh.pullRefresh
import androidx.compose.material.pullrefresh.rememberPullRefreshState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import coil.request.CachePolicy
import coil.request.ImageRequest
import com.museovirtualnacional.strogoff.R
import com.museovirtualnacional.strogoff.data.local.entity.ArticleEntity
import com.museovirtualnacional.strogoff.data.local.entity.FeedEntity
import com.museovirtualnacional.strogoff.data.repository.NewsRepository
import com.museovirtualnacional.strogoff.domain.recommendation.StoryCluster
import com.museovirtualnacional.strogoff.domain.recommendation.TextTokenizer
import com.museovirtualnacional.strogoff.util.DateUtils
import com.museovirtualnacional.strogoff.util.NetworkUtils
import kotlinx.coroutines.launch
import java.net.URI
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterialApi::class)
@Composable
fun HomeScreen(
    newsRepository: NewsRepository,
    onArticleClick: (String) -> Unit,
    onSettingsClick: () -> Unit
) {
    val context = LocalContext.current
    val isMetered by remember(context) { NetworkUtils.observeIsMetered(context) }
        .collectAsState(initial = NetworkUtils.isMeteredConnection(context))
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }
    val feedbackAppliedText = stringResource(R.string.feedback_applied)
    val allMarkedReadText = stringResource(R.string.all_marked_read)

    fun showFeedbackSnackbar() {
        scope.launch {
            snackbarHostState.currentSnackbarData?.dismiss()
            snackbarHostState.showSnackbar(feedbackAppliedText)
        }
    }

    // Data states
    val feeds by newsRepository.allFeeds.collectAsState(initial = emptyList())
    val feedsById = remember(feeds) { feeds.associateBy { it.id } }
    val searchHistory by newsRepository.searchHistory.collectAsState(initial = emptyList())
    val tabOrder by newsRepository.tabOrder.collectAsState(initial = emptyList())
    val hiddenCategories by newsRepository.hiddenCategories.collectAsState(initial = emptySet())

    // Define all possible categories (as strings for display/tabs)
    val visibleCategories: List<String> = remember(feeds, tabOrder, hiddenCategories) {
        val rawCategories = listOf("Top Stories", "For You", "Saved") +
            feeds.flatMap { it.categories }.distinct().sorted()
        val hiddenLower = hiddenCategories.map { it.trim().lowercase() }.toSet()

        // Apply custom order if exists
        val ordered = if (tabOrder.isNotEmpty()) {
            val existing = tabOrder.filter { rawCategories.contains(it) }
            val remaining = rawCategories.filter { !existing.contains(it) }
            existing + remaining
        } else {
            rawCategories
        }

        ordered.filter { cat ->
            cat == "Top Stories" || cat == "For You" || cat == "Saved" ||
                cat.trim().lowercase() !in hiddenLower
        }
    }

    var selectedCategoryIndex by rememberSaveable { mutableIntStateOf(0) }

    // Ensure index is valid if list shrinks
    if (selectedCategoryIndex >= visibleCategories.size && visibleCategories.isNotEmpty()) {
        selectedCategoryIndex = 0
    }

    val currentCategoryKey = visibleCategories.getOrElse(selectedCategoryIndex) { "Top Stories" }

    // Search state
    var isSearchActive by rememberSaveable { mutableStateOf(false) }
    var searchQuery by rememberSaveable { mutableStateOf("") }

    // Sorting & Filter State
    var sortByDate by rememberSaveable { mutableStateOf(true) } // true = Date/Ranked, false = Source
    var showSortMenu by remember { mutableStateOf(false) }
    val unreadOnly by newsRepository.unreadOnly.collectAsState(initial = false)

    // Hot cached StateFlows from NewsRepository (instant 0ms return from ReaderScreen!)
    val topStoriesRaw by newsRepository.topStoriesClusters.collectAsState()
    val forYouRaw by newsRepository.forYouClusters.collectAsState()
    val savedRaw by newsRepository.savedArticles.collectAsState()

    // Dynamic state only for category tabs and search
    var categoryOrSearchArticles by remember { mutableStateOf<List<ArticleEntity>>(emptyList()) }
    var isCategoryLoading by remember { mutableStateOf(false) }

    // Pull-to-refresh state
    var isRefreshing by remember { mutableStateOf(false) }

    val isClusterTab = searchQuery.isEmpty() &&
        (currentCategoryKey == "Top Stories" || currentCategoryKey == "For You")

    val clusters = remember(currentCategoryKey, topStoriesRaw, forYouRaw, sortByDate, unreadOnly, feedsById) {
        val raw = when (currentCategoryKey) {
            "Top Stories" -> topStoriesRaw
            "For You" -> forYouRaw
            else -> emptyList()
        }
        val filtered = if (unreadOnly) raw.filter { !it.primaryArticle.isRead } else raw
        if (sortByDate) filtered else filtered.sortedBy { resolveSourceName(it.primaryArticle, feedsById).lowercase() }
    }

    val articles = remember(currentCategoryKey, searchQuery, savedRaw, categoryOrSearchArticles, sortByDate, unreadOnly) {
        val base = if (searchQuery.isNotEmpty()) {
            categoryOrSearchArticles
        } else if (currentCategoryKey == "Saved") {
            sortArticles(savedRaw, sortByDate)
        } else {
            categoryOrSearchArticles
        }
        if (unreadOnly && currentCategoryKey != "Saved") base.filter { !it.isRead } else base
    }

    val isLoading = when {
        searchQuery.isNotEmpty() -> isCategoryLoading
        currentCategoryKey == "Top Stories" || currentCategoryKey == "For You" ->
            clusters.isEmpty() && feeds.isNotEmpty() && isRefreshing
        currentCategoryKey == "Saved" -> false
        else -> isCategoryLoading && categoryOrSearchArticles.isEmpty()
    }

    // Collect only for category tabs or search
    LaunchedEffect(currentCategoryKey, searchQuery, sortByDate) {
        if (searchQuery.isNotEmpty()) {
            isCategoryLoading = true
            val results = newsRepository.search(searchQuery)
            categoryOrSearchArticles = sortArticles(results, sortByDate)
            isCategoryLoading = false
        } else if (currentCategoryKey != "Top Stories" && currentCategoryKey != "For You" && currentCategoryKey != "Saved") {
            isCategoryLoading = true
            newsRepository.getArticlesByCategory(currentCategoryKey).collect { list ->
                categoryOrSearchArticles = sortArticles(list, sortByDate)
                isCategoryLoading = false
            }
        }
    }

    val listState = rememberSaveable(
        currentCategoryKey,
        saver = androidx.compose.foundation.lazy.LazyListState.Saver
    ) {
        androidx.compose.foundation.lazy.LazyListState()
    }
    var visibleLimit by rememberSaveable(currentCategoryKey) { mutableIntStateOf(15) }

    val displayedClusters = remember(clusters, isMetered, visibleLimit) {
        if (isMetered) clusters.take(visibleLimit) else clusters
    }
    val displayedArticles = remember(articles, isMetered, visibleLimit) {
        if (isMetered) articles.take(visibleLimit) else articles
    }

    val isNearBottom by remember {
        derivedStateOf {
            val layoutInfo = listState.layoutInfo
            val totalItemsCount = layoutInfo.totalItemsCount
            val lastVisibleIndex = layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
            totalItemsCount > 0 && lastVisibleIndex >= totalItemsCount - 4
        }
    }

    LaunchedEffect(isNearBottom, isMetered, clusters.size, articles.size) {
        if (isMetered && isNearBottom) {
            val maxItems = if (isClusterTab) clusters.size else articles.size
            if (visibleLimit < maxItems) {
                visibleLimit += 15
            }
        }
    }

    val showScrollToTop by remember {
        derivedStateOf { listState.firstVisibleItemIndex >= 2 }
    }

    val briefingDateText = remember {
        SimpleDateFormat("EEEE, d MMM", Locale.getDefault())
            .format(Date())
            .replaceFirstChar { if (it.isLowerCase()) it.titlecase(Locale.getDefault()) else it.toString() }
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        floatingActionButton = {
            AnimatedVisibility(
                visible = showScrollToTop && !isSearchActive,
                enter = fadeIn() + scaleIn(),
                exit = fadeOut() + scaleOut()
            ) {
                SmallFloatingActionButton(
                    onClick = {
                        scope.launch { listState.animateScrollToItem(0) }
                    },
                    shape = CircleShape,
                    containerColor = MaterialTheme.colorScheme.primaryContainer,
                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                    elevation = FloatingActionButtonDefaults.elevation(defaultElevation = 4.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.KeyboardArrowUp,
                        contentDescription = stringResource(R.string.scroll_to_top)
                    )
                }
            }
        },
        topBar = {
            if (isSearchActive) {
                SearchBar(
                    query = searchQuery,
                    onQueryChange = { searchQuery = it },
                    onSearch = {
                        if (searchQuery.isNotBlank()) {
                            scope.launch { newsRepository.saveSearch(searchQuery) }
                        }
                    },
                    active = true,
                    onActiveChange = { isSearchActive = it },
                    placeholder = { Text(stringResource(R.string.search_hint)) },
                    trailingIcon = {
                        if (searchQuery.isNotEmpty()) {
                            IconButton(onClick = { searchQuery = "" }) {
                                Icon(Icons.Default.Close, "Clear")
                            }
                        } else {
                            IconButton(onClick = { isSearchActive = false }) {
                                Icon(Icons.Default.Close, "Close")
                            }
                        }
                    }
                ) {
                    if (searchQuery.isEmpty()) {
                        LazyColumn {
                            item {
                                Row(
                                    modifier = Modifier.fillMaxWidth().padding(16.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        stringResource(R.string.recent_searches),
                                        style = MaterialTheme.typography.titleMedium
                                    )
                                    if (searchHistory.isNotEmpty()) {
                                        TextButton(onClick = { scope.launch { newsRepository.clearHistory() } }) {
                                            Text(stringResource(R.string.clear_all))
                                        }
                                    }
                                }
                            }
                            items(searchHistory) { historyItem ->
                                ListItem(
                                    headlineContent = { Text(historyItem.query) },
                                    leadingContent = { Icon(Icons.Default.History, null) },
                                    trailingContent = {
                                        IconButton(onClick = {
                                            scope.launch { newsRepository.deleteHistoryItem(historyItem) }
                                        }) {
                                            Icon(Icons.Default.Close, "Remove")
                                        }
                                    },
                                    modifier = Modifier.clickable { searchQuery = historyItem.query }
                                )
                            }
                        }
                    } else {
                        LazyColumn(
                            contentPadding = PaddingValues(bottom = 24.dp)
                        ) {
                            itemsIndexed(articles, key = { _, it -> it.id }) { index, article ->
                                NewsCard(
                                    article = article,
                                    onClick = { onArticleClick(article.link) },
                                    sourceName = resolveSourceName(article, feedsById),
                                    isMetered = isMetered,
                                    onToggleSave = {
                                        scope.launch {
                                            newsRepository.toggleSaveArticle(article.id, article.isSaved)
                                            val refreshed = newsRepository.search(searchQuery)
                                            categoryOrSearchArticles = sortArticles(refreshed, sortByDate)
                                        }
                                    }
                                )
                                if (index < articles.lastIndex) {
                                    Divider(
                                        thickness = 1.dp,
                                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f),
                                        modifier = Modifier.padding(horizontal = 16.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            } else {
                Column {
                    CenterAlignedTopAppBar(
                        navigationIcon = {
                            IconButton(onClick = { isSearchActive = true }) {
                                Icon(Icons.Default.Search, contentDescription = "Search")
                            }
                        },
                        title = {
                            Text(
                                text = stringResource(R.string.app_name),
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.clickable {
                                    scope.launch { listState.animateScrollToItem(0) }
                                }
                            )
                        },
                        actions = {
                            // Sort Menu
                            Box {
                                IconButton(onClick = { showSortMenu = true }) {
                                    Icon(Icons.Default.Sort, contentDescription = "Sort")
                                }
                                DropdownMenu(
                                    expanded = showSortMenu,
                                    onDismissRequest = { showSortMenu = false }
                                ) {
                                    DropdownMenuItem(
                                        text = { Text("Date (Newest)") },
                                        onClick = { sortByDate = true; showSortMenu = false }
                                    )
                                    DropdownMenuItem(
                                        text = { Text("Source (A-Z)") },
                                        onClick = { sortByDate = false; showSortMenu = false }
                                    )
                                    Divider()
                                    DropdownMenuItem(
                                        text = { Text(stringResource(R.string.unread_only)) },
                                        trailingIcon = {
                                            if (unreadOnly) {
                                                Icon(Icons.Default.Check, contentDescription = null)
                                            }
                                        },
                                        onClick = {
                                            scope.launch { newsRepository.setUnreadOnly(!unreadOnly) }
                                            showSortMenu = false
                                        }
                                    )
                                    DropdownMenuItem(
                                        text = { Text(stringResource(R.string.mark_all_read)) },
                                        onClick = {
                                            showSortMenu = false
                                            scope.launch {
                                                if (currentCategoryKey in listOf("Top Stories", "For You", "Saved")) {
                                                    newsRepository.markAllAsRead()
                                                } else {
                                                    newsRepository.markCategoryAsRead(currentCategoryKey)
                                                }
                                                snackbarHostState.currentSnackbarData?.dismiss()
                                                snackbarHostState.showSnackbar(allMarkedReadText)
                                            }
                                        }
                                    )
                                }
                            }
                            IconButton(onClick = onSettingsClick) {
                                Icon(
                                    Icons.Default.Settings,
                                    contentDescription = stringResource(R.string.settings)
                                )
                            }
                        }
                    )
                    if (visibleCategories.isNotEmpty()) {
                        val tabs = visibleCategories
                        if (selectedCategoryIndex >= tabs.size) {
                            selectedCategoryIndex = tabs.size - 1
                        }

                        ScrollableTabRow(
                            selectedTabIndex = selectedCategoryIndex,
                            edgePadding = 12.dp,
                            divider = {
                                Divider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                            }
                        ) {
                            tabs.forEachIndexed { index, key ->
                                val title = when (key) {
                                    "Top Stories" -> stringResource(R.string.top_stories)
                                    "For You" -> stringResource(R.string.for_you)
                                    "Saved" -> stringResource(R.string.saved)
                                    "Politics", "POLITICS" -> stringResource(R.string.politics)
                                    "Technology", "TECHNOLOGY" -> stringResource(R.string.technology)
                                    "Sports", "SPORTS" -> stringResource(R.string.sports)
                                    "Finance", "FINANCE" -> stringResource(R.string.finance)
                                    "World", "WORLD" -> stringResource(R.string.world)
                                    "General", "GENERAL" -> stringResource(R.string.general)
                                    else -> key
                                }

                                Tab(
                                    selected = selectedCategoryIndex == index,
                                    onClick = {
                                        if (selectedCategoryIndex == index) {
                                            scope.launch { listState.animateScrollToItem(0) }
                                        } else {
                                            selectedCategoryIndex = index
                                            searchQuery = ""
                                            scope.launch { listState.scrollToItem(0) }
                                        }
                                    },
                                    text = {
                                        Text(
                                            text = title,
                                            fontWeight = if (selectedCategoryIndex == index) {
                                                FontWeight.SemiBold
                                            } else {
                                                FontWeight.Normal
                                            }
                                        )
                                    }
                                )
                            }
                        }
                    }
                }
            }
        }
    ) { padding ->
        val pullRefreshState = rememberPullRefreshState(isRefreshing, onRefresh = {
            if (!isRefreshing) {
                isRefreshing = true
                scope.launch {
                    try {
                        newsRepository.syncFeeds(currentCategoryKey)
                    } catch (_: Exception) {
                        // ignore
                    }
                    isRefreshing = false
                }
            }
        })

        if (visibleCategories.isEmpty() && feeds.isEmpty()) {
            Box(
                modifier = Modifier.fillMaxSize().padding(padding),
                contentAlignment = Alignment.Center
            ) {
                Text(stringResource(R.string.no_subscriptions))
            }
        } else if (isClusterTab) {
            Box(
                modifier = Modifier
                    .padding(padding)
                    .fillMaxSize()
                    .pullRefresh(pullRefreshState)
            ) {
                LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(bottom = 88.dp)
                ) {
                    if (currentCategoryKey == "Top Stories") {
                        item(key = "your_briefing_header") {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 14.dp)
                            ) {
                                Text(
                                    text = stringResource(R.string.your_briefing),
                                    style = MaterialTheme.typography.headlineSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = briefingDateText,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(top = 2.dp)
                                )
                            }
                        }
                    }

                    if (isLoading && clusters.isEmpty()) {
                        item(key = "loading_clusters") {
                            Box(
                                modifier = Modifier.fillParentMaxHeight(0.6f).fillMaxWidth(),
                                contentAlignment = Alignment.Center
                            ) {
                                CircularProgressIndicator()
                            }
                        }
                    } else if (clusters.isEmpty()) {
                        item(key = "empty_clusters") {
                            Box(
                                modifier = Modifier.fillParentMaxHeight(0.6f).fillMaxWidth(),
                                contentAlignment = Alignment.Center
                            ) {
                                if (feeds.isEmpty()) {
                                    Text(stringResource(R.string.no_subscriptions))
                                } else if (currentCategoryKey == "For You") {
                                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                        Text(stringResource(R.string.no_topics))
                                        Spacer(modifier = Modifier.height(8.dp))
                                        Button(onClick = onSettingsClick) {
                                            Text(stringResource(R.string.add_interests))
                                        }
                                    }
                                } else {
                                    CircularProgressIndicator()
                                }
                            }
                        }
                    } else {
                        itemsIndexed(displayedClusters, key = { _, it -> it.id }) { index, cluster ->
                            val primary = cluster.primaryArticle
                            val isHero = index == 0 && !primary.imageUrl.isNullOrBlank()

                            Surface(color = MaterialTheme.colorScheme.surface) {
                                StoryClusterCard(
                                    cluster = cluster,
                                    feedsById = feedsById,
                                    isHero = isHero,
                                    isMetered = isMetered,
                                    onArticleClick = onArticleClick,
                                    onToggleSave = { article ->
                                        scope.launch {
                                            newsRepository.toggleSaveArticle(article.id, article.isSaved)
                                        }
                                    },
                                    onLikeArticle = { article ->
                                        scope.launch {
                                            newsRepository.likeArticle(article)
                                            showFeedbackSnackbar()
                                        }
                                    },
                                    onDislikeArticle = { article ->
                                        scope.launch {
                                            newsRepository.dislikeArticle(article)
                                            showFeedbackSnackbar()
                                        }
                                    },
                                    onBoostSource = { feedId ->
                                        scope.launch {
                                            newsRepository.boostSource(feedId)
                                            showFeedbackSnackbar()
                                        }
                                    },
                                    onMuteSource = { feedId ->
                                        scope.launch {
                                            newsRepository.muteSource(feedId)
                                            showFeedbackSnackbar()
                                        }
                                    },
                                    onBoostTopic = { kw ->
                                        scope.launch {
                                            newsRepository.boostTopic(kw)
                                            showFeedbackSnackbar()
                                        }
                                    },
                                    onMuteTopic = { kw ->
                                        scope.launch {
                                            newsRepository.muteTopic(kw)
                                            showFeedbackSnackbar()
                                        }
                                    },
                                    onHideArticle = { articleId ->
                                        scope.launch {
                                            newsRepository.hideArticle(articleId)
                                            showFeedbackSnackbar()
                                        }
                                    }
                                )
                            }

                            if (index < displayedClusters.lastIndex) {
                                Divider(
                                    thickness = 1.dp,
                                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f),
                                    modifier = Modifier.padding(horizontal = 16.dp)
                                )
                            }
                        }
                    }
                }

                PullRefreshIndicator(
                    refreshing = isRefreshing,
                    state = pullRefreshState,
                    modifier = Modifier.align(Alignment.TopCenter)
                )
            }
        } else if (articles.isEmpty()) {
            Box(
                modifier = Modifier.fillMaxSize().padding(padding),
                contentAlignment = Alignment.Center
            ) {
                when {
                    searchQuery.isNotEmpty() -> {
                        Text(stringResource(R.string.no_results, searchQuery))
                    }
                    currentCategoryKey == "Saved" && !isLoading -> {
                        Text(stringResource(R.string.no_saved_articles))
                    }
                    feeds.isEmpty() && !isLoading -> {
                        Text(stringResource(R.string.no_subscriptions))
                    }
                    else -> {
                        CircularProgressIndicator()
                    }
                }
            }
        } else {
            Box(
                modifier = Modifier
                    .padding(padding)
                    .fillMaxSize()
                    .pullRefresh(pullRefreshState)
            ) {
                LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(bottom = 88.dp)
                ) {
                    itemsIndexed(displayedArticles, key = { _, it -> it.id }) { index, article ->
                        Surface(color = MaterialTheme.colorScheme.surface) {
                            NewsCard(
                                article = article,
                                onClick = { onArticleClick(article.link) },
                                sourceName = resolveSourceName(article, feedsById),
                                isMetered = isMetered,
                                onToggleSave = {
                                    scope.launch {
                                        newsRepository.toggleSaveArticle(article.id, article.isSaved)
                                    }
                                },
                                onLikeArticle = {
                                    scope.launch {
                                        newsRepository.likeArticle(article)
                                        showFeedbackSnackbar()
                                    }
                                },
                                onDislikeArticle = {
                                    scope.launch {
                                        newsRepository.dislikeArticle(article)
                                        showFeedbackSnackbar()
                                    }
                                },
                                onHideArticle = {
                                    scope.launch {
                                        newsRepository.hideArticle(article.id)
                                        showFeedbackSnackbar()
                                    }
                                }
                            )
                        }

                        if (index < displayedArticles.lastIndex) {
                            Divider(
                                thickness = 1.dp,
                                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f),
                                modifier = Modifier.padding(horizontal = 16.dp)
                            )
                        }
                    }
                }

                PullRefreshIndicator(
                    refreshing = isRefreshing,
                    state = pullRefreshState,
                    modifier = Modifier.align(Alignment.TopCenter)
                )
            }
        }
    }
}

@Composable
fun rememberOptimizedImageRequest(
    imageUrl: String?,
    isMetered: Boolean,
    isHero: Boolean
): ImageRequest? {
    if (imageUrl.isNullOrBlank()) return null
    val context = LocalContext.current
    return remember(imageUrl, isMetered, isHero, context) {
        ImageRequest.Builder(context)
            .data(imageUrl)
            .diskCachePolicy(CachePolicy.ENABLED)
            .memoryCachePolicy(CachePolicy.ENABLED)
            .apply {
                if (isHero) {
                    size(if (isMetered) 640 else 960, if (isMetered) 360 else 540)
                } else {
                    size(if (isMetered) 192 else 320, if (isMetered) 192 else 320)
                }
            }
            .allowRgb565(isMetered)
            .crossfade(true)
            .build()
    }
}

@Composable
private fun SourceMarkRow(
    sourceName: String,
    domain: String,
    isRead: Boolean,
    isMetered: Boolean
) {
    val context = LocalContext.current
    val displayName = sourceName.ifBlank { "News" }
    val initial = remember(displayName) {
        displayName.trim().firstOrNull()?.uppercaseChar()?.toString() ?: "N"
    }
    val faviconRequest = remember(domain, isMetered, context) {
        if (domain.isBlank()) {
            null
        } else {
            ImageRequest.Builder(context)
                .data("https://www.google.com/s2/favicons?domain=$domain&sz=64")
                .size(32, 32)
                .diskCachePolicy(CachePolicy.ENABLED)
                .memoryCachePolicy(CachePolicy.ENABLED)
                .networkCachePolicy(if (isMetered) CachePolicy.DISABLED else CachePolicy.ENABLED)
                .build()
        }
    }

    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Surface(
            color = MaterialTheme.colorScheme.surfaceVariant,
            shape = RoundedCornerShape(3.dp),
            modifier = Modifier.size(14.dp)
        ) {
            Box(contentAlignment = Alignment.Center) {
                Text(
                    text = initial,
                    fontSize = 9.sp,
                    lineHeight = 10.sp,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (faviconRequest != null) {
                    AsyncImage(
                        model = faviconRequest,
                        contentDescription = null,
                        modifier = Modifier.fillMaxSize(),
                        contentScale = ContentScale.Crop
                    )
                }
            }
        }
        Text(
            text = displayName,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.Medium,
            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = if (isRead) 0.6f else 0.9f),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
fun StoryClusterCard(
    cluster: StoryCluster,
    feedsById: Map<Int, FeedEntity> = emptyMap(),
    isHero: Boolean = false,
    isMetered: Boolean = false,
    onArticleClick: (String) -> Unit,
    onToggleSave: (ArticleEntity) -> Unit,
    onLikeArticle: ((ArticleEntity) -> Unit)? = null,
    onDislikeArticle: ((ArticleEntity) -> Unit)? = null,
    onBoostSource: (Int) -> Unit,
    onMuteSource: (Int) -> Unit,
    onBoostTopic: (String) -> Unit,
    onMuteTopic: (String) -> Unit,
    onHideArticle: (Long) -> Unit
) {
    val context = LocalContext.current
    val textScale = com.museovirtualnacional.strogoff.ui.theme.LocalTextScale.current
    val primary = cluster.primaryArticle
    val sourceName = remember(primary.feedId, primary.link, feedsById) {
        resolveSourceName(primary, feedsById)
    }
    val domain = remember(primary.link) { getDomainName(primary.link) }
    val keywords = remember(primary.id) {
        TextTokenizer.extractTopKeywords(primary.title, primary.description, 2)
    }
    val imageRequest = rememberOptimizedImageRequest(
        imageUrl = primary.imageUrl,
        isMetered = isMetered,
        isHero = isHero
    )

    var expanded by remember(cluster.id) { mutableStateOf(false) }
    var showFeedbackMenu by remember(cluster.id) { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onArticleClick(primary.link) }
            .padding(horizontal = 16.dp, vertical = 14.dp)
    ) {
        if (isHero && imageRequest != null) {
            // Hero Story layout (Google News style)
            AsyncImage(
                model = imageRequest,
                contentDescription = null,
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(16f / 9f)
                    .clip(RoundedCornerShape(16.dp)),
                contentScale = ContentScale.Crop
            )
            Spacer(modifier = Modifier.height(10.dp))
            SourceMarkRow(
                sourceName = sourceName,
                domain = domain,
                isRead = primary.isRead,
                isMetered = isMetered
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = primary.title.ifBlank { primary.description?.take(120).orEmpty() },
                style = MaterialTheme.typography.titleLarge.copy(
                    fontSize = MaterialTheme.typography.titleLarge.fontSize * textScale,
                    lineHeight = MaterialTheme.typography.titleLarge.lineHeight * textScale,
                    fontWeight = FontWeight.Medium
                ),
                color = MaterialTheme.colorScheme.onSurface.copy(
                    alpha = if (primary.isRead) 0.6f else 1f
                ),
                maxLines = 3,
                overflow = TextOverflow.Ellipsis
            )
        } else {
            // Compact Editorial Row layout (Google News style)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                verticalAlignment = Alignment.Top
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    SourceMarkRow(
                        sourceName = sourceName,
                        domain = domain,
                        isRead = primary.isRead,
                        isMetered = isMetered
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = primary.title.ifBlank { primary.description?.take(120).orEmpty() },
                        style = MaterialTheme.typography.titleMedium.copy(
                            fontSize = MaterialTheme.typography.titleMedium.fontSize * textScale,
                            lineHeight = MaterialTheme.typography.titleMedium.lineHeight * textScale,
                            fontWeight = FontWeight.Medium
                        ),
                        color = MaterialTheme.colorScheme.onSurface.copy(
                            alpha = if (primary.isRead) 0.6f else 1f
                        ),
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                if (imageRequest != null) {
                    AsyncImage(
                        model = imageRequest,
                        contentDescription = null,
                        modifier = Modifier
                            .size(88.dp)
                            .clip(RoundedCornerShape(12.dp)),
                        contentScale = ContentScale.Crop
                    )
                }
            }
        }

        // Bottom metadata & action bar (minimal Google News style)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                modifier = Modifier.weight(1f),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (primary.pubDateMillis > 0) {
                    Text(
                        text = DateUtils.getTimeAgo(primary.pubDateMillis, context),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                if (primary.isRead) {
                    Text(
                        text = "· ${stringResource(R.string.read_badge)}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                        maxLines = 1
                    )
                }
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                if (cluster.relatedArticles.isNotEmpty()) {
                    IconButton(
                        onClick = { expanded = !expanded },
                        modifier = Modifier.size(34.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.DynamicFeed,
                            contentDescription = stringResource(
                                R.string.full_coverage,
                                cluster.relatedArticles.size
                            ),
                            tint = if (expanded) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                            modifier = Modifier.size(19.dp)
                        )
                    }
                }

                if (onLikeArticle != null) {
                    var liked by remember(primary.id) { mutableStateOf(false) }
                    IconButton(
                        onClick = {
                            liked = true
                            onLikeArticle(primary)
                        },
                        modifier = Modifier.size(34.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.ThumbUp,
                            contentDescription = stringResource(R.string.like_article),
                            tint = if (liked) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
                if (onDislikeArticle != null) {
                    IconButton(
                        onClick = { onDislikeArticle(primary) },
                        modifier = Modifier.size(34.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.ThumbDown,
                            contentDescription = stringResource(R.string.dislike_article),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }

                IconButton(
                    onClick = { onToggleSave(primary) },
                    modifier = Modifier.size(34.dp)
                ) {
                    Icon(
                        imageVector = if (primary.isSaved) Icons.Default.Bookmark else Icons.Default.BookmarkBorder,
                        contentDescription = stringResource(
                            if (primary.isSaved) R.string.unsave_article else R.string.save_article
                        ),
                        tint = if (primary.isSaved) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        modifier = Modifier.size(19.dp)
                    )
                }

                Box {
                    IconButton(
                        onClick = { showFeedbackMenu = true },
                        modifier = Modifier.size(34.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.MoreVert,
                            contentDescription = stringResource(R.string.more_like_this),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(19.dp)
                        )
                    }
                    DropdownMenu(
                        expanded = showFeedbackMenu,
                        onDismissRequest = { showFeedbackMenu = false }
                    ) {
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.boost_source)) },
                            onClick = {
                                showFeedbackMenu = false
                                onBoostSource(primary.feedId)
                            }
                        )
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.mute_source)) },
                            onClick = {
                                showFeedbackMenu = false
                                onMuteSource(primary.feedId)
                            }
                        )
                        keywords.forEach { kw ->
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.boost_topic, kw)) },
                                onClick = {
                                    showFeedbackMenu = false
                                    onBoostTopic(kw)
                                }
                            )
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.mute_topic, kw)) },
                                onClick = {
                                    showFeedbackMenu = false
                                    onMuteTopic(kw)
                                }
                            )
                        }
                        Divider()
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.hide_article)) },
                            onClick = {
                                showFeedbackMenu = false
                                onHideArticle(primary.id)
                            }
                        )
                    }
                }
            }
        }

        // Expandable Full Coverage drawer (clean stacked headlines)
        AnimatedVisibility(visible = expanded && cluster.relatedArticles.isNotEmpty()) {
            Surface(
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 8.dp)
            ) {
                Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)) {
                    cluster.relatedArticles.forEachIndexed { relatedIndex, related ->
                        val relatedSourceName = remember(related.feedId, related.link, feedsById) {
                            resolveSourceName(related, feedsById)
                        }
                        val relatedDomain = remember(related.link) { getDomainName(related.link) }
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onArticleClick(related.link) }
                                .padding(vertical = 8.dp)
                        ) {
                            SourceMarkRow(
                                sourceName = relatedSourceName,
                                domain = relatedDomain,
                                isRead = related.isRead,
                                isMetered = isMetered
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = related.title,
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Medium,
                                color = MaterialTheme.colorScheme.onSurface.copy(
                                    alpha = if (related.isRead) 0.6f else 1f
                                ),
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                            if (related.pubDateMillis > 0) {
                                Text(
                                    text = DateUtils.getTimeAgo(related.pubDateMillis, context),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(top = 3.dp)
                                )
                            }
                        }
                        if (relatedIndex < cluster.relatedArticles.lastIndex) {
                            Divider(
                                thickness = 1.dp,
                                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)
                            )
                        }
                    }
                }
            }
        }
    }
}

private fun resolveSourceName(
    article: ArticleEntity,
    feedsById: Map<Int, FeedEntity>
): String {
    return feedsById[article.feedId]?.title?.takeIf { it.isNotBlank() }
        ?: getDomainName(article.link)
}

fun sortArticles(list: List<ArticleEntity>, byDate: Boolean): List<ArticleEntity> {
    return if (byDate) {
        list.sortedByDescending { it.pubDateMillis }
    } else {
        list.sortedBy { getDomainName(it.link) }
    }
}

fun getDomainName(url: String): String {
    return try {
        val domain = URI(url).host ?: return ""
        domain.removePrefix("www.")
    } catch (e: Exception) {
        ""
    }
}

@Composable
fun NewsCard(
    article: ArticleEntity,
    onClick: () -> Unit,
    sourceName: String,
    isMetered: Boolean = false,
    onToggleSave: (() -> Unit)? = null,
    onLikeArticle: (() -> Unit)? = null,
    onDislikeArticle: (() -> Unit)? = null,
    onHideArticle: (() -> Unit)? = null
) {
    val context = LocalContext.current
    val textScale = com.museovirtualnacional.strogoff.ui.theme.LocalTextScale.current
    val domain = remember(article.link) { getDomainName(article.link) }
    val imageRequest = rememberOptimizedImageRequest(
        imageUrl = article.imageUrl,
        isMetered = isMetered,
        isHero = false
    )

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 14.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            verticalAlignment = Alignment.Top
        ) {
            Column(modifier = Modifier.weight(1f)) {
                SourceMarkRow(
                    sourceName = sourceName,
                    domain = domain,
                    isRead = article.isRead,
                    isMetered = isMetered
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = article.title,
                    style = MaterialTheme.typography.titleMedium.copy(
                        fontSize = MaterialTheme.typography.titleMedium.fontSize * textScale,
                        lineHeight = MaterialTheme.typography.titleMedium.lineHeight * textScale,
                        fontWeight = FontWeight.Medium
                    ),
                    color = MaterialTheme.colorScheme.onSurface.copy(
                        alpha = if (article.isRead) 0.6f else 1f
                    ),
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis
                )
            }

            if (imageRequest != null) {
                AsyncImage(
                    model = imageRequest,
                    contentDescription = null,
                    modifier = Modifier
                        .size(88.dp)
                        .clip(RoundedCornerShape(12.dp)),
                    contentScale = ContentScale.Crop
                )
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                modifier = Modifier.weight(1f),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (article.pubDateMillis > 0) {
                    Text(
                        text = DateUtils.getTimeAgo(article.pubDateMillis, context),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                if (article.isRead) {
                    Text(
                        text = "· ${stringResource(R.string.read_badge)}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                        maxLines = 1
                    )
                }
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                if (onLikeArticle != null) {
                    var liked by remember(article.id) { mutableStateOf(false) }
                    IconButton(
                        onClick = {
                            liked = true
                            onLikeArticle()
                        },
                        modifier = Modifier.size(34.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.ThumbUp,
                            contentDescription = stringResource(R.string.like_article),
                            tint = if (liked) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
                if (onDislikeArticle != null) {
                    IconButton(
                        onClick = onDislikeArticle,
                        modifier = Modifier.size(34.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.ThumbDown,
                            contentDescription = stringResource(R.string.dislike_article),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
                if (onToggleSave != null) {
                    IconButton(
                        onClick = onToggleSave,
                        modifier = Modifier.size(34.dp)
                    ) {
                        Icon(
                            imageVector = if (article.isSaved) Icons.Default.Bookmark else Icons.Default.BookmarkBorder,
                            contentDescription = stringResource(
                                if (article.isSaved) R.string.unsave_article else R.string.save_article
                            ),
                            tint = if (article.isSaved) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                            modifier = Modifier.size(19.dp)
                        )
                    }
                }
                if (onHideArticle != null) {
                    var showMenu by remember(article.id) { mutableStateOf(false) }
                    Box {
                        IconButton(
                            onClick = { showMenu = true },
                            modifier = Modifier.size(34.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.MoreVert,
                                contentDescription = stringResource(R.string.hide_article),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(19.dp)
                            )
                        }
                        DropdownMenu(
                            expanded = showMenu,
                            onDismissRequest = { showMenu = false }
                        ) {
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.hide_article)) },
                                onClick = {
                                    showMenu = false
                                    onHideArticle()
                                }
                            )
                        }
                    }
                }
            }
        }
    }
}
