# Krikbuzz Live — Architecture & Walkthrough

This document captures the core engineering decisions behind **Krikbuzz Live** (`pitchside-live`).

---

## 1. System Diagram

```mermaid
flowchart LR
    subgraph Client["Next.js 16 Frontend (Mobile-First)"]
        UI["Home & Live Match Centre<br/>Feed • Predictions • Chat • Ask AI"]
        WSClient["STOMP/SockJS Client<br/>+ REST Catch-Up Fallback"]
        UI <--> WSClient
    end

    subgraph Backend["Spring Boot 4.2.1 API & WebSocket Hub"]
        Sec["SecurityConfig + JwtAuthenticationFilter<br/>(HS256 JWT, FAN / ADMIN RBAC)"]
        REST["REST Controllers<br/>Auth • Matches • Predictions • Chat • Ask"]
        Live["MatchLiveService + MatchSimulatorService<br/>(Pessimistic Lock, Over Scoring, 3s Loop)"]
        Hub["Dual WebSocket Hub<br/>Raw /ws (replay) + SockJS STOMP /ws/**"]
        Chat["ChatService<br/>(5/10s Sliding Window + Moderation)"]
        AI["AiService (@Async)<br/>(Gemini REST + Deterministic Fallback)"]

        Sec --> REST
        REST --> Live
        REST --> Chat
        REST --> AI
        Live --> Hub
        Live -.async.-> AI
        Chat --> Hub
        AI -.commentary.-> Hub
    end

    DB[("Neon PostgreSQL<br/>matches • ball_events • users<br/>predictions • chat_messages")]
    LLM["Google Gemini API<br/>(optional via GEMINI_API_KEY)"]

    UI <-->|"HTTPS JSON + Bearer JWT"| Sec
    WSClient <-->|"WS / SockJS"| Hub
    Live <-->|"JPA + PESSIMISTIC_WRITE"| DB
    Chat <--> DB
    REST <--> DB
    AI <-->|"Grounded Prompt (6s timeout)"| LLM
```

---

## 2. How a Reconnecting Fan Gets Missed Balls

1. **Monotonic Sequence (`seq`)**: Every `BallEvent` stored in PostgreSQL gets a strictly incrementing per-match `seq` enforced by a unique constraint `(match_id, seq)` and a pessimistic write lock (`findByIdForUpdate`) on `Match`. Even when the always-live `demo` match loops after 20 overs or 10 wickets, `currentSeq` never resets.
2. **Two Replay Paths**:
   - **Native Raw WebSocket (`/ws?matchId=<id>&since=<seq>`)**: On connection open, `MatchRawWebSocketHandler` queries `findByMatchIdAndSeqGreaterThanOrderBySeqAsc(matchId, since)`, replays every missed ball in order as `"type": "ball"`, and keeps streaming new balls in real time.
   - **STOMP/SockJS UI + REST Catch-Up**: The Next.js client tracks `lastSeqRef.current`. On every reconnect (`onConnect`), it calls `GET /api/matches/{id}/balls?since=<lastSeq>` alongside subscribing to `/topic/matches/{numericId}`. While disconnected, a lightweight 3-second REST fallback keeps the scoreboard moving.
3. **Idempotent Client Merge**: `mergeBalls()` stores events in a `Map` keyed by `seq` and sorts descending. A ball delivered via both replay/REST and live WebSocket is never duplicated or rendered out of order.
4. **Broadcast After Commit**: Live events are dispatched inside `TransactionSynchronization.afterCommit()` so subscribers never see a ball that fails to commit or query an uncommitted row during replay.

---

## 3. How We Stop the AI from Inventing Stats

- **Strict Grounding Context**: `POST /api/matches/{id}/ask` loads the actual `Match` row and `BallEvent` rows from PostgreSQL and builds a factual summary (team names, status, innings, score, overs, run rate, fours, sixes, dots, wickets, wides, no-balls, and the latest 6 deliveries).
- **Explicit Refusal Rules**: The Gemini system prompt enforces three rules: answer **only** from the provided facts, **never invent** player names, venues, toss results, weather, or missing stats, and politely state when the stored match data cannot answer the question.
- **Non-Blocking Ball Commentary**: Per-ball 1-line AI commentary runs on `@Async` after the transaction commits, receiving only `{ overNumber, runs, isWicket, extraType }`, so slow LLM calls never delay the live scoreboard or WebSocket delivery.
- **Deterministic Fallback**: If `GEMINI_API_KEY` is unset, errors, or times out (6s limit), `AiService` switches to a rule-based responder that answers factual questions directly from the stored DB rows and explicitly refuses unanswerable questions (like *"Who is the top scorer?"* or *"Who won the toss?"*).

---

## 4. What Breaks First at 100,000 Fans — and How to Scale It

### First Bottlenecks
1. **Single-Node In-Memory WebSocket State**: `MatchRawWebSocketHandler` stores sessions in a local `ConcurrentHashMap`, and Spring's simple STOMP broker lives in one JVM heap. One node cannot hold 100k concurrent TLS sockets comfortably or share broadcasts across instances, and in-memory chat rate-limit windows don't coordinate across nodes.
2. **Database Contention & Replay Storm**: 100k fans reconnecting after a brief blip would fire 100k simultaneous `GET /balls?since=` queries directly at Neon PostgreSQL, exhausting connection pool limits. Similarly, storing every chat message synchronously on the primary DB becomes write-heavy during wickets.
3. **Simulation & AI Fan-Out**: Calling Gemini synchronously on every chat message under burst load would quickly hit LLM rate limits and latency spikes.

### Scaling Architecture
- **Horizontal WebSocket Tier + Redis Pub/Sub**: Run stateless API/WebSocket pods behind an L7 load balancer. Publish every committed `BallEvent`, `ChatMessage`, and `ai_commentary` event once to **Redis Pub/Sub** (or Kafka/NATS) so every pod fans out to its local subset of sockets.
- **Edge/Cache Replay**: Serve recent ball logs (`balls?since=`) and leaderboard snapshots from a **Redis Sorted Set / CDN** cache keyed by `matchId` and `seq`, eliminating read storms against PostgreSQL.
- **Distributed Rate Limiting & Queued Moderation**: Move the 5-msg/10s sliding window into **Redis** (atomic Lua script / `ZADD` + `ZREMRANGEBYSCORE`). Run local profanity filtering inline and offload borderline LLM moderation checks asynchronously when traffic spikes.
- **Database Scaling**: Put **PgBouncer** connection pooling in front of PostgreSQL, add read replicas for historical queries/leaderboards, and partition `ball_events` and `chat_messages` by `match_id` / time.
- **Leader Election for Simulator**: Coordinate the `@Scheduled` simulator with a distributed lock (e.g., ShedLock / Redis lease) so exactly one pod writes each tick across a multi-node cluster.
