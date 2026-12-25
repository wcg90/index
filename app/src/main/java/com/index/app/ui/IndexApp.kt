package com.index.app.ui

import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Book
import androidx.compose.material.icons.filled.LiveTv
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.Radar
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.outlined.Book
import androidx.compose.material.icons.outlined.LiveTv
import androidx.compose.material.icons.outlined.Movie
import androidx.compose.material.icons.outlined.Radar
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.index.app.IndexAppContainer
import com.index.app.data.importer.ParsedSharePayload
import com.index.app.data.preferences.UserSettings
import com.index.app.domain.model.BookFormat
import com.index.app.domain.model.BookShelf
import com.index.app.domain.model.MediaType
import com.index.app.domain.model.WatchShelf
import com.index.app.ui.books.AddBookSheet
import com.index.app.ui.books.BooksScreen
import com.index.app.ui.books.BooksViewModel
import com.index.app.ui.capture.QuickCaptureSheet
import com.index.app.ui.radar.RadarScreen
import com.index.app.ui.settings.SettingsScreen
import com.index.app.ui.settings.SettingsViewModel
import com.index.app.ui.theme.IndexTheme
import com.index.app.ui.watch.AddWatchSheet
import com.index.app.ui.watch.GoogleTvBulkImportSheet
import com.index.app.ui.watch.WatchScreen
import com.index.app.ui.watch.WatchViewModel

private data class AddBookRequest(
    val initialQuery: String = "",
    val startInManualTab: Boolean = false,
    val initialShelf: BookShelf = BookShelf.UP_NEXT,
    val initialFormat: BookFormat = BookFormat.KINDLE,
)

private data class AddWatchRequest(
    val mediaType: MediaType,
    val initialQuery: String = "",
    val startInManualTab: Boolean = false,
    val initialShelf: WatchShelf = WatchShelf.WATCHLIST,
)

private enum class IndexTab(
    val route: String,
    val label: String,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
) {
    BOOKS("books", "Books", Icons.Filled.Book, Icons.Outlined.Book),
    MOVIES("movies", "Movies", Icons.Filled.Movie, Icons.Outlined.Movie),
    TV("tv", "TV", Icons.Filled.LiveTv, Icons.Outlined.LiveTv),
    RADAR("radar", "Radar", Icons.Filled.Radar, Icons.Outlined.Radar),
}

