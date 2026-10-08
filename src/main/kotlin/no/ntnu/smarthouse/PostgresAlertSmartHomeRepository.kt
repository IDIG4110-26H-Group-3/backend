package no.ntnu.smarthouse

import java.sql.DriverManager

class PostgresAlertSmartHomeRepository(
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

    override fun alerts(userId: String): List<AlertDto> =
        DriverManager.getConnection(jdbcUrl, connectionProperties).use { connection ->
            connection.prepareStatement(
                """
                SELECT alert_id, title, description, severity, status, created_at,
                       device_id, correlated_sensor_count
                FROM alerts
                WHERE user_id = ? AND status <> 'DISMISSED'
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
}
