package com.yanmusic.engine.app

import android.content.Context
import android.os.SystemClock
import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

enum class QrLoginPhase {
    IDLE,
    LOADING,
    WAITING,
    SCANNED,
    SUCCESS,
    EXPIRED,
    ERROR,
}

data class QrLoginUiState(
    val phase: QrLoginPhase = QrLoginPhase.IDLE,
    val imageDataUrl: String = "",
    val message: String = "",
)

data class AuthUiState(
    val session: KugouSession? = null,
    val qr: QrLoginUiState = QrLoginUiState(),
    val profileLoading: Boolean = false,
    val profileError: String? = null,
)

/**
 * 可选酷狗账号会话。没有登录时所有匿名浏览和播放路径仍然可用。
 *
 * 账号与设备标识只交给 [AuthStore] 加密落盘；二维码 key、token 不写日志。
 * 会话切换、退出或失效时通过 [onSessionChanged] 让播放层释放旧权益下的预解析与当前流。
 */
class AuthManager(context: Context) {
    private val appContext = context.applicationContext
    private val store = AuthStore(appContext)
    private val client = KugouClient()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val deviceMutex = Mutex()

    private val _state = MutableStateFlow(AuthUiState(session = store.loadSession().takeIf { it != null }))
    val state: StateFlow<AuthUiState> = _state.asStateFlow()

    private val _messages = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val messages = _messages.asSharedFlow()

    @Volatile
    private var device: KugouDevice = store.loadDevice() ?: KugouProtocol.newDevice().also {
        store.saveDevice(it)
    }

    private var qrJob: Job? = null
    private var profileJob: Job? = null
    private var qrGeneration = 0L

    /** 由 Application 注入；触发时当前流和预解析必须作废。 */
    var onSessionChanged: (() -> Unit)? = null

    fun sessionSnapshot(): KugouSession? = _state.value.session

    fun currentDevice(): KugouDevice = device

    /**
     * 确保有可用的 dfid。它只在首次需要时调用，同一个 Mutex 避免并发注册多个设备。
     */
    suspend fun ensureDeviceRegistered(): KugouDevice = deviceMutex.withLock {
        val current = device
        if (current.readyForSongUrl) return current
        val dfid = try {
            client.registerDevice(current, sessionSnapshot())
        } catch (expired: KugouAuthExpiredException) {
            invalidateSession("登录已失效，请重新扫码登录")
            throw expired
        }
        val updated = current.copy(dfid = dfid)
        store.saveDevice(updated)
        device = updated
        Log.i("YanAuth", "device registration ready dfidLength=${dfid.length}")
        updated
    }

