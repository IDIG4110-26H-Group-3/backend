package no.ntnu.smarthouse

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement

@Serializable
data class UserDto(
    val id: String,
    val name: String,
    val email: String,
    val role: String,
)

@Serializable
data class LoginRequest(val email: String, val password: String)

@Serializable
data class CreateAccountRequest(val name: String, val email: String, val password: String)

@Serializable
data class LoginResponse(val token: String, val user: UserDto)

@Serializable
data class HouseStatusDto(
    val address: String,
    val mode: String,
    val armed: Boolean,
    val entrySensorsClosed: Int,
    val entrySensorsTotal: Int,
)

@Serializable
data class ActivityEntryDto(
    val id: String,
    val text: String,
    val tone: String,
    val timestamp: String,
)

@Serializable
data class UpdateHouseModeRequest(val mode: String)

@Serializable
data class RoomDto(val id: String, val name: String)

@Serializable
data class DeviceDto(
    val id: String,
    val name: String,
    val type: String,
    val roomId: String,
    val online: Boolean,
    val enabled: Boolean,
    val batteryLevel: Int?,
    val stateText: String,
    val lastSeen: String,
)

@Serializable
data class AvailableDeviceDto(
    val networkId: String,
    val name: String,
    val type: String,
    val address: String?,
)

@Serializable
data class CreateDeviceRequest(
    val networkId: String,
    val name: String,
    val roomId: String,
)

@Serializable
data class UpdateDeviceRequest(
    val enabled: Boolean? = null,
    val name: String? = null,
    val roomId: String? = null,
)

@Serializable
enum class AlertSeverity {
    CRITICAL,
    WARNING,
    INFO,
}

@Serializable
enum class AlertStatus {
    OPEN,
    ACKNOWLEDGED,
    DISMISSED,
}

@Serializable
data class AlertDto(
    val id: String,
    val title: String,
    val description: String,
    val severity: AlertSeverity,
    val status: AlertStatus,
    val createdAt: String,
    val deviceId: String?,
    val correlatedSensorCount: Int,
)

@Serializable
data class SensorReadingDto(
    val deviceId: String,
    val eventTime: String,
    val valueNumeric: Double?,
    val valueBool: Boolean?,
    val valueText: String?,
    val valueJson: JsonElement?,
    val quality: Int?,
)

@Serializable
data class ErrorResponse(val message: String)
