package com.yanmusic.engine.app

import android.content.ContentResolver
import android.content.Context
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.OpenableColumns
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class CloudUiState(
    val loading: Boolean = false,
    val loadingMore: Boolean = false,
    val loaded: Boolean = false,
    val error: String? = null,
    val songs: List<CloudSong> = emptyList(),
    val total: Int = 0,
    val capacityBytes: Long = 0L,
    val availableBytes: Long = 0L,
    val page: Int = 0,
    val hasMore: Boolean = false,
    val deleting: Boolean = false,
    val message: String? = null,
    val uploading: Boolean = false,
    val uploadName: String? = null,
    val uploadProgress: CloudUploadProgress? = null,
    val uploadError: String? = null,
    val uploadMessage: String? = null,
)

/**
 * 我的云盘状态：需要登录；列表/容量来自加密 `/v1/get_list`，按 page/pagesize 加载更多，
 * 删除只接受带 kv_id 的条目（缺少文件标识的条目保留并不可删，不伪造成功）。会话变化清空状态。
 */
class CloudManager(
    private val auth: AuthManager,
    private val client: KugouClient = KugouClient(),
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val _state = MutableStateFlow(CloudUiState())
    val state: StateFlow<CloudUiState> = _state.asStateFlow()

    private var lastUserId: Long? = null
    private var listJob: Job? = null
    private var deleteJob: Job? = null
    private var uploadJob: Job? = null
    private var listGeneration = 0L
    private var deleteGeneration = 0L
    private var uploadGeneration = 0L

    fun onSession(userId: Long?) {
        if (lastUserId == userId) return
        lastUserId = userId
        listGeneration++
        deleteGeneration++
        uploadGeneration++
        listJob?.cancel()
        deleteJob?.cancel()
        uploadJob?.cancel()
        listJob = null
        deleteJob = null
        uploadJob = null
        _state.value = CloudUiState()
    }

    fun load(force: Boolean = false) {
        val session = auth.sessionSnapshot() ?: return
        val current = _state.value
        if (current.uploading || current.loading || current.loadingMore || (current.loaded && !force)) return
        val generation = ++listGeneration
        listJob?.cancel()
        _state.update { it.copy(loading = true, error = null, message = null) }
        listJob = scope.launch {
            try {
                val device = auth.ensureDeviceRegistered()
                val page = client.cloudList(device, session, 1, 30)
                if (generation != listGeneration) return@launch
                _state.update {
                    it.copy(
                        loading = false,
                        loaded = true,
                        songs = page.songs,
                        total = page.total,
                        capacityBytes = page.capacityBytes,
                        availableBytes = page.availableBytes,
                        page = 1,
                        hasMore = page.songs.size >= 30 && page.songs.size < page.total,
                        error = null,
                    )
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (expired: KugouAuthExpiredException) {
                auth.onAuthExpired()
                if (generation == listGeneration) {
                    _state.update { it.copy(loading = false, error = "登录已失效，请重新登录") }
                }
            } catch (error: Throwable) {
                if (generation != listGeneration) return@launch
                _state.update {
                    it.copy(
                        loading = false,
                        error = error.message ?: "云盘加载失败，请稍后重试",
                    )
                }
            }
        }
    }

    fun loadMore() {
        val session = auth.sessionSnapshot() ?: return
        val current = _state.value
        if (current.uploading || current.loading || current.loadingMore || !current.hasMore) return
        val nextPage = current.page + 1
        val generation = listGeneration
        _state.update { it.copy(loadingMore = true, error = null) }
        listJob = scope.launch {
            try {
                val device = auth.ensureDeviceRegistered()
                val page = client.cloudList(device, session, nextPage, 30)
                if (generation != listGeneration) return@launch
                _state.update { state ->
                    val old = state.songs
                    val merged = old + page.songs.filter { item ->
                        old.none { it.track.id == item.track.id }
                    }
                    state.copy(
                        songs = merged,
                        total = page.total,
                        capacityBytes = page.capacityBytes,
                        availableBytes = page.availableBytes,
                        page = nextPage,
                        loadingMore = false,
                        hasMore = page.songs.size >= 30 && merged.size < page.total,
                    )
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (expired: KugouAuthExpiredException) {
                auth.onAuthExpired()
                if (generation == listGeneration) {
                    _state.update {
                        it.copy(loadingMore = false, error = "登录已失效，请重新登录")
                    }
                }
            } catch (error: Throwable) {
                if (generation != listGeneration) return@launch
                _state.update {
                    it.copy(
                        loadingMore = false,
                        error = error.message ?: "加载更多云盘歌曲失败，请稍后重试",
                    )
                }
            }
        }
    }

    fun delete(song: CloudSong) {
        val session = auth.sessionSnapshot()
        if (session == null) {
            _state.update { it.copy(error = "请先登录后删除云盘歌曲") }
            return
        }
        if (song.fileId.isBlank()) {
            _state.update { it.copy(error = "缺少云盘文件标识，无法删除") }
            return
        }
        val current = _state.value
        if (current.deleting || current.loading || current.loadingMore) return
        if (current.uploading) {
            _state.update { it.copy(error = "上传进行中，暂时不能删除云盘歌曲") }
            return
        }
        val generation = ++deleteGeneration
        _state.update { it.copy(deleting = true, error = null, message = null) }
        deleteJob = scope.launch {
            try {
                val device = auth.ensureDeviceRegistered()
                client.cloudDelete(
                    device = device,
                    session = session,
                    targets = listOf(song.fileId to song.track.albumAudioId),
                )
                if (generation != deleteGeneration) return@launch
                _state.update { state ->
                    state.copy(
                        deleting = false,
                        songs = state.songs.filterNot { it.track.id == song.track.id },
                        total = (state.total - 1).coerceAtLeast(0),
                        message = "已从云盘删除",
                    )
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (expired: KugouAuthExpiredException) {
                auth.onAuthExpired()
                if (generation == deleteGeneration) {
                    _state.update {
                        it.copy(deleting = false, error = "登录已失效，请重新登录")
                    }
                }
            } catch (error: Throwable) {
                if (generation != deleteGeneration) return@launch
                _state.update {
                    it.copy(
                        deleting = false,
                        error = error.message ?: "删除云盘歌曲失败，请稍后重试",
                    )
                }
            }
        }
    }

    fun clearMessage() {
        _state.update { it.copy(message = null) }
    }

    /**
     * 用 Android SAF 选择的真实文件上传到云盘：读取显示名/MIME/音频元数据，流式计算 MD5 与
     * 字节数，再交给 [KugouClient.cloudUpload] 流式分片上传（不把整首文件读入内存）。
     * 只有上游确认 add_files 成功才显示成功，并强制刷新列表；失败保留错误供用户重选。
     */
    fun upload(context: Context, uri: Uri) {
        val session = auth.sessionSnapshot()
        if (session == null) {
            _state.update { it.copy(uploadError = "请先登录后上传云盘歌曲") }
            return
        }
        if (_state.value.uploading) return
        val generation = ++uploadGeneration
        uploadJob?.cancel()
        _state.update {
            it.copy(
                uploading = true,
                uploadName = null,
                uploadProgress = null,
                uploadError = null,
                uploadMessage = null,
            )
        }
        uploadJob = scope.launch {
            try {
                val device = auth.ensureDeviceRegistered()
                val appContext = context.applicationContext
                val prepared = withContext(Dispatchers.IO) { prepareCloudUpload(appContext, uri) }
                if (generation != uploadGeneration) return@launch
                _state.update {
                    it.copy(
                        uploadName = prepared.displayName,
                        uploadProgress = CloudUploadProgress(
                            stage = CloudUploadStage.AUTHORIZING,
                            totalParts = CloudUploadProtocol.partCount(prepared.file.sizeBytes),
                            totalBytes = prepared.file.sizeBytes,
                        ),
                    )
                }
                val result = client.cloudUpload(
                    device = device,
                    session = session,
                    file = prepared.file,
                    openStream = {
                        appContext.contentResolver.openInputStream(uri)
                            ?: throw java.io.IOException("无法打开所选音频文件")
                    },
                    onProgress = { progress ->
                        if (generation == uploadGeneration) {
                            _state.update { it.copy(uploadProgress = progress) }
                        }
                    },
                )
                if (generation != uploadGeneration) return@launch
                val message = if (result.instant) {
                    "上传成功（秒传）：${prepared.displayName}"
                } else {
                    "上传成功：${prepared.displayName}"
                }
                _state.update {
                    it.copy(
                        uploading = false,
                        uploadProgress = null,
                        uploadMessage = message,
                        uploadError = null,
                    )
                }
                load(force = true)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (expired: KugouAuthExpiredException) {
                auth.onAuthExpired()
                if (generation == uploadGeneration) {
                    _state.update {
                        it.copy(
                            uploading = false,
                            uploadProgress = null,
                            uploadError = "登录已失效，请重新登录",
                        )
                    }
                }
            } catch (error: Throwable) {
                if (generation != uploadGeneration) return@launch
                _state.update {
                    it.copy(
                        uploading = false,
                        uploadProgress = null,
                        uploadError = error.message ?: "上传云盘歌曲失败，请稍后重试",
                    )
                }
            }
        }
    }

    private fun prepareCloudUpload(context: Context, uri: Uri): PreparedCloudUpload {
        val resolver = context.contentResolver
        val displayName = queryDisplayName(resolver, uri)
            ?: uri.lastPathSegment?.substringAfterLast('/')?.takeIf { it.isNotBlank() }
            ?: "未命名音频"
        val extension = CloudUploadProtocol.extensionFor(displayName, resolver.getType(uri))
            ?: throw KugouException("无法识别音频格式，请选择 mp3、flac、m4a、wav 等常见音频文件")
        val input = resolver.openInputStream(uri)
            ?: throw KugouException("无法读取所选音频文件")
        val (md5, size) = input.use { CloudUploadProtocol.md5Stream(it) }
        if (size <= 0L) throw KugouException("所选文件为空，无法上传")

        var title = displayName.substringBeforeLast('.').ifBlank { "未命名音频" }
        var artist = ""
        var durationMs = 0L
        runCatching {
            val retriever = MediaMetadataRetriever()
            try {
                retriever.setDataSource(context, uri)
                retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE)
                    ?.takeIf { it.isNotBlank() }?.let { title = it.trim() }
                retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST)
                    ?.takeIf { it.isNotBlank() }?.let { artist = it.trim() }
                retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                    ?.toLongOrNull()?.let { durationMs = it }
            } finally {
                retriever.release()
            }
        }
        return PreparedCloudUpload(
            file = CloudUploadFile(
                title = title,
                author = artist,
                extension = extension,
                md5 = md5,
                sizeBytes = size,
                durationMs = durationMs,
            ),
            displayName = displayName,
        )
    }

    private fun queryDisplayName(resolver: ContentResolver, uri: Uri): String? =
        runCatching {
            resolver.query(
                uri,
                arrayOf(OpenableColumns.DISPLAY_NAME),
                null,
                null,
                null,
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val index = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (index >= 0) cursor.getString(index)?.takeIf { it.isNotBlank() } else null
                } else {
                    null
                }
            }
        }.getOrNull()

    private data class PreparedCloudUpload(
        val file: CloudUploadFile,
        val displayName: String,
    )
}
