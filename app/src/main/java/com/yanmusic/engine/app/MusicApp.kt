package com.yanmusic.engine.app

import android.app.Activity
import android.graphics.BitmapFactory
import android.content.ContextWrapper
import android.util.Base64
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.view.WindowCompat
import androidx.lifecycle.viewmodel.compose.viewModel
import com.yanmusic.engine.demo.BuildConfig
import com.yanmusic.engine.demo.R
import com.yanmusic.engine.ui.theme.YanMusicTheme
import com.yanmusic.engine.ui.theme.YanShape
import com.yanmusic.engine.ui.theme.YanTheme

internal val DefaultAccent = Color(0xFF0071E3)

/** 歌单写操作上下文：由 [MusicApp] 根部注入，供各处歌曲操作弹窗与歌单详情复用。 */
internal data class PlaylistActionContext(
    val userPlaylists: UserPlaylistManager,
    val authState: AuthUiState,
)

internal val LocalPlaylistActions = compositionLocalOf<PlaylistActionContext?> { null }

internal enum class MusicTab(val label: String, val icon: ImageVector) {
    Home("为您推荐", Icons.Rounded.AutoAwesome),
    Explore("探索发现", Icons.Rounded.Explore),
    Search("搜索", Icons.Rounded.Search),
    Library("我的乐库", Icons.Rounded.LibraryMusic),
    Me("我的", Icons.Rounded.Person),
}

@Composable
fun MusicApp(
    manager: PlaybackManager,
    auth: AuthManager,
    explore: ExploreManager,
    fm: PersonalFmController,
    favorites: FavoritesManager,
    artist: ArtistManager,
    cloud: CloudManager,
    listenTogether: ListenTogetherManager,
    home: HomeManager,
    search: SearchManager,
    userPlaylists: UserPlaylistManager,
    darkTheme: Boolean,
    themeMode: ThemeMode,
    catalog: CatalogViewModel = viewModel { CatalogViewModel(auth) },
    onImportLocal: () -> Unit,
    onPickCloudUpload: () -> Unit,
    phonePreview: Boolean = false,
    notificationsEnabled: Boolean,
    notificationPermissionMissing: Boolean,
    notificationPrompted: Boolean,
    onRequestNotificationPermission: () -> Unit,
    onDismissNotificationPrompt: () -> Unit,
    onOpenNotificationSettings: () -> Unit,
    onExportDiagnostics: () -> Unit,
) {
    val reducedMotion = LocalReduceMotion.current
    val state by manager.state.collectAsState()
    val library by manager.library.collectAsState()
    val authState by auth.state.collectAsState()
    val artistState by artist.state.collectAsState()
    var tab by rememberSaveable { mutableStateOf(MusicTab.Home) }
    var showPlayer by rememberSaveable { mutableStateOf(false) }
    var showNotificationPrompt by rememberSaveable { mutableStateOf(false) }
    var showLogin by rememberSaveable { mutableStateOf(false) }
    var showDiagnostics by rememberSaveable { mutableStateOf(false) }
    var showPurchased by rememberSaveable { mutableStateOf(false) }
    var showSettings by rememberSaveable { mutableStateOf(false) }
    var libraryPage by rememberSaveable { mutableStateOf("hub") }
    var openedMv by remember { mutableStateOf<SearchMv?>(null) }
    val accentMode by manager.accentMode.collectAsState()
    val accentPresetId by manager.accentPresetId.collectAsState()
    val accentCustomColor by manager.accentCustomColor.collectAsState()
    val globalAccent by manager.globalAccent.collectAsState()
    val globalFont by manager.globalFont.collectAsState()
    var coverAccent by remember { mutableStateOf(DefaultAccent) }
    val coverUrl = state.current?.coverUrl.orEmpty()

    LaunchedEffect(coverUrl) {
        coverAccent = extractAccentFromCover(coverUrl) ?: DefaultAccent
    }
    val playbackAccent = AccentSettings.resolveAccent(
        mode = accentMode,
        presetId = accentPresetId,
        customColor = accentCustomColor,
        coverColor = coverAccent,
    )
    val accent = if (globalAccent) playbackAccent else DefaultAccent
    val appFontFamily = AppFont.fromKey(globalFont).family()
    LaunchedEffect(state.current == null && showPlayer) {
        if (state.current == null) showPlayer = false
    }
    LaunchedEffect(
        notificationPermissionMissing,
        notificationPrompted,
        state.isPlaying || state.isBuffering,
    ) {
        showNotificationPrompt = notificationPermissionMissing &&
            !notificationPrompted &&
            (state.isPlaying || state.isBuffering)
    }
    LaunchedEffect(showLogin, authState.session?.userId) {
        if (showLogin && authState.session != null) {
            showLogin = false
            auth.cancelQrLogin()
            auth.cancelLogin()
        }
    }
    SystemBarsAppearance(darkTheme)

    YanMusicTheme(darkTheme = darkTheme, accent = accent, fontFamily = appFontFamily) {
        val palette = YanTheme.palette
        CompositionLocalProvider(
            LocalPlaylistActions provides PlaylistActionContext(userPlaylists, authState),
        ) {
        BackHandler(
            enabled = !showLogin && (
                showPlayer || showPurchased || tab != MusicTab.Home || catalog.openedPlaylist != null ||
                    (tab == MusicTab.Library && libraryPage != "hub") || authState.albumDetail.album != null ||
                    artistState.artistId.isNotBlank() || showSettings || openedMv != null
                ),
        ) {
            when {
                showPlayer -> showPlayer = false
                showSettings -> showSettings = false
                openedMv != null -> openedMv = null
                showPurchased -> showPurchased = false
                artistState.artistId.isNotBlank() -> artist.closeArtist()
                tab == MusicTab.Library && libraryPage != "hub" -> libraryPage = "hub"
                authState.albumDetail.album != null -> auth.closeAlbum()
                catalog.openedPlaylist != null -> catalog.closePlaylist()
                else -> tab = MusicTab.Home
            }
        }
        Box(modifier = Modifier.fillMaxSize().background(palette.background)) {
            YanBackdrop(
                accent = accent,
                darkTheme = darkTheme,
                modifier = Modifier.matchParentSize(),
            )
            AnimatedContent(
                targetState = showPlayer && state.current != null,
                transitionSpec = {
                    fadeIn(tween(if (reducedMotion) 0 else 240)) togetherWith
                        fadeOut(tween(if (reducedMotion) 0 else 180))
                },
                label = "playerRoute",
            ) { playerOpen ->
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
                    Box(
                        modifier = if (phonePreview) {
                            Modifier.fillMaxHeight().width(412.dp).background(palette.background)
                        } else {
                            Modifier.fillMaxSize()
                        },
                    ) {
                        if (playerOpen) {
                            YanMusicTheme(darkTheme = darkTheme, accent = playbackAccent) {
                                PlayerScreen(
                                    state = state,
                                    library = library,
                                    manager = manager,
                                    accent = playbackAccent,
                                    coverAccent = coverAccent,
                                    onBack = { showPlayer = false },
                                )
                            }
                        } else {
                            RegularShell(
                                state = state,
                                library = library,
                                manager = manager,
                                explore = explore,
                                fm = fm,
                                favorites = favorites,
                                cloud = cloud,
                                listenTogether = listenTogether,
                                home = home,
                                search = search,
                                userPlaylists = userPlaylists,
                                catalog = catalog,
                                tab = tab,
                                onSelectTab = { selected ->
                                    catalog.closePlaylist()
                                    showPurchased = false
                                    libraryPage = "hub"
                                    tab = selected
                                },
                                darkTheme = darkTheme,
                                themeMode = themeMode,
                                playbackAccent = playbackAccent,
                                globalAccent = globalAccent,
                                onOpenPlayer = { showPlayer = true },
                                onOpenArtist = { artistId -> artist.openArtist(artistId) },
                                onImportLocal = onImportLocal,
                                onPickCloudUpload = onPickCloudUpload,
                                notificationsEnabled = notificationsEnabled,
                                onOpenNotificationSettings = onOpenNotificationSettings,
                                authState = authState,
                                onLogin = {
                                    auth.clearLoginForm()
                                    showLogin = true
                                },
                                onLogout = { auth.logout() },
                                onSwitchAccount = {
                                    auth.logout()
                                    showLogin = true
                                },
                                onRefreshProfile = { auth.refreshProfile() },
                                onClaimVip = { auth.claimDailyVip() },
                                onUpgradeVip = { auth.upgradeToConceptVip() },
                                onSetAutoReceiveVip = { auth.setAutoReceiveVip(it) },
                                onOpenDiagnostics = { showDiagnostics = true },
                                onOpenSettings = { showSettings = true },
                                onOpenMv = { openedMv = it },
                                purchasedOpen = showPurchased,
                                onOpenPurchased = { showPurchased = true },
                                onClosePurchased = { showPurchased = false },
                                onLoadPurchasedSongs = { force -> auth.loadPurchasedSongs(force) },
                                onLoadMorePurchasedSongs = { auth.loadMorePurchasedSongs() },
                                onLoadPurchasedAlbums = { force -> auth.loadPurchasedAlbums(force) },
                                onLoadMorePurchasedAlbums = { auth.loadMorePurchasedAlbums() },
                                onOpenAlbum = { album -> auth.openAlbum(album) },
                                onCloseAlbum = { auth.closeAlbum() },
                                onLoadMoreAlbumSongs = { auth.loadMoreAlbumSongs() },
                                libraryPage = libraryPage,
                                onOpenLibraryPage = { libraryPage = it },
                            )
                        }
                    }
                }
            }
            if (showSettings && !showPlayer) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(palette.background)
                        .windowInsetsPadding(WindowInsets.safeDrawing),
                ) {
                    SettingsScreen(
                        manager = manager,
                        themeMode = themeMode,
                        horizontalPadding = 16.dp,
                        notificationsEnabled = notificationsEnabled,
                        onOpenNotificationSettings = onOpenNotificationSettings,
                        onImportLocal = onImportLocal,
                        authState = authState,
                        onSetAutoReceiveVip = { auth.setAutoReceiveVip(it) },
                        onOpenDiagnostics = { showDiagnostics = true },
                        onBack = { showSettings = false },
                    )
                }
            }
            openedMv?.let { mv ->
                // 设置页打开时隐藏 MV 详情覆盖层，避免设置页被压在下面无法交互。
                if (!showPlayer && !showSettings) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(palette.background)
                            .windowInsetsPadding(WindowInsets.safeDrawing),
                    ) {
                        MvPlayerScreen(
                            mv = mv,
                            auth = auth,
                            manager = manager,
                            horizontalPadding = 16.dp,
                            onBack = { openedMv = null },
                        )
                    }
                }
            }
            if (artistState.artistId.isNotBlank() && !showPlayer && !showSettings) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(palette.background)
                        .windowInsetsPadding(WindowInsets.safeDrawing),
                ) {
                    ArtistScreen(
                        artist = artist,
                        authState = authState,
                        playerState = state,
                        playback = manager,
                        horizontalPadding = 16.dp,
                        onOpenPlayer = { showPlayer = true },
                        onLogin = {
                            auth.clearLoginForm()
                            showLogin = true
                        },
                        onBack = { artist.closeArtist() },
                    )
                }
            }
            if (showNotificationPrompt) {
                NotificationPermissionDialog(
                    onAllow = {
                        showNotificationPrompt = false
                        onRequestNotificationPermission()
                    },
                    onDismiss = {
                        showNotificationPrompt = false
                        onDismissNotificationPrompt()
                    },
                )
            }
            if (showLogin) {
                YanLoginScreen(
                    auth = auth,
                    authState = authState,
                    onDismiss = {
                        showLogin = false
                        auth.cancelQrLogin()
                        auth.cancelLogin()
                    },
                )
            }
            if (showDiagnostics) {
                DiagnosticsDialog(
                    manager = manager,
                    state = state,
                    onDismiss = { showDiagnostics = false },
                    onExport = onExportDiagnostics,
                )
            }
        }
        }
    }
}

