## Live Demo
- **Frontend (Vercel):** <yahan-apna-vercel-url-paste-karo>
- **Backend API (Render):** https://pitchside-live.onrender.com
- **Health Check:** https://pitchside-live.onrender.com/api/health
- **Demo Admin Login:** `admin@krikbuzz.live` / `Admin@123`

---



# Krikbuzz Live (`pitchside-live`)

A full-stack real-time cricket match centre featuring live ball-by-ball WebSocket streaming, missed-event replay, JWT authentication with role-based access control, over predictions & leaderboards, rate-limited AI-moderated fan chat, and grounded match AI.

---

## Features (M1–M7)

- **M1 — Auth & Roles (JWT)**: Sign up (`FAN`) and login with BCrypt hashing and HS256 JWT tokens. Role-gated simulation controls (`ADMIN` only); predictions, chat, and AI Q&A require authentication (`FAN` or `ADMIN`).
- **M2 — Always-Live Demo Match**: Auto-seeded `demo` match (`/matches/demo`) that starts simulating every 3 seconds on boot and loops cleanly after 20 overs or 10 wickets while keeping `seq` monotonically increasing.
- **M3 — Dual WebSocket Streaming & Replay**:
  - **SockJS + STOMP** (`/ws/**` + `/topic/matches/{id}`, `/topic/matches/{id}/chat`, `/topic/matches/{id}/commentary`) for the Next.js UI.
  - **Native Raw WebSocket** (`/ws?matchId=<id>&since=<seq>`) that replays every missed ball with `seq > since` in ascending order on connect and broadcasts live `"type": "ball"` events.
  - REST catch-up fallback (`GET /api/matches/{id}/balls?since=<seq>`) with client-side `seq` deduplication.
- **M4 — Over Predictions & Leaderboard**: Pick next over run bucket (`0-5`, `6-10`, `11+`), locked automatically once the over starts. Auto-scored when the 6th legal ball completes the over (**10 pts** exact, **3 pts** adjacent, **0 pts** miss).
- **M5 — Fan Chat, Rate Limiting & AI Moderation**: Sliding-window rate limit (**5 messages / 10s** per user → HTTP `429`), fast local abusive-word filter + optional Gemini check (HTTP `422` rejection, never saved or broadcast), and live fan-out.
- **M6 — Grounded AI Commentary & "Ask the Match"**: Non-blocking async 1-line commentary per ball (`@Async`) and `POST /api/matches/{id}/ask` grounded strictly in stored PostgreSQL match facts (never invents players, toss, venue, or weather; includes deterministic fallback if `GEMINI_API_KEY` is unset).
- **M7 — Mobile-First Responsive UI**: Dark ESPNcricinfo/Cricbuzz-inspired theme with split desktop layout, 4-tab mobile layout (`Feed`, `Predict`, `Chat`, `Ask AI`), loading/empty/error states, keyboard focus rings, and `aria-label` attributes.

---

## Tech Stack

| Layer | Stack |
|---|---|
| Backend | Java 17, Spring Boot 4.2.1, Spring WebMVC, Spring Security, Spring Data JPA, Spring WebSocket (STOMP/SockJS + raw `TextWebSocketHandler`), Maven |
| Database | Neon PostgreSQL |
| AI | Google Gemini REST API (`GEMINI_API_KEY`, optional) with deterministic fallback |
| Frontend | Next.js 16 (App Router), React 19, TypeScript, Tailwind CSS v4, `@stomp/stompjs`, `sockjs-client` |

---

## Environment Variables

Do **not** commit credentials into source code or `application.properties`.

| Variable | Side | Purpose | Default (local dev only) |
|---|---|---|---|
| `DB_URL` | Backend | JDBC URL for Neon PostgreSQL | *(required in env/properties)* |
| `DB_USERNAME` | Backend | Database username | *(required in env/properties)* |
| `DB_PASSWORD` | Backend | Database password | *(required in env/properties)* |
| `JWT_SECRET` | Backend | HMAC-SHA256 signing secret (32+ bytes) | dev-only fallback string |
| `ADMIN_EMAIL` | Backend | Seeded `ADMIN` email on startup | `admin@krikbuzz.live` |
| `ADMIN_PASSWORD` | Backend | Seeded `ADMIN` password on startup | `admin123` |
| `ADMIN_NAME` | Backend | Seeded `ADMIN` display name | `Krikbuzz Admin` |
| `GEMINI_API_KEY` | Backend | Optional Gemini API key for moderation, commentary & Ask AI | empty (uses deterministic fallback) |
| `GEMINI_MODEL` | Backend | Optional Gemini model name | `gemini-2.0-flash` |
| `NEXT_PUBLIC_API_URL` | Frontend | Backend base URL | `http://localhost:8080` |

