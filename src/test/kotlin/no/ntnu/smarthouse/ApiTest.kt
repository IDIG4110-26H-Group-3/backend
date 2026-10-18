package no.ntnu.smarthouse

import io.ktor.client.request.delete
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.patch
import io.ktor.client.request.post
import io.ktor.client.request.put
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.server.testing.testApplication
import io.ktor.server.config.MapApplicationConfig
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

class ApiTest {
    @Test
    fun `auth protects resources and logout revokes bearer token`() = testApplication {
        configureTestApp()

        assertEquals(HttpStatusCode.OK, client.get("/api/health").status)
        assertEquals(HttpStatusCode.Unauthorized, client.get("/api/house").status)
        assertEquals(HttpStatusCode.Unauthorized, client.get("/api/alerts").status)

        val login = client.post("/api/auth/login") {
            contentType(ContentType.Application.Json)
            setBody("""{"email":"owner@house.no","password":"demo1234"}""")
        }
        assertEquals(HttpStatusCode.OK, login.status)
        val token = Json.parseToJsonElement(login.bodyAsText()).jsonObject["token"]!!.jsonPrimitive.content
        assertNotNull(token)

        assertEquals(HttpStatusCode.OK, client.get("/api/auth/me") { bearer(token) }.status)
        assertEquals(HttpStatusCode.NoContent, client.post("/api/auth/logout") { bearer(token) }.status)
        assertEquals(HttpStatusCode.Unauthorized, client.get("/api/auth/me") { bearer(token) }.status)
    }

    @Test
    fun `account registration hashes password and supports login`() = testApplication {
        val repository = InMemorySmartHomeRepository()
        configureTestApp(repository)
        val registration = client.post("/api/auth/register") {
            contentType(ContentType.Application.Json)
            setBody("""{"name":"Test Resident","email":"resident@example.com","password":"safe-pass"}""")
        }
        assertEquals(HttpStatusCode.Created, registration.status)
        val createdUser = Json.parseToJsonElement(registration.bodyAsText()).jsonObject["user"]!!.jsonObject
        assertEquals("resident@example.com", createdUser["email"]!!.jsonPrimitive.content)
        val storedCredentials = repository.findUserByEmail("resident@example.com")
        assertNotNull(storedCredentials)
        assertNotEquals("safe-pass", storedCredentials.passwordHash)
        assertTrue(PasswordHasher.verify("safe-pass", storedCredentials.passwordHash))

        val login = client.post("/api/auth/login") {
            contentType(ContentType.Application.Json)
            setBody("""{"email":"RESIDENT@example.com","password":"safe-pass"}""")
        }
        assertEquals(HttpStatusCode.OK, login.status)

        val wrongPassword = client.post("/api/auth/login") {
            contentType(ContentType.Application.Json)
            setBody("""{"email":"resident@example.com","password":"wrong"}""")
        }
        assertEquals(HttpStatusCode.Unauthorized, wrongPassword.status)

        val duplicate = client.post("/api/auth/register") {
            contentType(ContentType.Application.Json)
            setBody("""{"name":"Duplicate","email":"RESIDENT@example.com","password":"safe-pass"}""")
        }
        assertEquals(HttpStatusCode.Conflict, duplicate.status)
    }