@Composable
private fun SystemBarsAppearance(darkTheme: Boolean) {
    val view = LocalView.current
    SideEffect {
        val activity = generateSequence(view.context as ContextWrapper?) { it.baseContext as? ContextWrapper }
            .filterIsInstance<Activity>()
            .firstOrNull() ?: return@SideEffect
        val controller = WindowCompat.getInsetsController(activity.window, view)
        controller.isAppearanceLightStatusBars = !darkTheme
        controller.isAppearanceLightNavigationBars = !darkTheme
    }
}

@Composable
private fun RegularShell(
    state: PlayerSnapshot,
    library: LibrarySnapshot,
    manager: PlaybackManager,
    explore: ExploreManager,
    fm: PersonalFmController,
    favorites: FavoritesManager,
    cloud: CloudManager,
    listenTogether: ListenTogetherManager,
    home: HomeManager,
    search: SearchManager,
    userPlaylists: UserPlaylistManager,
    catalog: CatalogViewModel,
    tab: MusicTab,
    onSelectTab: (MusicTab) -> Unit,
    darkTheme: Boolean,
    themeMode: ThemeMode,
    playbackAccent: Color,
    globalAccent: Boolean,
    onOpenPlayer: () -> Unit,
    onOpenArtist: (String) -> Unit,
    onImportLocal: () -> Unit,
    onPickCloudUpload: () -> Unit,
    notificationsEnabled: Boolean,
    onOpenNotificationSettings: () -> Unit,
    authState: AuthUiState,
    onLogin: () -> Unit,
    onLogout: () -> Unit,
    onSwitchAccount: () -> Unit,
    onRefreshProfile: () -> Unit,
    onClaimVip: () -> Unit,
    onUpgradeVip: () -> Unit,
    onSetAutoReceiveVip: (Boolean) -> Unit,
    onOpenDiagnostics: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenMv: (SearchMv) -> Unit,
    purchasedOpen: Boolean,
    onOpenPurchased: () -> Unit,
    onClosePurchased: () -> Unit,
    onLoadPurchasedSongs: (Boolean) -> Unit,
    onLoadMorePurchasedSongs: () -> Unit,
    onLoadPurchasedAlbums: (Boolean) -> Unit,
    onLoadMorePurchasedAlbums: () -> Unit,
    onOpenAlbum: (PurchasedAlbum) -> Unit,
    onCloseAlbum: () -> Unit,
    onLoadMoreAlbumSongs: () -> Unit,
    libraryPage: String,
    onOpenLibraryPage: (String) -> Unit,
) {
    val reducedMotion = LocalReduceMotion.current
    val pageOffsetPx = with(androidx.compose.ui.platform.LocalDensity.current) {
        YanMotion.PAGE_OFFSET_DP.dp.roundToPx()
    }
    Box(modifier = Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) {
        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
            val expanded = maxWidth >= 840.dp
            val medium = maxWidth >= 600.dp && !expanded
            val columns = when {
                maxWidth >= 1180.dp -> 4
                maxWidth >= 840.dp -> 3
                maxWidth >= 600.dp -> 3
                else -> 2
            }
            val horizontal = when {
                expanded -> 32.dp
                medium -> 24.dp
                else -> 16.dp
            }
            val playlistSortOrder by manager.playlistSortOrder.collectAsState()
            Row(modifier = Modifier.fillMaxSize()) {
                when {
                    expanded -> YanSidebar(
                        selected = tab,
                        onSelect = onSelectTab,
                        authState = authState,
                        userPlaylists = userPlaylists,
                        catalog = catalog,
                        playlistSortOrder = playlistSortOrder,
                        onChangePlaylistSortOrder = { manager.setPlaylistSortOrder(it) },
                        onOpenSettings = onOpenSettings,
                        onOpenLogin = onLogin,
                        onOpenProfile = { onSelectTab(MusicTab.Me) },
                    )
                    medium -> YanNavRail(selected = tab, onSelect = onSelectTab)
                }
                Column(modifier = Modifier.weight(1f).fillMaxHeight()) {
                    Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                        if (purchasedOpen) {
                            PurchasedScreen(
                                authState = authState,
                                state = state,
                                manager = manager,
                                horizontalPadding = horizontal,
                                columns = columns,
                                onBack = onClosePurchased,
                                onOpenPlayer = onOpenPlayer,
                                onLogin = onLogin,
                                onRefreshProfile = onRefreshProfile,
                                onLoadSongs = onLoadPurchasedSongs,
                                onLoadMoreSongs = onLoadMorePurchasedSongs,
                                onLoadAlbums = onLoadPurchasedAlbums,
                                onLoadMoreAlbums = onLoadMorePurchasedAlbums,
                                onOpenAlbum = onOpenAlbum,
                                onCloseAlbum = onCloseAlbum,
                                onLoadMoreAlbumSongs = onLoadMoreAlbumSongs,
                            )
                        } else AnimatedContent(
                            targetState = tab,
                            transitionSpec = {
                                // 桌面 --page-transition：0.45s ease-out，淡入 + 上移 6dp
                                val d = if (reducedMotion) 0 else YanMotion.PAGE_MS
                                (fadeIn(tween(d, easing = YanMotion.Easing)) +
                                    slideInVertically(tween(d, easing = YanMotion.Easing)) { pageOffsetPx }) togetherWith
                                    fadeOut(tween(if (reducedMotion) 0 else 180, easing = YanMotion.Easing))
                            },
                            label = "tabContent",
                        ) { currentTab ->
                            when (currentTab) {
                                MusicTab.Home -> HomeScreen(
                                    catalog = catalog,
                                    home = home,
                                    state = state,
                                    manager = manager,
                                    columns = columns,
                                    horizontalPadding = horizontal,
                                    onOpenPlayer = onOpenPlayer,
                                    onOpenSearch = { onSelectTab(MusicTab.Search) },
                                    nickname = authState.session?.nickname.orEmpty(),
                                )
                                MusicTab.Explore -> ExploreScreen(
                                    explore = explore,
                                    catalog = catalog,
                                    state = state,
                                    manager = manager,
                                    horizontalPadding = horizontal,
                                    columns = columns,
                                    onOpenPlayer = onOpenPlayer,
                                    authState = authState,
                                    onOpenAlbum = onOpenAlbum,
                                    onCloseAlbum = onCloseAlbum,
                                    onLoadMoreAlbumSongs = onLoadMoreAlbumSongs,
                                    onOpenArtist = onOpenArtist,
                                )
                                MusicTab.Search -> SearchScreen(
                                    search = search,
                                    catalog = catalog,
                                    state = state,
                                    manager = manager,
                                    horizontalPadding = horizontal,
                                    columns = columns,
                                    onOpenPlayer = onOpenPlayer,
                                    authState = authState,
                                    onOpenAlbum = onOpenAlbum,
                                    onCloseAlbum = onCloseAlbum,
                                    onLoadMoreAlbumSongs = onLoadMoreAlbumSongs,
                                    onOpenArtist = onOpenArtist,
                                    onOpenMv = onOpenMv,
                                )
                                MusicTab.Library -> when (libraryPage) {
                                    "fm" -> PersonalFmScreen(
                                        fm = fm,
                                        authState = authState,
                                        playerState = state,
                                        playback = manager,
                                        horizontalPadding = horizontal,
                                        onOpenPlayer = onOpenPlayer,
                                        onLogin = onLogin,
                                        onBack = { onOpenLibraryPage("hub") },
                                    )
                                    "favorites" -> FavoritesScreen(
                                        library = library,
                                        state = state,
                                        manager = manager,
                                        horizontalPadding = horizontal,
                                        onOpenPlayer = onOpenPlayer,
                                        onBrowse = { onSelectTab(MusicTab.Home) },
                                        onBack = { onOpenLibraryPage("hub") },
                                        favorites = favorites,
                                        authState = authState,
                                        onLogin = onLogin,
                                        onOpenAlbum = onOpenAlbum,
                                        onCloseAlbum = onCloseAlbum,
                                        onLoadMoreAlbumSongs = onLoadMoreAlbumSongs,
                                        onOpenArtist = onOpenArtist,
                                    )
                                    "cloud" -> CloudScreen(
                                        cloud = cloud,
                                        authState = authState,
                                        playerState = state,
                                        playback = manager,
                                        horizontalPadding = horizontal,
                                        onLogin = onLogin,
                                        onOpenPlayer = onOpenPlayer,
                                        onPickUpload = onPickCloudUpload,
                                        onBack = { onOpenLibraryPage("hub") },
                                    )
                                    "listenTogether" -> ListenTogetherScreen(
                                        listen = listenTogether,
                                        authState = authState,
                                        playerState = state,
                                        horizontalPadding = horizontal,
                                        onLogin = onLogin,
                                        onBack = { onOpenLibraryPage("hub") },
                                    )
                                    "history" -> HistoryScreen(
                                        library = library,
                                        state = state,
                                        manager = manager,
                                        horizontalPadding = horizontal,
                                        onOpenPlayer = onOpenPlayer,
                                        onBrowse = { onSelectTab(MusicTab.Home) },
                                        onBack = { onOpenLibraryPage("hub") },
                                    )
                                    "journal" -> JournalScreen(
                                        manager = manager,
                                        horizontalPadding = horizontal,
                                        onBack = { onOpenLibraryPage("hub") },
                                    )
                                    else -> LibraryHubScreen(
                                        library = library,
                                        horizontalPadding = horizontal,
                                        onOpenFavorites = { onOpenLibraryPage("favorites") },
                                        onOpenHistory = { onOpenLibraryPage("history") },
                                        onOpenPurchased = onOpenPurchased,
                                        onOpenFm = { onOpenLibraryPage("fm") },
                                        onOpenCloud = { onOpenLibraryPage("cloud") },
                                        onOpenListenTogether = { onOpenLibraryPage("listenTogether") },
                                        onOpenJournal = { onOpenLibraryPage("journal") },
                                    )
                                }
                                MusicTab.Me -> MeScreen(
                                    manager = manager,
                                    state = state,
                                    library = library,
                                    darkTheme = darkTheme,
                                    themeMode = themeMode,
                                    horizontalPadding = horizontal,
                                    onImportLocal = onImportLocal,
                                    notificationsEnabled = notificationsEnabled,
                                    onOpenNotificationSettings = onOpenNotificationSettings,
                                    authState = authState,
                                    onLogin = onLogin,
                                    onLogout = onLogout,
                                    onSwitchAccount = onSwitchAccount,
                                    onRefreshProfile = onRefreshProfile,
                                    onClaimVip = onClaimVip,
                                    onUpgradeVip = onUpgradeVip,
                                    onSetAutoReceiveVip = onSetAutoReceiveVip,
                                    onOpenDiagnostics = onOpenDiagnostics,
                                    onOpenPurchased = onOpenPurchased,
                                )
                            }
                        }
                    }
                    AnimatedVisibility(
                        visible = state.current != null,
                        enter = slideInVertically(tween(if (reducedMotion) 0 else 260)) { it / 2 } +
                            fadeIn(tween(if (reducedMotion) 0 else 200)),
                        exit = slideOutVertically(tween(if (reducedMotion) 0 else 220)) { it / 2 } +
                            fadeOut(tween(if (reducedMotion) 0 else 160)),
                    ) {
                        val miniPlayer: @Composable () -> Unit = {
                            state.current?.let { current ->
                                YanMiniPlayerBar(
                                    state = state,
                                    current = current,
                                    compact = !expanded,
                                    onOpen = onOpenPlayer,
                                    onToggle = { manager.userTogglePlayback() },
                                    onNext = { manager.next() },
                                    modifier = Modifier.padding(
                                        start = if (expanded) 32.dp else if (medium) 24.dp else 8.dp,
                                        end = if (expanded) 32.dp else if (medium) 24.dp else 8.dp,
                                        top = 2.dp,
                                        bottom = if (expanded) 8.dp else 4.dp,
                                    ),
                                )
                            }
                        }
                        if (globalAccent) {
                            miniPlayer()
                        } else {
                            YanMusicTheme(darkTheme = darkTheme, accent = playbackAccent) {
                                miniPlayer()
                            }
                        }
                    }
                    if (!expanded) {
                        YanBottomDock(
                            selected = tab,
                            onSelect = onSelectTab,
                            modifier = Modifier.padding(
                                start = if (medium) 24.dp else 8.dp,
                                end = if (medium) 24.dp else 8.dp,
                                top = 2.dp,
                                bottom = 4.dp,
                            ),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun YanBackdrop(accent: Color, darkTheme: Boolean, modifier: Modifier = Modifier) {
    val palette = YanTheme.palette
    // 桌面端的氛围色在移动端保留为静态渐变，避免持续重绘。
    val pulse = 1f
    Canvas(modifier = modifier.background(palette.background)) {
        val radius = size.maxDimension * 0.62f
        val accentAlpha = (if (darkTheme) 0.22f else 0.20f) * pulse
        drawCircle(
            brush = Brush.radialGradient(
                listOf(accent.copy(alpha = accentAlpha), Color.Transparent),
                center = Offset(size.width * 0.82f, size.height * 0.02f),
                radius = radius,
            ),
            radius = radius,
            center = Offset(size.width * 0.82f, size.height * 0.02f),
        )
        drawCircle(
            brush = Brush.radialGradient(
                listOf(palette.secondary.copy(alpha = (if (darkTheme) 0.10f else 0.14f) * pulse), Color.Transparent),
                center = Offset(size.width * 0.18f, size.height * 0.14f),
                radius = radius * 0.72f,
            ),
            radius = radius * 0.72f,
            center = Offset(size.width * 0.18f, size.height * 0.14f),
        )
    }
}

@Composable
private fun YanSidebar(
    selected: MusicTab,
    onSelect: (MusicTab) -> Unit,
    authState: AuthUiState,
    userPlaylists: UserPlaylistManager,
    catalog: CatalogViewModel,
    playlistSortOrder: PlaylistSortOrder,
    onChangePlaylistSortOrder: (PlaylistSortOrder) -> Unit,
    onOpenSettings: () -> Unit,
    onOpenLogin: () -> Unit,
    onOpenProfile: () -> Unit,
) {
    val palette = YanTheme.palette
    val session = authState.session
    val playlistState by userPlaylists.state.collectAsState()
    var playlistTab by rememberSaveable { mutableStateOf(0) }
    var showCreateDialog by remember { mutableStateOf(false) }
    var pendingRemove by remember { mutableStateOf<UserPlaylistEntry?>(null) }
    var showSortMenu by remember { mutableStateOf(false) }
    LaunchedEffect(session?.userId) {
        val userId = session?.userId ?: 0L
        if (userId > 0L) userPlaylists.load(userId)
    }
    Column(
        modifier = Modifier
            .fillMaxHeight()
            .width(228.dp)
            .background(palette.chrome.copy(alpha = 0.86f))
            .border(BorderStroke(1.dp, palette.border.copy(alpha = 0.55f)))
            .padding(horizontal = 14.dp, vertical = 18.dp),
    ) {
        Row(modifier = Modifier.padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            BrandMark(size = 32.dp)
            Spacer(Modifier.width(9.dp))
            Column {
                Text(
                    text = "YanMusic",
                    color = palette.textPrimary,
                    fontSize = 19.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = (-0.4).sp,
                )
                Text("移动端 · 预览版", color = palette.textTertiary, fontSize = 10.sp)
            }
        }
        Spacer(Modifier.height(8.dp))
        SidebarAccountCard(
            authState = authState,
            onOpenSettings = onOpenSettings,
            onOpenLogin = onOpenLogin,
            onOpenProfile = onOpenProfile,
        )
        SidebarSectionLabel("发现音乐")
        SidebarNavItem(MusicTab.Home, selected, onSelect)
        SidebarNavItem(MusicTab.Explore, selected, onSelect)
        SidebarNavItem(MusicTab.Search, selected, onSelect)
        SidebarSectionLabel("我的乐库")
        SidebarNavItem(MusicTab.Library, selected, onSelect)
        SidebarNavItem(MusicTab.Me, selected, onSelect)
        Row(
            modifier = Modifier.fillMaxWidth().padding(start = 12.dp, end = 4.dp, top = 8.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "我的歌单",
                color = palette.textTertiary,
                fontSize = 10.5.sp,
                fontWeight = FontWeight.Medium,
                letterSpacing = 1.1.sp,
                modifier = Modifier.weight(1f),
            )
            if (session != null) {
                Box {
                    Box(
                        modifier = Modifier
                            .size(24.dp)
                            .clip(CircleShape)
                            .clickable { showSortMenu = true },
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = TablerIcons.ArrowsSort,
                            contentDescription = "歌单排序",
                            tint = if (playlistSortOrder != PlaylistSortOrder.DEFAULT) {
                                palette.accent
                            } else {
                                palette.textTertiary
                            },
                            modifier = Modifier.size(15.dp),
                        )
                    }
                    DropdownMenu(
                        expanded = showSortMenu,
                        onDismissRequest = { showSortMenu = false },
                        containerColor = palette.card,
                    ) {
                        Text(
                            text = "排序方式",
                            color = palette.textTertiary,
                            fontSize = 10.5.sp,
                            fontWeight = FontWeight.Medium,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
                        )
                        PlaylistSortOrder.entries.forEachIndexed { index, order ->
                            if (index == 1 || index == 3) {
                                HorizontalDivider(color = palette.border.copy(alpha = 0.5f))
                            }
                            val active = playlistSortOrder == order
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        showSortMenu = false
                                        onChangePlaylistSortOrder(order)
                                    }
                                    .padding(horizontal = 14.dp, vertical = 9.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = order.label,
                                    color = if (active) palette.accent else palette.textPrimary,
                                    fontSize = 12.5.sp,
                                    fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                                    modifier = Modifier.weight(1f),
                                )
                                if (active) {
                                    Icon(
                                        imageVector = TablerIcons.Check,
                                        contentDescription = null,
                                        tint = palette.accent,
                                        modifier = Modifier.size(14.dp),
                                    )
                                }
                            }
                        }
                    }
                }
                if (playlistTab == 0) {
                    Box(
                        modifier = Modifier
                            .size(24.dp)
                            .clip(CircleShape)
                            .clickable { showCreateDialog = true },
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Add,
                            contentDescription = "新建歌单",
                            tint = palette.textTertiary,
                            modifier = Modifier.size(16.dp),
                        )
                    }
                }
                Box(
                    modifier = Modifier
                        .size(24.dp)
                        .clip(CircleShape)
                        .clickable { userPlaylists.load(session.userId, force = true) },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Refresh,
                        contentDescription = "刷新歌单",
                        tint = palette.textTertiary,
                        modifier = Modifier.size(15.dp),
                    )
                }
            }
        }
        if (session == null) {
            Text(
                text = "登录同步云端歌单",
                color = palette.textTertiary,
                fontSize = 11.5.sp,
                lineHeight = 16.sp,
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
            )
            Spacer(Modifier.weight(1f))
        } else {
            Row(
                modifier = Modifier.fillMaxWidth().padding(start = 8.dp, end = 8.dp, bottom = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                listOf("自建歌单" to 0, "收藏歌单" to 1).forEach { (label, index) ->
                    val active = playlistTab == index
                    Text(
                        text = label,
                        color = if (active) palette.accent else palette.textSecondary,
                        fontSize = 11.5.sp,
                        fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                        modifier = Modifier
                            .clip(RoundedCornerShape(9.dp))
                            .background(if (active) palette.accentSoft else Color.Transparent)
                            .clickable { playlistTab = index }
                            .padding(horizontal = 10.dp, vertical = 4.dp),
                    )
                }
            }
            val entries = if (playlistTab == 0) {
                UserPlaylistProtocol.sortCreated(playlistState.created, playlistSortOrder)
            } else {
                UserPlaylistProtocol.sortFavorited(playlistState.favorited, playlistSortOrder)
            }
            Box(modifier = Modifier.fillMaxWidth().weight(1f)) {
                when {
                    playlistState.loading && playlistState.entries.isEmpty() -> CircularProgressIndicator(
                        modifier = Modifier.align(Alignment.Center).size(20.dp),
                        strokeWidth = 2.dp,
                        color = palette.accent,
                    )
                    playlistState.error != null && playlistState.entries.isEmpty() -> Column(
                        modifier = Modifier.align(Alignment.Center).padding(horizontal = 8.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Text(
                            text = playlistState.error.orEmpty(),
                            color = palette.danger,
                            fontSize = 11.sp,
                            lineHeight = 16.sp,
                        )
                        Text(
                            text = "重试",
                            color = palette.accent,
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .clickable { userPlaylists.load(session.userId, force = true) }
                                .padding(horizontal = 8.dp, vertical = 5.dp),
                        )
                    }
                    entries.isEmpty() -> Text(
                        text = if (playlistTab == 0) "暂无自建歌单" else "暂无收藏内容",
                        color = palette.textTertiary,
                        fontSize = 11.5.sp,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
                    )
                    else -> Column(
                        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
                    ) {
                        entries.forEach { entry ->
                            SidebarPlaylistRow(
                                entry = entry,
                                onClick = {
                                    onSelect(MusicTab.Home)
                                    catalog.openPlaylist(entry.toPublicPlaylist())
                                },
                                onRemove = if (entry.canRemove) ({ pendingRemove = entry }) else null,
                            )
                        }
                    }
                }
            }
        }
        Spacer(Modifier.height(6.dp))
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .background(palette.card.copy(alpha = 0.72f))
                .border(1.dp, palette.border.copy(alpha = 0.65f), RoundedCornerShape(14.dp))
                .padding(horizontal = 10.dp, vertical = 8.dp),
        ) {
            Text("YanMusic Mobile", color = palette.textPrimary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
            Text(
                text = "${BuildConfig.VERSION_NAME} · 酷狗单音源",
                color = palette.textTertiary,
                fontSize = 10.5.sp,
                modifier = Modifier.padding(top = 2.dp),
            )
        }
    }
    if (showCreateDialog && session != null) {
        CreatePlaylistDialog(
            userPlaylists = userPlaylists,
            onDismiss = { showCreateDialog = false },
        )
    }
    pendingRemove?.let { entry ->
        if (session != null) {
            RemovePlaylistDialog(
                entry = entry,
                userPlaylists = userPlaylists,
                onDismiss = { pendingRemove = null },
                onRemoved = {
                    if (catalog.openedPlaylist?.listId == entry.listId) catalog.closePlaylist()
                },
            )
        }
    }
}

@Composable
private fun SidebarAccountCard(
    authState: AuthUiState,
    onOpenSettings: () -> Unit,
    onOpenLogin: () -> Unit,
    onOpenProfile: () -> Unit,
) {
    val palette = YanTheme.palette
    val session = authState.session
    val shape = RoundedCornerShape(14.dp)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(palette.card.copy(alpha = 0.72f))
            .border(1.dp, palette.border.copy(alpha = 0.65f), shape)
            .padding(start = 8.dp, end = 2.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (session?.avatarUrl.isNullOrBlank()) {
            Box(
                modifier = Modifier
                    .size(32.dp)
                    .clip(CircleShape)
                    .background(Brush.linearGradient(listOf(palette.accent, palette.secondary))),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = if (session == null) Icons.Rounded.Headphones else Icons.Rounded.Person,
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(18.dp),
                )
            }
        } else {
            CoverArt(
                url = session.avatarUrl,
                title = session.nickname.ifBlank { "酷狗账号" },
                modifier = Modifier.size(32.dp),
                shape = CircleShape,
            )
        }
        Spacer(Modifier.width(8.dp))
        Column(
            modifier = Modifier
                .weight(1f)
                .clip(RoundedCornerShape(8.dp))
                .clickable { if (session == null) onOpenLogin() else onOpenProfile() },
        ) {
            Text(
                text = session?.nickname?.ifBlank { "酷狗账号" } ?: "未登录",
                color = palette.textPrimary,
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = if (session == null) "点击登录" else "Lv.${authState.profile?.level ?: 0} · 查看我的",
                color = palette.textSecondary,
                fontSize = 10.5.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 1.dp),
            )
        }
        IconButton(onClick = onOpenSettings, modifier = Modifier.size(34.dp)) {
            Icon(
                imageVector = Icons.Rounded.Settings,
                contentDescription = "偏好设置",
                tint = palette.textSecondary,
                modifier = Modifier.size(18.dp),
            )
        }
    }
}

