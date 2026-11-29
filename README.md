# BidVelocity Marketplace — Real-Time Distributed Bidding & Auction Clearance Engine

## 1. Project Introduction

BidVelocity Marketplace is a distributed, microservices-based real-time auction and bidding clearance platform built with Java 17, Spring Boot 4.0.8, Spring Cloud 2025.1.3, PostgreSQL, and React 18. It separates authentication, auction lifecycle management, real-time bidding, and winner payment clearance into independently deployable services coordinated via Netflix Eureka and Spring Cloud Gateway.

---

## 2. Problem Statement

Online auction systems face high concurrent bid contention near auction closing times, tight coupling between user identity, auction state, and financial settlement, and security risks if internal service calls or direct entity mutations are exposed without strict authorization and optimistic concurrency control.

---

## 3. Objectives

- Decouple marketplace capabilities into six focused Spring Boot microservices with isolated PostgreSQL databases.
- Enforce stateless JWT authentication, Gateway RBAC, and signed service-to-service forwarding across `Api-Gateway`, `Auth-Service`, `Auction-Service`, `Bidding-Service`, and `Payment-Service`.
- Prevent lost updates under concurrent bidding using JPA `@Version` optimistic locking and transactional boundaries.
- Automate winner determination and clearance payment initialization upon auction closure.
- Provide role-tailored React dashboards for Bidders, Sellers, and Administrators.

---

## 4. Architecture

```text
                       +-----------------------------+
                       |    React Frontend (Vite)    |
                       |    http://localhost:5173    |
                       +--------------+--------------+
                                      | HTTP / REST + Bearer JWT
                                      v
                       +-----------------------------+
                       |   API Gateway (Port 8000)   |
                       | - JWT Signature & Exp Check |
                       | - Header Sanitization & RBAC|
                       | - Eureka lb:// Routing      |
                       +--------------+--------------+
                                      |
         +----------------------------+----------------------------+
         |                            |                            |
         v                            v                            v
+------------------+         +------------------+         +------------------+
|   Auth-Service   |         | Auction-Service  |         | Bidding-Service  |
|    Port 8001     |         |    Port 8002     |         |    Port 8003     |
| - BCrypt Auth    |         | - CRUD/Start/    |         | - Bid Validation |
| - JWT Issuance   |         |   Close/Scheduler|         | - OpenFeign RPC  |
| - Profile/Admin  |         | - @Version Lock  |         | - Bid History    |
+--------+---------+         +---+----------+---+         +--------+---------+
         |                       |          ^                      |
         v                       |          +------ OpenFeign -----+
   PostgreSQL                    |                 (Bearer + Internal JWT)
    [authdb]                     | OpenFeign
                                 v
                       +------------------+
                       | Payment-Service  |
                       |    Port 8004     |
                       | - Clearance Txns |
                       | - Duplicate Guard|
                       | - @Version Lock  |
                       +--------+---------+
                                |
                                v
                          PostgreSQL
                     [bidvelocity_payment]

             +----------------------------------------------+
             |        Eureka Discovery Server (8761)        |
             +----------------------------------------------+
```

---

## 5. Technologies

- **Language & Runtime:** Java 17
- **Backend:** Spring Boot 4.0.8, Spring Cloud 2025.1.3, Spring Security, Spring Data JPA, OpenFeign, Spring Cloud Gateway Server WebMVC, Netflix Eureka
- **Security & Docs:** JJWT 0.12.6, BCrypt, Springdoc OpenAPI / Swagger UI 3.0.2
- **Database:** PostgreSQL (port `5433` locally, `5432` in Docker)
- **Frontend:** React 18, Vite 5, Axios, React Router v6, Lucide Icons
- **Testing & Tooling:** JUnit 5, Mockito, Node built-in test runner, Maven Wrapper, Docker & Docker Compose

---

## 6. Microservices