    @Test
    fun `alerts returns authenticated user's non-dismissed alerts`() = testApplication {
        val alerts = listOf(
            AlertDto(
                id = "alert-1",
                title = "Sensor warning",
                description = "A sensor reported an issue.",
                severity = AlertSeverity.WARNING,
                status = AlertStatus.OPEN,
                createdAt = "2026-10-08T10:00:00Z",
                deviceId = "device-1",
                correlatedSensorCount = 2,
            ),
            AlertDto(
                id = "alert-2",
                title = "Resolved notification",
                description = "This alert was dismissed.",
                severity = AlertSeverity.INFO,
                status = AlertStatus.DISMISSED,
                createdAt = "2026-10-08T09:00:00Z",
                deviceId = null,
                correlatedSensorCount = 1,
            ),
        )
        val repository = AlertTestRepository(alerts)
        configureTestApp(repository)
        val token = login()

        val response = client.get("/api/alerts") { bearer(token) }

        assertEquals(HttpStatusCode.OK, response.status)
        val result = Json.parseToJsonElement(response.bodyAsText()).jsonArray
        assertEquals(1, result.size)
        val alert = result.single().jsonObject
        assertEquals("alert-1", alert["id"]!!.jsonPrimitive.content)
        assertEquals("WARNING", alert["severity"]!!.jsonPrimitive.content)
        assertEquals("OPEN", alert["status"]!!.jsonPrimitive.content)
        assertEquals("2026-10-08T10:00:00Z", alert["createdAt"]!!.jsonPrimitive.content)
        assertEquals("device-1", alert["deviceId"]!!.jsonPrimitive.content)
        assertEquals(2, alert["correlatedSensorCount"]!!.jsonPrimitive.content.toInt())
        assertEquals("u1", repository.requestedUserId)
    }

    @Test
    fun `alerts returns an empty array when the repository has no alerts`() = testApplication {
        configureTestApp()
        val token = login()

        val response = client.get("/api/alerts") { bearer(token) }

        assertEquals(HttpStatusCode.OK, response.status)
        assertEquals(0, Json.parseToJsonElement(response.bodyAsText()).jsonArray.size)
    }

    @Test
    fun `device readings returns the requested database readings`() = testApplication {
        val reading = SensorReadingDto(
            deviceId = "00000000-0000-0000-0000-000000000001",
            eventTime = "2026-10-08T10:00:00Z",
            valueNumeric = 21.5,
            valueBool = null,
            valueText = null,
            valueJson = null,
            quality = 100,
        )
        val repository = ReadingTestRepository(reading)
        configureTestApp(repository)
        val token = login()

        val response = client.get("/api/devices/${reading.deviceId}/readings?limit=5") { bearer(token) }

        assertEquals(HttpStatusCode.OK, response.status)
        val result = Json.parseToJsonElement(response.bodyAsText()).jsonArray.single().jsonObject
        assertEquals(reading.deviceId, result["deviceId"]!!.jsonPrimitive.content)
        assertEquals("2026-10-08T10:00:00Z", result["eventTime"]!!.jsonPrimitive.content)
        assertEquals("21.5", result["valueNumeric"]!!.jsonPrimitive.content)
        assertEquals("100", result["quality"]!!.jsonPrimitive.content)
        assertEquals(5, repository.requestedLimit)
    }

    @Test
    fun `device readings validates UUID and limit`() = testApplication {
        configureTestApp()
        val token = login()

        val invalidDeviceId = client.get("/api/devices/not-a-uuid/readings") { bearer(token) }
        val invalidLimit = client.get(
            "/api/devices/00000000-0000-0000-0000-000000000001/readings?limit=501",
        ) { bearer(token) }

        assertEquals(HttpStatusCode.BadRequest, invalidDeviceId.status)
        assertEquals(HttpStatusCode.BadRequest, invalidLimit.status)
    }

    @Test
    fun `house mode updates status and activity`() = testApplication {
        configureTestApp()
        val token = login()

        val update = client.put("/api/house/mode") {
            bearer(token)
            contentType(ContentType.Application.Json)
            setBody("""{"mode":"HOME"}""")
        }
        assertEquals(HttpStatusCode.OK, update.status)
        val house = Json.parseToJsonElement(update.bodyAsText()).jsonObject
        assertEquals("HOME", house["mode"]!!.jsonPrimitive.content)
        assertEquals("false", house["armed"]!!.jsonPrimitive.content)

        val activity = client.get("/api/house/activity?limit=1") { bearer(token) }
        val firstEntry = Json.parseToJsonElement(activity.bodyAsText()).jsonArray.first().jsonObject
        assertTrue(firstEntry["text"]!!.jsonPrimitive.content.contains("Home"))
    }

