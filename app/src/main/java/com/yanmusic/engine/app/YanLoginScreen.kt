package com.yanmusic.engine.app

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.ChatBubble
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.QrCode2
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Smartphone
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.yanmusic.engine.ui.theme.YanTheme
import androidx.compose.material3.HorizontalDivider

/**
 * 全屏登录页，按桌面 YanMusic 2.0.1 的 views/Login.vue 对照实现：
 * 渐变背景、左上返回圆钮、首次使用提示胶囊、420dp 高圆角卡片，
 * 卡片正文 + 底部“其他登录方式”圆形图标切换。
 *
 * 当前已接入酷狗扫码、手机验证码、账号密码、手动 token 和微信登录。
 * 微信登录沿用桌面端微信页签的视觉语言（绿色 #07C160、白卡片圆角图标、状态字与底部按钮），
 * 交互改为通过微信 OpenSDK 直接拉起微信 App 授权（不扫码）；未配置凭据或未安装微信时
 * 显示明确提示，不伪造二维码或登录状态。
 */
@Composable
internal fun YanLoginScreen(
    auth: AuthManager,
    authState: AuthUiState,
    onDismiss: () -> Unit,
) {
    val palette = YanTheme.palette
    var method by remember { mutableStateOf(LoginMethod.KUGOU_QR) }
    BackHandler { onDismiss() }

    LaunchedEffect(method) {
        when (method) {
            LoginMethod.KUGOU_QR -> {
                auth.cancelWeChatLogin()
                if (authState.qr.phase == QrLoginPhase.IDLE) auth.startQrLogin()
            }
            LoginMethod.WECHAT -> auth.cancelQrLogin()
            else -> {
                auth.cancelQrLogin()
                auth.cancelWeChatLogin()
            }
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.linearGradient(
                    listOf(palette.background, palette.card.copy(alpha = 0.62f), palette.background),
                ),
            )
            .windowInsetsPadding(WindowInsets.safeDrawing),
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            drawCircle(
                brush = Brush.radialGradient(
                    listOf(palette.accent.copy(alpha = 0.05f), Color.Transparent),
                    center = Offset(size.width / 2f, size.height / 2f),
                    radius = size.minDimension * 0.7f,
                ),
                radius = size.minDimension * 0.7f,
                center = Offset(size.width / 2f, size.height / 2f),
            )
        }
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
                .padding(top = 64.dp, bottom = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            FirstUseTip()
            Spacer(Modifier.height(16.dp))
            LoginCard(
                method = method,
                auth = auth,
                authState = authState,
                onSelectMethod = { method = it },
            )
        }
        Box(
            modifier = Modifier
                .align(Alignment.TopStart)
                .padding(20.dp)
                .size(40.dp)
                .clip(CircleShape)
                .background(palette.rowHover)
                .clickable(onClick = onDismiss),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                contentDescription = "返回",
                tint = palette.textPrimary,
                modifier = Modifier.size(22.dp),
            )
        }
    }
    val verificationEventId = authState.loginForm.verificationEventId
    if (!verificationEventId.isNullOrBlank()) {
        KugouVerificationDialog(
            eventId = verificationEventId,
            onCancel = { auth.cancelLoginVerification() },
            onRetryOnce = { auth.retryLoginAfterVerification(verificationEventId) },
        )
    }
}