@Composable
private fun SidebarPlaylistRow(
    entry: UserPlaylistEntry,
    onClick: () -> Unit,
    onRemove: (() -> Unit)? = null,
) {
    val palette = YanTheme.palette
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 2.dp)
            .clip(RoundedCornerShape(10.dp))
            .yanClickable(pressedScale = 0.98f, onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CoverArt(
            url = entry.coverUrl,
            title = entry.name,
            modifier = Modifier.size(30.dp),
            shape = RoundedCornerShape(8.dp),
        )
        Spacer(Modifier.width(8.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = entry.name,
                color = palette.textPrimary,
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (entry.songCount > 0) {
                Text(
                    text = "${entry.songCount} 首",
                    color = palette.textTertiary,
                    fontSize = 10.sp,
                    maxLines = 1,
                )
            }
        }
        if (onRemove != null) {
            Box(
                modifier = Modifier
                    .size(26.dp)
                    .clip(CircleShape)
                    .clickable(onClick = onRemove),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = TablerIcons.Trash,
                    contentDescription = if (entry.isOwner) "删除歌单" else "取消收藏",
                    tint = palette.textTertiary,
                    modifier = Modifier.size(14.dp),
                )
            }
        }
    }
}

@Composable
private fun SidebarSectionLabel(text: String) {
    val palette = YanTheme.palette
    Text(
        text = text,
        color = palette.textTertiary,
        fontSize = 10.5.sp,
        fontWeight = FontWeight.Medium,
        letterSpacing = 1.1.sp,
        modifier = Modifier.padding(start = 12.dp, top = 12.dp, bottom = 4.dp),
    )
}

