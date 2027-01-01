package com.yanmusic.engine.app

class KugouAuthExpiredException(
    message: String = "登录已失效，请重新登录",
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
    /** 桌面 Profile.vue 的统计与账号档案字段，均来自同一 `/v3/get_my_info` 响应。 */
    val level: Int = 0,
    val follows: Int = 0,
    val fans: Int = 0,
    val visitors: Int = 0,
    /** 1 男 / 0 女 / 其他 保密（桌面同语义）。 */
    val gender: Int = -1,
    /** 注册时间（秒），用于“乐龄”。 */
    val rtime: Long = 0L,
    /** 累计听歌时长（分钟）。 */
    val listenMinutes: Long = 0L,
    val province: String = "",
    val city: String = "",
    val signature: String = "",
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
