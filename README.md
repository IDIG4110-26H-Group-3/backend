# Smart House Kotlin backend

Ktor backend for the first frontend integration milestone. It implements the
frontend contract for authentication, house status/activity, rooms, and
devices, using in-memory data copied from `frontend/src/data/mock/MockDatabase.ts`.
It can also read sensor history from the Cloud PostgreSQL schema.

## Run

Requires JDK 17 or 21 (21 recommended). The Gradle wrapper downloads the
project build tool.

```bash
./gradlew run
```

The service listens on `http://localhost:8080`; its routes are under `/api`,
matching the frontend base URL convention. Without database settings, the
in-memory demo account is `owner@house.no` with password `demo1234`; registered
accounts reset whenever the process restarts.

In `frontend/.env.local`, point the local API URL to the service:

```dotenv
VITE_USE_MOCK=false
VITE_LOCAL_API_URL=http://localhost:8080/api
VITE_CLOUD_API_URL=
```

To enable PostgreSQL-backed accounts, alerts, and sensor readings, set
`SMART_HOME_JDBC_URL`, `SMART_HOME_DB_USER`, and `SMART_HOME_DB_PASSWORD` in the
backend environment. The connection needs access to the Cloud schema in
`database/creation-scripts/cloud_schema.sql`; for example, when the cloud
database is published on the same machine, use
`jdbc:postgresql://localhost:5432/cloud`. `/api/devices/{id}/readings` reads
from `devices` and `sensor_readings`, so sensor data reaches it through the
existing edge buffer → sync worker → cloud ingestion pipeline. The separate
FastAPI sensor simulator returns sample values directly and does not write to
this database path. Configure the backend with the credentials from
`database/cloud/.env` (do not commit them), for example:

```dotenv
SMART_HOME_JDBC_URL=jdbc:postgresql://localhost:5432/cloud
SMART_HOME_DB_USER=postgres
SMART_HOME_DB_PASSWORD=<your-cloud-db-password>
```

Apply `database/creation-scripts/migrations/001_create_users.sql` to an
existing Cloud database before enabling database-backed login.
`POST /api/auth/register` creates an account and returns a bearer token; the
backend stores a BCrypt password hash in `users.password_hash`.
`POST /api/auth/login` checks the supplied password against that stored hash.
The database enforces case-insensitive email uniqueness.

### Verify account registration and login

With the Cloud database running and the backend configured with the
`SMART_HOME_*` database variables above, start the backend:

```bash
./gradlew run
```

In another terminal, register an account. A successful request returns
`201 Created` and a bearer token:

```bash
curl -i -X POST http://localhost:8080/api/auth/register \
  -H 'Content-Type: application/json' \
  -d '{"name":"Test User","email":"test@example.com","password":"replace-with-a-test-password"}'
```

Log in with the same email and password; this should return `200 OK`. A
deliberately incorrect password should return `401 Unauthorized`:

```bash
curl -i -X POST http://localhost:8080/api/auth/login \
  -H 'Content-Type: application/json' \
  -d '{"email":"test@example.com","password":"replace-with-a-test-password"}'
```

To verify the registered account was persisted as a hash, query the Cloud DB
from the database repository:

```bash
docker compose -f cloud/docker-compose.yml exec -T cloud-db \
  psql -U postgres -d cloud -c \
  "SELECT email, left(password_hash, 7) AS hash_prefix FROM users WHERE lower(email) = lower('test@example.com');"
```

The hash prefix should look like `$2a$12$`; do not store or publish plaintext
passwords or real database credentials in the repository.

The readings route requires a Cloud device UUID and returns newest-first
results (default limit 20, maximum 500); a registered device without readings
returns `[]`. Local mock device IDs are not Cloud UUIDs. The existing
`/api/alerts` route additionally requires the `alerts` table migration from
`database/creation-scripts/alerts_table.sql`. The older `ALERTS_JDBC_URL`,
`ALERTS_DB_USER`, and `ALERTS_DB_PASSWORD` variables remain supported for
compatibility. Without database variables, the backend uses in-memory data.

`CORS_ALLOWED_ORIGINS` can contain a comma-separated list of additional
frontend origins. `http://localhost:5173` and `http://127.0.0.1:5173` are
allowed by default. `PORT` overrides the server port.

## Implemented routes

| Method | Route | Auth | Behavior |
|---|---|---|---|
| GET | `/api/health` | No | Fast liveness response |
| POST | `/api/auth/register` | No | Creates an account and returns a bearer token |
| POST | `/api/auth/login` | No | Verifies stored credentials and returns a bearer token |
| POST | `/api/auth/logout` | Yes | Revokes the current token |
| GET | `/api/auth/me` | Yes | Returns the signed-in user |
| GET | `/api/house` | Yes | Current house status |
| PUT | `/api/house/mode` | Yes | Sets `HOME`, `AWAY`, or `NIGHT` |
| GET | `/api/house/activity?limit=8` | Yes | Newest activity first |
| GET | `/api/alerts` | Yes | Active alerts for the authenticated user (currently empty until an alert source is connected) |
| GET | `/api/devices/{id}/readings?limit=20` | Yes | Latest sensor readings for a Cloud database device (1–500) |
| GET | `/api/rooms` | Yes | Mock room list |
| GET | `/api/devices` | Yes | Registered devices |
| GET | `/api/devices/available` | Yes | Discovered, unregistered devices |
| POST | `/api/devices` | Yes | Registers a discovered device (201) |
| PATCH | `/api/devices/{id}` | Yes | Updates name, room, or enabled state |
| DELETE | `/api/devices/{id}` | Yes | Deletes it (204); discovered device becomes available again |

Errors use `{ "message": "..." }`. Missing/invalid authentication returns 401,
unknown IDs return 404, invalid input returns 400/422, and updating an offline
device returns 503. The `/stream` SSE endpoint and all non-core resources are
not part of this first milestone.

The alerts route delegates to the repository with the authenticated user's ID
and excludes dismissed alerts. The PostgreSQL repository selects records by
`user_id`; it returns an empty list when that user has no active alerts. Alert
rows must be written by an alert producer; the table is not seeded with sample
records. `user_id` must match the ID on the authenticated API principal (the
current demo login uses `u1`).
The in-memory repository has no alert source and always returns an empty list.

## Tests

```bash
./gradlew test
```
