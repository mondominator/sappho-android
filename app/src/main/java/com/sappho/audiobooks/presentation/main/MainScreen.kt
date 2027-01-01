package com.sappho.audiobooks.presentation.main

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Book
import androidx.compose.material.icons.automirrored.filled.ExitToApp
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Cast
import androidx.compose.material.icons.filled.AdminPanelSettings
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.LibraryBooks
import androidx.compose.material.icons.filled.Upload
import androidx.compose.material.icons.outlined.AudioFile
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Error
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CloudDone
import androidx.compose.ui.text.style.TextOverflow
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.sappho.audiobooks.presentation.theme.*
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.navigation.NavDestination.Companion.hierarchy
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.NavController
import com.sappho.audiobooks.R
import com.sappho.audiobooks.BuildConfig
import com.sappho.audiobooks.presentation.home.HomeScreen
import com.sappho.audiobooks.domain.model.UploadState
import com.sappho.audiobooks.domain.model.User
import com.sappho.audiobooks.presentation.library.LibraryScreen
import com.sappho.audiobooks.presentation.profile.ProfileScreen
import com.sappho.audiobooks.presentation.search.SearchScreen
import com.sappho.audiobooks.presentation.detail.AudiobookDetailScreen
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.navigation.NavType
import androidx.navigation.navArgument
import com.sappho.audiobooks.presentation.player.MinimizedPlayerBar
import com.sappho.audiobooks.service.AudioPlaybackService
import com.sappho.audiobooks.service.PlayerState
import com.sappho.audiobooks.cast.CastHelper
import com.sappho.audiobooks.presentation.notifications.BellState
import com.sappho.audiobooks.presentation.notifications.NotificationPanel
import com.sappho.audiobooks.presentation.notifications.NotificationTarget
import java.io.File
import javax.inject.Inject

sealed class Screen(val route: String, val title: String) {
    data object Home : Screen("home", "Home")
    data object Library : Screen("library?author={author}&series={series}", "Library") {
        const val baseRoute = "library"
        fun createRoute(author: String? = null, series: String? = null): String {
            val encodedAuthor = author?.let { java.net.URLEncoder.encode(it, "UTF-8") }
            val encodedSeries = series?.let { java.net.URLEncoder.encode(it, "UTF-8") }
            return buildString {
                append("library")
                val params = mutableListOf<String>()
                encodedAuthor?.let { params.add("author=$it") }
                encodedSeries?.let { params.add("series=$it") }
                if (params.isNotEmpty()) {
                    append("?")
                    append(params.joinToString("&"))
                }
            }
        }
    }
    data object Search : Screen("search", "Search")
    data object ReadingList : Screen("reading-list", "Reading List")
    data object Profile : Screen("profile", "Profile")
    data object Settings : Screen("settings", "Settings")
    data object Admin : Screen("admin", "Admin")
    data object AudiobookDetail : Screen("audiobook/{id}", "Audiobook Detail") {
        fun createRoute(id: Int) = "audiobook/$id"
    }
    data object Collections : Screen("collections", "Collections")
    data object Wishlist : Screen("wishlist", "Wishlist")
    data object CollectionDetail : Screen("collection/{id}", "Collection Detail") {
        fun createRoute(id: Int) = "collection/$id"
    }
}

/**
 * Go where a notification leads. The wishlist opens above the collections, so
 * that is where one ends up when it is gone or private by then. An open
 * wishlist is replaced, as it does not have the new line yet.
 */
internal fun NavController.open(target: NotificationTarget) {
    when (target) {
        NotificationTarget.Wishlist -> {
            navigate(Screen.Collections.route) {
                popUpTo(Screen.Collections.route) { inclusive = true }
            }
            navigate(Screen.Wishlist.route)
        }
        is NotificationTarget.Book -> navigate(Screen.AudiobookDetail.createRoute(target.id))
        is NotificationTarget.Collection -> navigate(Screen.CollectionDetail.createRoute(target.id))
    }
}