@Composable
private fun FirstUseTip() {
    val palette = YanTheme.palette
    val textColor = if (palette.isDark) Color(0xFFFCD34D) else Color(0xFFB45309)
    Row(
        modifier = Modifier
            .clip(CircleShape)
            .background(palette.warning.copy(alpha = if (palette.isDark) 0.14f else 0.12f))
            .border(1.dp, palette.warning.copy(alpha = 0.25f), CircleShape)
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Box(
            modifier = Modifier
                .size(20.dp)
                .clip(CircleShape)
                .background(palette.warning.copy(alpha = 0.22f)),
            contentAlignment = Alignment.Center,
        ) {
            Box(
                modifier = Modifier
                    .size(14.dp)
                    .clip(CircleShape)
                    .background(palette.warning),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Rounded.Info,
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(10.dp),
                )
            }
        }
        Text(
            text = buildAnnotatedString {
                append("首次使用请先注册")
                withStyle(SpanStyle(textDecoration = TextDecoration.Underline)) {
                    append("《酷狗概念版》")
                }
                append("账号")
            },
            color = textColor,
            fontSize = 13.sp,
            fontWeight = FontWeight.Bold,
            lineHeight = 18.sp,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun LoginCard(
    method: LoginMethod,
    auth: AuthManager,
    authState: AuthUiState,
    onSelectMethod: (LoginMethod) -> Unit,
) {
    val palette = YanTheme.palette
    val shape = RoundedCornerShape(36.dp)
    Column(
        modifier = Modifier
            .widthIn(max = 420.dp)
            .fillMaxWidth()
            .shadow(26.dp, shape, clip = false)
            .clip(shape)
            .background(palette.elevated)
            .border(1.dp, palette.border.copy(alpha = 0.85f), shape),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 366.dp)
                .padding(horizontal = 40.dp)
                .padding(top = 32.dp, bottom = 8.dp),
            contentAlignment = Alignment.Center,
        ) {
            when (method) {
                LoginMethod.KUGOU_QR -> QrLoginContent(auth, authState.qr)
                LoginMethod.SMS -> SmsLoginContent(auth, authState.loginForm)
                LoginMethod.PASSWORD -> PasswordLoginContent(auth, authState.loginForm)
                LoginMethod.TOKEN -> TokenLoginContent(auth, authState.loginForm)
                LoginMethod.WECHAT -> WeChatLoginContent(auth, authState.weChat, authState.loginForm)
            }
        }
        OtherLoginMethods(current = method, onSelect = onSelectMethod)
    }
}

@Composable
private fun OtherLoginMethods(current: LoginMethod, onSelect: (LoginMethod) -> Unit) {
    val palette = YanTheme.palette
    val all = listOf(
        LoginMethod.KUGOU_QR to "扫码登录",
        LoginMethod.SMS to "验证码登录",
        LoginMethod.PASSWORD to "账号登录",
        LoginMethod.WECHAT to "微信登录",
        LoginMethod.TOKEN to "Token 登录",
    )
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 40.dp)
            .padding(bottom = 32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        HorizontalDivider(color = palette.border, thickness = 1.dp)
        Column(
            modifier = Modifier.fillMaxWidth().padding(top = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                text = "其他登录方式",
                color = palette.textPrimary.copy(alpha = 0.50f),
                fontSize = 12.sp,
                fontWeight = FontWeight.Black,
                letterSpacing = 4.sp,
            )
            Spacer(Modifier.height(16.dp))
            Row(
                horizontalArrangement = Arrangement.spacedBy(14.dp, Alignment.CenterHorizontally),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                all.filter { it.first != current }.forEach { (method, label) ->
                    OtherLoginMethodIcon(method = method, label = label, onClick = { onSelect(method) })
                }
            }
        }
    }
}

@Composable
private fun OtherLoginMethodIcon(
    method: LoginMethod,
    label: String,
    onClick: () -> Unit,
) {
    val palette = YanTheme.palette
    val icon: ImageVector = when (method) {
        LoginMethod.KUGOU_QR -> Icons.Rounded.QrCode2
        LoginMethod.SMS -> Icons.Rounded.Smartphone
        LoginMethod.PASSWORD -> Icons.Rounded.Person
        LoginMethod.TOKEN -> Icons.Rounded.Key
        LoginMethod.WECHAT -> Icons.Rounded.ChatBubble
    }
    val tint = if (method == LoginMethod.WECHAT) {
        Color(0xFF07C160).copy(alpha = 0.6f)
    } else {
        palette.textPrimary.copy(alpha = 0.50f)
    }
    Box(
        modifier = Modifier
            .size(56.dp)
            .clip(CircleShape)
            .border(1.dp, palette.border, CircleShape)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = tint,
            modifier = Modifier.size(if (method == LoginMethod.WECHAT) 26.dp else 22.dp),
        )
    }
}

