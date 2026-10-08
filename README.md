# Smart House Kotlin backend

Ktor backend for the first frontend integration milestone. It implements the
frontend contract for authentication, house status/activity, rooms, and
devices, using in-memory data copied from `frontend/src/data/mock/MockDatabase.ts`.
The repository interface is the seam for replacing the in-memory implementation
with the shared Postgres database later.

## Run

Requires JDK 17 or 21 (21 recommended). The Gradle wrapper downloads the
project build tool.

```bash
./gradlew run
```

The service listens on `http://localhost:8080`; its routes are under `/api`,
matching the frontend base URL convention. Login accepts any non-empty email
with password `demo1234`, as in the frontend mock. Data resets whenever the
process restarts.

In `frontend/.env.local`, point the local API URL to the service:

```dotenv
VITE_USE_MOCK=false
VITE_LOCAL_API_URL=http://localhost:8080/api
VITE_CLOUD_API_URL=
```

To read alerts from PostgreSQL, set `ALERTS_JDBC_URL`, `ALERTS_DB_USER`, and
`ALERTS_DB_PASSWORD` in the backend environment. The target database must have
the `alerts` table from `database/creation-scripts/cloud_schema.sql`; apply
`database/creation-scripts/alerts_table.sql` to an already initialized cloud
database. For example, when the cloud database is published on the same
machine, the JDBC URL is `jdbc:postgresql://localhost:5432/cloud`. Without
these variables, the backend keeps its in-memory repository and `/api/alerts`
returns `[]`.

`CORS_ALLOWED_ORIGINS` can contain a comma-separated list of additional
frontend origins. `http://localhost:5173` and `http://127.0.0.1:5173` are
allowed by default. `PORT` overrides the server port.

## Implemented routes

| Method | Route | Auth | Behavior |
|---|---|---|---|
| GET | `/api/health` | No | Fast liveness response |
| POST | `/api/auth/login` | No | Returns bearer token and mock user |
| POST | `/api/auth/logout` | Yes | Revokes the current token |
| GET | `/api/auth/me` | Yes | Returns the signed-in user |
| GET | `/api/house` | Yes | Current house status |
| PUT | `/api/house/mode` | Yes | Sets `HOME`, `AWAY`, or `NIGHT` |
| GET | `/api/house/activity?limit=8` | Yes | Newest activity first |
| GET | `/api/alerts` | Yes | Active alerts for the authenticated user (currently empty until an alert source is connected) |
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