@Composable
fun MainScreen(
    onLogout: () -> Unit,
    initialAuthor: String? = null,
    initialSeries: String? = null,
    viewModel: MainViewModel = hiltViewModel()
) {
    val navController = rememberNavController()

    // Handle initial navigation from intent (e.g., from PlayerActivity)
    LaunchedEffect(initialAuthor, initialSeries) {
        if (initialAuthor != null || initialSeries != null) {
            navController.navigate(Screen.Library.createRoute(author = initialAuthor, series = initialSeries)) {
                launchSingleTop = true
            }
        }
    }
    var showUserMenu by remember { mutableStateOf(false) }
    val user by viewModel.user.collectAsStateWithLifecycle()
    val serverUrl by viewModel.serverUrl.collectAsStateWithLifecycle()
    val serverVersion by viewModel.serverVersion.collectAsStateWithLifecycle()
    val cachedAvatarFile by viewModel.cachedAvatarFile.collectAsStateWithLifecycle()
    val currentAudiobook by viewModel.playerState.currentAudiobook.collectAsStateWithLifecycle()
    val context = androidx.compose.ui.platform.LocalContext.current

    var showCastDialog by remember { mutableStateOf(false) }
    var showDownloadsDialog by remember { mutableStateOf(false) }
    var showUploadDialog by remember { mutableStateOf(false) }
    var downloadToDelete by remember { mutableStateOf<Int?>(null) }
    val castHelper = viewModel.castHelper
    val downloadedBooks by viewModel.downloadedBooks.collectAsStateWithLifecycle()

    // Notification state
    var showNotificationPanel by remember { mutableStateOf(false) }
    val notificationTap by viewModel.phoneNotifications.tap.collectAsStateWithLifecycle()
    val unreadNotificationCount by viewModel.unreadNotificationCount.collectAsStateWithLifecycle()
    val notifications by viewModel.notifications.collectAsStateWithLifecycle()
    val bellState by viewModel.bellState.collectAsStateWithLifecycle()

    // Check if we should show navigation rail (tablets/landscape)
    val useNavigationRail = shouldShowNavigationRail()

    // Main content with conditional navigation rail
    Row(modifier = Modifier.fillMaxSize()) {
        // Navigation Rail for tablets/landscape
        if (useNavigationRail) {
            SapphoNavigationRail(navController = navController)
        }

        // Main content area
        Scaffold(
            topBar = {
                TopBar(
                    navController = navController,
                    user = user,
                    serverUrl = serverUrl,
                    serverVersion = serverVersion,
                    cachedAvatarFile = cachedAvatarFile,
                    showUserMenu = showUserMenu,
                    onUserMenuToggle = { showUserMenu = !showUserMenu },
                    onProfileClick = {
                        showUserMenu = false
                        navController.navigate(Screen.Profile.route) {
                            launchSingleTop = true
                        }
                    },
                    onAdminClick = {
                        showUserMenu = false
                        navController.navigate(Screen.Admin.route) {
                            launchSingleTop = true
                        }
                    },
                    onLogout = {
                        showUserMenu = false
                        onLogout()
                    },
                    onDismissMenu = { showUserMenu = false },
                    onLogoClick = {
                        navController.navigate(Screen.Home.route) {
                            popUpTo(Screen.Home.route) {
                                inclusive = true
                            }
                            launchSingleTop = true
                        }
                    },
                    onDownloadsClick = {
                        showUserMenu = false
                        showDownloadsDialog = true
                    },
                    downloadCount = downloadedBooks.size,
                    showNavButtons = !useNavigationRail,
                    unreadNotificationCount = unreadNotificationCount,
                    showNotificationPanel = showNotificationPanel,
                    onNotificationBellClick = {
                        showNotificationPanel = !showNotificationPanel
                        if (!showNotificationPanel) {
                            // Panel just closed, no action needed
                        } else {
                            // Panel just opened, load notifications
                            viewModel.loadNotifications()
                        }
                    },
                    notifications = notifications,
                    bellState = bellState,
                    onDismissNotificationPanel = { showNotificationPanel = false },
                    onMarkAllNotificationsRead = { viewModel.markAllNotificationsRead() },
                    onNotificationClick = { notification ->
                        viewModel.markNotificationRead(notification.id)
                        showNotificationPanel = false
                        NotificationTarget.of(notification.type, notification.metadata)
                            ?.let(navController::open)
                    }
                )
            },
            bottomBar = {
            if (currentAudiobook != null) {
                MinimizedPlayerBar(
                    playerState = viewModel.playerState,
                    serverUrl = serverUrl,
                    playbackController = viewModel.playbackController,
                    onExpand = {
                        currentAudiobook?.let { book ->
                            val intent = android.content.Intent(context, com.sappho.audiobooks.presentation.player.PlayerActivity::class.java)
                            intent.putExtra("AUDIOBOOK_ID", book.id)
                            intent.putExtra("FROM_MINIMIZED", true)
                            context.startActivity(intent)
                            // Apply slide up animation
                            (context as? android.app.Activity)?.overridePendingTransition(
                                R.anim.slide_up,
                                R.anim.stay
                            )
                        }
                    },
                    onRestartPlayback = { audiobookId ->
                        // Service was killed (e.g., after vehicle disconnect)
                        // Start PlayerActivity which will restart playback
                        val intent = android.content.Intent(context, com.sappho.audiobooks.presentation.player.PlayerActivity::class.java)
                        // No position: the player asks the server where the book is by now
                        intent.putExtra("AUDIOBOOK_ID", audiobookId)
                        context.startActivity(intent)
                    }
                )
            }
        },
        containerColor = SapphoBackground
    ) { paddingValues ->
        Box {
            // A tap on a notification of the phone. In here because there is
            // nowhere to go to before the NavHost below has its graph.
            LaunchedEffect(notificationTap) {
                val tap = notificationTap ?: return@LaunchedEffect
                viewModel.phoneNotifications.tapHandled()
                tap.itemId?.let(viewModel::markNotificationRead)
                if (tap.target != null) {
                    showNotificationPanel = false
                    navController.open(tap.target)
                } else {
                    showNotificationPanel = true
                    viewModel.loadNotifications()
                }
            }
            NavHost(
                navController = navController,
                startDestination = Screen.Home.route,
                // Consumed: a screen with a bar of its own leaves no room for the
                // status bar again.
                modifier = Modifier.padding(paddingValues).consumeWindowInsets(paddingValues),
                enterTransition = {
                    fadeIn(animationSpec = tween(200)) + slideInHorizontally(
                        initialOffsetX = { it / 4 },
                        animationSpec = tween(200)
                    )
                },
                exitTransition = {
                    fadeOut(animationSpec = tween(150))
                },
                popEnterTransition = {
                    fadeIn(animationSpec = tween(200)) + slideInHorizontally(
                        initialOffsetX = { -it / 4 },
                        animationSpec = tween(200)
                    )
                },
                popExitTransition = {
                    fadeOut(animationSpec = tween(150)) + slideOutHorizontally(
                        targetOffsetX = { it / 4 },
                        animationSpec = tween(150)
                    )
                }
            ) {
            composable(Screen.Home.route) {
                HomeScreen(
                    onAudiobookClick = { audiobookId ->
                        navController.navigate(Screen.AudiobookDetail.createRoute(audiobookId))
                    }
                )
            }
            composable(
                route = Screen.Library.route,
                arguments = listOf(
                    navArgument("author") {
                        type = NavType.StringType
                        nullable = true
                        defaultValue = null
                    },
                    navArgument("series") {
                        type = NavType.StringType
                        nullable = true
                        defaultValue = null
                    }
                )
            ) { backStackEntry ->
                val author = backStackEntry.arguments?.getString("author")?.let {
                    java.net.URLDecoder.decode(it, "UTF-8")
                }
                val series = backStackEntry.arguments?.getString("series")?.let {
                    java.net.URLDecoder.decode(it, "UTF-8")
                }
                LibraryScreen(
                    onAudiobookClick = { audiobookId ->
                        navController.navigate(Screen.AudiobookDetail.createRoute(audiobookId))
                    },
                    onCollectionsClick = {
                        navController.navigate(Screen.Collections.route) {
                            launchSingleTop = true
                        }
                    },
                    onReadingListClick = {
                        navController.navigate(Screen.ReadingList.route) {
                            launchSingleTop = true
                        }
                    },
                    onUploadClick = { showUploadDialog = true },
                    isAdmin = user?.isAdmin == 1,
                    initialAuthor = author,
                    initialSeries = series
                )
            }
            composable(Screen.Search.route) {
                SearchScreen(
                    onAudiobookClick = { audiobookId ->
                        navController.navigate(Screen.AudiobookDetail.createRoute(audiobookId))
                    },
                    onSeriesClick = { series ->
                        navController.navigate(Screen.Library.createRoute(series = series))
                    },
                    onAuthorClick = { author ->
                        navController.navigate(Screen.Library.createRoute(author = author))
                    }
                )
            }
            composable(Screen.ReadingList.route) {
                com.sappho.audiobooks.presentation.readinglist.ReadingListScreen(
                    onAudiobookClick = { audiobookId ->
                        navController.navigate(Screen.AudiobookDetail.createRoute(audiobookId))
                    },
                    onBackClick = { navController.navigateUp() }
                )
            }
            composable(Screen.Profile.route) {
                ProfileScreen(
                    onLogout = onLogout,
                    onSettingsClick = { navController.navigate(Screen.Settings.route) },
                    onAvatarChanged = {
                        viewModel.refreshProfile()
                    },
                    onBookClick = { audiobookId ->
                        navController.navigate(Screen.AudiobookDetail.createRoute(audiobookId))
                    }
                )
            }
            composable(Screen.Settings.route) {
                com.sappho.audiobooks.presentation.settings.SettingsScreen(
                    onBackClick = { navController.navigateUp() }
                )
            }
            composable(Screen.Admin.route) {
                com.sappho.audiobooks.presentation.admin.AdminScreen(
                    onBack = { navController.navigateUp() }
                )
            }
            composable(Screen.Collections.route) {
                com.sappho.audiobooks.presentation.collections.CollectionsScreen(
                    onCollectionClick = { collectionId ->
                        navController.navigate(Screen.CollectionDetail.createRoute(collectionId))
                    },
                    onWishlistClick = {
                        navController.navigate(Screen.Wishlist.route) { launchSingleTop = true }
                    },
                    onBackClick = { navController.navigateUp() },
                    isAdmin = user?.isAdmin == 1
                )
            }
            composable(Screen.Wishlist.route) {
                com.sappho.audiobooks.presentation.wishlist.WishlistScreen(
                    onBackClick = { navController.navigateUp() }
                )
            }
            composable(
                route = Screen.CollectionDetail.route,
                arguments = listOf(navArgument("id") { type = NavType.IntType })
            ) { backStackEntry ->
                val collectionId = backStackEntry.arguments?.getInt("id") ?: 0
                com.sappho.audiobooks.presentation.collections.CollectionDetailScreen(
                    collectionId = collectionId,
                    onBookClick = { audiobookId ->
                        navController.navigate(Screen.AudiobookDetail.createRoute(audiobookId))
                    },
                    onBackClick = { navController.navigateUp() },
                    isAdmin = user?.isAdmin == 1
                )
            }
            composable(
                route = Screen.AudiobookDetail.route,
                arguments = listOf(navArgument("id") { type = NavType.IntType })
            ) { backStackEntry ->
                val audiobookId = backStackEntry.arguments?.getInt("id") ?: 0
                val context = androidx.compose.ui.platform.LocalContext.current
                AudiobookDetailScreen(
                    audiobookId = audiobookId,
                    onBackClick = { navController.navigateUp() },
                    onPlayClick = { id, position ->
                        val intent = android.content.Intent(context, com.sappho.audiobooks.presentation.player.PlayerActivity::class.java)
                        intent.putExtra("AUDIOBOOK_ID", id)
                        intent.putExtra("START_POSITION", position ?: 0)
                        context.startActivity(intent)
                    },
                    onAuthorClick = { author ->
                        navController.navigate(Screen.Library.createRoute(author = author))
                    },
                    onSeriesClick = { series ->
                        navController.navigate(Screen.Library.createRoute(series = series))
                    },
                    isAdmin = user?.isAdmin == 1
                )
            }
        }

            // Invisible overlay to dismiss menu when clicking outside
            if (showUserMenu) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = { showUserMenu = false }
                        )
                )
            }

            // Invisible overlay to dismiss notification panel when clicking outside
            if (showNotificationPanel) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = { showNotificationPanel = false }
                        )
                )
            }
        }

        // Cast Dialog
        if (showCastDialog) {
            val isCasting = castHelper.isCasting()
            val availableRoutes by castHelper.availableRoutes.collectAsStateWithLifecycle()
            var isScanning by remember { mutableStateOf(true) }

            // Start discovery and clean up when dialog closes
            DisposableEffect(Unit) {
                castHelper.startDiscovery(context)
                onDispose {
                    castHelper.stopDiscovery()
                }
            }

            LaunchedEffect(Unit) {
                kotlinx.coroutines.delay(2000)
                isScanning = false
            }

            AlertDialog(
                onDismissRequest = { showCastDialog = false },
                title = { Text("Cast to Device", color = Color.White) },
                text = {
                    Column {
                        if (isCasting) {
                            Text(
                                "Currently casting",
                                color = SapphoSuccess,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(bottom = 8.dp)
                            )
                            TextButton(
                                onClick = {
                                    castHelper.disconnectCast()
                                    showCastDialog = false
                                },
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text("Disconnect", color = SapphoError)
                            }
                        } else if (isScanning) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(20.dp),
                                    color = SapphoInfo,
                                    strokeWidth = 2.dp
                                )
                                Text("Scanning for Cast devices...", color = SapphoIconDefault)
                            }
                        } else if (availableRoutes.isEmpty()) {
                            Text(
                                "No Cast devices found on your network. Make sure your Cast devices are powered on and connected to the same WiFi network.",
                                color = SapphoIconDefault
                            )
                        } else {
                            Text(
                                "Select a device:",
                                color = SapphoIconDefault,
                                modifier = Modifier.padding(bottom = 8.dp)
                            )
                            availableRoutes.forEach { route ->
                                TextButton(
                                    onClick = {
                                        // Set up pending media BEFORE connecting so it's ready when session starts
                                        currentAudiobook?.let { book ->
                                            serverUrl?.let { url ->
                                                val streamUrl = "$url/api/audiobooks/${book.id}/stream"
                                                val coverUrl = if (book.coverImage != null) {
                                                    com.sappho.audiobooks.util.buildCoverUrl(url, book.id)
                                                } else null

                                                // Pause local playback
                                                if (viewModel.playerState.isPlaying.value) {
                                                    AudioPlaybackService.instance?.togglePlayPause()
                                                }

                                                // Queue the audiobook for casting - will load when session connects
                                                val currentPos = viewModel.playerState.currentPosition.value
                                                castHelper.castAudiobook(
                                                    audiobook = book,
                                                    streamUrl = streamUrl,
                                                    coverUrl = coverUrl,
                                                    currentPosition = currentPos
                                                )
                                            }
                                        }

                                        // Now connect to the selected device
                                        castHelper.selectRoute(context, route)

                                        showCastDialog = false
                                    },
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            text = route.name ?: "Unknown Device",
                                            color = Color.White
                                        )
                                        Icon(
                                            imageVector = Icons.Default.Cast,
                                            contentDescription = null,
                                            tint = SapphoIconDefault,
                                            modifier = Modifier.size(20.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                },
                confirmButton = {
                    TextButton(onClick = { showCastDialog = false }) {
                        Text("Cancel", color = SapphoInfo)
                    }
                },
                containerColor = SapphoSurfaceLight
            )
        }

        // Downloads Dialog - Modern Design
        if (showDownloadsDialog) {
            Dialog(
                onDismissRequest = { showDownloadsDialog = false },
                properties = DialogProperties(usePlatformDefaultWidth = false)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp)
                        .clip(RoundedCornerShape(20.dp))
                        .background(SapphoSurface)
                        .padding(top = 20.dp, bottom = 16.dp)
                ) {
                    // Header
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 20.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Default.CloudDone,
                                contentDescription = null,
                                tint = SapphoInfo,
                                modifier = Modifier.size(24.dp)
                            )
                            Spacer(modifier = Modifier.width(12.dp))
                            Text(
                                text = "Downloads",
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.SemiBold,
                                color = Color.White
                            )
                        }
                        IconButton(
                            onClick = { showDownloadsDialog = false },
                            modifier = Modifier.size(32.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Close,
                                contentDescription = "Close",
                                tint = SapphoTextMuted,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(16.dp))

                    if (downloadedBooks.isEmpty()) {
                        // Empty state
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 40.dp, horizontal = 20.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Icon(
                                imageVector = Icons.Default.Download,
                                contentDescription = null,
                                tint = SapphoTextMuted.copy(alpha = 0.5f),
                                modifier = Modifier.size(48.dp)
                            )
                            Spacer(modifier = Modifier.height(16.dp))
                            Text(
                                text = "No downloads yet",
                                style = MaterialTheme.typography.bodyLarge,
                                color = SapphoTextMuted
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = "Download books to listen offline",
                                style = MaterialTheme.typography.bodySmall,
                                color = SapphoTextMuted.copy(alpha = 0.7f)
                            )
                        }
                    } else {
                        // Stats bar
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 20.dp)
                                .background(
                                    SapphoInfo.copy(alpha = 0.1f),
                                    RoundedCornerShape(10.dp)
                                )
                                .padding(12.dp),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = "${downloadedBooks.size} ${if (downloadedBooks.size == 1) "book" else "books"}",
                                style = MaterialTheme.typography.bodyMedium,
                                color = SapphoInfo
                            )
                            Text(
                                text = formatFileSize(downloadedBooks.sumOf { it.fileSize }),
                                style = MaterialTheme.typography.bodyMedium,
                                color = SapphoInfo
                            )
                        }

                        Spacer(modifier = Modifier.height(12.dp))

                        // Book list
                        LazyColumn(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(max = 400.dp),
                            contentPadding = PaddingValues(horizontal = 16.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            items(downloadedBooks) { downloadedBook ->
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(SapphoSurfaceLight)
                                        .padding(12.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    // Cover image
                                    val coverUrl = serverUrl?.let { url ->
                                        com.sappho.audiobooks.util.buildCoverUrl(url, downloadedBook.audiobook.id, com.sappho.audiobooks.util.COVER_WIDTH_THUMBNAIL)
                                    }
                                    AsyncImage(
                                        model = coverUrl,
                                        contentDescription = null,
                                        modifier = Modifier
                                            .size(56.dp)
                                            .clip(RoundedCornerShape(8.dp)),
                                        contentScale = ContentScale.Fit
                                    )

                                    Spacer(modifier = Modifier.width(12.dp))

                                    // Book info
                                    Column(
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Text(
                                            text = downloadedBook.audiobook.title,
                                            style = MaterialTheme.typography.bodyMedium,
                                            fontWeight = FontWeight.Medium,
                                            color = Color.White,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        downloadedBook.audiobook.author?.let { author ->
                                            Text(
                                                text = author,
                                                style = MaterialTheme.typography.bodySmall,
                                                color = SapphoTextMuted,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                        Spacer(modifier = Modifier.height(2.dp))
                                        Text(
                                            text = formatFileSize(downloadedBook.fileSize),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = SapphoTextMuted.copy(alpha = 0.7f)
                                        )
                                    }

                                    // Delete button
                                    IconButton(
                                        onClick = { downloadToDelete = downloadedBook.audiobook.id },
                                        modifier = Modifier.size(36.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.Delete,
                                            contentDescription = "Remove download",
                                            tint = SapphoTextMuted,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // Delete Download Confirmation Dialog
        if (downloadToDelete != null) {
            val bookToDelete = downloadedBooks.find { it.audiobook.id == downloadToDelete }
            AlertDialog(
                onDismissRequest = { downloadToDelete = null },
                title = { Text("Remove Download", color = Color.White) },
                text = {
                    Text(
                        "Remove \"${bookToDelete?.audiobook?.title ?: "this book"}\" from downloads? This will only delete the local file - your listening progress on the server will not be affected.",
                        color = SapphoTextLight
                    )
                },
                confirmButton = {
                    TextButton(
                        onClick = {
                            downloadToDelete?.let { id ->
                                viewModel.deleteDownload(id)
                            }
                            downloadToDelete = null
                        }
                    ) {
                        Text("Remove", color = SapphoError)
                    }
                },
                dismissButton = {
                    TextButton(onClick = { downloadToDelete = null }) {
                        Text("Cancel", color = SapphoInfo)
                    }
                },
                containerColor = SapphoSurfaceLight
            )
        }

        // Upload Dialog
        if (showUploadDialog) {
            UploadDialog(
                viewModel = viewModel,
                onDismiss = { showUploadDialog = false }
            )
        }
    }
    } // Close Row
}

@Composable
private fun UploadDialog(
    viewModel: MainViewModel,
    onDismiss: () -> Unit
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val uploadState by viewModel.uploadState.collectAsStateWithLifecycle()
    val uploadProgress by viewModel.uploadProgress.collectAsStateWithLifecycle()
    val uploadResult by viewModel.uploadResult.collectAsStateWithLifecycle()

    var selectedFiles by remember { mutableStateOf<List<Uri>>(emptyList()) }
    var title by remember { mutableStateOf("") }
    var author by remember { mutableStateOf("") }
    var narrator by remember { mutableStateOf("") }
    var uploadAsSingleBook by remember { mutableStateOf(true) }

    val filePickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments()
    ) { uris ->
        selectedFiles = uris
    }

    val textFieldColors = OutlinedTextFieldDefaults.colors(
        focusedTextColor = Color.White,
        unfocusedTextColor = Color.White,
        focusedBorderColor = SapphoInfo,
        unfocusedBorderColor = SapphoProgressTrack,
        focusedLabelColor = SapphoInfo,
        unfocusedLabelColor = SapphoIconDefault
    )

    AlertDialog(
        onDismissRequest = {
            if (uploadState != UploadState.UPLOADING) {
                viewModel.clearUploadResult()
                onDismiss()
            }
        },
        title = { Text("Upload Audiobooks", color = Color.White) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = "Supported: MP3, M4A, M4B, FLAC, OGG, WAV",
                    color = SapphoIconDefault,
                    style = MaterialTheme.typography.labelMedium
                )

                // File picker button
                Button(
                    onClick = { filePickerLauncher.launch(arrayOf("audio/*")) },
                    modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.buttonColors(containerColor = SapphoInfo),
                    shape = RoundedCornerShape(8.dp)
                ) {
                    Icon(Icons.Outlined.FolderOpen, contentDescription = null, modifier = Modifier.size(20.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Select Files")
                }

                // Selected files display
                if (selectedFiles.isNotEmpty()) {
                    Text(
                        text = "${selectedFiles.size} file(s) selected",
                        color = SapphoSuccess,
                        style = MaterialTheme.typography.labelLarge
                    )

                    selectedFiles.take(5).forEach { uri ->
                        val fileName = uri.lastPathSegment?.substringAfterLast("/") ?: "Unknown file"
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(Icons.Outlined.AudioFile, contentDescription = null, tint = SapphoIconDefault, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(fileName, color = SapphoTextLight, style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                    if (selectedFiles.size > 5) {
                        Text("...and ${selectedFiles.size - 5} more", color = SapphoTextMuted, style = MaterialTheme.typography.labelSmall)
                    }

                    TextButton(onClick = { selectedFiles = emptyList() }) {
                        Text("Clear selection", color = SapphoError, style = MaterialTheme.typography.labelMedium)
                    }

                    // Upload mode toggle (only show when multiple files selected)
                    if (selectedFiles.size > 1) {
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(8.dp),
                            color = SapphoSurface
                        ) {
                            Column(modifier = Modifier.padding(12.dp)) {
                                Text(
                                    text = "Upload Mode",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = SapphoTextMuted
                                )
                                Spacer(modifier = Modifier.height(8.dp))
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = if (uploadAsSingleBook) "Single audiobook" else "Separate audiobooks",
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = Color.White
                                        )
                                        Text(
                                            text = if (uploadAsSingleBook)
                                                "Files are chapters of one book"
                                            else
                                                "Each file is a separate book",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = SapphoIconDefault
                                        )
                                    }
                                    Switch(
                                        checked = uploadAsSingleBook,
                                        onCheckedChange = { uploadAsSingleBook = it },
                                        colors = SwitchDefaults.colors(
                                            checkedThumbColor = Color.White,
                                            checkedTrackColor = SapphoSuccess,
                                            uncheckedThumbColor = Color.White,
                                            uncheckedTrackColor = SapphoIconDefault
                                        )
                                    )
                                }
                            }
                        }
                    }

                    // Optional metadata
                    Text("Optional metadata (leave blank to auto-detect)", color = SapphoTextMuted, style = MaterialTheme.typography.labelSmall)

                    OutlinedTextField(
                        value = title,
                        onValueChange = { title = it },
                        label = { Text("Title") },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                        colors = textFieldColors
                    )

                    OutlinedTextField(
                        value = author,
                        onValueChange = { author = it },
                        label = { Text("Author") },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                        colors = textFieldColors
                    )

                    // Narrator field only for separate books mode
                    if (!uploadAsSingleBook || selectedFiles.size == 1) {
                        OutlinedTextField(
                            value = narrator,
                            onValueChange = { narrator = it },
                            label = { Text("Narrator") },
                            modifier = Modifier.fillMaxWidth(),
                            singleLine = true,
                            colors = textFieldColors
                        )
                    }
                }

                // Upload progress
                if (uploadState == UploadState.UPLOADING) {
                    LinearProgressIndicator(
                        progress = { uploadProgress },
                        modifier = Modifier.fillMaxWidth(),
                        color = SapphoInfo
                    )
                    Text(
                        "Uploading... ${(uploadProgress * 100).toInt()}%",
                        color = SapphoIconDefault,
                        style = MaterialTheme.typography.labelMedium
                    )
                }

                // Upload result
                uploadResult?.let { result ->
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(8.dp),
                        color = if (result.success) SapphoSuccess.copy(alpha = 0.1f) else SapphoError.copy(alpha = 0.1f)
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                if (result.success) Icons.Outlined.CheckCircle else Icons.Outlined.Error,
                                contentDescription = null,
                                tint = if (result.success) SapphoSuccess else SapphoError,
                                modifier = Modifier.size(20.dp)
                            )
                            Text(
                                result.message ?: if (result.success) "Upload complete" else "Upload failed",
                                color = if (result.success) SapphoSuccess else SapphoError,
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            if (selectedFiles.isNotEmpty() && uploadResult == null) {
                Button(
                    onClick = {
                        if (uploadAsSingleBook && selectedFiles.size > 1) {
                            viewModel.uploadAsSingleBook(
                                context = context,
                                uris = selectedFiles,
                                title = title.ifBlank { null },
                                author = author.ifBlank { null }
                            )
                        } else {
                            viewModel.uploadAsSeparateBooks(
                                context = context,
                                uris = selectedFiles,
                                title = title.ifBlank { null },
                                author = author.ifBlank { null },
                                narrator = narrator.ifBlank { null }
                            )
                        }
                    },
                    enabled = uploadState != UploadState.UPLOADING,
                    colors = ButtonDefaults.buttonColors(containerColor = SapphoSuccess)
                ) {
                    Text("Upload")
                }
            } else if (uploadResult != null) {
                Button(
                    onClick = {
                        selectedFiles = emptyList()
                        title = ""
                        author = ""
                        narrator = ""
                        viewModel.clearUploadResult()
                        onDismiss()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = SapphoInfo)
                ) {
                    Text("Done")
                }
            }
        },
        dismissButton = {
            if (uploadState != UploadState.UPLOADING && uploadResult == null) {
                TextButton(onClick = onDismiss) {
                    Text("Cancel", color = SapphoIconDefault)
                }
            }
        },
        containerColor = SapphoSurfaceLight
    )
}

private fun formatFileSize(size: Long): String {
    return when {
        size >= 1_073_741_824 -> String.format(java.util.Locale.US, "%.1f GB", size / 1_073_741_824.0)
        size >= 1_048_576 -> String.format(java.util.Locale.US, "%.1f MB", size / 1_048_576.0)
        size >= 1_024 -> String.format(java.util.Locale.US, "%.1f KB", size / 1_024.0)
        else -> "$size B"
    }
}

@Composable
fun TopBar(
    navController: NavHostController,
    user: User?,
    serverUrl: String?,
    serverVersion: String?,
    cachedAvatarFile: File?,
    showUserMenu: Boolean,
    onUserMenuToggle: () -> Unit,
    onProfileClick: () -> Unit,
    onAdminClick: () -> Unit,
    onLogout: () -> Unit,
    onDismissMenu: () -> Unit,
    onLogoClick: () -> Unit,
    onDownloadsClick: () -> Unit,
    downloadCount: Int,
    showNavButtons: Boolean = true,
    unreadNotificationCount: Int = 0,
    showNotificationPanel: Boolean = false,
    onNotificationBellClick: () -> Unit = {},
    notifications: List<com.sappho.audiobooks.data.remote.NotificationItem> = emptyList(),
    bellState: BellState = BellState.LOADED,
    onDismissNotificationPanel: () -> Unit = {},
    onMarkAllNotificationsRead: () -> Unit = {},
    onNotificationClick: (com.sappho.audiobooks.data.remote.NotificationItem) -> Unit = {}
) {
    val appVersion = BuildConfig.VERSION_NAME
    val navBackStackEntry by navController.currentBackStackEntryAsState()
    val currentDestination = navBackStackEntry?.destination

    Box(modifier = Modifier.fillMaxWidth()) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .background(SapphoSurface)
                .statusBarsPadding()
        ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            // Logo - just the S icon, clickable to go home
            Image(
                painter = painterResource(id = R.drawable.sappho_logo_icon),
                contentDescription = "Sappho Logo",
                modifier = Modifier
                    .size(48.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .clickable(onClick = onLogoClick)
            )

            // Center Navigation Buttons (hidden when NavigationRail is shown)
            if (showNavButtons) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    val navItems = listOf(
                        Triple(Screen.Home, Icons.Default.Home, "Home"),
                        Triple(Screen.Library, Icons.AutoMirrored.Filled.MenuBook, "Library"),
                        Triple(Screen.Search, Icons.Default.Search, "Search")
                    )

                    navItems.forEach { (screen, icon, label) ->
                        IconButton(
                            onClick = {
                                // Use base route for Library (without parameters)
                                val route = when (screen) {
                                    Screen.Library -> Screen.Library.baseRoute
                                    else -> screen.route
                                }
                                navController.navigate(route) {
                                    // Pop up to home to avoid building up a large back stack
                                    popUpTo(Screen.Home.route) {
                                        saveState = false
                                    }
                                    launchSingleTop = true
                                }
                            },
                            modifier = Modifier.size(48.dp)
                        ) {
                            Icon(
                                imageVector = icon,
                                contentDescription = label,
                                tint = SapphoIconDefault,
                                modifier = Modifier.size(24.dp)
                            )
                        }
                    }
                }
            } else {
                // Spacer to maintain layout when nav buttons are hidden
                Spacer(modifier = Modifier.weight(1f))
            }

            // Notification Bell
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clickable(onClick = onNotificationBellClick),
                contentAlignment = Alignment.Center
            ) {
                BadgedBox(
                    badge = {
                        if (unreadNotificationCount > 0) {
                            Badge(
                                containerColor = SapphoError
                            ) {
                                Text(
                                    text = if (unreadNotificationCount > 99) "99+" else unreadNotificationCount.toString(),
                                    color = Color.White,
                                    style = MaterialTheme.typography.labelSmall
                                )
                            }
                        }
                    }
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Notifications,
                        contentDescription = "Notifications",
                        tint = SapphoIconDefault,
                        modifier = Modifier.size(24.dp)
                    )
                }
            }

            // User Avatar
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .background(SapphoInfo)
                    .clickable(onClick = onUserMenuToggle),
                contentAlignment = Alignment.Center
            ) {
                when {
                    // Prefer locally cached avatar file for offline support
                    cachedAvatarFile != null && cachedAvatarFile.exists() -> {
                        AsyncImage(
                            model = cachedAvatarFile,
                            contentDescription = "User Avatar",
                            modifier = Modifier.fillMaxSize(),
                            contentScale = ContentScale.Crop
                        )
                    }
                    // Fall back to network URL if no cached file
                    user?.avatar != null && serverUrl != null -> {
                        // Add timestamp to force fresh load when cache is cleared
                        val avatarUrl = "$serverUrl/api/profile/avatar?v=${user.avatar.hashCode()}&t=${System.currentTimeMillis()}"
                        AsyncImage(
                            model = coil.request.ImageRequest.Builder(androidx.compose.ui.platform.LocalContext.current)
                                .data(avatarUrl)
                                .diskCachePolicy(coil.request.CachePolicy.DISABLED)
                                .memoryCachePolicy(coil.request.CachePolicy.DISABLED)
                                .crossfade(false)
                                .build(),
                            contentDescription = "User Avatar",
                            modifier = Modifier.fillMaxSize(),
                            contentScale = ContentScale.Crop
                        )
                    }
                    // Show initial letter if no avatar
                    else -> {
                        Text(
                            text = user?.username?.first()?.uppercaseChar()?.toString() ?: "U",
                            color = Color.White,
                            style = MaterialTheme.typography.titleLarge
                        )
                    }
                }
            }
        }
        }

        // Dropdown Menu - positioned absolutely in the top right
        if (showUserMenu) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .offset(x = (-20).dp, y = 65.dp)
                    .width(200.dp)
                    .background(
                        color = SapphoSurface,
                        shape = RoundedCornerShape(8.dp)
                    )
                    .border(
                        width = 1.dp,
                        color = SapphoSurfaceBorder,
                        shape = RoundedCornerShape(8.dp)
                    )
                    .padding(8.dp)
            ) {
                Column {
                    UserMenuItem(
                        icon = Icons.Default.Person,
                        text = "Profile",
                        onClick = onProfileClick
                    )
                    UserMenuItem(
                        icon = Icons.Default.Download,
                        text = if (downloadCount > 0) "Downloads ($downloadCount)" else "Downloads",
                        onClick = onDownloadsClick
                    )
                    if (user?.isAdmin == 1) {
                        UserMenuItem(
                            icon = Icons.Default.AdminPanelSettings,
                            text = "Admin",
                            onClick = onAdminClick
                        )
                    }
                    UserMenuItem(
                        icon = Icons.AutoMirrored.Filled.ExitToApp,
                        text = "Logout",
                        onClick = onLogout
                    )

                    // Version info at the bottom
                    Spacer(modifier = Modifier.height(8.dp))
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 4.dp)
                    ) {
                        Column {
                            Text(
                                text = "App v$appVersion",
                                color = SapphoTextMuted,
                                style = MaterialTheme.typography.labelSmall
                            )
                            if (serverVersion != null) {
                                Text(
                                    text = "Server v$serverVersion",
                                    color = SapphoTextMuted,
                                    style = MaterialTheme.typography.labelSmall
                                )
                            }
                        }
                    }
                }
            }
        }

        // Notification Panel
        if (showNotificationPanel) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .offset(x = (-20).dp, y = 65.dp)
            ) {
                NotificationPanel(
                    notifications = notifications,
                    state = bellState,
                    onDismiss = onDismissNotificationPanel,
                    onMarkAllRead = onMarkAllNotificationsRead,
                    onNotificationClick = onNotificationClick
                )
            }
        }
    }
}