@Composable
private fun LoginHeader(title: String, subtitle: String) {
    val palette = YanTheme.palette
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            text = title,
            color = palette.textPrimary,
            fontSize = 26.sp,
            fontWeight = FontWeight.Black,
            letterSpacing = (-0.5).sp,
            lineHeight = 31.sp,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(4.dp))
        Text(
            text = subtitle,
            color = palette.textPrimary.copy(alpha = 0.60f),
            fontSize = 13.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = 1.5.sp,
            lineHeight = 18.sp,
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
private fun QrLoginContent(auth: AuthManager, state: QrLoginUiState) {
    val palette = YanTheme.palette
    val qrImage = remember(state.imageDataUrl) { decodeQrImage(state.imageDataUrl) }
    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        LoginHeader("扫码登录", "使用酷狗概念版扫码")
        Spacer(Modifier.height(16.dp))
        Box(
            modifier = Modifier
                .size(192.dp)
                .shadow(12.dp, RoundedCornerShape(28.dp), clip = false)
                .clip(RoundedCornerShape(28.dp))
                .background(Color.White)
                .border(1.dp, Color.Black.copy(alpha = 0.04f), RoundedCornerShape(28.dp)),
            contentAlignment = Alignment.Center,
        ) {
            if (qrImage != null) {
                Image(
                    bitmap = qrImage,
                    contentDescription = "酷狗登录二维码",
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxSize().padding(14.dp),
                )
            } else if (state.phase == QrLoginPhase.LOADING) {
                CircularProgressIndicator(
                    modifier = Modifier.size(30.dp),
                    strokeWidth = 3.dp,
                    color = palette.accent,
                )
            } else {
                Text(
                    text = "二维码暂时不可用",
                    color = Color(0xFF4D4D55),
                    fontSize = 12.5.sp,
                )
            }
            when (state.phase) {
                QrLoginPhase.EXPIRED, QrLoginPhase.ERROR -> QrOverlay(
                    message = state.message.ifBlank {
                        if (state.phase == QrLoginPhase.ERROR) "二维码加载失败" else "二维码已过期"
                    },
                    action = "重新加载",
                    onAction = { auth.startQrLogin() },
                )
                QrLoginPhase.SCANNED -> QrConfirmOverlay()
                else -> Unit
            }
        }
        Spacer(Modifier.height(10.dp))
        Box(modifier = Modifier.fillMaxWidth().height(36.dp)) {
            Text(
                text = when (state.phase) {
                    QrLoginPhase.EXPIRED -> "二维码已过期"
                    QrLoginPhase.ERROR -> "二维码加载失败"
                    QrLoginPhase.SCANNED -> "请在手机端确认"
                    else -> "等待扫码中"
                },
                color = palette.textPrimary.copy(alpha = 0.40f),
                fontSize = 11.sp,
                fontWeight = FontWeight.Black,
                letterSpacing = 3.sp,
                modifier = Modifier.align(Alignment.Center),
            )
            Box(
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .size(28.dp)
                    .clip(CircleShape)
                    .clickable { auth.startQrLogin() },
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Rounded.Refresh,
                    contentDescription = "刷新二维码",
                    tint = palette.textPrimary.copy(alpha = 0.40f),
                    modifier = Modifier.size(14.dp),
                )
            }
        }
    }
}

@Composable
private fun QrConfirmOverlay() {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.White.copy(alpha = 0.96f)),
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Box(
                modifier = Modifier.size(56.dp).clip(CircleShape).background(Color(0xFF22C55E)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Rounded.Check,
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(32.dp),
                )
            }
            Spacer(Modifier.height(16.dp))
            Text(
                text = "请在手机端确认",
                color = Color(0xFF4D4D55),
                fontSize = 14.sp,
                fontWeight = FontWeight.Black,
            )
        }
    }
}

@Composable
private fun QrOverlay(message: String, action: String, onAction: () -> Unit) {
    val palette = YanTheme.palette
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.White.copy(alpha = 0.95f)),
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                text = message,
                color = Color(0xFF4D4D55).copy(alpha = 0.65f),
                fontSize = 13.sp,
                fontWeight = FontWeight.Black,
                textAlign = TextAlign.Center,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(horizontal = 16.dp),
            )
            Spacer(Modifier.height(12.dp))
            Text(
                text = action,
                color = palette.accent,
                fontSize = 13.sp,
                fontWeight = FontWeight.Black,
                modifier = Modifier
                    .clip(CircleShape)
                    .clickable(onClick = onAction)
                    .padding(horizontal = 12.dp, vertical = 8.dp),
            )
        }
    }
}

