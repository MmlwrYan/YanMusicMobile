package com.yanmusic.engine.app

class KugouAuthExpiredException(
    message: String = "登录已失效，请重新扫码登录",
) : Exception(message)

/** 登录接口要求完成酷狗官方安全验证；eventId 用于打开受限验证容器。 */
class KugouLoginVerificationException(
    val eventId: String,
) : Exception("需要完成酷狗安全验证")

data class QrLoginChallenge(
    val key: String,
    val imageDataUrl: String,
)

data class QrLoginStatus(
    val status: Int,
    val token: String = "",
    val userId: Long = 0L,
    val nickname: String = "",
    val avatarUrl: String = "",
    val vipType: Int = 0,
)

data class KugouProfile(
    val userId: Long,
    val nickname: String,
    val avatarUrl: String,
    val vipType: Int,
)

enum class SongUrlFailure {
    RIGHTS,
    LOGIN_EXPIRED,
    VERIFICATION,
    REGION,
    UPSTREAM,
    UNAVAILABLE,
    NETWORK,
}

class KugouSongUrlException(
    message: String,
    val failure: SongUrlFailure,
    val upstreamCode: Int? = null,
    val verificationEventId: String? = null,
) : Exception(message)

data class QualityCandidate(
    val quality: String,
    val hash: String,
)

data class SongUrlResult(
    val urls: List<String>,
    val bitRate: Int,
    val extName: String,
    val isTrial: Boolean,
    val timeLengthSeconds: Int,
)