| Service | Port | Database | Responsibility |
|---|---|---|---|
| `eureka-server` | `8761` | None | Service registry and discovery |
| `Api-Gateway` | `8000` | None | Edge routing, JWT validation, header sanitization, Gateway RBAC |
| `Auth-Service` | `8001` | `authdb` | Registration, BCrypt login, JWT issuance, profile & admin user listing |
| `Auction-Service` | `8002` | `auctiondb` | Auction CRUD, start/close transitions, `@Scheduled` auto-close, `@Version` highest-bid state |
| `Bidding-Service` | `8003` | `bidvelocity_bidding` | Bid placement, Feign auction validation, bid history & admin bid summary |
| `Payment-Service` | `8004` | `bidvelocity_payment` | Clearance payment creation, settlement (`SUCCESS`/`FAILED`), duplicate prevention |
| `frontend` | `5173` | Browser storage | React SPA with role-aware routes and real-time polling |

---

## 7. Database Design

Each domain service owns an isolated PostgreSQL database with no cross-database foreign keys (cross-service references use logical IDs such as `sellerId`, `auctionId`, `bidderId`, and `winnerId`):

- **`authdb.users`**: PK `id`, unique & non-null `username`, unique & non-null `email`, non-null `password`, non-null `role`, indexes on `username`, `email`, `role`.
- **`auctiondb.auctions`**: PK `id`, non-null `item_name`, `description`, optional `image_url`, `starting_price`, `current_highest_bid`, nullable `highest_bidder`, non-null `seller_id`, `start_time`, `end_time`, `status`, `@Version version`, indexes on `seller_id`, `status`, `end_time`, `(status, end_time)`.
- **`bidvelocity_bidding.bids`**: PK `id`, non-null `auction_id`, `bidder_id`, `amount`, `bid_time`, `status`, indexes on `auction_id`, `bidder_id`, `(auction_id, amount)`, `bid_time`.
- **`bidvelocity_payment.payments`**: PK `id`, non-null `auction_id`, `winner_id`, `amount`, `payment_date`, `payment_status`, unique & non-null `transaction_reference`, `@Version version`, indexes on `auction_id`, `winner_id`, `payment_status`.

---

## 8. API Endpoints

All external requests route through `http://localhost:8000`:

- **Auth (`/auth/**`)**
  - `POST /auth/register` (Public) — Register `BIDDER` or `SELLER`
  - `POST /auth/login` (Public) — Authenticate and receive JWT
  - `GET /auth/profile` (Authenticated) — Current user profile
  - `GET /auth/validate` (Authenticated) — Validate token and return claims
  - `GET /auth/admin/users` (`ADMIN`) — List all users
- **Auctions (`/auctions/**`)**
  - `GET /auctions`, `GET /auctions/{id}`, `GET /auctions/{id}/status` (Public)
  - `GET /auctions/seller/{sellerId}` (Owner / `ADMIN`)
  - `POST /auctions` (Authenticated)
  - `PUT /auctions/{id}`, `DELETE /auctions/{id}`, `POST /auctions/{id}/start`, `POST /auctions/{id}/close` (Owner / `ADMIN`)
  - `PUT /auctions/{id}/highest-bid` (`ROLE_INTERNAL_SERVICE` only; blocked externally at Gateway with `403`)
- **Bidding (`/api/bids/**`)**
  - `POST /api/bids` (`BIDDER` / `ADMIN`; `SELLER` rejected with `403`)
  - `GET /api/bids/auction/{auctionId}`, `GET /api/bids/auction/{auctionId}/highest` (Authenticated)
  - `GET /api/bids/bidder/{bidderId}` (Owner / `ADMIN`)
  - `GET /api/bids/admin/all` (`ADMIN`)
- **Payments (`/api/payments/**`)**
  - `POST /api/payments` (Winner / `ADMIN` / `INTERNAL_SERVICE`)
  - `PUT /api/payments/{paymentId}/process?outcome=SUCCESS|FAILED` (Winner / `ADMIN`)
  - `GET /api/payments/{paymentId}`, `GET /api/payments/winner/{winnerId}`, `GET /api/payments/auction/{auctionId}` (Owner / `ADMIN`)
  - `GET /api/payments/admin/all` (`ADMIN`)

Swagger UI is available directly on each service at `/swagger-ui/index.html` (ports `8001`–`8004`) and OpenAPI JSON at `/v3/api-docs`.

---

## 9. Authentication