@Composable
private fun SidebarNavItem(tab: MusicTab, selected: MusicTab, onSelect: (MusicTab) -> Unit) {
    val palette = YanTheme.palette
    val active = tab == selected
    val reduce = LocalReduceMotion.current
    val spec = tween<Color>(if (reduce) 0 else YanMotion.THEME_MS, easing = YanMotion.Easing)
    val bg by animateColorAsState(if (active) palette.accentSoft else Color.Transparent, spec, label = "navBg")
    val fg by animateColorAsState(if (active) palette.accent else palette.textSecondary, spec, label = "navFg")
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 1.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(bg)
            .yanClickable(pressedScale = YanMotion.PRESS_SCALE_BUTTON) { onSelect(tab) }
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = tab.icon,
            contentDescription = tab.label,
            tint = fg,
            modifier = Modifier.size(20.dp),
        )
        Spacer(Modifier.width(12.dp))
        Text(
            text = tab.label,
            color = fg,
            fontSize = 14.sp,
            fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
        )
    }
}

@Composable
private fun YanNavRail(selected: MusicTab, onSelect: (MusicTab) -> Unit) {
    val palette = YanTheme.palette
    Column(
        modifier = Modifier
            .fillMaxHeight()
            .width(80.dp)
            .background(palette.chrome.copy(alpha = 0.86f))
            .border(BorderStroke(1.dp, palette.border.copy(alpha = 0.55f)))
            .padding(horizontal = 10.dp, vertical = 18.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        BrandMark(size = 40.dp)
        Spacer(Modifier.height(24.dp))
        MusicTab.entries.forEach { tab ->
            val active = tab == selected
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 3.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(if (active) palette.accentSoft else Color.Transparent)
                    .clickable { onSelect(tab) }
                    .padding(vertical = 9.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Icon(
                    imageVector = tab.icon,
                    contentDescription = tab.label,
                    tint = if (active) palette.accent else palette.textTertiary,
                    modifier = Modifier.size(21.dp),
                )
                Text(
                    text = tab.label,
                    color = if (active) palette.accent else palette.textTertiary,
                    fontSize = 10.sp,
                    modifier = Modifier.padding(top = 3.dp),
                )
            }
        }
    }
}

@Composable
private fun BrandMark(size: Dp) {
    // 与桌面端同源的官方图标；源资源见 ADR-015/ADR-017。
    Image(
        painter = painterResource(id = R.drawable.ic_brand_mark),
        contentDescription = "YanMusic",
        modifier = Modifier.size(size),
        contentScale = ContentScale.Fit,
    )
}

@Composable
private fun YanBottomDock(
    selected: MusicTab,
    onSelect: (MusicTab) -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = YanTheme.palette
    val shape = RoundedCornerShape(22.dp)
    Row(
        modifier = modifier
            .fillMaxWidth()
            .shadow(if (palette.isDark) 12.dp else 8.dp, shape, clip = false)
            .clip(shape)
            .background(palette.chrome)
            .border(1.dp, palette.border.copy(alpha = 0.72f), shape)
            .padding(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        MusicTab.entries.forEach { tab ->
            val active = tab == selected
            Column(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(16.dp))
                    .background(if (active) palette.accentSoft else Color.Transparent)
                    .clickable { onSelect(tab) }
                    .padding(vertical = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Icon(
                    imageVector = tab.icon,
                    contentDescription = tab.label,
                    tint = if (active) palette.accent else palette.textTertiary,
                    modifier = Modifier.size(21.dp),
                )
                Text(
                    text = tab.label,
                    color = if (active) palette.accent else palette.textTertiary,
                    fontSize = 10.5.sp,
                    fontWeight = if (active) FontWeight.Medium else FontWeight.Normal,
                    modifier = Modifier.padding(top = 2.dp),
                )
            }
        }
    }
}

@Composable
private fun YanMiniPlayerBar(
    state: PlayerSnapshot,
    current: Track,
    compact: Boolean,
    onOpen: () -> Unit,
    onToggle: () -> Unit,
    onNext: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = YanTheme.palette
    val shape = RoundedCornerShape(18.dp)
    val fraction = if (state.durationMs > 0L) {
        (state.positionMs.toFloat() / state.durationMs.toFloat()).coerceIn(0f, 1f)
    } else {
        0f
    }
    Column(
        modifier = modifier
            .fillMaxWidth()
            .shadow(if (palette.isDark) 14.dp else 10.dp, shape, clip = false)
            .clip(shape)
            .background(palette.chrome)
            .border(1.dp, palette.border.copy(alpha = 0.78f), shape)
            .clickable(onClick = onOpen),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp)
                .height(3.dp),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .fillMaxHeight()
                    .clip(CircleShape)
                    .background(palette.track),
            )
            Box(
                modifier = Modifier
                    .fillMaxWidth(fraction)
                    .fillMaxHeight()
                    .clip(CircleShape)
                    .background(palette.accent),
            )
        }
        Row(
            modifier = Modifier.padding(start = 10.dp, end = 4.dp, top = 7.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            CoverArt(
                url = current.coverUrl,
                title = current.title,
                modifier = Modifier.size(46.dp),
                shape = RoundedCornerShape(11.dp),
            )
            Spacer(Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = current.title,
                    color = palette.accent,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = buildString {
                        append(current.artist)
                        if (!compact && state.streamLabel.isNotBlank()) append("  ·  ${state.streamLabel}")
                        if (state.waitingForNetwork) {
                            append("  ·  等待网络")
                        } else if (state.errorKind != null && !state.isPlaying && !state.isBuffering) {
                            append("  ·  ${state.errorKind.label}")
                        }
                    },
                    color = palette.textSecondary,
                    fontSize = 11.5.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (!compact) {
                Text(
                    // 没有有效流时不能把“音质偏好”当成实际档位展示。
                    text = state.streamLabel.ifBlank { "未取链" },
                    color = palette.accent,
                    fontSize = 10.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(palette.accentSoft)
                        .padding(horizontal = 9.dp, vertical = 4.dp),
                )
                Spacer(Modifier.width(6.dp))
            }
            IconButton(onClick = onToggle, modifier = Modifier.size(42.dp)) {
                if (state.isBuffering || state.waitingForNetwork) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(21.dp),
                        strokeWidth = 2.dp,
                        color = palette.accent,
                    )
                } else if (state.isPlaying) {
                    Icon(
                        imageVector = TablerIcons.Pause,
                        contentDescription = "暂停",
                        tint = palette.textPrimary,
                        modifier = Modifier.size(20.dp),
                    )
                } else {
                    Icon(
                        imageVector = TablerIcons.Play,
                        contentDescription = "播放",
                        tint = palette.textPrimary,
                        modifier = Modifier.size(17.dp).offset(x = 1.dp),
                    )
                }
            }
            IconButton(onClick = onNext, modifier = Modifier.size(40.dp)) {
                Icon(
                    imageVector = TablerIcons.PlayerSkipForward,
                    contentDescription = "下一首",
                    tint = palette.textSecondary,
                    modifier = Modifier.size(24.dp),
                )
            }
        }
    }
}

