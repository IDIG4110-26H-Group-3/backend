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
import kotlin.test.assertTrue

class ApiTest {
    @Test
    fun `auth protects resources and logout revokes bearer token`() = testApplication {
        configureTestApp()

        assertEquals(HttpStatusCode.OK, client.get("/api/health").status)
        assertEquals(HttpStatusCode.Unauthorized, client.get("/api/house").status)

        val login = client.post("/api/auth/login") {
            contentType(ContentType.Application.Json)
            setBody("""{"email":"resident@example.com","password":"demo1234"}""")
        }
        assertEquals(HttpStatusCode.OK, login.status)
        val token = Json.parseToJsonElement(login.bodyAsText()).jsonObject["token"]!!.jsonPrimitive.content
        assertNotNull(token)

        assertEquals(HttpStatusCode.OK, client.get("/api/auth/me") { bearer(token) }.status)
        assertEquals(HttpStatusCode.NoContent, client.post("/api/auth/logout") { bearer(token) }.status)
        assertEquals(HttpStatusCode.Unauthorized, client.get("/api/auth/me") { bearer(token) }.status)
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

    private fun io.ktor.server.testing.ApplicationTestBuilder.configureTestApp() {
        environment { config = MapApplicationConfig() }
        application { module() }
    }

    private fun io.ktor.client.request.HttpRequestBuilder.bearer(token: String) {
        header(HttpHeaders.Authorization, "Bearer $token")
    }

}
