package com.yanmusic.mobile.wxapi

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import com.tencent.mm.opensdk.modelbase.BaseReq
import com.tencent.mm.opensdk.modelbase.BaseResp
import com.tencent.mm.opensdk.modelmsg.SendAuth
import com.tencent.mm.opensdk.openapi.IWXAPI
import com.tencent.mm.opensdk.openapi.IWXAPIEventHandler
import com.tencent.mm.opensdk.openapi.WXAPIFactory
import com.yanmusic.engine.app.WeChatAuthBus
import com.yanmusic.engine.app.WeChatAuthResult
import com.yanmusic.engine.demo.BuildConfig

/**
 * 微信 OpenSDK 要求回调 Activity 位于 `<applicationId>.wxapi.WXEntryActivity`。
 * 只处理授权回调：把 errCode/code/state 交给进程内 [WeChatAuthBus] 后立即关闭页面，
 * 不展示界面、不记录 code 或 state。
 */
class WXEntryActivity : Activity(), IWXAPIEventHandler {
    private var api: IWXAPI? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val appId = BuildConfig.WECHAT_APP_ID
        if (appId.isBlank()) {
            finish()
            return
        }
        val created = runCatching {
            val createdApi = WXAPIFactory.createWXAPI(this, appId, false)
            if (!createdApi.handleIntent(intent, this)) finish()
            createdApi
        }.getOrNull()
        api = created
        if (created == null) finish()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        val handled = runCatching { api?.handleIntent(intent, this) == true }.getOrDefault(false)
        if (!handled) finish()
    }

    override fun onReq(req: BaseReq?) {
        finish()
    }

    override fun onResp(resp: BaseResp?) {
        if (resp is SendAuth.Resp) {
            WeChatAuthBus.deliver(
                WeChatAuthResult(
                    errCode = resp.errCode,
                    code = resp.code,
                    state = resp.state,
                ),
            )
        }
        finish()
    }
}