@Composable
private fun SmsLoginContent(auth: AuthManager, form: LoginFormUiState) {
    val focus = LocalFocusManager.current
    var mobile by rememberSaveable { mutableStateOf("") }
    var code by remember { mutableStateOf("") }
    val loading = form.loading && form.method == LoginMethod.SMS
    val sending = form.sendingCode && form.method == LoginMethod.SMS
    val error = form.error.takeIf { form.method == LoginMethod.SMS }
    val success = form.message.takeIf {
        form.method == LoginMethod.SMS && it == "验证码已发送"
    }
    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        LoginHeader("验证码登录", "无需密码，快捷安全")
        Spacer(Modifier.height(16.dp))
        LoginTextField(
            value = mobile,
            onValueChange = { mobile = it.filter(Char::isDigit).take(11) },
            placeholder = "手机号码",
            keyboardType = KeyboardType.Phone,
            imeAction = ImeAction.Next,
            onNext = { focus.moveFocus(FocusDirection.Down) },
        )
        Spacer(Modifier.height(16.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            LoginTextField(
                value = code,
                onValueChange = { code = it.filter(Char::isDigit).take(6) },
                placeholder = "验证码",
                keyboardType = KeyboardType.Number,
                imeAction = ImeAction.Done,
                onDone = {
                    focus.clearFocus()
                    auth.loginBySms(mobile, code)
                },
                modifier = Modifier.weight(1f),
            )
            LoginSecondaryButton(
                text = when {
                    sending -> "发送中…"
                    form.smsCountdown > 0 -> "${form.smsCountdown}s"
                    else -> "获取验证码"
                },
                enabled = !sending && form.smsCountdown == 0 && !loading,
                onClick = { auth.sendSmsCode(mobile) },
            )
        }
        Spacer(Modifier.height(4.dp))
        LoginFeedback(error = error, success = success)
        Spacer(Modifier.height(4.dp))
        LoginPrimaryButton(
            text = "立即登录",
            loading = loading,
            enabled = !loading,
            onClick = {
                focus.clearFocus()
                auth.loginBySms(mobile, code)
            },
        )
    }
}

@Composable
private fun PasswordLoginContent(auth: AuthManager, form: LoginFormUiState) {
    val focus = LocalFocusManager.current
    var username by rememberSaveable { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    val loading = form.loading && form.method == LoginMethod.PASSWORD
    val error = form.error.takeIf { form.method == LoginMethod.PASSWORD }
    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        LoginHeader("账号登录", "可能需要安全验证")
        Spacer(Modifier.height(16.dp))
        LoginTextField(
            value = username,
            onValueChange = { username = it.take(120) },
            placeholder = "用户名",
            imeAction = ImeAction.Next,
            onNext = { focus.moveFocus(FocusDirection.Down) },
        )
        Spacer(Modifier.height(16.dp))
        LoginTextField(
            value = password,
            onValueChange = { password = it.take(200) },
            placeholder = "密码",
            visualTransformation = PasswordVisualTransformation(),
            imeAction = ImeAction.Done,
            onDone = {
                focus.clearFocus()
                auth.loginByPassword(username, password)
            },
        )
        Spacer(Modifier.height(4.dp))
        LoginFeedback(error = error)
        Spacer(Modifier.height(4.dp))
        LoginPrimaryButton(
            text = "立即登录",
            loading = loading,
            enabled = !loading && username.isNotBlank() && password.isNotBlank(),
            onClick = {
                focus.clearFocus()
                auth.loginByPassword(username, password)
            },
        )
    }
}

@Composable
private fun TokenLoginContent(auth: AuthManager, form: LoginFormUiState) {
    val focus = LocalFocusManager.current
    var token by remember { mutableStateOf("") }
    var userId by remember { mutableStateOf("") }
    val palette = YanTheme.palette
    val loading = form.loading && form.method == LoginMethod.TOKEN
    val error = form.error.takeIf { form.method == LoginMethod.TOKEN }
    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        LoginHeader("Token 登录", "手动提供账号 token")
        Spacer(Modifier.height(16.dp))
        LoginTextField(
            value = token,
            onValueChange = { token = it.take(4096) },
            placeholder = "账号 token",
            visualTransformation = PasswordVisualTransformation(),
            imeAction = ImeAction.Next,
            onNext = { focus.moveFocus(FocusDirection.Down) },
        )
        Spacer(Modifier.height(12.dp))
        LoginTextField(
            value = userId,
            onValueChange = { userId = it.filter(Char::isDigit).take(20) },
            placeholder = "UserID（上游验证需要）",
            keyboardType = KeyboardType.Number,
            imeAction = ImeAction.Done,
            onDone = {
                focus.clearFocus()
                auth.loginByToken(token, userId)
            },
        )
        Text(
            text = "token 等同账号凭据；登录前会向酷狗验证，仅以加密形式保存在本机，不写入日志。",
            color = palette.textTertiary,
            fontSize = 11.sp,
            lineHeight = 16.sp,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(top = 8.dp, start = 8.dp, end = 8.dp),
        )
        Spacer(Modifier.height(2.dp))
        LoginFeedback(error = error)
        Spacer(Modifier.height(4.dp))
        LoginPrimaryButton(
            text = "立即登录",
            loading = loading,
            enabled = !loading && token.isNotBlank() && userId.isNotBlank(),
            onClick = {
                focus.clearFocus()
                auth.loginByToken(token, userId)
            },
        )
    }
}

