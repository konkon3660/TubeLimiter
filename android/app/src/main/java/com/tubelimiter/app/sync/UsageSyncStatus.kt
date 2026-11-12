package com.tubelimiter.app.sync

/** 오늘의 기여분. 다른 기기 사용량은 오늘 응답을 얻기 전까지 알 수 없다. */
data class UsageSyncStatus(
    val localMillis: Long,
    val otherDevicesMillis: Long?,
    val pendingMillis: Long,
    val lastSuccessAtMillis: Long?,
)

fun usageSyncStatus(
    today: String,
    localMillis: Long,
    syncedDate: String?,
    syncedMillis: Long,
    combinedMillis: Long,
    lastSuccessAtMillis: Long?,
): UsageSyncStatus = UsageSyncStatus(
    localMillis = localMillis,
    otherDevicesMillis = if (syncedDate == today) (combinedMillis - syncedMillis).coerceAtLeast(0) else null,
    pendingMillis = usageDeltaSinceSync(localMillis, syncedDate, syncedMillis, today),
    lastSuccessAtMillis = lastSuccessAtMillis,
)
