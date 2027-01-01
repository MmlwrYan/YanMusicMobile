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

enum class LoginMethod {
    KUGOU_QR,
    SMS,
    PASSWORD,
    WECHAT,
    TOKEN,
}

data class LoginFormUiState(
    val method: LoginMethod? = null,
    val loading: Boolean = false,
    val sendingCode: Boolean = false,
    val smsCountdown: Int = 0,
    val error: String? = null,
    val message: String? = null,
    val verificationEventId: String? = null,
)

enum class WeChatLoginPhase {
    IDLE,
    WAITING,
    EXCHANGING,
    SUCCESS,
    CANCELLED,
    ERROR,
    NOT_CONFIGURED,
    NOT_INSTALLED,
}

/** 微信“移动应用”授权登录的界面状态；WAITING 表示已拉起微信、等待微信内确认。 */
data class WeChatLoginUiState(
    val phase: WeChatLoginPhase = WeChatLoginPhase.IDLE,
    val message: String = "",
)

data class AuthUiState(
    val session: KugouSession? = null,
    val qr: QrLoginUiState = QrLoginUiState(),
    val loginForm: LoginFormUiState = LoginFormUiState(),
    val weChat: WeChatLoginUiState = WeChatLoginUiState(),
    val vip: VipUiState = VipUiState(),
    val autoReceiveVip: Boolean = false,
    val purchased: PurchasedUiState = PurchasedUiState(),
    val albumDetail: AlbumDetailUiState = AlbumDetailUiState(),
    val profileLoading: Boolean = false,
    val profileError: String? = null,
    /** 最近一次 `/v3/get_my_info` 的完整资料（统计与账号档案）；不落盘，登出/失效清空。 */
    val profile: KugouProfile? = null,
)

/**
 * 可选酷狗账号会话。没有登录时所有匿名浏览和播放路径仍然可用。
 *
 * 账号与设备标识只交给 [AuthStore] 加密落盘；二维码 key、token 不写日志。
 * 会话切换、退出或失效时通过 [onSessionChanged] 让播放层释放旧权益下的预解析与当前流。
 */
