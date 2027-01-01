package com.yanmusic.engine.app

import android.content.Context
import com.tencent.mm.opensdk.modelmsg.SendAuth
import com.tencent.mm.opensdk.openapi.WXAPIFactory
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow

/** 构建期注入的微信移动应用配置。AppSecret 不在这里，只存在中转服务。 */
data class WeChatConfig(
    val appId: String = "",
    val relayUrl: String = "",
) {
    val configured: Boolean get() = appId.isNotBlank() && relayUrl.isNotBlank()

    companion object {
        fun fromBuild(appId: String, relayUrl: String): WeChatConfig =
            WeChatConfig(appId = appId.trim(), relayUrl = relayUrl.trim())
    }
}

/** 拉起微信授权的最小抽象，便于在无微信客户端的测试环境替换。 */
interface WeChatAuthLauncher {
    fun isWeChatInstalled(): Boolean

    /** 发送 SendAuth 请求；返回 false 表示微信拒绝/未安装/参数异常。 */
    fun launchAuth(state: String): Boolean
}

/**
 * 微信 OpenSDK 实现。只调用 `isWXAppInstalled` 与 `sendReq(SendAuth.Req)`，
 * 不使用分享、支付等其他能力；不记录 code/state。
 */
class AndroidWeChatAuthLauncher(
    context: Context,
    private val appId: String,
) : WeChatAuthLauncher {
    private val appContext = context.applicationContext

    override fun isWeChatInstalled(): Boolean {
        if (appId.isBlank()) return false
        return runCatching {
            val api = WXAPIFactory.createWXAPI(appContext, appId, true)
            api.isWXAppInstalled()
        }.getOrDefault(false)
    }

    override fun launchAuth(state: String): Boolean {
        if (appId.isBlank()) return false
        return runCatching {
            val api = WXAPIFactory.createWXAPI(appContext, appId, true)
            api.registerApp(appId)
            val request = SendAuth.Req().apply {
                scope = WeChatLoginProtocol.SCOPE
                this.state = state
            }
            api.sendReq(request)
        }.getOrDefault(false)
    }
}

/** 进程内事件总线：WXEntryActivity 收到微信回调后投递，AuthManager 消费。 */
object WeChatAuthBus {
    private val _results = MutableSharedFlow<WeChatAuthResult>(extraBufferCapacity = 4)
    val results: SharedFlow<WeChatAuthResult> = _results.asSharedFlow()

    fun deliver(result: WeChatAuthResult) {
        _results.tryEmit(result)
    }
}