@Composable
private fun WeChatLoginContent(auth: AuthManager, state: WeChatLoginUiState, form: LoginFormUiState) {
    val palette = YanTheme.palette
    val weChatGreen = Color(0xFF07C160)
    val notConfigured = !auth.weChatConfigured || state.phase == WeChatLoginPhase.NOT_CONFIGURED
    val formIsWeChat = form.method == LoginMethod.WECHAT
    val exchanging = formIsWeChat && form.loading
    val phase = when {
        exchanging -> WeChatLoginPhase.EXCHANGING
        formIsWeChat && form.error != null -> WeChatLoginPhase.ERROR
        formIsWeChat && form.message == "登录成功" -> WeChatLoginPhase.SUCCESS
        else -> state.phase
    }
    val message = if (formIsWeChat && form.error != null) form.error.orEmpty() else state.message
    val waiting = phase == WeChatLoginPhase.WAITING
    val busy = waiting || exchanging
    val statusLabel = if (notConfigured) {
        "未配置微信登录"
    } else {
        when (phase) {
            WeChatLoginPhase.IDLE, WeChatLoginPhase.WAITING -> "等待微信确认"
            WeChatLoginPhase.EXCHANGING -> "正在验证授权"
            WeChatLoginPhase.SUCCESS -> "登录成功"
            WeChatLoginPhase.CANCELLED -> "已取消微信登录"
            WeChatLoginPhase.ERROR -> "微信登录未完成"
            WeChatLoginPhase.NOT_CONFIGURED -> "未配置微信登录"
            WeChatLoginPhase.NOT_INSTALLED -> "未安装微信客户端"
        }
    }
    val cardHint = when {
        notConfigured -> "此安装包未配置微信登录"
        phase == WeChatLoginPhase.NOT_INSTALLED -> "未检测到微信客户端"
        phase == WeChatLoginPhase.WAITING -> "请在微信内确认"
        phase == WeChatLoginPhase.EXCHANGING -> "正在验证授权"
        phase == WeChatLoginPhase.CANCELLED -> "已取消微信登录"
        phase == WeChatLoginPhase.ERROR -> "微信登录未完成"
        phase == WeChatLoginPhase.SUCCESS -> "登录成功"
        else -> "点击下方按钮打开微信"
    }
    val buttonText = when {
        exchanging -> "正在登录…"
        waiting -> "等待微信确认…"
        phase == WeChatLoginPhase.NOT_INSTALLED -> "重新检测"
        phase == WeChatLoginPhase.IDLE -> "打开微信登录"
        else -> "重新打开微信"
    }
    val showError = !notConfigured && phase in setOf(WeChatLoginPhase.ERROR, WeChatLoginPhase.NOT_INSTALLED)
    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        LoginHeader("微信登录", "打开微信，在微信内确认登录")
        Spacer(Modifier.height(16.dp))
        Box(
            modifier = Modifier
                .size(192.dp)
                .shadow(12.dp, RoundedCornerShape(28.dp), clip = false)
                .clip(RoundedCornerShape(28.dp))
                .background(Color.White)
                .border(1.dp, Color.Black.copy(alpha = 0.04f), RoundedCornerShape(28.dp)),
            contentAlignment = Alignment.Center,
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Box(
                    modifier = Modifier
                        .size(64.dp)
                        .clip(CircleShape)
                        .background(weChatGreen),
                    contentAlignment = Alignment.Center,
                ) {
                    if (busy) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(28.dp),
                            strokeWidth = 3.dp,
                            color = Color.White,
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Rounded.ChatBubble,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(32.dp),
                        )
                    }
                }
                Spacer(Modifier.height(12.dp))
                Text(
                    text = cardHint,
                    color = Color(0xFF4D4D55),
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.Black,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(horizontal = 16.dp),
                )
            }
        }
        Spacer(Modifier.height(10.dp))
        Box(modifier = Modifier.fillMaxWidth().height(36.dp)) {
            Text(
                text = statusLabel,
                color = if (waiting) weChatGreen else palette.textPrimary.copy(alpha = 0.40f),
                fontSize = 11.sp,
                fontWeight = FontWeight.Black,
                letterSpacing = 3.sp,
                modifier = Modifier.align(Alignment.Center),
            )
            Box(
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .size(28.dp)
                    .clip(CircleShape)
                    .clickable(enabled = !notConfigured && !exchanging) { auth.startWeChatLogin() },
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Rounded.Refresh,
                    contentDescription = "重新打开微信",
                    tint = palette.textPrimary.copy(alpha = if (notConfigured || exchanging) 0.20f else 0.40f),
                    modifier = Modifier.size(14.dp),
                )
            }
        }
        Spacer(Modifier.height(4.dp))
        if (notConfigured) {
            Text(
                text = "当前安装包未配置微信登录，请使用其他方式登录。",
                color = palette.textTertiary,
                fontSize = 11.sp,
                lineHeight = 16.sp,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(horizontal = 8.dp),
            )
            Spacer(Modifier.height(12.dp))
        } else {
            LoginFeedback(error = if (showError) message else null)
            Spacer(Modifier.height(4.dp))
            LoginPrimaryButton(
                text = buttonText,
                loading = busy,
                enabled = !busy,
                containerColor = weChatGreen,
                onClick = { auth.startWeChatLogin() },
            )
        }
    }
}

