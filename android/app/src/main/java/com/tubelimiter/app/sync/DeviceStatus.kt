package com.tubelimiter.app.sync

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * 기기 상태: 각 기기가 서버 `devices`에 "나는 이 버전이고 지금 감시 중이다"를 5분마다 적고, 다른 기기가
 * 그걸 읽어 경고를 띄운다. 폰 앱이 6주 묵은 빌드였는데 아무도 몰랐던 일, 확장을 꺼서 우회하는 일이 이걸로
 * 드러난다. 확장 `lib/deviceStatus.js`와 같은 규칙.
 *
 * [FEATURE_LEVEL]은 **두 클라이언트가 같은 숫자를 올려야 하는 계약**이다 — 동작이 바뀌는 릴리스마다
 * 양쪽을 같이 올린다. 다른 기기보다 낮으면 "옛 버전"이다.
 */
const val FEATURE_LEVEL = 1
const val DEVICE_REPORT_INTERVAL_MILLIS = 5 * 60_000L

/** 이만큼 소식이 없으면 "응답 없음"이다. 폰을 하룻밤 꺼 두는 정도는 넘기도록 넉넉하게 잡는다. */
const val DEVICE_SILENT_MILLIS = 12 * 60 * 60_000L

const val DEVICE_KIND_ANDROID = "android"
const val DEVICE_KIND_EXTENSION = "extension"

data class DeviceStatus(
    val deviceId: String,
    val kind: String,
    val label: String,
    val featureLevel: Int,
    val monitoring: Boolean,
    val lastSeenMillis: Long,
)

@Serializable
data class RemoteDevice(
    @SerialName("device_id") val deviceId: String,
    @SerialName("kind") val kind: String = "",
    @SerialName("label") val label: String = "",
    @SerialName("feature_level") val featureLevel: Int = 0,
    @SerialName("monitoring") val monitoring: Boolean = true,
    @SerialName("last_seen_at") val lastSeenAt: String? = null,
)

val DEVICE_COLUMNS = listOf("device_id", "kind", "label", "feature_level", "monitoring", "last_seen_at")

fun RemoteDevice.toDeviceStatus(): DeviceStatus? = DeviceStatus(
    deviceId = deviceId,
    kind = kind,
    label = label,
    featureLevel = featureLevel,
    monitoring = monitoring,
    lastSeenMillis = parseTimestampMillis(lastSeenAt) ?: return null,
)

sealed interface DeviceWarning {
    val device: DeviceStatus?

    /** 그 기기가 이 기기보다 옛 버전이다 — 업데이트(확장은 새로고침)가 필요하다. */
    data class Outdated(override val device: DeviceStatus) : DeviceWarning

    /** 그 기기가 [DEVICE_SILENT_MILLIS] 넘게 소식이 없다 — 꺼져 있거나 확장이 비활성일 수 있다. */
    data class Silent(override val device: DeviceStatus, val hours: Long) : DeviceWarning

    /** 그 기기는 돌고 있지만 감시가 꺼져 있다(권한 회수 등). */
    data class NotMonitoring(override val device: DeviceStatus) : DeviceWarning

    /** 다른 기기가 더 새 버전이다 — 이 기기를 업데이트해야 한다. */
    data object ThisDeviceOutdated : DeviceWarning {
        override val device: DeviceStatus? = null
    }
}

/** [others]는 이 기기를 뺀 같은 계정의 기기들. 기기마다 가장 급한 경고 하나만 낸다. */
fun deviceWarnings(others: List<DeviceStatus>, myFeatureLevel: Int, nowMillis: Long): List<DeviceWarning> {
    val perDevice = others.mapNotNull { device ->
        val silentFor = nowMillis - device.lastSeenMillis
        when {
            silentFor > DEVICE_SILENT_MILLIS -> DeviceWarning.Silent(device, silentFor / (60 * 60_000L))
            device.featureLevel < myFeatureLevel -> DeviceWarning.Outdated(device)
            !device.monitoring -> DeviceWarning.NotMonitoring(device)
            else -> null
        }
    }
    val thisOutdated = others.any { it.featureLevel > myFeatureLevel }
    return (if (thisOutdated) listOf(DeviceWarning.ThisDeviceOutdated) else emptyList()) + perDevice
}

private const val DEVICE_SEPARATOR = "\u001E"
private const val DEVICE_FIELD_SEPARATOR = "\u001F"

/** DataStore 저장용. 이름은 사용자가 정한 글이 아니어도(기기 모델명) 제어 문자로 가른다. */
fun encodeDevices(devices: List<DeviceStatus>): String = devices.joinToString(DEVICE_SEPARATOR) {
    listOf(it.deviceId, it.kind, it.label, it.featureLevel, it.monitoring, it.lastSeenMillis)
        .joinToString(DEVICE_FIELD_SEPARATOR)
}

fun decodeDevices(raw: String?): List<DeviceStatus> {
    if (raw.isNullOrEmpty()) return emptyList()
    return raw.split(DEVICE_SEPARATOR).mapNotNull { entry ->
        val parts = entry.split(DEVICE_FIELD_SEPARATOR).takeIf { it.size == 6 } ?: return@mapNotNull null
        DeviceStatus(
            deviceId = parts[0],
            kind = parts[1],
            label = parts[2],
            featureLevel = parts[3].toIntOrNull() ?: return@mapNotNull null,
            monitoring = parts[4].toBooleanStrictOrNull() ?: true,
            lastSeenMillis = parts[5].toLongOrNull() ?: return@mapNotNull null,
        )
    }
}