    fun startQrLogin() {
        val generation = ++qrGeneration
        qrJob?.cancel()
        qrJob = scope.launch {
            _state.update {
                it.copy(qr = QrLoginUiState(phase = QrLoginPhase.LOADING, message = "正在获取登录二维码…"))
            }
            try {
                val challenge = client.loginQrKey(device)
                if (generation != qrGeneration) return@launch
                _state.update {
                    it.copy(
                        qr = QrLoginUiState(
                            phase = QrLoginPhase.WAITING,
                            imageDataUrl = challenge.imageDataUrl,
                            message = "请使用酷狗 App 扫码，登录是可选的",
                        ),
                    )
                }
                val deadline = SystemClock.elapsedRealtime() + QR_LOGIN_TIMEOUT_MS
                while (isActive && generation == qrGeneration) {
                    if (SystemClock.elapsedRealtime() >= deadline) {
                        _state.update {
                            it.copy(qr = it.qr.copy(phase = QrLoginPhase.EXPIRED, message = "二维码已过期，请刷新"))
                        }
                        return@launch
                    }
                    delay(QR_POLL_INTERVAL_MS)
                    val status = client.pollQrLogin(device, challenge.key)
                    if (generation != qrGeneration) return@launch
                    when (status.status) {
                        4 -> {
                            if (status.token.isBlank() || status.userId <= 0L) {
                                throw KugouException("登录返回缺少账号凭据，请重新扫码")
                            }
                            val session = KugouSession(
                                token = status.token,
                                userId = status.userId,
                                nickname = status.nickname,
                                avatarUrl = status.avatarUrl,
                                vipType = status.vipType,
                            )
                            if (!store.saveSession(session)) {
                                throw KugouException("无法安全保存登录凭据，请重试")
                            }
                            _state.update {
                                it.copy(
                                    session = session,
                                    qr = QrLoginUiState(phase = QrLoginPhase.SUCCESS, message = "登录成功"),
                                    profileLoading = true,
                                    profileError = null,
                                )
                            }
                            onSessionChanged?.invoke()
                            _messages.tryEmit("登录成功")
                            profileJob?.cancel()
                            refreshProfile()
                            return@launch
                        }
                        0 -> {
                            _state.update {
                                it.copy(qr = it.qr.copy(phase = QrLoginPhase.EXPIRED, message = "二维码已过期，请刷新"))
                            }
                            return@launch
                        }
                        2 -> {
                            _state.update {
                                it.copy(qr = it.qr.copy(phase = QrLoginPhase.SCANNED, message = "已扫码，请在酷狗 App 中确认登录"))
                            }
                        }
                        1 -> {
                            _state.update {
                                it.copy(qr = it.qr.copy(phase = QrLoginPhase.WAITING, message = "请使用酷狗 App 扫码，登录是可选的"))
                            }
                        }
                        else -> {
                            _state.update {
                                it.copy(qr = it.qr.copy(phase = QrLoginPhase.ERROR, message = "扫码状态暂不可用，请刷新二维码"))
                            }
                            return@launch
                        }
                    }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Throwable) {
                if (generation != qrGeneration) return@launch
                _state.update {
                    it.copy(
                        qr = it.qr.copy(
                            phase = QrLoginPhase.ERROR,
                            message = error.message ?: "二维码加载失败，请稍后重试",
                        ),
                    )
                }
            }
        }
    }

    fun cancelQrLogin() {
        qrGeneration++
        qrJob?.cancel()
        qrJob = null
        _state.update { it.copy(qr = QrLoginUiState()) }
    }

    fun refreshProfile() {
        val session = _state.value.session ?: return
        if (profileJob?.isActive == true) return
        profileJob = scope.launch {
            _state.update { it.copy(profileLoading = true, profileError = null) }
            try {
                // 注册失败不阻止读取基础资料；音频取链仍会再次要求注册成功。
                runCatching { ensureDeviceRegistered() }
                val profile = client.userDetail(device, session)
                val updated = session.copy(
                    userId = profile.userId,
                    nickname = profile.nickname.ifBlank { session.nickname },
                    avatarUrl = profile.avatarUrl.ifBlank { session.avatarUrl },
                    vipType = profile.vipType,
                )
                if (store.saveSession(updated)) {
                    _state.update {
                        it.copy(
                            session = updated,
                            profileLoading = false,
                            profileError = null,
                        )
                    }
                } else {
                    _state.update {
                        it.copy(profileLoading = false, profileError = "无法安全保存账号信息")
                    }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (expired: KugouAuthExpiredException) {
                invalidateSession("登录已失效，请重新扫码登录")
            } catch (error: Throwable) {
                _state.update {
                    it.copy(
                        profileLoading = false,
                        profileError = error.message ?: "账号信息加载失败，可稍后重试",
                    )
                }
            }
        }
    }

    fun logout() {
        qrGeneration++
        qrJob?.cancel()
        profileJob?.cancel()
        qrJob = null
        profileJob = null
        if (_state.value.session == null) {
            _state.update { it.copy(qr = QrLoginUiState(), profileError = null, profileLoading = false) }
            return
        }
        store.clearSession()
        _state.value = AuthUiState()
        onSessionChanged?.invoke()
        _messages.tryEmit("已退出登录，匿名播放仍可用")
    }

    fun onAuthExpired() {
        invalidateSession("登录已失效，请重新扫码登录")
    }

    /** 仅 Debug 构建可用的登录失效演练入口：保存一个无效 token，让真实接口返回 20018。 */
    fun debugSimulateExpiredSession() {
        if (!com.yanmusic.engine.demo.BuildConfig.DEBUG) return
        val current = _state.value.session ?: return
        val expired = current.copy(token = "debug-expired-token")
        if (!store.saveSession(expired)) return
        _state.update { it.copy(session = expired, profileError = null) }
        refreshProfile()
    }

    private fun invalidateSession(message: String) {
        if (_state.value.session != null) {
            store.clearSession()
            _state.value = AuthUiState(profileError = message)
            onSessionChanged?.invoke()
        }
        _messages.tryEmit(message)
    }

    private companion object {
        const val QR_POLL_INTERVAL_MS = 2500L
        const val QR_LOGIN_TIMEOUT_MS = 120_000L
    }
}