---

## Running Locally

### 1. Backend (`D:\backend\backend`)
```powershell
cd D:\backend\backend
# Ensure DB_URL, DB_USERNAME, DB_PASSWORD (and optional JWT_SECRET, ADMIN_*, GEMINI_API_KEY) are set
.\mvnw.cmd spring-boot:run
```
Backend starts on `http://localhost:8080`. The `demo` match and default `ADMIN` account are auto-seeded on boot.

### 2. Frontend (`D:\backend\frontend`)
```powershell
cd D:\backend\frontend
npm install
npm run dev
```
Open `http://localhost:3000` (always-live demo match at `http://localhost:3000/matches/demo`).

---

## API & WebSocket Contract

### REST Endpoints

| Method | Path | Auth | Description |
|---|---|---|---|
| `GET` | `/api/health` | Public | Returns `{ "status": "ok" }` |
| `POST` | `/api/auth/signup` | Public | `{ email, password, name }` → `201 { token, user }` (`409` duplicate) |
| `POST` | `/api/auth/login` | Public | `{ email, password }` → `200 { token, user }` (`401` invalid) |
| `GET` | `/api/matches` | Public | List all matches |
| `POST` | `/api/matches` | Public | Create match `{ title, teamA, teamB, status }` |
| `GET` | `/api/matches/{id}` | Public | Fetch match summary (`id` accepts numeric ID or `"demo"`) |
| `GET` | `/api/matches/{id}/balls?since={seq}` | Public | Returns `{ "balls": [...] }` with `seq > since` ascending |
| `POST` | `/api/matches/{id}/balls` | Public | Manually record a ball event |
| `POST` | `/api/matches/{id}/simulate` | `ADMIN` | Start/stop simulation (`401` anon, `403` `FAN`) |
| `POST` | `/api/matches/{id}/simulate/start` | `ADMIN` | Start live simulation |
| `POST` | `/api/matches/{id}/simulate/stop` | `ADMIN` | Stop live simulation |
| `GET` | `/api/matches/{id}/simulate/status` | Public | `{ matchId, simulating }` |
| `POST` | `/api/matches/{id}/predictions` | `FAN`/`ADMIN` | `{ innings, over, bucket }` (`409` locked/duplicate) |
| `GET` | `/api/matches/{id}/leaderboard` | Public | Ranked `[{ userId, name, totalPoints, correctCount }]` |
| `GET` | `/api/matches/{id}/chat` | Public | Recent 50 chat messages |
| `POST` | `/api/matches/{id}/chat` | `FAN`/`ADMIN` | `{ text }` (`429` rate limit, `422` abusive) |
| `POST` | `/api/matches/{id}/ask` | `FAN`/`ADMIN` | `{ question }` → `{ answer }` |

### WebSocket Endpoints

| Protocol | Endpoint / Topic | Behavior |
|---|---|---|
| Raw WS | `ws://localhost:8080/ws?matchId=<id>&since=<seq>` | Replays missed balls (`seq > since`), then pushes `"type": "ball"`, `"type": "chat"`, `"type": "ai_commentary"` |
| SockJS/STOMP | `http://localhost:8080/ws` (raw STOMP: `/ws-raw`) | Subscribes to `/topic/matches/{id}`, `/topic/matches/{id}/chat`, `/topic/matches/{id}/commentary` |

---

## Testing

### Backend unit tests
```powershell
cd D:\backend\backend
.\mvnw.cmd test "-Dtest=WebSocketConfigTest,AuthControllerTest,MatchControllerTest,AiServiceTest,ChatServiceTest,JwtServiceTest,MatchLiveServiceTest,MatchSimulatorServiceTest,PredictionServiceTest"
```
Covers WebSocket endpoint separation, JWT generation/expiry/tampering, auth signup/login/409/401, over progression & run rate, prediction locking & scoring (10/3/0), chat rate limiting (429) & moderation (422), and grounded AI Q&A fallbacks.

### Frontend type check & build
```powershell
cd D:\backend\frontend
npx tsc --noEmit
npm run lint
npm run build
```
