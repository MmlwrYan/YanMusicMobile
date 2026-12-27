package com.yanmusic.engine.app

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.OpenableColumns
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import com.yanmusic.engine.demo.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MusicActivity : ComponentActivity() {
    private lateinit var manager: PlaybackManager

    private val pickAudio = registerForActivityResult(
        ActivityResultContracts.OpenMultipleDocuments(),
    ) { uris ->
        importLocalTracks(uris)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        manager = (application as YanApplication).manager
        setContent {
            val darkTheme by manager.darkTheme.collectAsState()
            val context = LocalContext.current
            val notificationPermission = androidx.activity.compose.rememberLauncherForActivityResult(
                contract = ActivityResultContracts.RequestPermission(),
            ) { /* 拒绝通知权限时播放仍继续，服务与系统仍然可用 */ }

            LaunchedEffect(Unit) {
                if (
                    Build.VERSION.SDK_INT >= 33 &&
                    ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
                    PackageManager.PERMISSION_GRANTED
                ) {
                    notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
                }
            }
            LaunchedEffect(manager) {
                manager.messages.collect { message ->
                    Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
                }
            }
            MusicApp(
                manager = manager,
                darkTheme = darkTheme,
                onImportLocal = { pickAudio.launch(arrayOf("audio/*")) },
                phonePreview = BuildConfig.DEBUG && intent?.getBooleanExtra("phone_preview", false) == true,
            )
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
}