@Composable
internal fun YanSectionTitle(
    title: String,
    subtitle: String? = null,
    actionLabel: String? = null,
    actionIcon: ImageVector = TablerIcons.Play,
    onAction: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val palette = YanTheme.palette
    Row(
        modifier = modifier.fillMaxWidth().padding(top = 24.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                color = palette.textPrimary,
                fontSize = 20.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = (-0.25).sp,
            )
            if (!subtitle.isNullOrBlank()) {
                Text(
                    text = subtitle,
                    color = palette.textSecondary,
                    fontSize = 12.sp,
                    modifier = Modifier.padding(top = 2.dp),
                )
            }
        }
        if (actionLabel != null && onAction != null) {
            YanPillButton(
                text = actionLabel,
                icon = actionIcon,
                onClick = onAction,
            )
        }
    }
}

@Composable
internal fun YanPillButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    filled: Boolean = true,
    enabled: Boolean = true,
    danger: Boolean = false,
) {
    val palette = YanTheme.palette
    val shape = RoundedCornerShape(11.dp)
    val background = when {
        !enabled -> palette.card.copy(alpha = 0.55f)
        danger -> palette.danger
        filled -> palette.accent
        else -> palette.card.copy(alpha = 0.82f)
    }
    val borderColor = if (enabled && filled) Color.Transparent else palette.border
    val contentColor = when {
        !enabled -> palette.textTertiary
        filled -> Color.White
        else -> palette.textPrimary
    }
    Row(
        modifier = modifier
            .clip(shape)
            .background(background)
            .border(width = 1.dp, color = borderColor, shape = shape)
            .yanClickable(pressedScale = YanMotion.PRESS_SCALE_BUTTON, enabled = enabled, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = contentColor,
                modifier = Modifier.size(15.dp),
            )
            Spacer(Modifier.width(5.dp))
        }
        Text(
            text = text,
            color = contentColor,
            fontSize = 12.5.sp,
            fontWeight = FontWeight.SemiBold,
        )
    }
}

