package no.ntnu.smarthouse

import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.serialization.kotlinx.json.json
import io.ktor.server.application.ApplicationCall
import io.ktor.server.application.Application
import io.ktor.server.application.call
import io.ktor.server.application.install
import io.ktor.server.application.log
import io.ktor.server.auth.Authentication
import io.ktor.server.auth.Principal
import io.ktor.server.auth.authenticate
import io.ktor.server.auth.bearer
import io.ktor.server.auth.principal
import io.ktor.server.plugins.ContentTransformationException
import io.ktor.server.plugins.BadRequestException
import io.ktor.server.plugins.contentnegotiation.ContentNegotiation
import io.ktor.server.plugins.cors.routing.CORS
import io.ktor.server.plugins.statuspages.StatusPages
import io.ktor.server.plugins.statuspages.exception
import io.ktor.server.request.receive
import io.ktor.server.response.respond
import io.ktor.server.routing.delete
import io.ktor.server.routing.get
import io.ktor.server.routing.patch
import io.ktor.server.routing.post
import io.ktor.server.routing.put
import io.ktor.server.routing.route
import io.ktor.server.routing.routing
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

data class SessionPrincipal(val token: String, val user: UserDto) : Principal

class SessionStore {
    private val sessions = ConcurrentHashMap<String, UserDto>()

    fun create(user: UserDto): String {
        val token = UUID.randomUUID().toString()
        sessions[token] = user
        return token
    }

    fun userForToken(token: String): UserDto? = sessions[token]

    fun revoke(token: String) {
        sessions.remove(token)
    }
}

fun Application.module() = configureSmartHouse()

private fun configuredRepository(): SmartHomeRepository {
    val jdbcUrl = (System.getenv("SMART_HOME_JDBC_URL") ?: System.getenv("ALERTS_JDBC_URL"))
        ?.trim()?.takeIf(String::isNotEmpty)
        ?: return InMemorySmartHomeRepository()
    val username = System.getenv("SMART_HOME_DB_USER") ?: System.getenv("ALERTS_DB_USER")
        ?: throw IllegalStateException("SMART_HOME_DB_USER is required when SMART_HOME_JDBC_URL is set.")
    val password = System.getenv("SMART_HOME_DB_PASSWORD") ?: System.getenv("ALERTS_DB_PASSWORD")
        ?: throw IllegalStateException("SMART_HOME_DB_PASSWORD is required when SMART_HOME_JDBC_URL is set.")
    return PostgresSmartHomeRepository(jdbcUrl, username, password)
}

