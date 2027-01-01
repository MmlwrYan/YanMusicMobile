package com.yanmusic.engine.app

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.OpenableColumns
import android.provider.Settings
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.ui.platform.LocalContext
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import com.yanmusic.engine.demo.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MusicActivity : ComponentActivity() {
    private lateinit var manager: PlaybackManager
    private lateinit var auth: AuthManager
    private lateinit var explore: ExploreManager
    private lateinit var fm: PersonalFmController
    private lateinit var favorites: FavoritesManager
    private lateinit var artist: ArtistManager
    private lateinit var cloud: CloudManager
    private lateinit var listenTogether: ListenTogetherManager
    private lateinit var home: HomeManager
    private lateinit var search: SearchManager
    private lateinit var userPlaylists: UserPlaylistManager
    private val uiPrefs by lazy { getSharedPreferences(UI_PREFS, MODE_PRIVATE) }
    private val notificationsEnabled = mutableStateOf(true)
    private val notificationPermissionMissing = mutableStateOf(false)
    private val notificationPrompted = mutableStateOf(false)
    private var pendingDiagnosticsText: String? = null

    private val exportDiagnosticsLauncher = registerForActivityResult(
        ActivityResultContracts.CreateDocument("application/json"),
    ) { uri ->
        val payload = pendingDiagnosticsText
        pendingDiagnosticsText = null
        if (uri == null || payload == null) return@registerForActivityResult
        lifecycleScope.launch {
            val written = withContext(Dispatchers.IO) {
                runCatching {
                    contentResolver.openOutputStream(uri)?.use { output ->
                        output.write(payload.toByteArray(Charsets.UTF_8))
                    } ?: error("无法打开导出文件")
                }.isSuccess
            }
            Toast.makeText(
                this@MusicActivity,
                if (written) "诊断已导出（已脱敏）" else "诊断导出失败，请重试",
                Toast.LENGTH_SHORT,
            ).show()
        }
    }

    private val pickAudio = registerForActivityResult(
        ActivityResultContracts.OpenMultipleDocuments(),
    ) { uris ->
        importLocalTracks(uris)
    }

    private val pickCloudUpload = registerForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) cloud.upload(applicationContext, uri)
    }

    private val notificationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        refreshNotificationState()
        if (!granted) {
            Toast.makeText(
                this,
                "通知未开启：通知栏播放控制不可用，播放仍会继续。可在“我的”中重新开启。",
                Toast.LENGTH_LONG,
            ).show()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        manager = (application as YanApplication).manager
        auth = (application as YanApplication).auth
        explore = (application as YanApplication).explore
        fm = (application as YanApplication).fm
        favorites = (application as YanApplication).favorites
        artist = (application as YanApplication).artist
        cloud = (application as YanApplication).cloud
        listenTogether = (application as YanApplication).listenTogether
        home = (application as YanApplication).home
        search = (application as YanApplication).search
        userPlaylists = (application as YanApplication).userPlaylists
        manager.refreshSystemTheme()
        if (BuildConfig.DEBUG && savedInstanceState == null) {
            DebugFaults.configureFromIntent(intent)
            val dropAfterMs = intent?.getLongExtra(EXTRA_DEBUG_NETWORK_DROP_AFTER_MS, 0L) ?: 0L
            val downForMs = intent?.getLongExtra(EXTRA_DEBUG_NETWORK_DOWN_MS, 0L) ?: 0L
            if (dropAfterMs > 0L && downForMs > 0L) {
                lifecycleScope.launch {
                    delay(dropAfterMs.coerceAtMost(120_000L))
                    manager.debugSetNetworkAvailable(false)
                    delay(downForMs.coerceAtMost(600_000L))
                    manager.debugSetNetworkAvailable(true)
                }
            }
        }
        refreshNotificationState()
        notificationPrompted.value = uiPrefs.getBoolean(KEY_NOTIFICATION_PROMPTED, false)
        val previewVerification = if (BuildConfig.DEBUG) {
            intent?.getStringExtra(EXTRA_VERIFICATION_PREVIEW)
        } else {
            null
        }
        val previewTimeoutMs = if (BuildConfig.DEBUG) {
            intent?.getLongExtra(EXTRA_VERIFICATION_TIMEOUT_MS, KugouVerificationPolicy.TIMEOUT_MS)
                ?.coerceIn(2_000L, KugouVerificationPolicy.TIMEOUT_MS)
                ?: KugouVerificationPolicy.TIMEOUT_MS
        } else {
            KugouVerificationPolicy.TIMEOUT_MS
        }
        val previewExpireSession = BuildConfig.DEBUG &&
            intent?.getBooleanExtra(EXTRA_EXPIRE_SESSION_PREVIEW, false) == true
        setContent {
            val darkTheme by manager.darkTheme.collectAsState()
            val themeMode by manager.themeMode.collectAsState()
            val reducedMotion by manager.reducedMotion.collectAsState()
            val context = LocalContext.current
            var verificationEventId by remember { mutableStateOf(previewVerification) }
            var verificationTimeoutMs by remember { mutableStateOf(previewTimeoutMs) }
            var startupNotice by remember { mutableStateOf<String?>(null) }
            LaunchedEffect(manager) {
                startupNotice = manager.consumeStartupNotice()
                manager.messages.collect { message ->
                    Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
                }
            }
            LaunchedEffect(manager) {
                manager.verificationRequests.collect { eventId ->
                    verificationTimeoutMs = KugouVerificationPolicy.TIMEOUT_MS
                    verificationEventId = eventId
                }
            }
            LaunchedEffect(auth) {
                if (previewExpireSession) auth.debugSimulateExpiredSession()
                auth.messages.collect { message ->
                    Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
                }
            }
            LaunchedEffect(userPlaylists) {
                userPlaylists.messages.collect { message ->
                    Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
                }
            }
            CompositionLocalProvider(LocalReduceMotion provides reducedMotion) {
                MusicApp(
                    manager = manager,
                    auth = auth,
                    explore = explore,
                    fm = fm,
                    favorites = favorites,
                    artist = artist,
                    cloud = cloud,
                    listenTogether = listenTogether,
                    home = home,
                    search = search,
                    userPlaylists = userPlaylists,
                    darkTheme = darkTheme,
                    themeMode = themeMode,
                    onImportLocal = { pickAudio.launch(arrayOf("audio/*")) },
                    onPickCloudUpload = { pickCloudUpload.launch(arrayOf("audio/*")) },
                    phonePreview = BuildConfig.DEBUG && intent?.getBooleanExtra("phone_preview", false) == true,
                    notificationsEnabled = notificationsEnabled.value,
                    notificationPermissionMissing = notificationPermissionMissing.value,
                    notificationPrompted = notificationPrompted.value,
                    onRequestNotificationPermission = ::requestNotificationPermission,
                    onDismissNotificationPrompt = ::dismissNotificationPrompt,
                    onOpenNotificationSettings = ::openNotificationSettings,
                    onExportDiagnostics = ::exportDiagnostics,
                )
            }
            verificationEventId?.let { eventId ->
                KugouVerificationDialog(
                    eventId = eventId,
                    timeoutMs = verificationTimeoutMs,
                    onCancel = { verificationEventId = null },
                    onRetryOnce = {
                        verificationEventId = null
                        manager.retryAfterVerification(eventId)
                    },
                )
            }
            startupNotice?.let { notice ->
                AlertDialog(
                    onDismissRequest = { startupNotice = null },
                    title = { Text("本地数据恢复提示") },
                    text = { Text(notice) },
                    confirmButton = {
                        TextButton(onClick = { startupNotice = null }) {
                            Text("知道了")
                        }
                    },
                )
            }
        }
    }

    override fun onResume() {
        super.onResume()
        manager.refreshSystemTheme()
        refreshNotificationState()
    }

    override fun onStop() {
        manager.flushPlaybackState()
        super.onStop()
    }

    private fun refreshNotificationState() {
        notificationsEnabled.value = NotificationManagerCompat.from(this).areNotificationsEnabled()
        notificationPermissionMissing.value = Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
    }

    private fun markNotificationPrompted() {
        if (notificationPrompted.value) return
        notificationPrompted.value = true
        uiPrefs.edit().putBoolean(KEY_NOTIFICATION_PROMPTED, true).apply()
    }

    private fun requestNotificationPermission() {
        markNotificationPrompted()
        if (Build.VERSION.SDK_INT < 33) {
            openNotificationSettings()
            return
        }
        if (
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED
        ) {
            refreshNotificationState()
            return
        }
        notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
    }

    private fun dismissNotificationPrompt() {
        markNotificationPrompted()
    }

    private fun exportDiagnostics() {
        val payload = manager.diagnosticsText()
        pendingDiagnosticsText = payload
        val name = "yanmusic-diagnostics-" +
            SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date()) + ".json"
        exportDiagnosticsLauncher.launch(name)
    }

    private fun openNotificationSettings() {
        markNotificationPrompted()
        val intent = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
            .putExtra(Settings.EXTRA_APP_PACKAGE, packageName)
        runCatching { startActivity(intent) }.onFailure {
            Toast.makeText(this, "无法打开系统通知设置", Toast.LENGTH_SHORT).show()
        }
    }

    private fun importLocalTracks(uris: List<Uri>) {
        if (uris.isEmpty()) return
        lifecycleScope.launch {
            val tracks = withContext(Dispatchers.IO) {
                uris.mapNotNull { runCatching { readLocalTrack(it) }.getOrNull() }
            }
            if (tracks.isEmpty()) {
                Toast.makeText(this@MusicActivity, "无法读取所选音频文件", Toast.LENGTH_SHORT).show()
                return@launch
            }
            val oldQueue = manager.state.value.queue
            val merged = (oldQueue + tracks).distinctBy { it.id }
            val start = merged.indexOfFirst { it.id == tracks.first().id }.coerceAtLeast(0)
            manager.playQueue(merged, start)
        }
    }

    private fun readLocalTrack(uri: Uri): Track {
        runCatching {
            contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        val displayName = runCatching {
            contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val index = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (index >= 0) cursor.getString(index) else null
                } else {
                    null
                }
            }
        }.getOrNull().orEmpty()
        val fallbackTitle = displayName.substringBeforeLast('.').ifBlank { "本地音频" }
        var title = fallbackTitle
        var artist = "未知歌手"
        var album = ""
        var durationMs = 0L
        val retriever = MediaMetadataRetriever()
        try {
            retriever.setDataSource(this, uri)
            retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE)
                ?.takeIf { it.isNotBlank() }?.let { title = it }
            retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST)
                ?.takeIf { it.isNotBlank() }?.let { artist = it }
            retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUM)
                ?.takeIf { it.isNotBlank() }?.let { album = it }
            retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                ?.toLongOrNull()?.let { durationMs = it }
        } finally {
            retriever.release()
        }
        return Track(
            id = "local:$uri",
            title = title,
            artist = artist,
            album = album,
            durationMs = durationMs,
            localUri = uri.toString(),
        )
    }

    private companion object {
        const val UI_PREFS = "yan_music_ui"
        const val KEY_NOTIFICATION_PROMPTED = "notification_prompted"
        const val EXTRA_VERIFICATION_PREVIEW = "verification_preview"
        const val EXTRA_VERIFICATION_TIMEOUT_MS = "verification_timeout_ms"
        const val EXTRA_EXPIRE_SESSION_PREVIEW = "expire_session_preview"
        const val EXTRA_DEBUG_NETWORK_DROP_AFTER_MS = "debug_network_drop_after_ms"
        const val EXTRA_DEBUG_NETWORK_DOWN_MS = "debug_network_down_ms"
    }
}
