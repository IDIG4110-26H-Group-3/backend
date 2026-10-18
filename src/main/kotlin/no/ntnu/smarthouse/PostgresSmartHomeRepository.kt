package no.ntnu.smarthouse

import kotlinx.serialization.json.Json
import java.sql.DriverManager
import java.sql.SQLException

class PostgresSmartHomeRepository(
    jdbcUrl: String,
    username: String,
    password: String,
    private val delegate: SmartHomeRepository = InMemorySmartHomeRepository(),
) : SmartHomeRepository by delegate {
    private val connectionProperties = java.util.Properties().apply {
        setProperty("user", username)
        setProperty("password", password)
    }

    private val jdbcUrl = jdbcUrl

    override fun findUserByEmail(email: String): UserCredentials? =
        DriverManager.getConnection(jdbcUrl, connectionProperties).use { connection ->
            connection.prepareStatement(
                """
                SELECT user_id, name, email, role, password_hash
                FROM users
                WHERE lower(email) = lower(?)
                """.trimIndent(),
            ).use { statement ->
                statement.setString(1, email.trim())
                statement.executeQuery().use { results ->
                    if (!results.next()) {
                        null
                    } else {
                        UserCredentials(
                            user = UserDto(
                                id = results.getString("user_id"),
                                name = results.getString("name"),
                                email = results.getString("email"),
                                role = results.getString("role"),
                            ),
                            passwordHash = results.getString("password_hash"),
                        )
                    }
                }
            }
        }

    override fun createUser(name: String, email: String, passwordHash: String): UserDto =
        try {
            DriverManager.getConnection(jdbcUrl, connectionProperties).use { connection ->
                connection.prepareStatement(
                    """
                    INSERT INTO users (name, email, password_hash)
                    VALUES (?, ?, ?)
                    RETURNING user_id, name, email, role
                    """.trimIndent(),
                ).use { statement ->
                    statement.setString(1, name.trim())
                    statement.setString(2, email.trim().lowercase())
                    statement.setString(3, passwordHash)
                    statement.executeQuery().use { results ->
                        results.next()
                        UserDto(
                            id = results.getString("user_id"),
                            name = results.getString("name"),
                            email = results.getString("email"),
                            role = results.getString("role"),
                        )
                    }
                }
            }
        } catch (exception: SQLException) {
            if (exception.sqlState == "23505") {
                throw ApiException(409, "An account with that email already exists.")
            }
            throw exception
        }

    override fun alerts(userId: String): List<AlertDto> =
        DriverManager.getConnection(jdbcUrl, connectionProperties).use { connection ->
            connection.prepareStatement(
                """
                SELECT alert_id, title, description, severity, status, created_at,
                       device_id, correlated_sensor_count
                FROM alerts
                WHERE user_id = ?::uuid AND status <> 'DISMISSED'
                ORDER BY created_at DESC
                """.trimIndent(),
            ).use { statement ->
                statement.setString(1, userId)
                statement.executeQuery().use { results ->
                    buildList {
                        while (results.next()) {
                            add(
                                AlertDto(
                                    id = results.getString("alert_id"),
                                    title = results.getString("title"),
                                    description = results.getString("description"),
                                    severity = AlertSeverity.valueOf(results.getString("severity")),
                                    status = AlertStatus.valueOf(results.getString("status")),
                                    createdAt = results.getTimestamp("created_at").toInstant().toString(),
                                    deviceId = results.getString("device_id"),
                                    correlatedSensorCount = results.getInt("correlated_sensor_count"),
                                ),
                            )
                        }
                    }
                }
            }
        }

    override fun deviceReadings(deviceId: String, limit: Int): List<SensorReadingDto> =
        DriverManager.getConnection(jdbcUrl, connectionProperties).use { connection ->
            connection.prepareStatement(
                "SELECT EXISTS (SELECT 1 FROM devices WHERE device_id = ?::uuid)",
            ).use { statement ->
                statement.setString(1, deviceId)
                statement.executeQuery().use { results ->
                    results.next()
                    if (!results.getBoolean(1)) throw ApiException(404, "Device not found.")
                }
            }

            connection.prepareStatement(
                """
                SELECT device_id, event_time, value_numeric, value_bool, value_text,
                       value_json::text AS value_json, quality
                FROM sensor_readings
                WHERE device_id = ?::uuid
                ORDER BY event_time DESC
                LIMIT ?
                """.trimIndent(),
            ).use { statement ->
                statement.setString(1, deviceId)
                statement.setInt(2, limit)
                statement.executeQuery().use { results ->
                    buildList {
                        while (results.next()) {
                            val numeric = results.getDouble("value_numeric")
                                .let { if (results.wasNull()) null else it }
                            val boolean = results.getBoolean("value_bool")
                                .let { if (results.wasNull()) null else it }
                            val quality = results.getInt("quality")
                                .let { if (results.wasNull()) null else it }
                            val jsonValue = results.getString("value_json")
                                ?.let(Json::parseToJsonElement)
                            add(
                                SensorReadingDto(
                                    deviceId = results.getString("device_id"),
                                    eventTime = results.getTimestamp("event_time").toInstant().toString(),
                                    valueNumeric = numeric,
                                    valueBool = boolean,
                                    valueText = results.getString("value_text"),
                                    valueJson = jsonValue,
                                    quality = quality,
                                ),
                            )
                        }
                    }
                }
            }
        }
}