private const val ROUTE_SETTINGS = "settings"

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun IndexApp(
    container: IndexAppContainer,
    pendingShare: ParsedSharePayload? = null,
    onShareConsumed: () -> Unit = {},
    requestedTabRoute: String? = null,
    onTabRequestConsumed: () -> Unit = {},
) {
    val settings by container.settingsRepository.settingsFlow.collectAsStateWithLifecycle(
        initialValue = UserSettings(),
    )

    IndexTheme(dynamicColor = settings.useDynamicColor) {
        val navController = rememberNavController()
        val backStackEntry by navController.currentBackStackEntryAsState()
        val currentRoute = backStackEntry?.destination?.route ?: IndexTab.BOOKS.route
        val isSettings = currentRoute == ROUTE_SETTINGS
        val activeTab = IndexTab.entries.firstOrNull { it.route == currentRoute }

        LaunchedEffect(requestedTabRoute) {
            if (!requestedTabRoute.isNullOrBlank()) {
                navController.navigate(requestedTabRoute) {
                    popUpTo(IndexTab.BOOKS.route) { saveState = true }
                    launchSingleTop = true
                    restoreState = true
                }
                onTabRequestConsumed()
            }
        }

        val booksVm: BooksViewModel = viewModel(factory = BooksViewModel.factory(container))
        val moviesVm: WatchViewModel = viewModel(
            key = "movies_vm",
            factory = WatchViewModel.factory(container, MediaType.MOVIE),
        )
        val tvVm: WatchViewModel = viewModel(
            key = "tv_vm",
            factory = WatchViewModel.factory(container, MediaType.TV),
        )
        val settingsVm: SettingsViewModel = viewModel(factory = SettingsViewModel.factory(container))

        var addBookRequest by remember { mutableStateOf<AddBookRequest?>(null) }
        var addWatchRequest by remember { mutableStateOf<AddWatchRequest?>(null) }
        var showGoogleTvBulkSheet by remember { mutableStateOf(false) }
        var showAskGeminiSheet by remember { mutableStateOf(false) }

        Scaffold(
            topBar = {
                TopAppBar(
                    title = {
                        Text(if (isSettings) "Settings" else activeTab?.label ?: "Index")
                    },
                    navigationIcon = {
                        if (isSettings) {
                            IconButton(onClick = { navController.popBackStack() }) {
                                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                            }
                        }
                    },
                    actions = {
                        if (!isSettings) {
                            if (activeTab == IndexTab.BOOKS || activeTab == IndexTab.MOVIES || activeTab == IndexTab.TV) {
                                IconButton(
                                    onClick = {
                                        when (activeTab) {
                                            IndexTab.BOOKS -> {
                                                val s = booksVm.uiState.value
                                                addBookRequest = AddBookRequest(
                                                    initialQuery = s.searchQuery.trim(),
                                                    initialShelf = s.selectedShelf ?: BookShelf.UP_NEXT,
                                                    initialFormat = s.selectedFormat ?: BookFormat.KINDLE,
                                                )
                                            }
                                            IndexTab.MOVIES -> {
                                                val s = moviesVm.uiState.value
                                                addWatchRequest = AddWatchRequest(
                                                    mediaType = MediaType.MOVIE,
                                                    initialQuery = s.searchQuery.trim(),
                                                    initialShelf = s.selectedShelf ?: WatchShelf.WATCHLIST,
                                                )
                                            }
                                            IndexTab.TV -> {
                                                val s = tvVm.uiState.value
                                                addWatchRequest = AddWatchRequest(
                                                    mediaType = MediaType.TV,
                                                    initialQuery = s.searchQuery.trim(),
                                                    initialShelf = s.selectedShelf ?: WatchShelf.WATCHLIST,
                                                )
                                            }
                                            else -> Unit
                                        }
                                    },
                                ) {
                                    Icon(Icons.Filled.Add, contentDescription = "Add")
                                }
                            }
                            IconButton(onClick = { showAskGeminiSheet = true }) {
                                Icon(Icons.Filled.AutoAwesome, contentDescription = "Ask Gemini")
                            }
                            IconButton(onClick = { navController.navigate(ROUTE_SETTINGS) }) {
                                Icon(Icons.Filled.Settings, contentDescription = "Settings")
                            }
                        }
                    },
                )
            },
            bottomBar = {
                if (!isSettings) {
                    NavigationBar {
                        IndexTab.entries.forEach { tab ->
                            val selected = currentRoute == tab.route
                            NavigationBarItem(
                                selected = selected,
                                onClick = {
                                    if (!selected) {
                                        navController.navigate(tab.route) {
                                            popUpTo(IndexTab.BOOKS.route) { saveState = true }
                                            launchSingleTop = true
                                            restoreState = true
                                        }
                                    }
                                },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                        contentDescription = tab.label,
                                    )
                                },
                                label = { Text(tab.label) },
                            )
                        }
                    }
                }
            },
        ) { innerPadding ->
            NavHost(
                navController = navController,
                startDestination = IndexTab.BOOKS.route,
                modifier = Modifier.padding(innerPadding),
            ) {
                composable(IndexTab.BOOKS.route) {
                    BooksScreen(
                        viewModel = booksVm,
                        onOpenAdd = {
                            val s = booksVm.uiState.value
                            addBookRequest = AddBookRequest(
                                initialQuery = s.searchQuery.trim(),
                                initialShelf = s.selectedShelf ?: BookShelf.UP_NEXT,
                                initialFormat = s.selectedFormat ?: BookFormat.KINDLE,
                            )
                        },
                        onOpenAddManual = { title, shelf, format ->
                            addBookRequest = AddBookRequest(
                                initialQuery = title,
                                startInManualTab = true,
                                initialShelf = shelf,
                                initialFormat = format,
                            )
                        },
                    )
                }
                composable(IndexTab.MOVIES.route) {
                    WatchScreen(
                        viewModel = moviesVm,
                        mediaType = MediaType.MOVIE,
                        settings = settings,
                        onOpenAdd = {
                            val s = moviesVm.uiState.value
                            addWatchRequest = AddWatchRequest(
                                mediaType = MediaType.MOVIE,
                                initialQuery = s.searchQuery.trim(),
                                initialShelf = s.selectedShelf ?: WatchShelf.WATCHLIST,
                            )
                        },
                        onOpenAddManual = { title, shelf ->
                            addWatchRequest = AddWatchRequest(
                                mediaType = MediaType.MOVIE,
                                initialQuery = title,
                                startInManualTab = true,
                                initialShelf = shelf,
                            )
                        },
                        onOpenBulkImport = { showGoogleTvBulkSheet = true },
                        onOpenSettings = { navController.navigate(ROUTE_SETTINGS) },
                    )
                }
                composable(IndexTab.TV.route) {
                    WatchScreen(
                        viewModel = tvVm,
                        mediaType = MediaType.TV,
                        settings = settings,
                        onOpenAdd = {
                            val s = tvVm.uiState.value
                            addWatchRequest = AddWatchRequest(
                                mediaType = MediaType.TV,
                                initialQuery = s.searchQuery.trim(),
                                initialShelf = s.selectedShelf ?: WatchShelf.WATCHLIST,
                            )
                        },
                        onOpenAddManual = { title, shelf ->
                            addWatchRequest = AddWatchRequest(
                                mediaType = MediaType.TV,
                                initialQuery = title,
                                startInManualTab = true,
                                initialShelf = shelf,
                            )
                        },
                        onOpenBulkImport = { showGoogleTvBulkSheet = true },
                        onOpenSettings = { navController.navigate(ROUTE_SETTINGS) },
                    )
                }
                composable(IndexTab.RADAR.route) {
                    RadarScreen(
                        container = container,
                        settings = settings,
                    )
                }
                composable(ROUTE_SETTINGS) {
                    SettingsScreen(
                        viewModel = settingsVm,
                        onOpenGoogleTvBulkImport = { showGoogleTvBulkSheet = true },
                    )
                }
            }
        }

        addBookRequest?.let { req ->
            AddBookSheet(
                viewModel = booksVm,
                initialQuery = req.initialQuery,
                startInManualTab = req.startInManualTab,
                initialShelf = req.initialShelf,
                initialFormat = req.initialFormat,
                onDismiss = { addBookRequest = null },
            )
        }
        addWatchRequest?.let { req ->
            AddWatchSheet(
                viewModel = if (req.mediaType == MediaType.MOVIE) moviesVm else tvVm,
                mediaType = req.mediaType,
                hasTmdbKey = settings.tmdbApiKey.isNotBlank(),
                initialQuery = req.initialQuery,
                startInManualTab = req.startInManualTab,
                initialShelf = req.initialShelf,
                onDismiss = { addWatchRequest = null },
            )
        }
        if (showGoogleTvBulkSheet) {
            GoogleTvBulkImportSheet(
                repository = container.repository,
                settings = settings,
                onDismiss = { showGoogleTvBulkSheet = false },
            )
        }
        if (showAskGeminiSheet) {
            AskGeminiSheet(
                repository = container.repository,
                onDismiss = { showAskGeminiSheet = false },
            )
        }
        if (pendingShare != null) {
            QuickCaptureSheet(
                payload = pendingShare,
                repository = container.repository,
                settings = settings,
                onDismiss = onShareConsumed,
            )
        }
    }
}
