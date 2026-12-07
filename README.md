# Stagepass — Backend

Spring Boot API for **Stagepass**, an event ticket booking platform for Sri Lanka: browse events, pick seats on a live seat map, pay with PayHere and get QR e-tickets by email.

The focus is on the hard parts of ticketing: **two people must never get the same seat**, a payment must be counted **exactly once**, and an email must **never be lost** even when a service is down.

> Frontend (Next.js): [stagepass-web](https://github.com/kavindu116/stagepass-web)

![Java](https://img.shields.io/badge/Java-17+-orange) ![Spring Boot](https://img.shields.io/badge/Spring%20Boot-4.1-6DB33F) ![PostgreSQL](https://img.shields.io/badge/PostgreSQL-16-336791) ![Redis](https://img.shields.io/badge/Redis-7-DC382D) ![Kafka](https://img.shields.io/badge/Kafka-4.1%20KRaft-231F20)

---

## Highlights

| Problem | How it's solved |
|---|---|
| **Double booking** — two users click the same seat at the same moment | Seat holds are taken **atomically in Redis with a Lua script** (all seats or none, 10-minute TTL). A 100-thread race test proves exactly one winner. |
| **Live seat map** without page refresh | **Server-Sent Events** fed by Redis pub/sub and Redis key-expiry events, so a released or expired hold shows up for everyone instantly. |
| **Duplicate payment webhooks** | PayHere notifications are verified (MD5 signature, constant-time compare), stored in an **idempotent inbox** (`ON CONFLICT DO NOTHING`) and processed under **row locks** — a replayed webhook changes nothing. |
| **Paid, but the seat is gone** | Seats are locked in id order (no deadlocks) and protected by `@Version`; if a seat was lost, the order is marked failed and the payment is kept for refund instead of selling the seat twice. |
| **"Booking saved but email never sent"** | **Transactional outbox**: the booking and its event commit in one transaction; a relay publishes to **Kafka** with `FOR UPDATE SKIP LOCKED` and back-off. The email consumer is **idempotent** and uses retries + a **dead-letter topic**. |
| **Fake or reused tickets** | Every QR code is a **signed HS256 JWT**. Gate check-in verifies the signature, then takes a row lock — 10 simultaneous scans of one ticket admit it exactly once. |
| **Stolen sessions** | Short-lived access JWTs + **rotating refresh tokens** (stored only as SHA-256). Reusing an old refresh token revokes the whole session family. BCrypt passwords, Redis login rate limiting, Google Sign-In. |

---

## Architecture

```mermaid
flowchart LR
    B[Browser] -->|HttpOnly cookies| N[Next.js<br/>BFF proxy]
    B -.->|SSE: live seat map| API
    N -->|Bearer JWT| API[Spring Boot API]
    PH[PayHere] -->|signed webhook| API
    API --> PG[(PostgreSQL<br/>orders, seats, outbox)]
    API --> R[(Redis<br/>seat holds, pub/sub,<br/>rate limits)]
    API -->|outbox relay| K[[Kafka<br/>stagepass.bookings]]
    K --> C[Ticket mailer<br/>consumer]
    C -->|PDF + QR| M[SMTP / Gmail]
```

### Booking flow

```mermaid
sequenceDiagram
    actor U as Customer
    participant A as API
    participant R as Redis
    participant P as PostgreSQL
    participant PH as PayHere
    participant K as Kafka
    U->>A: POST /api/holds (seats)
    A->>R: Lua: hold all seats or none (TTL 10 min)
    A-->>U: holdId + expiry (seat map updates via SSE)
    U->>A: POST /api/orders (Idempotency-Key)
    A->>P: PENDING order (unique per hold)
    U->>PH: pay (hash-signed checkout form)
    PH->>A: POST /api/payments/payhere/notify (md5sig)
    A->>P: one transaction: lock order + seats, SOLD, payment, tickets, outbox row
    A->>R: release hold, broadcast SOLD
    A->>K: outbox relay publishes booking.confirmed
    K->>A: ticket mailer: build PDF (QR per seat), send email
```

---

## Tech stack

- **Java 17+, Spring Boot 4.1** (Spring Framework 7, Spring Security 7, Hibernate 7, Jackson 3)
- **PostgreSQL** with **Flyway** migrations (`ddl-auto: validate`)
- **Redis** — seat holds (Lua), pub/sub, keyspace events, rate limiting
- **Apache Kafka** (KRaft) — outbox relay, consumer groups, dead-letter topic
- **Spring Security OAuth2 Resource Server** — JWT access tokens; **jjwt** for ticket QR tokens
- **PayHere** payment gateway (with a local simulator for development)
- **PDFBox + ZXing** — ticket PDFs and QR codes; **JavaMail** for email
- **springdoc-openapi** — Swagger UI
- **JUnit 5, Testcontainers** (PostgreSQL, Redis, Kafka), MockMvc, Mockito

---

## Getting started

### Prerequisites
- JDK 17 or newer, Maven (or the IntelliJ bundled one)
- PostgreSQL running locally with an empty database `stagepass`
- Docker Desktop (for Redis, Kafka, Kafka UI and Mailpit)

### 1. Start the infrastructure
```bash
docker compose up -d
```

| Service | URL |
|---|---|
| Redis | `localhost:6379` |
| Kafka | `localhost:9092` |
| Kafka UI | http://localhost:8090 |
| Mailpit (catches dev emails) | http://localhost:8025 |

### 2. Configure `.env`
```bash
cp .env.example .env
```
Fill in at least `DB_PASSWORD`. Everything else has a development default. `.env` is git-ignored — **never commit it**.

### 3. Run
```bash
mvn spring-boot:run      # or run StagePassApplication in IntelliJ
```
The `dev` profile runs the migrations **and** loads seed data (8 events, 2 venues, 16 shows).

- API: http://localhost:8080
- Swagger UI: http://localhost:8080/swagger-ui.html

**Dev accounts** (seed data, dev profile only):

| Email | Password | Role |
|---|---|---|
| `customer@stagepass.dev` | `Stagepass123!` | CUSTOMER |
| `organizer@stagepass.dev` | `Stagepass123!` | ORGANIZER (can check in tickets) |

---

## Configuration

| Variable | Purpose | Default (dev) |
|---|---|---|
| `DB_URL`, `DB_USERNAME`, `DB_PASSWORD` | PostgreSQL connection | `jdbc:postgresql://localhost:5432/stagepass`, `postgres`, — |
| `REDIS_HOST` | Redis host | `localhost` |
| `KAFKA_BOOTSTRAP_SERVERS` | Kafka brokers | `localhost:9092` |
| `JWT_SECRET` | Signs access tokens (32+ chars) | dev-only key |
| `TICKET_SIGNING_SECRET` | Signs ticket QR codes (32+ chars) | dev-only key |
| `GOOGLE_CLIENT_ID` | Google Sign-In (empty = disabled) | — |
| `PAYHERE_MODE` | `SIMULATOR` or `SANDBOX` | `SIMULATOR` |
| `PAYHERE_MERCHANT_ID`, `PAYHERE_MERCHANT_SECRET` | PayHere sandbox credentials | — |
| `PAYHERE_NOTIFY_URL` | Public webhook URL (e.g. ngrok) | `http://localhost:8080/...` |
| `MAIL_HOST`, `MAIL_PORT`, `MAIL_USERNAME`, `MAIL_PASSWORD`, `MAIL_FROM` | SMTP (Mailpit in dev, Gmail app password in prod) | Mailpit |
| `CORS_ORIGINS`, `FRONTEND_URL` | Frontend origin | `http://localhost:3000` |

Production must set `JWT_SECRET` and `TICKET_SIGNING_SECRET` — generate each with `openssl rand -base64 48`.

### Payments in development
- **`SIMULATOR`** (default): no PayHere account needed. The frontend calls a dev-only endpoint that sends a correctly signed fake notification through the real webhook handler.
- **`SANDBOX`**: the real PayHere sandbox checkout page. Needs sandbox credentials and a public `notify_url` (`ngrok http 8080`). Test card: Visa `4916217501611292`.

---

## API overview

Full, interactive docs at `/swagger-ui.html`.

| Area | Endpoints | Access |
|---|---|---|
| **Auth** | `POST /api/auth/register` · `login` · `google` · `refresh` · `logout` | public |
| **Profile** | `GET/PATCH /api/me` · `PATCH /api/me/notifications` · `POST /api/me/password` · `POST /api/me/sessions/revoke-all` | signed in |
| **Events** | `GET /api/events` (filter, sort, paginate) · `GET /api/events/{slug}` | public |
| **Seats** | `GET /api/shows/{id}/seats` · `GET /api/shows/{id}/seats/stream` (SSE) | public |
| **Holds** | `POST /api/holds` · `GET/DELETE /api/holds/{id}` | signed in |
| **Orders** | `POST /api/orders` (Idempotency-Key) · `GET /api/orders/{ref}` · `GET /api/me/orders` | owner or staff |
| **Payments** | `POST /api/orders/{ref}/payment-session` · `POST /api/payments/payhere/notify` | owner / PayHere (signed) |
| **Tickets** | `GET /api/orders/{ref}/tickets.pdf` · `GET /api/tickets/{code}/qr.png` | owner or staff |
| **Check-in** | `POST /api/tickets/check-in` | ORGANIZER, ADMIN |

Errors use **RFC 9457 Problem Details** (`application/problem+json`), with per-field messages for validation errors. Another user's order returns **404**, not 403, so order references can't be probed.

---

## Project structure

```
src/main/java/com/kavindu/stagepass
├── auth/           JWT config, register/login/Google, refresh-token rotation, rate limiting
├── user/           profile, notification settings, password change
├── event/          events, shows, tiers, availability (projection queries, Specifications)
├── seat/           seat map, Redis holds (Lua), live updates (SSE + pub/sub)
├── order/          orders, idempotency, expiry job
├── payment/        PayHere signer, webhook inbox, confirmation, simulator
├── messaging/      outbox relay, Kafka config, dead-letter handling, consumer de-duplication
├── notification/   ticket email consumer
├── ticket/         signed QR tokens, PDF rendering, check-in
├── entity/         JPA entities + enums
├── config/         security, CORS, web, Redis
└── common/         exceptions, Problem Details handler, utilities
src/main/resources
├── db/migration/   V1 schema · V2 order↔hold link · V3 messaging · V4 auth
├── db/seed/        dev-only seed data
└── scripts/        Redis Lua scripts (hold, release)
```

---

## Testing

```bash
mvn test
```
Integration tests start **real PostgreSQL, Redis and Kafka** with Testcontainers, so Docker must be running.

| Test | Proves |
|---|---|
| `SeatHoldStoreConcurrencyTest` | 100 threads racing for one seat → exactly one hold |
| `PaymentFlowIntegrationTest` | happy path, duplicate webhook processed once, forged signature rejected, same seat paid twice → one ticket |
| `BookingNotificationsIntegrationTest` | outbox → Kafka → one email with PDF; a re-published event is skipped; 10 gates scanning one ticket → one admit |
| `AuthFlowIntegrationTest` | register/login, rate limit (429), refresh rotation and reuse detection, Google sign-in and account linking, password change ends other sessions, ownership (404) and staff-only check-in (403) |
| `TicketTokenServiceTest`, `TicketRenderingTest` | QR tokens can't be edited or forged, expire; PDF and QR content |
| `PayHereSignerTest` | hashes match PayHere's reference values |
| `*ControllerTest` | web layer, validation and Problem Details, CORS |

---

## Security notes

- Passwords: BCrypt via `DelegatingPasswordEncoder`; login takes the same time for unknown emails; 5 failures per email → 15-minute block.
- Access tokens live 15 minutes; refresh tokens are random 256-bit values stored as SHA-256 hashes and rotated on every use.
- The frontend keeps both tokens in **HttpOnly, SameSite=Lax cookies** — browser JavaScript never sees them.
- Google ID tokens are checked for signature, issuer, audience (our client ID) and a verified email.
- Secrets come only from environment variables / `.env`.

---

## Roadmap

- [x] Events, live seat map, seat holds
- [x] Orders + PayHere payments
- [x] Kafka outbox, e-ticket emails, QR check-in
- [x] Accounts, Google Sign-In, profile
- [ ] Organizer dashboard: create events, sales reports, scanner app
- [ ] Refunds, promo codes, virtual queue for high-demand sales
- [ ] Deployment (Docker images, CI/CD)

---

## Author

**Kavindu Lakshan** — Software Engineering undergraduate, backend focused

[GitHub](https://github.com/kavindu116) · [LinkedIn](https://www.linkedin.com/in/kavindu-lakshan2003) · [Portfolio](https://kavindu116.github.io)