    @Test
    fun `device registration update deletion and availability follow contract`() = testApplication {
        configureTestApp()
        val token = login()

        val availableBefore = client.get("/api/devices/available") { bearer(token) }
        assertEquals(HttpStatusCode.OK, availableBefore.status)
        val create = client.post("/api/devices") {
            bearer(token)
            contentType(ContentType.Application.Json)
            setBody("""{"networkId":"a4:c1:38:2f:01:9e","name":"Kitchen leak sensor","roomId":"kitchen"}""")
        }
        assertEquals(HttpStatusCode.Created, create.status)
        val device = Json.parseToJsonElement(create.bodyAsText()).jsonObject
        val id = device["id"]!!.jsonPrimitive.content
        assertEquals("WATER_LEAK_SENSOR", device["type"]!!.jsonPrimitive.content)

        val availableAfter = client.get("/api/devices/available") { bearer(token) }
        assertTrue(!availableAfter.bodyAsText().contains("a4:c1:38:2f:01:9e"))

        val update = client.patch("/api/devices/$id") {
            bearer(token)
            contentType(ContentType.Application.Json)
            setBody("""{"enabled":false}""")
        }
        assertEquals(HttpStatusCode.OK, update.status)
        assertEquals("false", Json.parseToJsonElement(update.bodyAsText()).jsonObject["enabled"]!!.jsonPrimitive.content)

        assertEquals(HttpStatusCode.NoContent, client.delete("/api/devices/$id") { bearer(token) }.status)
        val availableAgain = client.get("/api/devices/available") { bearer(token) }
        assertTrue(availableAgain.bodyAsText().contains("a4:c1:38:2f:01:9e"))
    }

    @Test
    fun `bad mode and unknown network device return readable validation errors`() = testApplication {
        configureTestApp()
        val token = login()

        val badMode = client.put("/api/house/mode") {
            bearer(token)
            contentType(ContentType.Application.Json)
            setBody("""{"mode":"SLEEP"}""")
        }
        assertEquals(HttpStatusCode.BadRequest, badMode.status)
        assertTrue(badMode.bodyAsText().contains("Mode must be"))

        val unknownDevice = client.post("/api/devices") {
            bearer(token)
            contentType(ContentType.Application.Json)
            setBody("""{"networkId":"missing","name":"Device","roomId":"kitchen"}""")
        }
        assertEquals(HttpStatusCode.UnprocessableEntity, unknownDevice.status)
        assertTrue(unknownDevice.bodyAsText().contains("no longer available"))
    }

    private suspend fun io.ktor.server.testing.ApplicationTestBuilder.login(): String {
        val response = client.post("/api/auth/login") {
            contentType(ContentType.Application.Json)
            setBody("""{"email":"owner@house.no","password":"demo1234"}""")
        }
        assertEquals(HttpStatusCode.OK, response.status)
        return Json.parseToJsonElement(response.bodyAsText()).jsonObject["token"]!!.jsonPrimitive.content
    }

    private fun io.ktor.server.testing.ApplicationTestBuilder.configureTestApp(
        repository: SmartHomeRepository = InMemorySmartHomeRepository(),
    ) {
        environment { config = MapApplicationConfig() }
        application { configureSmartHouse(repository = repository) }
    }

    private fun io.ktor.client.request.HttpRequestBuilder.bearer(token: String) {
        header(HttpHeaders.Authorization, "Bearer $token")
    }

    private class AlertTestRepository(
        private val alerts: List<AlertDto>,
    ) : SmartHomeRepository by InMemorySmartHomeRepository() {
        var requestedUserId: String? = null
            private set

        override fun alerts(userId: String): List<AlertDto> {
            requestedUserId = userId
            return alerts
        }
    }

    private class ReadingTestRepository(
        private val reading: SensorReadingDto,
    ) : SmartHomeRepository by InMemorySmartHomeRepository() {
        var requestedLimit: Int? = null
            private set

        override fun deviceReadings(deviceId: String, limit: Int): List<SensorReadingDto> {
            requestedLimit = limit
            return listOf(reading)
        }
    }
}