/**
 * 桌面端同款分段页签（`Explore.vue` 顶部 Tab 条）：整条圆角容器 + 选中项白底主色字。
 * 用于探索发现等桌面式横向分类切换；移动端竖屏/触控只做点击区域放大，不改变形态。
 */
@Composable
internal fun YanSegmentedTabs(
    labels: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = YanTheme.palette
    val containerShape = RoundedCornerShape(12.dp)
    val itemShape = RoundedCornerShape(9.dp)
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(containerShape)
            .background(palette.card.copy(alpha = if (palette.isDark) 0.55f else 0.5f))
            .border(1.dp, palette.border.copy(alpha = 0.8f), containerShape)
            .padding(4.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        labels.forEachIndexed { index, label ->
            val selected = index == selectedIndex
            val reduce = LocalReduceMotion.current
            val spec = tween<Color>(if (reduce) 0 else YanMotion.THEME_MS, easing = YanMotion.Easing)
            val bg by animateColorAsState(
                targetValue = when {
                    selected && palette.isDark -> palette.elevated
                    selected -> Color.White
                    else -> Color.Transparent
                },
                animationSpec = spec,
                label = "segBg",
            )
            val fg by animateColorAsState(
                targetValue = if (selected) palette.accent else palette.textSecondary,
                animationSpec = spec,
                label = "segFg",
            )
            Box(
                modifier = Modifier
                    .weight(1f)
                    .clip(itemShape)
                    .background(bg)
                    .yanClickable(pressedScale = YanMotion.PRESS_SCALE_BUTTON) { onSelect(index) }
                    .padding(vertical = 9.dp, horizontal = 4.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = label,
                    color = fg,
                    fontSize = 13.sp,
                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                    maxLines = 1,
                    textAlign = TextAlign.Center,
                )
            }
        }
    }
}

@Composable
internal fun YanChip(
    text: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = YanTheme.palette
    val shape = RoundedCornerShape(999.dp)
    val reduce = LocalReduceMotion.current
    val spec = tween<Color>(if (reduce) 0 else YanMotion.THEME_MS, easing = YanMotion.Easing)
    val bg by animateColorAsState(
        if (selected) palette.accent else palette.card.copy(alpha = 0.76f), spec, label = "chipBg",
    )
    val fg by animateColorAsState(
        if (selected) Color.White else palette.textSecondary, spec, label = "chipFg",
    )
    Text(
        text = text,
        color = fg,
        fontSize = 12.5.sp,
        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
        modifier = modifier
            .clip(shape)
            .background(bg)
            .border(1.dp, if (selected) Color.Transparent else palette.border.copy(alpha = 0.9f), shape)
            .yanClickable(pressedScale = YanMotion.PRESS_SCALE_BUTTON, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 8.dp),
    )
}

