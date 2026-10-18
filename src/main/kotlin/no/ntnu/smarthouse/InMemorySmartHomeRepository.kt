package no.ntnu.smarthouse

import java.time.Instant
import java.time.temporal.ChronoUnit
import java.util.UUID

interface SmartHomeRepository {
    fun user(): UserDto
    fun findUserByEmail(email: String): UserCredentials?
    fun createUser(name: String, email: String, passwordHash: String): UserDto
    fun houseStatus(): HouseStatusDto
    fun setHouseMode(mode: String): HouseStatusDto
    fun activity(limit: Int): List<ActivityEntryDto>
    fun alerts(userId: String): List<AlertDto>
    fun deviceReadings(deviceId: String, limit: Int): List<SensorReadingDto>
    fun rooms(): List<RoomDto>
    fun devices(): List<DeviceDto>
    fun availableDevices(): List<AvailableDeviceDto>
    fun createDevice(request: CreateDeviceRequest): DeviceDto
    fun updateDevice(id: String, request: UpdateDeviceRequest): DeviceDto
    fun deleteDevice(id: String)
}

data class UserCredentials(val user: UserDto, val passwordHash: String)

class ApiException(val status: Int, override val message: String) : RuntimeException(message)

class InMemorySmartHomeRepository : SmartHomeRepository {
    private val owner = UserDto("u1", "Navn Navnsen", "owner@house.no", "OWNER")
    private val usersByEmail = mutableMapOf(
        owner.email.lowercase() to UserCredentials(owner, PasswordHasher.hash("demo1234")),
    )

    private var house = HouseStatusDto(
        address = "Gatenavn 33",
        mode = "AWAY",
        armed = true,
        entrySensorsClosed = 4,
        entrySensorsTotal = 4,
    )

    private val roomData = listOf(
        RoomDto("front", "Front entrance"),
        RoomDto("kitchen", "Kitchen"),
        RoomDto("garage", "Garage"),
        RoomDto("living", "Living room"),
        RoomDto("hallway", "Hallway"),
    )

    private val deviceData = mutableListOf(
        device("d1", "Front door lock", "SMART_LOCK", "front", true, true, 64, "Locked", 2),
        device("d2", "Entry motion light", "MOTION_LIGHT", "front", true, true, 54, "No motion", 1),
        device("d3", "Porch motion light", "MOTION_LIGHT", "front", false, true, 0, "Offline", 190),
        device("d4", "Smoke & gas detector", "SMOKE_GAS_DETECTOR", "kitchen", true, true, 12, "Normal", 1),
        device("d5", "Climate sensor", "CLIMATE_SENSOR", "kitchen", true, true, 81, "21.4 °C · 41 %", 1),
        device("d6", "Back door lock", "SMART_LOCK", "garage", true, true, 77, "Unlocked", 4),
        device("d7", "Garage motion light", "MOTION_LIGHT", "garage", true, false, 90, "Off", 3),
        device("d8", "Living room climate", "CLIMATE_SENSOR", "living", true, true, null, "22.1 °C · 38 %", 1),
        device("d9", "Hallway motion light", "MOTION_LIGHT", "hallway", true, true, 18, "Motion 12 min ago", 12),
        device("d10", "Hallway smoke & gas", "SMOKE_GAS_DETECTOR", "hallway", true, true, 88, "Normal", 1),
    )

    private data class NetworkDevice(
        val dto: AvailableDeviceDto,
        var registeredDeviceId: String? = null,
    )

    private val networkDevices = mutableListOf(
        NetworkDevice(AvailableDeviceDto("a4:c1:38:2f:01:9e", "Aqara water leak sensor", "WATER_LEAK_SENSOR", "192.168.1.41")),
        NetworkDevice(AvailableDeviceDto("a4:c1:38:2f:07:3b", "Aqara motion light", "MOTION_LIGHT", "192.168.1.42")),
        NetworkDevice(AvailableDeviceDto("b8:27:eb:10:44:c2", "Reolink indoor camera", "CAMERA", "192.168.1.57")),
        NetworkDevice(AvailableDeviceDto("00:17:88:6a:2d:f0", "Netatmo climate sensor", "CLIMATE_SENSOR", null)),
    )

    private val activityData = mutableListOf(
        entry("e1", "Back door left unlocked for 15 min", "warning", 15),
        entry("e2", "House armed to Away by Navn", "success", 40),
        entry("e3", "Smoke sensor low battery (12 %)", "danger", 45),
        entry("e4", "Hallway motion cleared, 2 sensors agree", "info", 70),
    )

    private var nextDeviceId = 100
    private var nextActivityId = 5

    @Synchronized
    override fun user(): UserDto = owner

    @Synchronized
    override fun findUserByEmail(email: String): UserCredentials? = usersByEmail[email.lowercase()]

    @Synchronized
    override fun createUser(name: String, email: String, passwordHash: String): UserDto {
        val normalizedEmail = email.trim().lowercase()
        if (normalizedEmail in usersByEmail) throw ApiException(409, "An account with that email already exists.")
        val user = UserDto(UUID.randomUUID().toString(), name.trim(), normalizedEmail, "OWNER")
        usersByEmail[normalizedEmail] = UserCredentials(user, passwordHash)
        return user
    }