1. Users register (`POST /auth/register`, password hashed with BCrypt) and log in (`POST /auth/login`).
2. `Auth-Service` signs a JWT containing `sub` (username), `userId`, `role`, `iat`, and `exp` (24h).
3. `Api-Gateway` validates the JWT signature and expiration, strips spoofed `X-User-*` and `X-Internal-Service-Token` headers, enforces Gateway RBAC, and forwards `Authorization: Bearer <token>` downstream.
4. Downstream services independently validate the Bearer JWT (and `X-Internal-Service-Token` for internal Feign calls) without trusting raw identity headers.

---

## 10. Bidding Workflow

1. Bidder submits `POST /api/bids` (`BidRequest`) to `Bidding-Service` via `Api-Gateway`.
2. `BidService` derives `bidderId` from `SecurityContextHolder`, blocks `ROLE_SELLER`, and fetches the auction via OpenFeign `AuctionClient.getAuction(auctionId)`.
3. `BidService` validates auction existence, `ACTIVE` status, server time window `[startTime, endTime)`, seller self-bid guard (`bidderId != sellerId`), and `amount > currentHighestBid`.
4. `BidService` invokes `AuctionClient.updateHighestBid(...)` with forwarded `Authorization` and signed `X-Internal-Service-Token`, then persists the `VALID` `Bid` record in `bidvelocity_bidding`.

---

## 11. Concurrency Handling

- `Auction` and `Payment` entities define `@Version` optimistic locking columns.
- `AuctionService.updateHighestBid` and `PaymentService.processPayment` execute inside `@Transactional` boundaries.
- Simultaneous competing updates trigger `OptimisticLockingFailureException` / `OptimisticLockException`, mapped by `GlobalExceptionHandler` to HTTP `409 Conflict` so lost updates are prevented.

---

## 12. Winner Determination

- Closing an auction (`POST /auctions/{id}/close` or `@Scheduled closeExpiredAuctions`) transitions `status` to `CLOSED` idempotently while preserving `highestBidder` as the winner and `currentHighestBid` as the final clearance price.
- Further bids are rejected with `Only ACTIVE auctions can receive bids`.

---

## 13. Payment Workflow

- Upon auction closure with a valid `highestBidder`, `AuctionService` calls `PaymentClient.createPayment` (`POST /api/payments`) via OpenFeign.
- `PaymentService.createPayment` performs fail-closed verification via `AuctionClient.getAuctionById`, ensures `status == CLOSED`, matches `winnerId` and `amount`, prevents duplicate active payments (`409 Conflict`), and generates a `PENDING` payment with a unique `TXN-...` reference.
- The winner (or `ADMIN`) settles the payment via `PUT /api/payments/{paymentId}/process`.

---

## 14. Testing

- **Unit & Security & Persistence Tests:**
  - `Api-Gateway`, `Auth-Service`, `Auction-Service`, `Bidding-Service`, `Payment-Service`, and `eureka-server` include JUnit 5 + Mockito + Spring Boot tests (`mvn test` / `.\mvnw.cmd test`).
  - Frontend auth helpers include Node built-in unit tests (`cd frontend && npm test`).
- **End-to-End Integration Script:**
  - `.\test-full-workflow.ps1 -GatewayUrl "http://localhost:8000"` runs Register → Login → JWT → Create Auction → Start Auction → Place Bid → Place Higher Bid → Close Auction → Winner Determination → Payment Verification → Process Payment.

---

## 15. Installation

1. Install **Java 17**, **PostgreSQL**, and **Node.js 18+**.
2. Ensure PostgreSQL is running on port `5433` with databases `authdb`, `auctiondb`, `bidvelocity_bidding`, and `bidvelocity_payment` (credentials configured in each service's `application.properties`).
3. Install frontend dependencies:
   ```powershell
   cd frontend
   npm install
   ```

---

## 16. Execution Instructions

### Local Development (PowerShell)
```powershell
# Start Eureka, 4 backend services, API Gateway, and React Vite dev server
.\start-services.ps1

# Or build and run production JARs + preview server
.\run-prod-jars.ps1

# Stop all running local services
.\stop-services.ps1
```

### Docker Compose
```powershell
docker compose up --build
```
- Frontend: `http://localhost:5173`
- API Gateway: `http://localhost:8000`
- Eureka Dashboard: `http://localhost:8761`

### Postman Collection
Import `BidVelocity_Marketplace.postman_collection.json` and configure:
- `{{gateway}}` = `http://localhost:8000`
- `{{token}}` = automatically populated on `Login`