@Composable
fun UserMenuItem(
    icon: ImageVector,
    text: String,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(12.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = icon,
            contentDescription = text,
            tint = SapphoIconDefault,
            modifier = Modifier.size(18.dp)
        )
        Text(
            text = text,
            color = SapphoTextLight,
            style = MaterialTheme.typography.bodyMedium
        )
    }
}

/**
 * Navigation Rail for tablet/landscape layouts
 */
@Composable
fun SapphoNavigationRail(
    navController: NavHostController,
    modifier: Modifier = Modifier
) {
    val navBackStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = navBackStackEntry?.destination?.route

    NavigationRail(
        modifier = modifier
            .fillMaxHeight()
            .background(SapphoSurface),
        containerColor = SapphoSurface,
        contentColor = SapphoText
    ) {
        Spacer(modifier = Modifier.height(16.dp))

        // Navigation items
        val navItems = listOf(
            Triple(Screen.Home, Icons.Default.Home, "Home"),
            Triple(Screen.Library, Icons.AutoMirrored.Filled.MenuBook, "Library"),
            Triple(Screen.Search, Icons.Default.Search, "Search")
        )

        navItems.forEach { (screen, icon, label) ->
            val route = when (screen) {
                Screen.Library -> Screen.Library.baseRoute
                else -> screen.route
            }
            val isSelected = when (screen) {
                Screen.Library -> currentRoute?.startsWith("library") == true
                else -> currentRoute == screen.route
            }

            NavigationRailItem(
                selected = isSelected,
                onClick = {
                    navController.navigate(route) {
                        popUpTo(Screen.Home.route) { saveState = false }
                        launchSingleTop = true
                    }
                },
                icon = {
                    Icon(
                        imageVector = icon,
                        contentDescription = label,
                        modifier = Modifier.size(24.dp)
                    )
                },
                label = { Text(label, style = MaterialTheme.typography.labelSmall) },
                colors = NavigationRailItemDefaults.colors(
                    selectedIconColor = SapphoInfo,
                    selectedTextColor = SapphoInfo,
                    unselectedIconColor = SapphoIconDefault,
                    unselectedTextColor = SapphoTextMuted,
                    indicatorColor = SapphoInfo.copy(alpha = 0.15f)
                )
            )
        }
    }
}

