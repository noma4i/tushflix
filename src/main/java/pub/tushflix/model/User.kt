package pub.tushflix.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement

/**
 * User profile + subscription + device settings.
 * Maps to v5/n1.
 */
@Serializable
data class User(
    @SerialName("username") val username: String? = "",
    @SerialName("reg_date") val regDate: String? = "",
    @SerialName("subscription") val subscription: Subscription? = null,
    @SerialName("settings") val settings: DeviceSettings? = null,
    @SerialName("profile") val profile: UserProfile? = null
)

@Serializable
data class UserProfile(
    @SerialName("name") val name: String? = "",
    @SerialName("avatar") val avatar: String? = ""
)

@Serializable
data class Subscription(
    @SerialName("active") val active: Boolean? = false,
    @SerialName("end_time") val endTime: Long? = 0,
    @SerialName("days") val days: Double? = 0.0
)

/**
 * Device registration + settings.
 * Maps to v5/s.
 */
@Serializable
data class Device(
    @SerialName("id") val id: Int? = 0,
    @SerialName("title") val title: String? = "",
    @SerialName("hardware") val hardware: String? = "",
    @SerialName("software") val software: String? = "",
    @SerialName("created") val created: String? = "",
    @SerialName("updated") val updated: String? = "",
    @SerialName("last_seen") val lastSeen: String? = "",
    @SerialName("is_browser") val isBrowser: Boolean? = false,
    @SerialName("settings") val settings: DeviceSettings? = null
)

/** Answer of `POST device/{id}/settings`: the new settings, no `device` wrapper. */
@Serializable
data class DeviceSettingsResponse(
    @SerialName("status") val status: Int? = null,
    @SerialName("settings") val settings: DeviceSettings? = null
)

/**
 * Device settings: HEVC, HDR, 4K, streaming type, server location.
 * Maps to v5/w0.
 */
@Serializable
data class DeviceSettings(
    @SerialName("supportSsl") val supportSsl: SettingOption? = null,
    @SerialName("supportHevc") val supportHevc: SettingOption? = null,
    @SerialName("supportHdr") val supportHdr: SettingOption? = null,
    @SerialName("support4k") val support4k: SettingOption? = null,
    @SerialName("mixedPlaylist") val mixedPlaylist: SettingOption? = null,
    @SerialName("serverLocation") val serverLocation: ServerLocation? = null,
    @SerialName("streamingType") val streamingType: StreamingType? = null
)

@Serializable
data class SettingOption(
    @SerialName("value") val value: Int? = 0,
    @SerialName("label") val label: String? = ""
)

@Serializable
data class ServerLocation(
    @SerialName("type") val type: String? = "",
    @SerialName("label") val label: String? = "",
    @SerialName("value") val value: List<ServerOption>? = emptyList()
)

@Serializable
data class ServerOption(
    @SerialName("id") val id: Int? = 0,
    @SerialName("label") val label: String? = "",
    @SerialName("description") val description: String? = "",
    @SerialName("selected") val selected: Int? = 0
)

@Serializable
data class StreamingType(
    @SerialName("type") val type: String? = "",
    @SerialName("label") val label: String? = "",
    @SerialName("value") val value: List<JsonElement>? = emptyList()
)