fun Application.configureSmartHouse(
    repository: SmartHomeRepository = configuredRepository(),
    sessions: SessionStore = SessionStore(),
    allowedOrigins: List<String> = System.getenv("CORS_ALLOWED_ORIGINS")
        ?.split(',')
        ?.map(String::trim)
        ?.filter(String::isNotEmpty)
        .orEmpty(),
) {
    install(ContentNegotiation) {
        json(Json {
            ignoreUnknownKeys = true
        })
    }
    install(CORS) {
        allowHost("localhost:5173")
        allowHost("127.0.0.1:5173")
        allowedOrigins.forEach { origin ->
            val authority = origin.removePrefix("http://").removePrefix("https://").trimEnd('/')
            if (authority.isNotBlank() && '/' !in authority) allowHost(authority)
        }
        allowHeader(HttpHeaders.Authorization)
        allowHeader(HttpHeaders.ContentType)
        allowHeader(HttpHeaders.Accept)
        allowMethod(HttpMethod.Get)
        allowMethod(HttpMethod.Post)
        allowMethod(HttpMethod.Put)
        allowMethod(HttpMethod.Patch)
        allowMethod(HttpMethod.Delete)
        allowMethod(HttpMethod.Options)
    }
    install(Authentication) {
        bearer("bearer-auth") {
            authenticate { credential ->
                sessions.userForToken(credential.token)?.let { user ->
                    SessionPrincipal(credential.token, user)
                }
            }
        }
    }
    install(StatusPages) {
        exception<ApiException> { call, cause ->
            call.respond(HttpStatusCode.fromValue(cause.status), ErrorResponse(cause.message))
        }
        exception<ContentTransformationException> { call, _ ->
            call.respond(HttpStatusCode.BadRequest, ErrorResponse("Invalid request body."))
        }
        exception<BadRequestException> { call, _ ->
            call.respond(HttpStatusCode.BadRequest, ErrorResponse("Invalid request."))
        }
        exception<SerializationException> { call, _ ->
            call.respond(HttpStatusCode.BadRequest, ErrorResponse("Invalid request body."))
        }
        exception<Throwable> { call, cause ->
            this@configureSmartHouse.log.error("Unhandled API error", cause)
            call.respond(HttpStatusCode.InternalServerError, ErrorResponse("Something went wrong on the server."))
        }
    }

    routing {
        route("/api") {
            get("/health") {
                call.respond(mapOf("status" to "ok"))
            }
            post("/auth/login") {
                val request = call.receive<LoginRequest>()
                if (request.email.isBlank()) throw ApiException(400, "Email is required.")
                if (request.password.isEmpty()) throw ApiException(400, "Password is required.")
                if (!PasswordHasher.accepts(request.password)) {
                    throw ApiException(400, "Password must be no more than 72 UTF-8 bytes.")
                }
                val credentials = repository.findUserByEmail(request.email.trim())
                if (credentials == null || !PasswordHasher.verify(request.password, credentials.passwordHash)) {
                    throw ApiException(401, "Wrong email or password.")
                }
                val user = credentials.user
                val token = sessions.create(user)
                call.respond(LoginResponse(token, user))
            }
            post("/auth/register") {
                val request = call.receive<CreateAccountRequest>()
                val name = request.name.trim()
                val email = request.email.trim()
                if (name.isEmpty()) throw ApiException(400, "Name is required.")
                if (email.isEmpty()) throw ApiException(400, "Email is required.")
                if (request.password.isEmpty()) throw ApiException(400, "Password is required.")
                if (!PasswordHasher.accepts(request.password)) {
                    throw ApiException(400, "Password must be no more than 72 UTF-8 bytes.")
                }
                val user = repository.createUser(name, email, PasswordHasher.hash(request.password))
                val token = sessions.create(user)
                call.respond(HttpStatusCode.Created, LoginResponse(token, user))
            }

            authenticate("bearer-auth") {
                get("/auth/me") {
                    call.respond(call.requirePrincipal().user)
                }
                post("/auth/logout") {
                    sessions.revoke(call.requirePrincipal().token)
                    call.respond(HttpStatusCode.NoContent)
                }

                get("/house") {
                    call.respond(repository.houseStatus())
                }
                put("/house/mode") {
                    val request = call.receive<UpdateHouseModeRequest>()
                    call.respond(repository.setHouseMode(request.mode))
                }
                get("/house/activity") {
                    val limit = call.request.queryParameters["limit"]?.toIntOrNull() ?: 8
                    if (call.request.queryParameters["limit"] != null &&
                        call.request.queryParameters["limit"]?.toIntOrNull() == null
                    ) {
                        throw ApiException(400, "Limit must be a number.")
                    }
                    call.respond(repository.activity(limit))
                }
                get("/alerts") {
                    val userId = call.requirePrincipal().user.id
                    call.respond(repository.alerts(userId).filter { it.status != AlertStatus.DISMISSED })
                }

                get("/devices/{id}/readings") {
                    val id = call.parameters["id"] ?: throw ApiException(400, "Device id is required.")
                    val parsedId = try {
                        UUID.fromString(id)
                    } catch (_: IllegalArgumentException) {
                        throw ApiException(400, "Device id must be a UUID.")
                    }
                    if (!parsedId.toString().equals(id, ignoreCase = true)) {
                        throw ApiException(400, "Device id must be a UUID.")
                    }
                    val limitParameter = call.request.queryParameters["limit"]
                    val limit = limitParameter?.toIntOrNull() ?: if (limitParameter == null) 20 else {
                        throw ApiException(400, "Limit must be a number.")
                    }
                    if (limit !in 1..500) throw ApiException(400, "Limit must be between 1 and 500.")
                    call.respond(repository.deviceReadings(parsedId.toString(), limit))
                }

                get("/rooms") {
                    call.respond(repository.rooms())
                }
                get("/devices/available") {
                    call.respond(repository.availableDevices())
                }
                get("/devices") {
                    call.respond(repository.devices())
                }
                post("/devices") {
                    val request = call.receive<CreateDeviceRequest>()
                    call.respond(HttpStatusCode.Created, repository.createDevice(request))
                }
                patch("/devices/{id}") {
                    val id = call.parameters["id"] ?: throw ApiException(400, "Device id is required.")
                    call.respond(repository.updateDevice(id, call.receive<UpdateDeviceRequest>()))
                }
                delete("/devices/{id}") {
                    val id = call.parameters["id"] ?: throw ApiException(400, "Device id is required.")
                    repository.deleteDevice(id)
                    call.respond(HttpStatusCode.NoContent)
                }
            }
        }
    }
}

private fun ApplicationCall.requirePrincipal(): SessionPrincipal =
    principal<SessionPrincipal>() ?: throw ApiException(401, "Not signed in.")

fun main(args: Array<String>) {
    io.ktor.server.netty.EngineMain.main(args)
}