class AuthManager(
    context: Context,
    private val weChatConfig: WeChatConfig = WeChatConfig.fromBuild(
        com.yanmusic.engine.demo.BuildConfig.WECHAT_APP_ID,
        com.yanmusic.engine.demo.BuildConfig.WECHAT_RELAY_URL,
    ),
    private val weChatLauncher: WeChatAuthLauncher = AndroidWeChatAuthLauncher(context, weChatConfig.appId),
) {
    private val appContext = context.applicationContext
    private val store = AuthStore(appContext)
    private val client = KugouClient()
    private val settingsStore = SettingsStore(appContext)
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
    private var loginJob: Job? = null
    private var smsCodeJob: Job? = null
    private var smsCountdownJob: Job? = null
    private var weChatJob: Job? = null
    private var profileJob: Job? = null
    private var vipJob: Job? = null
    private var purchasedSongsJob: Job? = null
    private var purchasedAlbumsJob: Job? = null
    private var albumJob: Job? = null
    private var qrGeneration = 0L
    private var loginGeneration = 0L
    private var weChatGeneration = 0L
    private var weChatState: String? = null
    private var pendingLoginRetry: (suspend () -> KugouSession)? = null
    private var verificationRetryEventId: String? = null
    private var autoVipAttemptedKey: String? = null

    /** 由 Application 注入；触发时当前流和预解析必须作废。 */
    var onSessionChanged: (() -> Unit)? = null

    init {
        scope.launch {
            WeChatAuthBus.results.collect { result -> handleWeChatAuthResult(result) }
        }
        scope.launch {
            val settings = runCatching { settingsStore.load() }.getOrNull() ?: return@launch
            _state.update { it.copy(autoReceiveVip = settings.autoReceiveVip) }
            // 默认关闭；仅显式开启且已有会话时在启动阶段加载权益并尝试自动领取一次。
            if (settings.autoReceiveVip && _state.value.session != null) {
                refreshVip()
            }
        }
    }

    fun sessionSnapshot(): KugouSession? = _state.value.session

    /** 构建期是否同时注入了微信移动应用 AppID 与中转服务地址。 */
    val weChatConfigured: Boolean get() = weChatConfig.configured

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
            invalidateSession("登录已失效，请重新登录")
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
        loginGeneration++
        loginJob?.cancel()
        smsCodeJob?.cancel()
        smsCountdownJob?.cancel()
        cancelWeChatLogin()
        loginJob = null
        smsCodeJob = null
        smsCountdownJob = null
        pendingLoginRetry = null
        verificationRetryEventId = null
        _state.update { it.copy(loginForm = LoginFormUiState()) }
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
                            purchasedSongsJob?.cancel()
                            purchasedAlbumsJob?.cancel()
                            albumJob?.cancel()
                            purchasedSongsJob = null
                            purchasedAlbumsJob = null
                            albumJob = null
                            _state.update {
                                it.copy(
                                    session = session,
                                    qr = QrLoginUiState(phase = QrLoginPhase.SUCCESS, message = "登录成功"),
                                    purchased = PurchasedUiState(),
                                    albumDetail = AlbumDetailUiState(),
                                    profileLoading = true,
                                    profileError = null,
                                )
                            }
                            onSessionChanged?.invoke()
                            _messages.tryEmit("登录成功")
                            autoVipAttemptedKey = null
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

    /** 请求发送 SMS 验证码；成功后启动 60 秒倒计时，失败进入可读错误态。 */
    fun sendSmsCode(mobile: String) {
        val normalized = mobile.trim()
        val form = _state.value.loginForm
        if (form.sendingCode || form.smsCountdown > 0) return
        if (!KugouProtocol.isValidMainlandMobile(normalized)) {
            _state.update {
                it.copy(loginForm = it.loginForm.copy(method = LoginMethod.SMS, error = "请输入正确的手机号"))
            }
            return
        }
        smsCodeJob?.cancel()
        smsCodeJob = scope.launch {
            _state.update {
                it.copy(
                    loginForm = it.loginForm.copy(
                        method = LoginMethod.SMS,
                        sendingCode = true,
                        error = null,
                        message = null,
                        verificationEventId = null,
                    ),
                )
            }
            try {
                val readyDevice = ensureDeviceRegistered()
                client.sendSmsLoginCode(readyDevice, normalized)
                startSmsCountdown()
                _state.update {
                    it.copy(loginForm = it.loginForm.copy(sendingCode = false, message = "验证码已发送"))
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (verification: KugouLoginVerificationException) {
                _state.update {
                    it.copy(
                        loginForm = it.loginForm.copy(
                            sendingCode = false,
                            error = "需要完成酷狗安全验证",
                            verificationEventId = null,
                        ),
                    )
                }
            } catch (error: Throwable) {
                _state.update {
                    it.copy(
                        loginForm = it.loginForm.copy(
                            sendingCode = false,
                            error = error.message ?: "发送验证码失败，请稍后重试",
                        ),
                    )
                }
            }
        }
    }

    fun loginBySms(mobile: String, code: String) {
        val normalizedMobile = mobile.trim()
        val normalizedCode = code.trim()
        if (!KugouProtocol.isValidMainlandMobile(normalizedMobile)) {
            _state.update {
                it.copy(loginForm = it.loginForm.copy(method = LoginMethod.SMS, error = "请输入正确的手机号"))
            }
            return
        }
        if (normalizedCode.isBlank()) {
            _state.update {
                it.copy(loginForm = it.loginForm.copy(method = LoginMethod.SMS, error = "请输入验证码"))
            }
            return
        }
        launchLogin(LoginMethod.SMS) {
            client.loginBySms(ensureDeviceRegistered(), normalizedMobile, normalizedCode)
        }
    }

    fun loginByPassword(username: String, password: String) {
        val normalizedUser = username.trim()
        val normalizedPassword = password.trim()
        if (normalizedUser.isBlank() || normalizedPassword.isBlank()) {
            _state.update {
                it.copy(loginForm = it.loginForm.copy(method = LoginMethod.PASSWORD, error = "请输入用户名和密码"))
            }
            return
        }
        launchLogin(LoginMethod.PASSWORD) {
            client.loginByPassword(ensureDeviceRegistered(), normalizedUser, normalizedPassword)
        }
    }

    /**
     * 手动 token 登录：token 与 userid 都会送到真实上游校验；不接受只有本地输入就“登录成功”。
     */
    fun loginByToken(token: String, userIdText: String) {
        val normalizedToken = token.trim()
        val userId = userIdText.trim().toLongOrNull() ?: 0L
        if (normalizedToken.isBlank()) {
            _state.update {
                it.copy(loginForm = it.loginForm.copy(method = LoginMethod.TOKEN, error = "请输入账号 token"))
            }
            return
        }
        if (userId <= 0L) {
            _state.update {
                it.copy(loginForm = it.loginForm.copy(method = LoginMethod.TOKEN, error = "请输入账号 userid"))
            }
            return
        }
        launchLogin(LoginMethod.TOKEN) {
            client.loginByToken(ensureDeviceRegistered(), normalizedToken, userId)
        }
    }

    fun clearLoginForm() {
        pendingLoginRetry = null
        verificationRetryEventId = null
        _state.update { it.copy(loginForm = LoginFormUiState()) }
    }

    /** 关闭登录页/切换入口时取消未完成的验证码、登录任务和倒计时，不把迟到结果写入会话。 */
    fun cancelLogin() {
        loginGeneration++
        loginJob?.cancel()
        smsCodeJob?.cancel()
        smsCountdownJob?.cancel()
        cancelWeChatLogin()
        loginJob = null
        smsCodeJob = null
        smsCountdownJob = null
        pendingLoginRetry = null
        verificationRetryEventId = null
        _state.update { it.copy(loginForm = LoginFormUiState()) }
    }

    /**
     * 微信“移动应用”授权登录：构建期已配置 AppID/中转地址且已安装微信时，
     * 通过 OpenSDK `SendAuth` 直接拉起微信 App（不扫码），等待 WXEntryActivity 回调 code。
     */
    fun startWeChatLogin() {
        loginGeneration++
        loginJob?.cancel()
        smsCodeJob?.cancel()
        smsCountdownJob?.cancel()
        loginJob = null
        smsCodeJob = null
        smsCountdownJob = null
        pendingLoginRetry = null
        verificationRetryEventId = null
        weChatJob?.cancel()
        weChatJob = null
        weChatState = null
        val generation = ++weChatGeneration
        if (!weChatConfig.configured) {
            _state.update {
                it.copy(
                    loginForm = LoginFormUiState(),
                    weChat = WeChatLoginUiState(WeChatLoginPhase.NOT_CONFIGURED, "当前安装包未配置微信登录"),
                )
            }
            return
        }
        val installed = runCatching { weChatLauncher.isWeChatInstalled() }.getOrDefault(false)
        if (!installed) {
            _state.update {
                it.copy(
                    loginForm = LoginFormUiState(),
                    weChat = WeChatLoginUiState(WeChatLoginPhase.NOT_INSTALLED, "未检测到微信客户端，请先安装微信"),
                )
            }
            return
        }
        val state = WeChatLoginProtocol.newState()
        weChatState = state
        _state.update {
            it.copy(
                loginForm = LoginFormUiState(),
                weChat = WeChatLoginUiState(WeChatLoginPhase.WAITING, "正在打开微信，请在微信内确认登录"),
            )
        }
        val launched = runCatching { weChatLauncher.launchAuth(state) }.getOrDefault(false)
        if (!launched && generation == weChatGeneration) {
            weChatState = null
            _state.update {
                it.copy(weChat = WeChatLoginUiState(WeChatLoginPhase.ERROR, "无法打开微信，请确认已安装微信后重试"))
            }
        }
    }

    /** 取消微信授权等待或换取会话；迟到回调因 state 已清空而被忽略。 */
    fun cancelWeChatLogin() {
        weChatGeneration++
        weChatState = null
        weChatJob?.cancel()
        weChatJob = null
        if (_state.value.weChat.phase != WeChatLoginPhase.IDLE) {
            _state.update { it.copy(weChat = WeChatLoginUiState()) }
        }
    }

    private fun handleWeChatAuthResult(result: WeChatAuthResult) {
        val expected = weChatState ?: return
        if (!WeChatLoginProtocol.stateMatches(expected, result.state)) return
        weChatState = null
        val generation = weChatGeneration
        val sdkError = WeChatLoginProtocol.sdkErrorText(result.errCode)
        if (sdkError != null) {
            _state.update {
                it.copy(
                    weChat = WeChatLoginUiState(
                        phase = if (result.errCode == WeChatLoginProtocol.ERR_USER_CANCEL) {
                            WeChatLoginPhase.CANCELLED
                        } else {
                            WeChatLoginPhase.ERROR
                        },
                        message = sdkError,
                    ),
                )
            }
            return
        }
        val code = result.code?.trim().orEmpty()
        if (code.isBlank()) {
            _state.update {
                it.copy(weChat = WeChatLoginUiState(WeChatLoginPhase.ERROR, "微信未返回授权码，请重试"))
            }
            return
        }
        startWeChatExchange(code, generation)
    }

    private fun startWeChatExchange(code: String, generation: Long) {
        _state.update {
            it.copy(weChat = WeChatLoginUiState(WeChatLoginPhase.EXCHANGING, "正在验证微信授权…"))
        }
        weChatJob?.cancel()
        weChatJob = scope.launch {
            val tokens = try {
                client.exchangeWeChatCode(weChatConfig.relayUrl, code)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Throwable) {
                if (generation != weChatGeneration) return@launch
                _state.update {
                    it.copy(
                        weChat = WeChatLoginUiState(
                            WeChatLoginPhase.ERROR,
                            error.message ?: "微信授权验证失败，请稍后重试",
                        ),
                    )
                }
                return@launch
            }
            if (generation != weChatGeneration) return@launch
            // 只有 openplat 登录放进可重放的 loginJob：若要求酷狗安全验证，重试复用同一份微信凭据，
            // 不重复使用一次性的微信 code。
            launchLogin(LoginMethod.WECHAT) {
                client.loginByOpenPlat(ensureDeviceRegistered(), tokens.openId, tokens.accessToken)
            }
        }
    }

    /** 用户关闭安全验证容器：不重放登录，回到错误态。 */
    fun cancelLoginVerification() {
        pendingLoginRetry = null
        verificationRetryEventId = null
        _state.update {
            it.copy(
                loginForm = it.loginForm.copy(
                    loading = false,
                    verificationEventId = null,
                    error = "已取消安全验证",
                ),
            )
        }
    }

    /** 用户在官方验证页完成验证后，只允许重放一次原登录动作。 */
    fun retryLoginAfterVerification(eventId: String) {
        val action = pendingLoginRetry ?: return
        val method = _state.value.loginForm.method ?: return
        if (eventId.isBlank()) return
        pendingLoginRetry = null
        verificationRetryEventId = eventId
        launchLogin(method, verificationRetry = true, block = action)
    }

    fun refreshProfile() {
        val session = _state.value.session ?: return
        // 用户资料刷新同时刷新每日权益；两者互不阻塞，VIP 失败不会隐藏已有头像/昵称。
        refreshVip()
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
                            profile = profile,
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
                invalidateSession("登录已失效，请重新登录")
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

    fun refreshVip() {
        val session = _state.value.session
        if (session == null) {
            _state.update { it.copy(vip = VipUiState()) }
            return
        }
        vipJob?.cancel()
        _state.update {
            it.copy(
                vip = it.vip.copy(
                    loading = true,
                    claimLoading = false,
                    upgradeLoading = false,
                    error = null,
                    message = null,
                ),
            )
        }
        vipJob = scope.launch {
            try {
                val device = ensureDeviceRegistered()
                val snapshot = loadVipSnapshot(device, session)
                val finalSnapshot = if (_state.value.autoReceiveVip) {
                    autoReceiveVipIfEnabled(device, session, snapshot)
                } else {
                    snapshot
                }
                _state.update { state ->
                    state.copy(
                        vip = state.vip.copy(
                            tvip = finalSnapshot.tvip,
                            svip = finalSnapshot.svip,
                            today = finalSnapshot.today,
                            todayClaimed = finalSnapshot.todayClaimed,
                            loading = false,
                            claimLoading = false,
                            upgradeLoading = false,
                            error = null,
                        ),
                    )
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (expired: KugouAuthExpiredException) {
                invalidateSession("登录已失效，请重新登录")
            } catch (error: Throwable) {
                _state.update {
                    it.copy(
                        vip = it.vip.copy(
                            loading = false,
                            claimLoading = false,
                            upgradeLoading = false,
                            error = error.message ?: "每日权益加载失败，请稍后重试",
                        ),
                    )
                }
            }
        }
    }

    /**
     * 自动领取每日权益：每用户每天最多尝试一次，失败静默并保留原状态；不循环、不阻塞播放。
     * 领取后如果仍未升级且当前没有概念权益，按桌面流程再尝试升级一次，最后重新拉真实状态。
     */
    private suspend fun autoReceiveVipIfEnabled(
        device: KugouDevice,
        session: KugouSession,
        snapshot: VipSnapshot,
    ): VipSnapshot {
        val attemptKey = "${session.userId}:${snapshot.today}"
        if (autoVipAttemptedKey == attemptKey) return snapshot
        if (snapshot.todayClaimed && snapshot.svip?.active == true) {
            autoVipAttemptedKey = attemptKey
            return snapshot
        }
        autoVipAttemptedKey = attemptKey
        if (!snapshot.todayClaimed) {
            runCatching { client.claimDailyVip(device, session, snapshot.today) }
        }
        if (snapshot.svip?.active != true) {
            runCatching { client.upgradeToConceptVip(device, session) }
        }
        return runCatching { loadVipSnapshot(device, session) }.getOrDefault(snapshot)
    }

    /** 外观/行为设置：autoReceiveVip 默认关闭，保存失败会提示重启后可能不保留。 */
    fun setAutoReceiveVip(enabled: Boolean) {
        _state.update { it.copy(autoReceiveVip = enabled) }
        scope.launch {
            val saved = runCatching { settingsStore.saveAutoReceiveVip(enabled) }.isSuccess
            if (!saved) _messages.tryEmit("设置保存失败，重启后可能恢复默认")
            if (enabled && _state.value.session != null) {
                refreshVip()
            }
        }
    }

    /** 领取每日畅听会员。日期在点击时重新向服务器获取，避免跨天后使用旧日期。 */
    fun claimDailyVip() {
        val session = _state.value.session ?: return
        val vip = _state.value.vip
        if (vip.claimLoading || vip.upgradeLoading) return
        if (vip.todayClaimed) {
            _state.update { it.copy(vip = it.vip.copy(message = "今日畅听会员已领取", error = null)) }
            return
        }
        vipJob?.cancel()
        _state.update {
            it.copy(
                vip = it.vip.copy(
                    loading = false,
                    claimLoading = true,
                    upgradeLoading = false,
                    error = null,
                    message = null,
                ),
            )
        }
        vipJob = scope.launch {
            try {
                val device = ensureDeviceRegistered()
                val today = VipProtocol.formatShanghaiDate(client.serverNowMs(device, session))
                val outcome = client.claimDailyVip(device, session, today)
                val snapshot = runCatching { loadVipSnapshot(device, session) }.getOrNull()
                _state.update { state ->
                    val current = state.vip
                    state.copy(
                        vip = current.copy(
                            today = snapshot?.today ?: today,
                            tvip = snapshot?.tvip ?: current.tvip,
                            svip = snapshot?.svip ?: current.svip,
                            todayClaimed = snapshot?.todayClaimed ?: (outcome.success || current.todayClaimed),
                            loading = false,
                            claimLoading = false,
                            upgradeLoading = false,
                            error = if (outcome.success) {
                                if (snapshot == null) "已领取，但权益状态刷新失败，请稍后刷新" else null
                            } else {
                                outcome.message ?: "领取未成功，请稍后重试"
                            },
                            message = if (outcome.success) "已领取今日畅听会员" else null,
                        ),
                    )
                }
                if (outcome.success) _messages.tryEmit("已领取今日畅听会员")
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (expired: KugouAuthExpiredException) {
                invalidateSession("登录已失效，请重新登录")
            } catch (error: Throwable) {
                _state.update {
                    it.copy(
                        vip = it.vip.copy(
                            loading = false,
                            claimLoading = false,
                            upgradeLoading = false,
                            error = error.message ?: "领取失败，请稍后重试",
                        ),
                    )
                }
            }
        }
    }

    /**
     * 在今日畅听会员已领取/生效后升级概念会员。上游 status=1 或 error_code=297002 都算成功；
     * 没有先领取畅听、或已有概念权益时不会发请求。
     */
    fun upgradeToConceptVip() {
        val session = _state.value.session ?: return
        val vip = _state.value.vip
        if (vip.upgradeLoading || vip.claimLoading) return
        if (vip.svip?.active == true) {
            _state.update { it.copy(vip = it.vip.copy(message = "概念会员已生效", error = null)) }
            return
        }
        if (!vip.todayClaimed) {
            _state.update { it.copy(vip = it.vip.copy(error = "请先领取今日畅听会员")) }
            return
        }
        vipJob?.cancel()
        _state.update {
            it.copy(
                vip = it.vip.copy(
                    loading = false,
                    claimLoading = false,
                    upgradeLoading = true,
                    error = null,
                    message = null,
                ),
            )
        }
        vipJob = scope.launch {
            try {
                val device = ensureDeviceRegistered()
                val outcome = client.upgradeToConceptVip(device, session)
                val snapshot = runCatching { loadVipSnapshot(device, session) }.getOrNull()
                _state.update { state ->
                    val current = state.vip
                    val svip = snapshot?.svip ?: if (outcome.success) {
                        VipSubscription(productType = "svip", active = true)
                    } else {
                        current.svip
                    }
                    state.copy(
                        vip = current.copy(
                            svip = svip,
                            today = snapshot?.today ?: current.today,
                            todayClaimed = snapshot?.todayClaimed ?: current.todayClaimed,
                            loading = false,
                            claimLoading = false,
                            upgradeLoading = false,
                            error = if (outcome.success) {
                                if (snapshot == null) "已升级，但权益状态刷新失败，请稍后刷新" else null
                            } else {
                                outcome.message ?: "升级未成功，请稍后重试"
                            },
                            message = if (outcome.success) {
                                if (outcome.alreadyActive) "概念会员今日已升级/已生效" else "已升级概念会员"
                            } else {
                                null
                            },
                        ),
                    )
                }
                if (outcome.success) _messages.tryEmit("已升级概念会员")
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (expired: KugouAuthExpiredException) {
                invalidateSession("登录已失效，请重新登录")
            } catch (error: Throwable) {
                _state.update {
                    it.copy(
                        vip = it.vip.copy(
                            loading = false,
                            claimLoading = false,
                            upgradeLoading = false,
                            error = error.message ?: "升级失败，请稍后重试",
                        ),
                    )
                }
            }
        }
    }

    private suspend fun loadVipSnapshot(
        device: KugouDevice,
        session: KugouSession,
    ): VipSnapshot {
        val today = VipProtocol.formatShanghaiDate(client.serverNowMs(device, session))
        val claimedDays = client.vipMonthRecord(device, session)
        val subscriptions = client.vipDetail(device, session)
        return VipSnapshot(
            today = today,
            todayClaimed = today in claimedDays,
            tvip = subscriptions.firstOrNull { it.productType == "tvip" && it.active },
            svip = subscriptions.firstOrNull { it.productType == "svip" && it.active },
        )
    }

    /** 已购单曲第一页；只在登录后加载，成功后记录真实总数，失败保留错误供重试。 */
    fun loadPurchasedSongs(force: Boolean = false) {
        val session = _state.value.session ?: return
        val current = _state.value.purchased.songs
        if (current.loading || current.loadingMore) return
        if (current.loaded && !force) return
        purchasedSongsJob?.cancel()
        _state.update {
            it.copy(purchased = it.purchased.copy(songs = current.copy(loading = true, error = null)))
        }
        purchasedSongsJob = scope.launch {
            try {
                val device = ensureDeviceRegistered()
                val page = client.purchasedSongs(device, session, page = 1, pageSize = PURCHASED_PAGE_SIZE)
                if (_state.value.session?.userId != session.userId) return@launch
                _state.update { state ->
                    state.copy(
                        purchased = state.purchased.copy(
                            songs = PurchasedListUiState(
                                items = page.songs,
                                total = page.total,
                                page = 1,
                                hasMore = page.songs.isNotEmpty() && page.songs.size < page.total,
                                loading = false,
                                loaded = true,
                            ),
                        ),
                    )
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (expired: KugouAuthExpiredException) {
                invalidateSession("登录已失效，请重新登录")
            } catch (error: Throwable) {
                if (_state.value.session?.userId != session.userId) return@launch
                _state.update {
                    it.copy(
                        purchased = it.purchased.copy(
                            songs = it.purchased.songs.copy(
                                loading = false,
                                error = error.message ?: "已购单曲加载失败，请稍后重试",
                            ),
                        ),
                    )
                }
            }
        }
    }

    fun loadMorePurchasedSongs() {
        val session = _state.value.session ?: return
        val current = _state.value.purchased.songs
        if (current.loading || current.loadingMore || !current.hasMore) return
        val nextPage = current.page + 1
        purchasedSongsJob?.cancel()
        _state.update {
            it.copy(purchased = it.purchased.copy(songs = current.copy(loadingMore = true, error = null)))
        }
        purchasedSongsJob = scope.launch {
            try {
                val device = ensureDeviceRegistered()
                val page = client.purchasedSongs(device, session, nextPage, PURCHASED_PAGE_SIZE)
                if (_state.value.session?.userId != session.userId) return@launch
                _state.update { state ->
                    val old = state.purchased.songs
                    val merged = old.items + page.songs.filter { item -> old.items.none { it.id == item.id } }
                    state.copy(
                        purchased = state.purchased.copy(
                            songs = old.copy(
                                items = merged,
                                total = page.total,
                                page = nextPage,
                                hasMore = page.songs.isNotEmpty() && merged.size < page.total,
                                loadingMore = false,
                            ),
                        ),
                    )
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (expired: KugouAuthExpiredException) {
                invalidateSession("登录已失效，请重新登录")
            } catch (error: Throwable) {
                if (_state.value.session?.userId != session.userId) return@launch
                _state.update {
                    it.copy(
                        purchased = it.purchased.copy(
                            songs = it.purchased.songs.copy(
                                loadingMore = false,
                                error = error.message ?: "加载更多已购单曲失败，请稍后重试",
                            ),
                        ),
                    )
                }
            }
        }
    }

    /** 已购专辑第一页；与单曲独立加载。 */
    fun loadPurchasedAlbums(force: Boolean = false) {
        val session = _state.value.session ?: return
        val current = _state.value.purchased.albums
        if (current.loading || current.loadingMore) return
        if (current.loaded && !force) return
        purchasedAlbumsJob?.cancel()
        _state.update {
            it.copy(purchased = it.purchased.copy(albums = current.copy(loading = true, error = null)))
        }
        purchasedAlbumsJob = scope.launch {
            try {
                val device = ensureDeviceRegistered()
                val page = client.purchasedAlbums(device, session, page = 1, pageSize = PURCHASED_PAGE_SIZE)
                if (_state.value.session?.userId != session.userId) return@launch
                _state.update { state ->
                    state.copy(
                        purchased = state.purchased.copy(
                            albums = PurchasedListUiState(
                                items = page.albums,
                                total = page.total,
                                page = 1,
                                hasMore = page.albums.isNotEmpty() && page.albums.size < page.total,
                                loading = false,
                                loaded = true,
                            ),
                        ),
                    )
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (expired: KugouAuthExpiredException) {
                invalidateSession("登录已失效，请重新登录")
            } catch (error: Throwable) {
                if (_state.value.session?.userId != session.userId) return@launch
                _state.update {
                    it.copy(
                        purchased = it.purchased.copy(
                            albums = it.purchased.albums.copy(
                                loading = false,
                                error = error.message ?: "已购专辑加载失败，请稍后重试",
                            ),
                        ),
                    )
                }
            }
        }
    }

    fun loadMorePurchasedAlbums() {
        val session = _state.value.session ?: return
        val current = _state.value.purchased.albums
        if (current.loading || current.loadingMore || !current.hasMore) return
        val nextPage = current.page + 1
        purchasedAlbumsJob?.cancel()
        _state.update {
            it.copy(purchased = it.purchased.copy(albums = current.copy(loadingMore = true, error = null)))
        }
        purchasedAlbumsJob = scope.launch {
            try {
                val device = ensureDeviceRegistered()
                val page = client.purchasedAlbums(device, session, nextPage, PURCHASED_PAGE_SIZE)
                if (_state.value.session?.userId != session.userId) return@launch
                _state.update { state ->
                    val old = state.purchased.albums
                    val merged = old.items + page.albums.filter { item -> old.items.none { it.id == item.id } }
                    state.copy(
                        purchased = state.purchased.copy(
                            albums = old.copy(
                                items = merged,
                                total = page.total,
                                page = nextPage,
                                hasMore = page.albums.isNotEmpty() && merged.size < page.total,
                                loadingMore = false,
                            ),
                        ),
                    )
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (expired: KugouAuthExpiredException) {
                invalidateSession("登录已失效，请重新登录")
            } catch (error: Throwable) {
                if (_state.value.session?.userId != session.userId) return@launch
                _state.update {
                    it.copy(
                        purchased = it.purchased.copy(
                            albums = it.purchased.albums.copy(
                                loadingMore = false,
                                error = error.message ?: "加载更多已购专辑失败，请稍后重试",
                            ),
                        ),
                    )
                }
            }
        }
    }

    /** 打开已购专辑：加载第一页真实歌曲；更早的专辑请求会因 album 不匹配而丢弃。 */
    fun openAlbum(album: PurchasedAlbum) {
        albumJob?.cancel()
        _state.update {
            it.copy(albumDetail = AlbumDetailUiState(album = album, loading = true))
        }
        albumJob = scope.launch {
            try {
                val device = ensureDeviceRegistered()
                val page = client.albumSongs(
                    device = device,
                    albumId = album.id,
                    page = 1,
                    pageSize = 30,
                    session = _state.value.session,
                )
                if (_state.value.albumDetail.album?.id != album.id) return@launch
                _state.update {
                    it.copy(
                        albumDetail = AlbumDetailUiState(
                            album = album,
                            tracks = page.tracks,
                            loading = false,
                            hasMore = page.hasMore,
                            page = 1,
                        ),
                    )
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (expired: KugouAuthExpiredException) {
                invalidateSession("登录已失效，请重新登录")
            } catch (error: Throwable) {
                if (_state.value.albumDetail.album?.id != album.id) return@launch
                _state.update {
                    it.copy(
                        albumDetail = it.albumDetail.copy(
                            loading = false,
                            error = error.message ?: "专辑歌曲加载失败，请稍后重试",
                        ),
                    )
                }
            }
        }
    }

    fun loadMoreAlbumSongs() {
        val detail = _state.value.albumDetail
        val album = detail.album ?: return
        if (detail.loading || detail.loadingMore || !detail.hasMore) return
        val nextPage = detail.page + 1
        _state.update { it.copy(albumDetail = detail.copy(loadingMore = true, error = null)) }
        albumJob = scope.launch {
            try {
                val device = ensureDeviceRegistered()
                val page = client.albumSongs(
                    device = device,
                    albumId = album.id,
                    page = nextPage,
                    pageSize = 30,
                    session = _state.value.session,
                )
                val current = _state.value.albumDetail
                if (current.album?.id != album.id) return@launch
                val merged = current.tracks + page.tracks.filter { item ->
                    current.tracks.none { it.id == item.id }
                }
                _state.update {
                    it.copy(
                        albumDetail = current.copy(
                            tracks = merged,
                            page = nextPage,
                            loadingMore = false,
                            hasMore = page.hasMore && page.tracks.isNotEmpty(),
                        ),
                    )
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (expired: KugouAuthExpiredException) {
                invalidateSession("登录已失效，请重新登录")
            } catch (error: Throwable) {
                if (_state.value.albumDetail.album?.id != album.id) return@launch
                _state.update {
                    it.copy(
                        albumDetail = it.albumDetail.copy(
                            loadingMore = false,
                            error = error.message ?: "加载更多专辑歌曲失败，请稍后重试",
                        ),
                    )
                }
            }
        }
    }

    fun closeAlbum() {
        albumJob?.cancel()
        albumJob = null
        _state.update { it.copy(albumDetail = AlbumDetailUiState()) }
    }

    fun logout() {
        qrGeneration++
        loginGeneration++
        autoVipAttemptedKey = null
        qrJob?.cancel()
        loginJob?.cancel()
        smsCodeJob?.cancel()
        smsCountdownJob?.cancel()
        cancelWeChatLogin()
        profileJob?.cancel()
        vipJob?.cancel()
        purchasedSongsJob?.cancel()
        purchasedAlbumsJob?.cancel()
        albumJob?.cancel()
        qrJob = null
        loginJob = null
        smsCodeJob = null
        smsCountdownJob = null
        profileJob = null
        vipJob = null
        purchasedSongsJob = null
        purchasedAlbumsJob = null
        albumJob = null
        pendingLoginRetry = null
        verificationRetryEventId = null
        if (_state.value.session == null) {
            _state.update {
                it.copy(
                    qr = QrLoginUiState(),
                    loginForm = LoginFormUiState(),
                    weChat = WeChatLoginUiState(),
                    vip = VipUiState(),
                    purchased = PurchasedUiState(),
                    albumDetail = AlbumDetailUiState(),
                    profileError = null,
                    profileLoading = false,
                    profile = null,
                )
            }
            return
        }
        store.clearSession()
        _state.value = AuthUiState(autoReceiveVip = _state.value.autoReceiveVip)
        onSessionChanged?.invoke()
        _messages.tryEmit("已退出登录，匿名播放仍可用")
    }

    fun onAuthExpired() {
        invalidateSession("登录已失效，请重新登录")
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
        cancelWeChatLogin()
        vipJob?.cancel()
        vipJob = null
        purchasedSongsJob?.cancel()
        purchasedAlbumsJob?.cancel()
        albumJob?.cancel()
        purchasedSongsJob = null
        purchasedAlbumsJob = null
        albumJob = null
        autoVipAttemptedKey = null
        if (_state.value.session != null) {
            store.clearSession()
            _state.value = AuthUiState(
                profileError = message,
                autoReceiveVip = _state.value.autoReceiveVip,
            )
            onSessionChanged?.invoke()
        }
        _messages.tryEmit(message)
    }

    private fun launchLogin(
        method: LoginMethod,
        verificationRetry: Boolean = false,
        block: suspend () -> KugouSession,
    ) {
        if (!verificationRetry) {
            pendingLoginRetry = null
            verificationRetryEventId = null
        }
        val generation = ++loginGeneration
        loginJob?.cancel()
        _state.update {
            it.copy(
                loginForm = it.loginForm.copy(
                    method = method,
                    loading = true,
                    error = null,
                    message = null,
                    verificationEventId = null,
                ),
            )
        }
        loginJob = scope.launch {
            try {
                val session = block()
                if (generation != loginGeneration) return@launch
                if (!store.saveSession(session)) {
                    throw KugouException("无法安全保存登录凭据，请重试")
                }
                smsCountdownJob?.cancel()
                smsCountdownJob = null
                pendingLoginRetry = null
                verificationRetryEventId = null
                _state.update {
                    it.copy(
                        session = session,
                        qr = QrLoginUiState(),
                        purchased = PurchasedUiState(),
                        albumDetail = AlbumDetailUiState(),
                        loginForm = it.loginForm.copy(
                            method = method,
                            loading = false,
                            smsCountdown = 0,
                            error = null,
                            message = "登录成功",
                            verificationEventId = null,
                        ),
                        profileLoading = true,
                        profileError = null,
                    )
                }
                onSessionChanged?.invoke()
                _messages.tryEmit("登录成功")
                autoVipAttemptedKey = null
                profileJob?.cancel()
                refreshProfile()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (verification: KugouLoginVerificationException) {
                if (generation != loginGeneration) return@launch
                if (verificationRetryEventId == verification.eventId) {
                    // 完成验证后仍要求同一验证：进入明确终态，不自动循环弹页或重放凭据。
                    pendingLoginRetry = null
                    _state.update {
                        it.copy(
                            loginForm = it.loginForm.copy(
                                loading = false,
                                error = "完成安全验证后登录仍未通过，请稍后重试",
                                verificationEventId = null,
                            ),
                        )
                    }
                } else {
                    pendingLoginRetry = block
                    _state.update {
                        it.copy(
                            loginForm = it.loginForm.copy(
                                loading = false,
                                error = "需要完成酷狗安全验证",
                                verificationEventId = verification.eventId,
                            ),
                        )
                    }
                }
            } catch (error: Throwable) {
                if (generation != loginGeneration) return@launch
                pendingLoginRetry = null
                _state.update {
                    it.copy(
                        loginForm = it.loginForm.copy(
                            loading = false,
                            error = error.message ?: "登录失败，请稍后重试",
                        ),
                    )
                }
            }
        }
    }

    private fun startSmsCountdown() {
        smsCountdownJob?.cancel()
        smsCountdownJob = scope.launch {
            for (left in SMS_COUNTDOWN_SECONDS downTo 1) {
                _state.update {
                    it.copy(loginForm = it.loginForm.copy(smsCountdown = left))
                }
                delay(1_000L)
            }
            _state.update {
                it.copy(loginForm = it.loginForm.copy(smsCountdown = 0))
            }
        }
    }

    private companion object {
        const val QR_POLL_INTERVAL_MS = 2500L
        const val QR_LOGIN_TIMEOUT_MS = 120_000L
        const val SMS_COUNTDOWN_SECONDS = 60
        const val PURCHASED_PAGE_SIZE = 30
    }
}
