# BidVelocity Marketplace — Real-Time Distributed Bidding & Auction Clearance Engine

BidVelocity Marketplace is a high-throughput, distributed real-time auction clearance and bidding platform engineered with Java 17, Spring Boot 4.0.8, Spring Cloud 2025.1.3, PostgreSQL, and a modern React frontend.

---

## 1. System Architecture

```
                       +-----------------------------+
                       |    React Frontend (Vite)    |
                       |    http://localhost:5173     |
                       +--------------+--------------+
                                      |
                                      | HTTP / REST (JWT)
                                      v
                       +-----------------------------+
                       |   API Gateway (Port 8000)   |
                       |   - JWT Validation Filter   |
                       |   - Public Route Whitelist  |
                       |   - Downstream Header Prop  |
                       +--------------+--------------+
                                      |
           +--------------------------+--------------------------+
           |                          |                          |
           v                          v                          v
+--------------------+     +--------------------+     +--------------------+
|    Auth Service    |     |  Auction Service   |     |  Bidding Service   |
|     Port 8001      |     |     Port 8002      |     |     Port 8003      |
|  - BCrypt Hashing  |     |  - Lifecycle Mgmt  |     |  - Optimistic Lock |
|  - JWT Issuance    |     |  - Clearance Engine|     |  - Bid Validation  |
|  - Role Management |     |  - Feign Payments  |     |  - Self-bid Guard  |
+---------+----------+     +---------+----------+     +---------+----------+
          |                          |                          |
          v                          v                          v
  PostgreSQL (5433)          PostgreSQL (5433)          PostgreSQL (5433)
     [authdb]                   [auctiondb]           [bidvelocity_bidding]
                                     |
                                     | OpenFeign RPC (Auction Close)
                                     v
                           +--------------------+
                           |  Payment Service   |
                           |     Port 8004      |
                           |  - Settlement Txns |
                           |  - Duplicate Guard |
                           |  - Winner Verify   |
                           +---------+----------+
                                     |
                                     v
                             PostgreSQL (5433)
                           [bidvelocity_payment]

               +---------------------------------------------+
               |        Eureka Discovery Server (8761)       |
               +---------------------------------------------+
```

---

## 2. Microservices Directory & Port Reference

| Service Name | Port | Database | Primary Responsibility |
|---|---|---|---|
| **Eureka Server** | `8761` | None | Service Registry & Discovery |
| **Api-Gateway** | `8000` | None | Edge Routing, Token Validation, Public Filter, Header Propagation (`X-User-Id`, `X-User-Role`, `X-Username`) |
| **Auth-Service** | `8001` | `authdb` | User Registration, BCrypt Credentials, JWT Generation with database `userId` |
| **Auction-Service**| `8002` | `auctiondb` | Auction creation, start, close, seller ownership enforcement, auto clearance Feign trigger |
| **Bidding-Service**| `8003` | `bidvelocity_bidding` | High-frequency bidding, optimistic concurrency, seller self-bidding rejection |
| **Payment-Service**| `8004` | `bidvelocity_payment` | Clearance settlements, duplicate payment protection, winner identity verification |
| **Frontend** | `5173` | Local Storage | React SPA, real-time polling, seller dashboard, bidder dashboard, admin console |

---

## 3. Technology Stack & Prerequisites

- **Java JDK:** Java 17 ONLY (`OpenJDK 17.0.6` or compatible)
- **Framework:** Spring Boot `4.0.8`, Spring Cloud `2025.1.3`
- **Database:** PostgreSQL on port `5433` (Databases: `authdb`, `auctiondb`, `bidvelocity_bidding`, `bidvelocity_payment`)
- **Frontend:** React 18, Vite 5, Axios, React Router v6, Lucide Icons
- **Security:** Spring Security 6, JJWT 0.12.6, BCrypt Password Hashing

---

## 4. Key Design Patterns & Business Logic

### A. Authentication & User Identity Contract
- Login returns `{ token, userId, username, role, type: "Bearer" }`.
- The database primary key `userId` is embedded in the JWT claims and propagated downstream via Gateway headers (`X-User-Id`, `X-User-Role`).
- Users default to `ROLE_BIDDER`; administrative escalation during regular registration is strictly disallowed.

### B. Public Browsing via API Gateway
- Unauthenticated visitors can browse `GET /auctions` and `GET /auctions/{id}` without tokens.
- All mutating endpoints (`POST`, `PUT`, `DELETE`) require a valid Bearer token.

### C. Anti-Cheating & Concurrency Control
- **Seller Self-Bidding Prevention:** Both `AuctionService` and `BidService` verify that `bidderId != auction.sellerId`.
- **Bid Validation:** Bids must exceed current highest bid, auction must be `ACTIVE`, and current time must be within `[startTime, endTime]`.
- **Optimistic Locking:** Managed via `@Version` to handle high-concurrency race conditions.

### D. Automated Winner Clearance & Payments
- Closing an auction assigns the highest bidder as the winner and triggers a clearance payment record via OpenFeign RPC to `PAYMENT-SERVICE`.
- Payment service uses `BigDecimal` (`numeric(15,2)`) for precise currency calculation.
- Payments reject duplicates with HTTP 409 Conflict if an active settlement already exists for the auction.
- Only the winning bidder or an `ADMIN` can clear and process payments.

---

## 5. Running Automated Tests

All services compile and run under Java 17. Set your `JAVA_HOME` to JDK 17 prior to running tests:

```powershell
$env:JAVA_HOME = "C:\Users\balij\Downloads\Telegram Desktop\sts-4.18.0.RELEASE\plugins\org.eclipse.justj.openjdk.hotspot.jre.full.win32.x86_64_17.0.6.v20230204-1729\jre"
$env:Path = "$env:JAVA_HOME\bin;$env:Path"

# Run tests per service
.\eureka-server\mvnw.cmd test
.\Api-Gateway\mvnw.cmd test
.\Auth-Service\mvnw.cmd test
.\Auction-Service\mvnw.cmd test
.\Bidding-Service\mvnw.cmd test
.\Payment-Service\mvnw.cmd test
```

### Frontend Build Verification
```powershell
cd frontend
npm run build
```

---

## 6. End-to-End Workflow Verification

Start all backend services and run the automated PowerShell integration test:

```powershell
.\test-full-workflow.ps1 -GatewayUrl "http://localhost:8000"
```

The script verifies:
1. Seller and bidder registrations.
2. JWT issuance and user ID verification.
3. Auction creation and start transition.
4. Competitive bidding increments.
5. Auction closure and winner determination.
6. Clearance payment record generation.
7. Final payment settlement (`SUCCESS`).

---

## 7. Postman Collection

Import `BidVelocity_Marketplace.postman_collection.json` into Postman.
- Target `{{baseUrl}}` defaults to `http://localhost:8000`.
- Logging in automatically saves `{{jwtToken}}` and `{{userId}}` to collection variables.
