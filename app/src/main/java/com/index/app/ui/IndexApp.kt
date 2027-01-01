package com.index.app.ui

import android.net.Uri
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Book
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.LiveTv
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.Radar
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.outlined.Book
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.LiveTv
import androidx.compose.material.icons.outlined.Movie
import androidx.compose.material.icons.outlined.Radar
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.PlainTooltip
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TooltipBox
import androidx.compose.material3.TooltipDefaults
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberTooltipState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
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
import com.index.app.domain.model.RadarAlertTargetKind
import com.index.app.domain.model.WatchShelf
import com.index.app.ui.ai.PhotoCaptureSheet
import com.index.app.ui.books.AddBookSheet
import com.index.app.ui.books.BooksScreen
import com.index.app.ui.books.BooksViewModel
import com.index.app.ui.capture.QuickCaptureSheet
import com.index.app.ui.home.HomeScreen
import com.index.app.ui.home.HomeViewModel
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
    HOME("home", "Home", Icons.Filled.Home, Icons.Outlined.Home),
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
    pendingSharedImageUri: Uri? = null,
    onSharedImageConsumed: () -> Unit = {},
    requestedTabRoute: String? = null,
    onTabRequestConsumed: () -> Unit = {},
) {
    val settings by container.settingsRepository.settingsFlow.collectAsStateWithLifecycle(
        initialValue = UserSettings(),
    )
    val hasGeminiKey by container.geminiApiKeyStore.hasKeyFlow.collectAsStateWithLifecycle()
    val activeAlertCount by container.repository.observeActiveRadarAlertCount().collectAsStateWithLifecycle(
        initialValue = 0,
    )

    IndexTheme(dynamicColor = settings.useDynamicColor) {
        val navController = rememberNavController()
        val backStackEntry by navController.currentBackStackEntryAsState()
        val currentRoute = backStackEntry?.destination?.route ?: IndexTab.HOME.route
        val isSettings = currentRoute == ROUTE_SETTINGS
        val activeTab = IndexTab.entries.firstOrNull { it.route == currentRoute }

        fun navigateToTab(route: String) {
            navController.navigate(route) {
                popUpTo(IndexTab.HOME.route) { saveState = true }
                launchSingleTop = true
                restoreState = true
            }
        }

        LaunchedEffect(requestedTabRoute) {
            if (!requestedTabRoute.isNullOrBlank()) {
                navigateToTab(requestedTabRoute)
                onTabRequestConsumed()
            }
        }

        val homeVm: HomeViewModel = viewModel(factory = HomeViewModel.factory(container))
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
        var showPhotoCaptureSheet by remember { mutableStateOf(false) }
        var photoCaptureInitialUri by remember { mutableStateOf<Uri?>(null) }
        var showAddMenu by remember { mutableStateOf(false) }
        var booksFocusTrigger by remember { mutableIntStateOf(0) }

        LaunchedEffect(pendingSharedImageUri) {
            if (pendingSharedImageUri != null) {
                photoCaptureInitialUri = pendingSharedImageUri
                showPhotoCaptureSheet = true
                onSharedImageConsumed()
            }
        }
        var booksAuthorFilterTrigger by remember { mutableIntStateOf(0) }
        var moviesFocusTrigger by remember { mutableIntStateOf(0) }
        var tvFocusTrigger by remember { mutableIntStateOf(0) }

        var selectedBookId by rememberSaveable { mutableStateOf<Long?>(null) }
        var selectedMovieId by rememberSaveable { mutableStateOf<Long?>(null) }
        var selectedTvId by rememberSaveable { mutableStateOf<Long?>(null) }

        fun openTarget(targetKind: String, targetItemId: Long) {
            when (targetKind) {
                RadarAlertTargetKind.BOOK -> {
                    selectedBookId = targetItemId
                    navigateToTab(IndexTab.BOOKS.route)
                }
                RadarAlertTargetKind.MOVIE -> {
                    selectedMovieId = targetItemId
                    navigateToTab(IndexTab.MOVIES.route)
                }
                RadarAlertTargetKind.TV -> {
                    selectedTvId = targetItemId
                    navigateToTab(IndexTab.TV.route)
                }
            }
        }

        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
            val useRail = maxWidth >= 600.dp
            val isExpanded = maxWidth >= 840.dp

            Row(modifier = Modifier.fillMaxSize()) {
                if (useRail && !isSettings) {
                    NavigationRail(
                        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                        modifier = Modifier
                            .fillMaxHeight()
                            .widthIn(min = 88.dp),
                    ) {
                        IndexTab.entries.forEach { tab ->
                            val selected = currentRoute == tab.route
                            NavigationRailItem(
                                selected = selected,
                                onClick = { if (!selected) navigateToTab(tab.route) },
                                icon = {
                                    NavTabIcon(
                                        tab = tab,
                                        selected = selected,
                                        activeAlertCount = activeAlertCount,
                                    )
                                },
                                label = {
                                    Text(
                                        text = tab.label,
                                        maxLines = 1,
                                        softWrap = false,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                },
                            )
                        }
                    }
                }

                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainerLowest,
                    modifier = Modifier.weight(1f).fillMaxHeight(),
                ) {
                    Scaffold(
                        topBar = {
                            TopAppBar(
                                title = {
                                    Text(
                                        text = if (isSettings) "Settings" else activeTab?.label ?: "Index",
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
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
                                        if (activeTab == IndexTab.HOME || activeTab == IndexTab.BOOKS || activeTab == IndexTab.MOVIES || activeTab == IndexTab.TV) {
                                            Box {
                                                TooltipIconButton(
                                                    tooltip = "Add",
                                                    onClick = { showAddMenu = true },
                                                ) {
                                                    Icon(Icons.Filled.Add, contentDescription = "Add")
                                                }
                                                DropdownMenu(
                                                    expanded = showAddMenu,
                                                    onDismissRequest = { showAddMenu = false },
                                                ) {
                                                    if (activeTab == IndexTab.BOOKS || activeTab == IndexTab.MOVIES || activeTab == IndexTab.TV) {
                                                        DropdownMenuItem(
                                                            text = { Text("Search & Add") },
                                                            leadingIcon = { Icon(Icons.Filled.Add, contentDescription = null) },
                                                            onClick = {
                                                                showAddMenu = false
                                                                when (activeTab) {
                                                                    IndexTab.BOOKS -> {
                                                                        if (!isExpanded) selectedBookId = null
                                                                        booksFocusTrigger++
                                                                    }
                                                                    IndexTab.MOVIES -> {
                                                                        if (!isExpanded) selectedMovieId = null
                                                                        moviesFocusTrigger++
                                                                    }
                                                                    IndexTab.TV -> {
                                                                        if (!isExpanded) selectedTvId = null
                                                                        tvFocusTrigger++
                                                                    }
                                                                    else -> Unit
                                                                }
                                                            },
                                                        )
                                                    } else {
                                                        DropdownMenuItem(
                                                            text = { Text("Add Book") },
                                                            leadingIcon = { Icon(Icons.Filled.Book, contentDescription = null) },
                                                            onClick = {
                                                                showAddMenu = false
                                                                addBookRequest = AddBookRequest()
                                                            },
                                                        )
                                                        DropdownMenuItem(
                                                            text = { Text("Add Movie") },
                                                            leadingIcon = { Icon(Icons.Filled.Movie, contentDescription = null) },
                                                            onClick = {
                                                                showAddMenu = false
                                                                addWatchRequest = AddWatchRequest(mediaType = MediaType.MOVIE)
                                                            },
                                                        )
                                                        DropdownMenuItem(
                                                            text = { Text("Add TV Show") },
                                                            leadingIcon = { Icon(Icons.Filled.LiveTv, contentDescription = null) },
                                                            onClick = {
                                                                showAddMenu = false
                                                                addWatchRequest = AddWatchRequest(mediaType = MediaType.TV)
                                                            },
                                                        )
                                                    }
                                                    DropdownMenuItem(
                                                        text = { Text("Scan Photo (AI)") },
                                                        leadingIcon = { Icon(Icons.Filled.CameraAlt, contentDescription = null) },
                                                        onClick = {
                                                            showAddMenu = false
                                                            photoCaptureInitialUri = null
                                                            showPhotoCaptureSheet = true
                                                        },
                                                    )
                                                }
                                            }
                                        }
                                        TooltipIconButton(
                                            tooltip = "Ask Gemini",
                                            onClick = { showAskGeminiSheet = true },
                                        ) {
                                            Icon(Icons.Filled.AutoAwesome, contentDescription = "Ask Gemini")
                                        }
                                        TooltipIconButton(
                                            tooltip = "Settings",
                                            onClick = { navController.navigate(ROUTE_SETTINGS) },
                                        ) {
                                            if (settings.cloudSyncEnabled && settings.cloudSyncNeedsReauth) {
                                                BadgedBox(badge = { Badge() }) {
                                                    Icon(Icons.Filled.Settings, contentDescription = "Settings (Reconnect Drive)")
                                                }
                                            } else {
                                                Icon(Icons.Filled.Settings, contentDescription = "Settings")
                                            }
                                        }
                                    }
                                },
                            )
                        },
                        bottomBar = {
                            if (!useRail && !isSettings) {
                                NavigationBar {
                                    IndexTab.entries.forEach { tab ->
                                        val selected = currentRoute == tab.route
                                        NavigationBarItem(
                                            selected = selected,
                                            onClick = { if (!selected) navigateToTab(tab.route) },
                                            icon = {
                                                NavTabIcon(
                                                    tab = tab,
                                                    selected = selected,
                                                    activeAlertCount = activeAlertCount,
                                                )
                                            },
                                            label = {
                                                Text(
                                                    text = tab.label,
                                                    maxLines = 1,
                                                    softWrap = false,
                                                    overflow = TextOverflow.Ellipsis,
                                                )
                                            },
                                        )
                                    }
                                }
                            }
                        },
                    ) { innerPadding ->
                        NavHost(
                            navController = navController,
                            startDestination = IndexTab.HOME.route,
                            modifier = Modifier.padding(innerPadding),
                        ) {
                            composable(IndexTab.HOME.route) {
                                HomeScreen(
                                    viewModel = homeVm,
                                    isWideLayout = useRail,
                                    onOpenBook = { id ->
                                        selectedBookId = id
                                        navigateToTab(IndexTab.BOOKS.route)
                                    },
                                    onOpenWatch = { type, id ->
                                        if (type == MediaType.MOVIE) {
                                            selectedMovieId = id
                                            navigateToTab(IndexTab.MOVIES.route)
                                        } else {
                                            selectedTvId = id
                                            navigateToTab(IndexTab.TV.route)
                                        }
                                    },
                                    onOpenRadar = { navigateToTab(IndexTab.RADAR.route) },
                                    onOpenTarget = ::openTarget,
                                )
                            }
                            composable(IndexTab.BOOKS.route) {
                                BooksScreen(
                                    viewModel = booksVm,
                                    focusSearchTrigger = booksFocusTrigger,
                                    authorFilterTrigger = booksAuthorFilterTrigger,
                                    isExpandedLayout = isExpanded,
                                    selectedBookId = selectedBookId,
                                    onSelectBook = { selectedBookId = it },
                                    onOpenAdd = { booksFocusTrigger++ },
                                    onOpenAddManual = { title, shelf, format ->
                                        addBookRequest = AddBookRequest(
                                            initialQuery = title,
                                            startInManualTab = true,
                                            initialShelf = shelf,
                                            initialFormat = format,
                                        )
                                    },
                                    aiRepository = container.aiRepository,
                                    hasGeminiKey = hasGeminiKey,
                                )
                            }
                            composable(IndexTab.MOVIES.route) {
                                WatchScreen(
                                    viewModel = moviesVm,
                                    mediaType = MediaType.MOVIE,
                                    settings = settings,
                                    focusSearchTrigger = moviesFocusTrigger,
                                    isExpandedLayout = isExpanded,
                                    selectedItemId = selectedMovieId,
                                    onSelectItem = { selectedMovieId = it },
                                    onOpenAdd = { moviesFocusTrigger++ },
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
                                    aiRepository = container.aiRepository,
                                    hasGeminiKey = hasGeminiKey,
                                )
                            }
                            composable(IndexTab.TV.route) {
                                WatchScreen(
                                    viewModel = tvVm,
                                    mediaType = MediaType.TV,
                                    settings = settings,
                                    focusSearchTrigger = tvFocusTrigger,
                                    isExpandedLayout = isExpanded,
                                    selectedItemId = selectedTvId,
                                    onSelectItem = { selectedTvId = it },
                                    onOpenAdd = { tvFocusTrigger++ },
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
                                    aiRepository = container.aiRepository,
                                    hasGeminiKey = hasGeminiKey,
                                )
                            }
                            composable(IndexTab.RADAR.route) {
                                RadarScreen(
                                    container = container,
                                    settings = settings,
                                    onOpenTarget = ::openTarget,
                                    onOpenAuthorInBooks = { authorName ->
                                        booksVm.filterBooksByAuthor(authorName)
                                        if (!isExpanded) selectedBookId = null
                                        booksAuthorFilterTrigger++
                                        navigateToTab(IndexTab.BOOKS.route)
                                    },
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
                onOpenPhotoCapture = {
                    photoCaptureInitialUri = null
                    showPhotoCaptureSheet = true
                },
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
                onOpenPhotoCapture = {
                    photoCaptureInitialUri = null
                    showPhotoCaptureSheet = true
                },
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
                aiRepository = container.aiRepository,
                settings = settings,
                hasGeminiKey = hasGeminiKey,
                onOpenSettings = { navController.navigate(ROUTE_SETTINGS) },
                onOpenTarget = ::openTarget,
                onOpenSearchAddBook = { query ->
                    addBookRequest = AddBookRequest(initialQuery = query)
                },
                onOpenSearchAddWatch = { type, query ->
                    addWatchRequest = AddWatchRequest(mediaType = type, initialQuery = query)
                },
                onDismiss = { showAskGeminiSheet = false },
            )
        }
        if (showPhotoCaptureSheet) {
            PhotoCaptureSheet(
                aiRepository = container.aiRepository,
                repository = container.repository,
                settings = settings,
                hasGeminiKey = hasGeminiKey,
                initialImageUri = photoCaptureInitialUri,
                onOpenSettings = { navController.navigate(ROUTE_SETTINGS) },
                onDismiss = {
                    showPhotoCaptureSheet = false
                    photoCaptureInitialUri = null
                },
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

@Composable
private fun NavTabIcon(
    tab: IndexTab,
    selected: Boolean,
    activeAlertCount: Int,
) {
    val icon = if (selected) tab.selectedIcon else tab.unselectedIcon
    if (tab == IndexTab.RADAR && activeAlertCount > 0) {
        BadgedBox(
            badge = {
                Badge {
                    Text(if (activeAlertCount > 99) "99+" else activeAlertCount.toString())
                }
            },
        ) {
            Icon(imageVector = icon, contentDescription = tab.label)
        }
    } else {
        Icon(imageVector = icon, contentDescription = tab.label)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TooltipIconButton(
    tooltip: String,
    onClick: () -> Unit,
    content: @Composable () -> Unit,
) {
    TooltipBox(
        positionProvider = TooltipDefaults.rememberTooltipPositionProvider(),
        tooltip = { PlainTooltip { Text(tooltip) } },
        state = rememberTooltipState(),
    ) {
        IconButton(onClick = onClick, content = content)
    }
}
