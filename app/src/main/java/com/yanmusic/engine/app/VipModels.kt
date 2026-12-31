package com.yanmusic.engine.app

/** 畅听(tvip)或概念(svip)会员的一条上游权益记录。 */
data class VipSubscription(
    val productType: String,
    val active: Boolean,
    val beginTime: String = "",
    val endTime: String = "",
)

/** 领取畅听会员或升级概念会员的结果；/youth/day/vip/upgrade 的 297002 视为已升级/生效。 */
data class VipActionResult(
    val success: Boolean,
    val errorCode: Int? = null,
    val message: String? = null,
    val alreadyActive: Boolean = false,
)

data class VipSnapshot(
    val today: String,
    val todayClaimed: Boolean,
    val tvip: VipSubscription? = null,
    val svip: VipSubscription? = null,
)

data class VipUiState(
    val tvip: VipSubscription? = null,
    val svip: VipSubscription? = null,
    val today: String = "",
    val todayClaimed: Boolean = false,
    val loading: Boolean = false,
    val claimLoading: Boolean = false,
    val upgradeLoading: Boolean = false,
    val error: String? = null,
    val message: String? = null,
)