@Composable
private fun LoginTextField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
    keyboardType: KeyboardType = KeyboardType.Text,
    imeAction: ImeAction = ImeAction.Next,
    onDone: (() -> Unit)? = null,
    onNext: (() -> Unit)? = null,
    visualTransformation: VisualTransformation = VisualTransformation.None,
) {
    val palette = YanTheme.palette
    val shape = RoundedCornerShape(16.dp)
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(56.dp)
            .clip(shape)
            .background(palette.track)
            .padding(start = 24.dp, end = 12.dp),
        contentAlignment = Alignment.CenterStart,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            BasicTextField(
                value = value,
                onValueChange = onValueChange,
                singleLine = true,
                textStyle = TextStyle(
                    color = palette.textPrimary,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Medium,
                ),
                cursorBrush = SolidColor(palette.accent),
                visualTransformation = visualTransformation,
                keyboardOptions = KeyboardOptions(keyboardType = keyboardType, imeAction = imeAction),
                keyboardActions = KeyboardActions(
                    onDone = { onDone?.invoke() },
                    onNext = { onNext?.invoke() },
                ),
                modifier = Modifier.weight(1f),
                decorationBox = { inner ->
                    Box(contentAlignment = Alignment.CenterStart) {
                        if (value.isEmpty()) {
                            Text(
                                text = placeholder,
                                color = palette.textPrimary.copy(alpha = 0.50f),
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Medium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        inner()
                    }
                },
            )
            if (value.isNotEmpty()) {
                Box(
                    modifier = Modifier
                        .size(28.dp)
                        .clip(CircleShape)
                        .clickable { onValueChange("") },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = "清除输入",
                        tint = palette.textPrimary.copy(alpha = 0.40f),
                        modifier = Modifier.size(14.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun LoginPrimaryButton(
    text: String,
    loading: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
    containerColor: Color = YanTheme.palette.accent,
) {
    val shape = RoundedCornerShape(16.dp)
    val active = enabled && !loading
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(56.dp)
            .clip(shape)
            .background(containerColor.copy(alpha = if (active) 1f else 0.60f))
            .clickable(enabled = active, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
        ) {
            if (loading) {
                CircularProgressIndicator(
                    modifier = Modifier.size(16.dp),
                    strokeWidth = 2.dp,
                    color = Color.White,
                )
                Spacer(Modifier.width(8.dp))
            }
            Text(
                text = text,
                color = Color.White,
                fontSize = 15.sp,
                fontWeight = FontWeight.Black,
            )
        }
    }
}

@Composable
private fun LoginSecondaryButton(
    text: String,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    val palette = YanTheme.palette
    val shape = RoundedCornerShape(16.dp)
    Box(
        modifier = Modifier
            .height(56.dp)
            .clip(shape)
            .background(palette.track)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 20.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            color = palette.textPrimary.copy(alpha = if (enabled) 1f else 0.60f),
            fontSize = 14.sp,
            fontWeight = FontWeight.Black,
            maxLines = 1,
        )
    }
}

@Composable
private fun LoginFeedback(error: String?, success: String? = null) {
    val palette = YanTheme.palette
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(20.dp)
            .padding(horizontal = 8.dp),
        contentAlignment = Alignment.CenterStart,
    ) {
        val text = error ?: success ?: return@Box
        Text(
            text = text,
            color = if (error != null) palette.danger else palette.success,
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
