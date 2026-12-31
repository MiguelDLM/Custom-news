package com.museovirtualnacional.strogoff

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts.RequestPermission
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.LibraryBooks
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavType
import androidx.navigation.compose.*
import androidx.navigation.navArgument
import com.museovirtualnacional.strogoff.data.repository.NotificationHelper
import com.museovirtualnacional.strogoff.data.repository.NotificationPermissionManager
import com.museovirtualnacional.strogoff.data.repository.SettingsRepository
import com.museovirtualnacional.strogoff.ui.screens.HomeScreen
import com.museovirtualnacional.strogoff.ui.screens.NewsstandScreen
import com.museovirtualnacional.strogoff.ui.screens.ReaderScreen
import com.museovirtualnacional.strogoff.ui.screens.ScriptManagerScreen
import com.museovirtualnacional.strogoff.ui.screens.SettingsScreen
import com.museovirtualnacional.strogoff.ui.theme.NewsReaderTheme
import kotlinx.coroutines.runBlocking
import java.net.URLDecoder
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.util.Locale
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first

class MainActivity : ComponentActivity() {
    private val _intentFlow = MutableSharedFlow<Intent>(replay = 1, extraBufferCapacity = 1)
    private var appliedLanguage: String = "en"

    override fun attachBaseContext(newBase: Context) {
        val lang = try {
            runBlocking { SettingsRepository(newBase).language.first() }
        } catch (_: Exception) {
            "en"
        }
        val locale = Locale(lang)
        Locale.setDefault(locale)
        val config = Configuration(newBase.resources.configuration).apply {
            setLocale(locale)
        }
        super.attachBaseContext(newBase.createConfigurationContext(config))
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        _intentFlow.tryEmit(intent)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        intent?.let { _intentFlow.tryEmit(it) }
        
        val app = application as NewsApplication
        appliedLanguage = try {
            runBlocking { app.settingsRepository.language.first() }
        } catch (_: Exception) {
            "en"
        }
        
        setContent {
            val theme by app.settingsRepository.theme.collectAsState(initial = "system")
            val language by app.settingsRepository.language.collectAsState(initial = appliedLanguage)
            val textSize by app.settingsRepository.textSize.collectAsState(initial = 1.0f)

            // Apply Language via activity recreation when preference changes
            LaunchedEffect(language) {
                if (language != appliedLanguage) {
                    appliedLanguage = language
                    recreate()
                }
            }

            // Determine Dark Mode
            val darkTheme = when(theme) {
                "light" -> false
                "dark" -> true
                else -> androidx.compose.foundation.isSystemInDarkTheme()
            }

            NewsReaderTheme(darkTheme = darkTheme, textSize = textSize) {
                val context = LocalContext.current
                val notificationHelper = remember(context) { NotificationHelper(context) }
                val permissionLauncher = rememberLauncherForActivityResult(RequestPermission()) { _ -> }
                LaunchedEffect(Unit) {
                    NotificationPermissionManager.requests.collectLatest {
                        if (!notificationHelper.hasPermission()) {
                            permissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                        }
                    }
                }

                val navController = rememberNavController()
                val currentBackStack by navController.currentBackStackEntryAsState()
                val currentRoute = currentBackStack?.destination?.route

                LaunchedEffect(Unit) {
                    // Small delay to ensure NavHost finishes first frame before we try to navigate
                    kotlinx.coroutines.delay(200)
                    _intentFlow.collect { currentIntent ->
                        var targetUrl: String? = null
                        if (currentIntent.hasExtra("article_url")) {
                            targetUrl = currentIntent.getStringExtra("article_url")
                            currentIntent.removeExtra("article_url")
                        } else if (currentIntent.action == Intent.ACTION_SEND && currentIntent.type == "text/plain") {
                            val sharedText = currentIntent.getStringExtra(Intent.EXTRA_TEXT)
                            if (sharedText != null) {
                                val urlRegex = "(https?://[\\w\\d\\-_]+(\\.[\\w\\d\\-_]+)+([\\w\\d\\-.,@?^=%&:/~+#]*[\\w\\d\\-@?^=%&/~+#])?)".toRegex()
                                val match = urlRegex.find(sharedText)
                                targetUrl = match?.value
                                currentIntent.removeExtra(Intent.EXTRA_TEXT)
                            }
                        }

                        if (targetUrl != null) {
                            val encodedUrl = URLEncoder.encode(targetUrl, StandardCharsets.UTF_8.toString())
                            navController.navigate("reader/$encodedUrl") {
                                launchSingleTop = true
                            }
                        }
                    }
                }
                
                val mainRoutes = listOf("home", "newsstand")
                val showBottomBar = currentRoute in mainRoutes

                Scaffold(
                    bottomBar = {
                        if (showBottomBar) {
                            NavigationBar {
                                NavigationBarItem(
                                    icon = { Icon(Icons.Default.Home, contentDescription = stringResource(R.string.for_you)) },
                                    label = { Text(stringResource(R.string.for_you)) },
                                    selected = currentRoute == "home",
                                    onClick = {
                                        navController.navigate("home") {
                                            popUpTo(navController.graph.findStartDestination().id) { saveState = true }
                                            launchSingleTop = true
                                            restoreState = true
                                        }
                                    }
                                )
                                NavigationBarItem(
                                    icon = { Icon(Icons.Default.LibraryBooks, contentDescription = stringResource(R.string.newsstand)) },
                                    label = { Text(stringResource(R.string.newsstand)) },
                                    selected = currentRoute == "newsstand",
                                    onClick = {
                                        navController.navigate("newsstand") {
                                            popUpTo(navController.graph.findStartDestination().id) { saveState = true }
                                            launchSingleTop = true
                                            restoreState = true
                                        }
                                    }
                                )
                            }
                        }
                    }
                ) { innerPadding ->
                    NavHost(
                        navController = navController,
                        startDestination = "home", // Simplified start
                        modifier = Modifier.padding(innerPadding)
                    ) {
                        composable("home") {
                            HomeScreen(
                                newsRepository = app.newsRepository,
                                onArticleClick = { url ->
                                    val encodedUrl = URLEncoder.encode(url, StandardCharsets.UTF_8.toString())
                                    navController.navigate("reader/$encodedUrl")
                                },
                                onSettingsClick = {
                                    navController.navigate("settings")
                                }
                            )
                        }

                        composable("newsstand") {
                            NewsstandScreen(newsRepository = app.newsRepository)
                        }

                        composable("settings") {
                            SettingsScreen(
                                settingsRepository = app.settingsRepository,
                                newsRepository = app.newsRepository,
                                onBack = { navController.popBackStack() },
                                onScriptManagerClick = { navController.navigate("scripts") }
                            )
                        }
                        
                        composable(
                            route = "reader/{url}",
                            arguments = listOf(navArgument("url") { type = NavType.StringType })
                        ) { backStackEntry ->
                            val urlArg = backStackEntry.arguments?.getString("url") ?: ""
                            val decodedUrl = URLDecoder.decode(urlArg, StandardCharsets.UTF_8.toString())
                            
                            ReaderScreen(
                                url = decodedUrl,
                                scriptRepository = app.scriptRepository,
                                newsRepository = app.newsRepository,
                                onBack = { 
                                    navController.popBackStack()
                                },
                                onManageScripts = { domain ->
                                    val encodedDomain = URLEncoder.encode(domain, StandardCharsets.UTF_8.toString())
                                    navController.navigate("scripts?domain=$encodedDomain")
                                }
                            )
                        }
                        
                        composable(
                            route = "scripts?domain={domain}",
                            arguments = listOf(
                                navArgument("domain") { 
                                    type = NavType.StringType
                                    nullable = true 
                                    defaultValue = null
                                }
                            )
                        ) { backStackEntry ->
                            val domainArg = backStackEntry.arguments?.getString("domain")
                            val decodedDomain = if (domainArg != null) 
                                URLDecoder.decode(domainArg, StandardCharsets.UTF_8.toString()) 
                            else null
                            
                            ScriptManagerScreen(
                                scriptRepository = app.scriptRepository,
                                initialDomain = decodedDomain,
                                onBack = { navController.popBackStack() }
                            )
                        }
                    }
                }
            }
        }
    }
}