@Composable
internal fun YanBadge(text: String, color: Color, filled: Boolean = false) {
    val shape = RoundedCornerShape(5.dp)
    Text(
        text = text,
        color = if (filled) Color.White else color,
        fontSize = 9.5.sp,
        fontWeight = FontWeight.Bold,
        letterSpacing = 0.2.sp,
        modifier = Modifier
            .clip(shape)
            .background(if (filled) color else color.copy(alpha = 0.11f))
            .border(1.dp, if (filled) Color.Transparent else color.copy(alpha = 0.32f), shape)
            .padding(horizontal = 5.dp, vertical = 1.5.dp),
    )
}

@Composable
internal fun TrackBadges(track: Track, max: Int = 2) {
    val palette = YanTheme.palette
    val badges = buildList {
        if (track.isLocal && !track.localAvailable) add("不可用" to palette.danger)
        if (track.freeHint) add("免费" to palette.accent)
        if (track.highHash.isNotBlank()) add("HQ" to palette.warning)
        if (track.losslessHash.isNotBlank()) add("SQ" to Color(0xFF2F9BD8))
        if (track.isLocal) add("本地" to palette.secondary)
    }.take(max)
    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        badges.forEach { (label, color) -> YanBadge(label, color) }
    }
}

@Composable
internal fun YanSongRow(
    track: Track,
    current: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    showAlbum: Boolean = false,
    onMore: (() -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = null,
) {
    val palette = YanTheme.palette
    val reduce = LocalReduceMotion.current
    val rowBg by animateColorAsState(
        if (current) palette.accentSoft else Color.Transparent,
        tween(if (reduce) 0 else YanMotion.THEME_MS, easing = YanMotion.Easing),
        label = "songRowBg",
    )
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(rowBg)
            .yanClickable(pressedScale = 0.985f, onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CoverArt(
            url = track.coverUrl,
            title = track.title,
            modifier = Modifier.size(48.dp),
            shape = RoundedCornerShape(11.dp),
        )
        Spacer(Modifier.width(11.dp))
        Column(modifier = Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (current) {
                    Icon(
                        imageVector = TablerIcons.Adjustments,
                        contentDescription = "正在播放",
                        tint = palette.accent,
                        modifier = Modifier.size(15.dp),
                    )
                    Spacer(Modifier.width(4.dp))
                }
                Text(
                    text = track.title,
                    color = if (current) palette.accent else palette.textPrimary,
                    fontSize = 14.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (track.freeHint || track.highHash.isNotBlank() || track.losslessHash.isNotBlank() || track.isLocal) {
                    Spacer(Modifier.width(6.dp))
                    TrackBadges(track)
                }
            }
            Text(
                text = buildString {
                    append(track.artist)
                    if (showAlbum && track.album.isNotBlank()) append("  ·  ${track.album}")
                },
                color = palette.textSecondary,
                fontSize = 12.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 2.dp),
            )
        }
        if (onMore != null) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = formatDuration(track.durationMs),
                    color = palette.textTertiary,
                    fontSize = 11.5.sp,
                )
                IconButton(onClick = onMore, modifier = Modifier.size(36.dp)) {
                    Icon(
                        imageVector = Icons.Rounded.MoreVert,
                        contentDescription = "《${track.title}》的更多操作",
                        tint = palette.textTertiary,
                        modifier = Modifier.size(19.dp),
                    )
                }
            }
        } else if (trailing != null) {
            trailing()
        } else {
            Text(
                text = formatDuration(track.durationMs),
                color = palette.textTertiary,
                fontSize = 11.5.sp,
                modifier = Modifier.padding(start = 8.dp, end = 2.dp),
            )
        }
    }
}

@Composable
internal fun YanSongCard(
    track: Track,
    current: Boolean,
    playing: Boolean = current,
    onMore: (() -> Unit)? = null,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enterIndex: Int = 0,
) {
    val palette = YanTheme.palette
    val shape = RoundedCornerShape(16.dp)
    Column(
        modifier = modifier
            .yanEnter(enterIndex)
            .shadow(if (palette.isDark) 10.dp else 6.dp, shape, clip = false)
            .clip(shape)
            .background(palette.card)
            .border(1.dp, palette.border.copy(alpha = 0.62f), shape)
            .yanClickable(pressedScale = YanMotion.PRESS_SCALE_CARD, onClick = onClick)
            .padding(10.dp),
    ) {
        Box {
            CoverArt(
                url = track.coverUrl,
                title = track.title,
                modifier = Modifier.fillMaxWidth().aspectRatio(1f),
                shape = RoundedCornerShape(12.dp),
            )
            Box(modifier = Modifier.align(Alignment.TopStart).padding(8.dp)) {
                TrackBadges(track, max = 1)
            }
            if (onMore != null) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(6.dp)
                        .size(30.dp)
                        .clip(CircleShape)
                        .background(palette.chrome.copy(alpha = 0.90f))
                        .border(1.dp, palette.border.copy(alpha = 0.72f), CircleShape)
                        .clickable(onClick = onMore),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = TablerIcons.Dots,
                        contentDescription = "《${track.title}》的更多操作",
                        tint = palette.textPrimary,
                        modifier = Modifier.size(17.dp),
                    )
                }
            }
            Box(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(8.dp)
                    .size(32.dp)
                    .clip(CircleShape)
                    .background(if (current) palette.card.copy(alpha = 0.92f) else palette.accent)
                    .border(
                        1.dp,
                        if (current) palette.accent.copy(alpha = 0.45f) else Color.White.copy(alpha = 0.22f),
                        CircleShape,
                    ),
                contentAlignment = Alignment.Center,
            ) {
                if (playing) {
                    Icon(
                        imageVector = TablerIcons.Pause,
                        contentDescription = "暂停《${track.title}》",
                        tint = if (current) palette.accent else Color.White,
                        modifier = Modifier.size(16.dp),
                    )
                } else {
                    Icon(
                        imageVector = TablerIcons.Play,
                        contentDescription = "播放《${track.title}》",
                        tint = if (current) palette.accent else Color.White,
                        modifier = Modifier.size(15.dp).offset(x = 1.dp),
                    )
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        Text(
            text = track.title,
            color = if (current) palette.accent else palette.textPrimary,
            fontSize = 13.5.sp,
            fontWeight = FontWeight.SemiBold,
            lineHeight = 18.sp,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            text = track.artist,
            color = palette.textSecondary,
            fontSize = 11.5.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 3.dp),
        )
    }
}

@Composable
internal fun YanSongGrid(
    tracks: List<Track>,
    columns: Int,
    currentId: String?,
    isPlaying: Boolean = false,
    onMore: ((Track) -> Unit)? = null,
    onPlay: (Int) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        tracks.chunked(columns).forEachIndexed { rowIndex, rowTracks ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                rowTracks.forEachIndexed { columnIndex, track ->
                    val index = rowIndex * columns + columnIndex
                    YanSongCard(
                        track = track,
                        current = currentId == track.id,
                        playing = isPlaying && currentId == track.id,
                        onMore = onMore?.let { more -> { more(track) } },
                        onClick = { onPlay(index) },
                        modifier = Modifier.weight(1f),
                        enterIndex = index,
                    )
                }
                repeat(columns - rowTracks.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

@Composable
internal fun ShimmerBox(modifier: Modifier = Modifier, shape: Shape = RoundedCornerShape(12.dp)) {
    val palette = YanTheme.palette
    val reducedMotion = LocalReduceMotion.current
    val alpha = if (reducedMotion) {
        0.5f
    } else {
        val transition = rememberInfiniteTransition(label = "shimmer")
        val animated by transition.animateFloat(
            initialValue = 0.35f,
            targetValue = 0.78f,
            animationSpec = infiniteRepeatable(tween(900), RepeatMode.Reverse),
            label = "shimmerAlpha",
        )
        animated
    }
    Box(
        modifier = modifier
            .clip(shape)
            .background(palette.textPrimary.copy(alpha = 0.09f * alpha)),
    )
}

@Composable
internal fun YanLoadingGrid(columns: Int, rows: Int = 2) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        repeat(rows) {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                repeat(columns) {
                    Column(modifier = Modifier.weight(1f)) {
                        ShimmerBox(modifier = Modifier.fillMaxWidth().aspectRatio(1f), shape = RoundedCornerShape(16.dp))
                        Spacer(Modifier.height(8.dp))
                        ShimmerBox(modifier = Modifier.fillMaxWidth(0.8f).height(13.dp), shape = CircleShape)
                        Spacer(Modifier.height(6.dp))
                        ShimmerBox(modifier = Modifier.fillMaxWidth(0.55f).height(10.dp), shape = CircleShape)
                    }
                }
            }
        }
    }
}