    @Synchronized
    override fun houseStatus(): HouseStatusDto = house

    @Synchronized
    override fun setHouseMode(mode: String): HouseStatusDto {
        if (mode !in setOf("HOME", "AWAY", "NIGHT")) {
            throw ApiException(400, "Mode must be HOME, AWAY, or NIGHT.")
        }
        house = house.copy(mode = mode, armed = mode != "HOME")
        val titleCaseMode = mode.lowercase().replaceFirstChar { it.uppercase() }
        activityData += ActivityEntryDto(
            id = "e${nextActivityId++}",
            text = "House set to $titleCaseMode by ${owner.name.substringBefore(' ')}",
            tone = "success",
            timestamp = Instant.now().toString(),
        )
        return house
    }

    @Synchronized
    override fun activity(limit: Int): List<ActivityEntryDto> {
        if (limit !in 1..100) throw ApiException(400, "Limit must be between 1 and 100.")
        return activityData.sortedByDescending { Instant.parse(it.timestamp) }.take(limit)
    }

    @Synchronized
    override fun alerts(userId: String): List<AlertDto> = emptyList()

    @Synchronized
    override fun deviceReadings(deviceId: String, limit: Int): List<SensorReadingDto> {
        if (deviceData.none { it.id == deviceId }) throw ApiException(404, "Device not found.")
        return emptyList()
    }

    @Synchronized
    override fun rooms(): List<RoomDto> = roomData.toList()

    @Synchronized
    override fun devices(): List<DeviceDto> = deviceData.toList()

    @Synchronized
    override fun availableDevices(): List<AvailableDeviceDto> =
        networkDevices.filter { it.registeredDeviceId == null }.map { it.dto }

    @Synchronized
    override fun createDevice(request: CreateDeviceRequest): DeviceDto {
        val name = request.name.trim()
        if (name.isEmpty()) throw ApiException(400, "Give the device a name.")
        if (roomData.none { it.id == request.roomId }) {
            throw ApiException(422, "That room does not exist.")
        }
        val networkDevice = networkDevices.find { it.dto.networkId == request.networkId }
        if (networkDevice == null || networkDevice.registeredDeviceId != null) {
            throw ApiException(422, "That device is no longer available on the network.")
        }

        val newDevice = DeviceDto(
            id = "d${nextDeviceId++}",
            name = name,
            type = networkDevice.dto.type,
            roomId = request.roomId,
            online = true,
            enabled = true,
            batteryLevel = 100,
            stateText = "Just added",
            lastSeen = Instant.now().toString(),
        )
        deviceData += newDevice
        networkDevice.registeredDeviceId = newDevice.id
        return newDevice
    }

    @Synchronized
    override fun updateDevice(id: String, request: UpdateDeviceRequest): DeviceDto {
        val index = deviceData.indexOfFirst { it.id == id }
        if (index < 0) throw ApiException(404, "Device not found")
        val current = deviceData[index]
        if (!current.online) throw ApiException(503, "Device is offline")

        val name = request.name?.trim()
        if (name != null && name.isEmpty()) throw ApiException(400, "Give the device a name.")
        val roomId = request.roomId
        if (roomId != null && roomData.none { it.id == roomId }) {
            throw ApiException(422, "That room does not exist.")
        }

        val updated = current.copy(
            name = name ?: current.name,
            roomId = roomId ?: current.roomId,
            enabled = request.enabled ?: current.enabled,
            stateText = if (request.enabled != null && current.type == "MOTION_LIGHT") {
                if (request.enabled) "No motion" else "Off"
            } else {
                current.stateText
            },
            lastSeen = Instant.now().toString(),
        )
        deviceData[index] = updated
        return updated
    }

    @Synchronized
    override fun deleteDevice(id: String) {
        val index = deviceData.indexOfFirst { it.id == id }
        if (index < 0) throw ApiException(404, "Device not found")
        deviceData.removeAt(index)
        networkDevices.find { it.registeredDeviceId == id }?.registeredDeviceId = null
    }

    private fun device(
        id: String,
        name: String,
        type: String,
        roomId: String,
        online: Boolean,
        enabled: Boolean,
        batteryLevel: Int?,
        stateText: String,
        minutesAgo: Long,
    ) = DeviceDto(
        id = id,
        name = name,
        type = type,
        roomId = roomId,
        online = online,
        enabled = enabled,
        batteryLevel = batteryLevel,
        stateText = stateText,
        lastSeen = Instant.now().minus(minutesAgo, ChronoUnit.MINUTES).toString(),
    )

    private fun entry(id: String, text: String, tone: String, minutesAgo: Long) =
        ActivityEntryDto(
            id = id,
            text = text,
            tone = tone,
            timestamp = Instant.now().minus(minutesAgo, ChronoUnit.MINUTES).toString(),
        )
}
