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

## Tests

```bash
./gradlew test
```