@Composable
internal fun GlassIconButton(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    tint: Color = Color.White,
    background: Color = Color.White.copy(alpha = 0.10f),
    border: Color = Color.White.copy(alpha = 0.16f),
    size: Dp = 42.dp,
    iconSize: Dp = 21.dp,
) {
    Box(
        modifier = modifier
            .size(size)
            .clip(CircleShape)
            .background(background)
            .border(1.dp, border, CircleShape)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription, tint = tint, modifier = Modifier.size(iconSize))
    }
}

internal fun formatDuration(ms: Long): String {
    if (ms <= 0L) return "00:00"
    val totalSeconds = ms / 1000L
    val minutes = totalSeconds / 60L
    val seconds = totalSeconds % 60L
    return "%02d:%02d".format(minutes, seconds)
}

internal fun decodeQrImage(dataUrl: String): androidx.compose.ui.graphics.ImageBitmap? {
    val comma = dataUrl.indexOf(',')
    if (comma < 0) return null
    return runCatching {
        val bytes = Base64.decode(dataUrl.substring(comma + 1), Base64.DEFAULT)
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()
    }.getOrNull()
}

@Composable
private fun NotificationPermissionDialog(
    onAllow: () -> Unit,
    onDismiss: () -> Unit,
) {
    val palette = YanTheme.palette
    val shape = RoundedCornerShape(22.dp)
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Box(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp),
            contentAlignment = Alignment.Center,
        ) {
            Column(
                modifier = Modifier
                    .widthIn(max = 430.dp)
                    .fillMaxWidth()
                    .shadow(24.dp, shape, clip = false)
                    .clip(shape)
                    .background(palette.elevated)
                    .border(1.dp, palette.border, shape)
                    .padding(18.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .clip(RoundedCornerShape(13.dp))
                            .background(palette.accentSoft),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.NotificationsActive,
                            contentDescription = null,
                            tint = palette.accent,
                            modifier = Modifier.size(21.dp),
                        )
                    }
                    Text(
                        text = "开启通知栏控制",
                        color = palette.textPrimary,
                        fontSize = 17.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(start = 12.dp),
                    )
                }
                Text(
                    text = "允许通知后，可从通知栏和系统媒体控件暂停、继续、切歌。" +
                        "拒绝后播放仍会继续，但通知栏的播放/停止按钮不可用；" +
                        "之后可在“我的”里前往系统设置重新开启。",
                    color = palette.textSecondary,
                    fontSize = 13.5.sp,
                    lineHeight = 21.sp,
                    modifier = Modifier.padding(top = 13.dp),
                )
                Row(
                    modifier = Modifier.fillMaxWidth().padding(top = 16.dp),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    YanPillButton(
                        text = "暂不",
                        onClick = onDismiss,
                        filled = false,
                    )
                    Spacer(Modifier.width(8.dp))
                    YanPillButton(
                        text = "允许通知",
                        icon = Icons.Rounded.NotificationsActive,
                        onClick = onAllow,
                    )
                }
            }
        }
    }
}

@Composable
internal fun TrackActionDialog(
    track: Track?,
    manager: PlaybackManager,
    onDismiss: () -> Unit,
    onRemoveFromPlaylist: (() -> Unit)? = null,
) {
    if (track == null) return
    val palette = YanTheme.palette
    val favorite = manager.library.value.favorites.any { it.id == track.id }
    val playlistActions = LocalPlaylistActions.current
    val session = playlistActions?.authState?.session
    var pickerOpen by remember(track.id) { mutableStateOf(false) }
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Box(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp),
            contentAlignment = Alignment.Center,
        ) {
            Column(
                modifier = Modifier
                    .widthIn(max = 430.dp)
                    .fillMaxWidth()
                    .shadow(24.dp, RoundedCornerShape(22.dp), clip = false)
                    .clip(RoundedCornerShape(22.dp))
                    .background(palette.elevated)
                    .border(1.dp, palette.border, RoundedCornerShape(22.dp))
                    .padding(horizontal = 14.dp, vertical = 14.dp),
            ) {
                if (pickerOpen && playlistActions != null && session != null) {
                    AddToPlaylistPicker(
                        track = track,
                        userPlaylists = playlistActions.userPlaylists,
                        session = session,
                        onPick = { listId ->
                            playlistActions.userPlaylists.addSongToPlaylist(listId, track)
                            onDismiss()
                        },
                        onBack = { pickerOpen = false },
                    )
                    return@Column
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CoverArt(
                        url = track.coverUrl,
                        title = track.title,
                        modifier = Modifier.size(54.dp),
                        shape = RoundedCornerShape(12.dp),
                    )
                    Column(modifier = Modifier.weight(1f).padding(start = 12.dp)) {
                        Text(
                            text = track.title,
                            color = palette.textPrimary,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = track.artist,
                            color = palette.textSecondary,
                            fontSize = 12.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(top = 3.dp),
                        )
                    }
                }
                Spacer(Modifier.height(10.dp))
                TrackMenuAction(
                    icon = TablerIcons.MusicPlus,
                    title = "下一首播放",
                    subtitle = "排在当前歌曲之后，随机模式也优先",
                    onClick = {
                        manager.playNext(track)
                        onDismiss()
                    },
                )
                TrackMenuAction(
                    icon = TablerIcons.List,
                    title = "加入播放队列",
                    subtitle = "追加到队列末尾",
                    onClick = {
                        manager.addToQueue(listOf(track))
                        onDismiss()
                    },
                )
                TrackMenuAction(
                    icon = if (favorite) TablerIcons.HeartFilled else TablerIcons.Heart,
                    title = if (favorite) "取消收藏" else "收藏",
                    subtitle = if (favorite) "从“我的收藏”移除" else "保存到本机音乐库",
                    onClick = {
                        manager.toggleFavorite(track)
                        onDismiss()
                    },
                )
                if (session != null) {
                    TrackMenuAction(
                        icon = TablerIcons.Playlist,
                        title = "添加到歌单",
                        subtitle = "保存到我的自建歌单",
                        onClick = { pickerOpen = true },
                    )
                }
                if (onRemoveFromPlaylist != null) {
                    TrackMenuAction(
                        icon = TablerIcons.Trash,
                        title = "从歌单删除",
                        subtitle = "仅从当前歌单移除，不影响收藏",
                        onClick = {
                            onRemoveFromPlaylist()
                            onDismiss()
                        },
                    )
                }
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 6.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .clickable(onClick = onDismiss)
                        .padding(vertical = 10.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = "取消",
                        color = palette.textSecondary,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium,
                    )
                }
            }
        }
    }
}

@Composable
private fun TrackMenuAction(
    icon: ImageVector,
    title: String,
    subtitle: String,
    onClick: () -> Unit,
) {
    val palette = YanTheme.palette
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(13.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 4.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(36.dp)
                .clip(RoundedCornerShape(11.dp))
                .background(palette.accentSoft),
            contentAlignment = Alignment.Center,
        ) {
            Icon(icon, contentDescription = null, tint = palette.accent, modifier = Modifier.size(19.dp))
        }
        Column(modifier = Modifier.weight(1f).padding(start = 11.dp)) {
            Text(
                text = title,
                color = palette.textPrimary,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                text = subtitle,
                color = palette.textSecondary,
                fontSize = 11.5.sp,
                modifier = Modifier.padding(top = 2.dp),
            )
        }
        Icon(
            imageVector = Icons.Rounded.ChevronRight,
            contentDescription = null,
            tint = palette.textTertiary,
            modifier = Modifier.size(18.dp),
        )
    }
}
