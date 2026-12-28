package com.yanmusic.engine.app

import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.yanmusic.engine.ui.theme.YanTheme
import kotlinx.coroutines.delay

/**
 * 酷狗 20028 安全验证的受限容器。
 *
 * 只允许酷狗官方 HTTPS 域名作为顶层导航；不向网页暴露任何 JavaScript 接口，
 * 禁止文件/内容访问、混合内容和下载。容器不会自行重试，用户必须明确选择
 * “我已完成，重试一次”才回到播放层重放一次，或取消回到原错误状态。
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
internal fun KugouVerificationDialog(
    eventId: String,
    timeoutMs: Long = KugouVerificationPolicy.TIMEOUT_MS,
    onCancel: () -> Unit,
    onRetryOnce: () -> Unit,
) {
    val palette = YanTheme.palette
    val context = LocalContext.current
    val officialUrl = remember(eventId) { KugouVerificationPolicy.officialPageUrl(eventId) }
    var pageLoaded by remember(eventId) { mutableStateOf(false) }
    var loading by remember(eventId) { mutableStateOf(false) }
    var timedOut by remember(eventId) { mutableStateOf(false) }
    var error by remember(eventId) { mutableStateOf<String?>(null) }
    var currentHost by remember(eventId) { mutableStateOf<String?>(null) }

    val webView = remember(eventId) {
        WebView(context).apply {
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.allowFileAccess = false
            settings.allowContentAccess = false
            settings.javaScriptCanOpenWindowsAutomatically = false
            settings.setSupportMultipleWindows(false)
            settings.mediaPlaybackRequiresUserGesture = true
            settings.mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
            settings.safeBrowsingEnabled = true
            setBackgroundColor(android.graphics.Color.WHITE)
            webViewClient = object : WebViewClient() {
                override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                    val target = request?.url?.toString().orEmpty()
                    if (KugouVerificationPolicy.isAllowedUrl(target)) return false
                    pageLoaded = false
                    error = "已拦截非酷狗域名：${KugouVerificationPolicy.hostOf(target)}"
                    return true
                }

                override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                    if (url != null && !KugouVerificationPolicy.isAllowedUrl(url)) {
                        error = "已拦截非酷狗域名：${KugouVerificationPolicy.hostOf(url)}"
                        view?.stopLoading()
                        return
                    }
                    loading = true
                    currentHost = url?.let(KugouVerificationPolicy::hostOf)
                }

                override fun onPageFinished(view: WebView?, url: String?) {
                    if (url != null && !KugouVerificationPolicy.isAllowedUrl(url)) return
                    loading = false
                    pageLoaded = true
                    currentHost = url?.let(KugouVerificationPolicy::hostOf)
                }

                override fun onReceivedError(
                    view: WebView?,
                    request: WebResourceRequest?,
                    errorResponse: WebResourceError?,
                ) {
                    if (request?.isForMainFrame == true) {
                        loading = false
                        pageLoaded = false
                        error = "验证页面加载失败，请检查网络后重试"
                    }
                }

                override fun onReceivedHttpError(
                    view: WebView?,
                    request: WebResourceRequest?,
                    errorResponse: WebResourceResponse?,
                ) {
                    if (request?.isForMainFrame == true) {
                        loading = false
                        pageLoaded = false
                        error = "验证页面暂时不可用（HTTP ${errorResponse?.statusCode ?: "未知"}）"
                    }
                }
            }
            setDownloadListener { _, _, _, _, _ ->
                error = "验证页面的下载已被阻止"
            }
        }
    }

    LaunchedEffect(eventId, officialUrl) {
        if (officialUrl == null) {
            error = "验证信息无效，暂时无法打开安全验证"
            return@LaunchedEffect
        }
        loading = true
        webView.loadUrl(officialUrl)
    }

    LaunchedEffect(eventId, timeoutMs) {
        delay(timeoutMs)
        timedOut = true
        loading = false
        webView.stopLoading()
    }

    DisposableEffect(webView) {
        onDispose {
            webView.stopLoading()
            webView.webViewClient = WebViewClient()
            webView.destroy()
        }
    }

    Dialog(
        onDismissRequest = onCancel,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = 560.dp)
                .fillMaxWidth()
                .clip(RoundedCornerShape(24.dp))
                .background(palette.elevated)
                .border(1.dp, palette.border, RoundedCornerShape(24.dp))
                .padding(18.dp),
        ) {
            Text(
                text = "完成酷狗安全验证",
                color = palette.textPrimary,
                fontSize = 19.sp,
                fontWeight = FontWeight.Bold,
            )
            Text(
                text = "只打开酷狗官方 HTTPS 页面；不提供网页脚本桥，也不会读取账号密码。",
                color = palette.textSecondary,
                fontSize = 12.sp,
                lineHeight = 17.sp,
                modifier = Modifier.padding(top = 5.dp, bottom = 10.dp),
            )
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(390.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .border(1.dp, palette.border, RoundedCornerShape(14.dp)),
                contentAlignment = Alignment.Center,
            ) {
                AndroidView(
                    factory = { webView },
                    modifier = Modifier.fillMaxWidth().height(390.dp),
                )
                if (loading && !timedOut) {
                    CircularProgressIndicator(color = palette.accent, strokeWidth = 2.dp)
                }
                if (timedOut) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(390.dp)
                            .background(palette.elevated.copy(alpha = 0.93f)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = "验证等待已超时\n请关闭后重新发起验证",
                            color = palette.danger,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold,
                            lineHeight = 21.sp,
                        )
                    }
                }
            }
            val status = when {
                timedOut -> "验证超时，本次没有自动重试。"
                error != null -> error!!
                loading -> "正在加载酷狗官方验证页面…"
                pageLoaded -> "完成官方页面验证后，选择下方按钮重试一次。"
                else -> currentHost?.let { "正在等待酷狗验证页（$it）…" } ?: "正在准备安全验证…"
            }
            Text(
                text = status,
                color = if (error != null || timedOut) palette.danger else palette.textSecondary,
                fontSize = 12.sp,
                lineHeight = 17.sp,
                modifier = Modifier.padding(top = 10.dp),
            )
            Row(
                modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TextButton(onClick = onCancel) {
                    Text(if (timedOut) "关闭" else "取消")
                }
                Button(
                    onClick = onRetryOnce,
                    enabled = pageLoaded && !timedOut && error == null && !loading,
                ) {
                    Text("我已完成，重试一次")
                }
            }
        }
    }
}
