# BidVelocity Marketplace — Complete Project Audit, Authentication Stability Review & Rubric Evaluation

**Project:** BidVelocity Marketplace — Real-Time Distributed Bidding & Auction Clearance Engine (`PS025`)  
**Audit Scope:** Full static code, configuration, security, test, script, and log evidence audit (no source files modified, no database altered, no services restarted)  
**Audit Date:** 2026-11-28  

---

## 1. Executive Summary

BidVelocity Marketplace implements a multi-service Java 17 / Spring Boot `4.0.8` / Spring Cloud `2025.1.3` backend paired with a React 18 / Vite 5 single-page application. All six backend Spring Boot modules (`eureka-server`, `Api-Gateway`, `Auth-Service`, `Auction-Service`, `Bidding-Service`, `Payment-Service`) exist, compile into executable JARs, register with Eureka, and connect to four logically isolated PostgreSQL databases (`authdb`, `auctiondb`, `bidvelocity_bidding`, `bidvelocity_payment`). The core happy-path auction lifecycle—register, login, create auction, start auction, place competitive bids with JPA `@Version` optimistic locking, close auction, trigger payment record creation via OpenFeign, and settle payment—is wired end-to-end.

However, **the project is NOT currently ready for a strict final academic and security review** due to critical defects in **authentication/session stability**, **role-based access control (RBAC)**, **API Gateway error and header handling**, **auction-to-payment UI workflow bugs**, and **testing depth**:

1. **Why user login sessions switch or become inconsistent:**
   - **Multi-tab `localStorage` collision without synchronization:** `frontend/src/context/AuthContext.jsx` stores `bv_token` and `bv_user` in browser-wide `localStorage` and has **no `window.addEventListener('storage', ...)` listener**. Logging in as User B (or Admin) in Tab 2 silently overwrites `bv_token` while Tab 1 keeps User A in React state—so Tab 1 displays User A's UI while `frontend/src/services/api.js` sends User B's JWT on every API call.
   - **No JWT validation, expiry check, or `/auth/profile` hydration on startup:** `AuthContext.jsx` trusts `bv_user` in `localStorage` without decoding `bv_token`, verifying `exp`, or calling `authService.getProfile()` (`GET /auth/profile`, which exists in `AuthController.java` but is unused by the UI).
   - **Broken 401 handling in both Gateway and Frontend:** `Api-Gateway/src/main/java/com/bidvelocity/gateway/security/JwtAuthenticationFilter.java` wraps `filterChain.doFilter(...)` inside its JWT `try/catch` block, converting **any** downstream connection/5xx error into HTTP `401 Invalid JWT token` (observed in `logs/Api-Gateway.log`). Meanwhile, `frontend/src/services/api.js` clears `localStorage` on 401 **without** clearing React `AuthContext` state or redirecting to `/login`, leaving the UI in a split/zombie authenticated state.
   - **No role-based login redirect:** `frontend/src/pages/Login.jsx` always redirects to `/auctions` (or `location.state.from`), never routing `ADMIN` to `/admin` or `BIDDER` to `/dashboard`.

2. **Critical Security & Authorization Failures:**
   - **Header-spoofing bypass on direct service ports:** `Auction-Service` and `Payment-Service` `JwtAuthenticationFilter` classes fall back to unverified `X-User-Id` and `X-User-Role` HTTP headers when no valid JWT is supplied, and `Api-Gateway` does not strip client-supplied `X-User-*` headers. Anyone reaching ports `8002` or `8004` directly can impersonate any user or `ADMIN`.
   - **Gateway bypass of `Bidding-Service`:** `AuctionController.updateHighestBid` (`PUT /auctions/{id}/highest-bid`) is exposed on `/auctions/**` with only `.anyRequest().authenticated()`, allowing any logged-in user to directly set `highestBidder` and `currentHighestBid` via the Gateway without placing a bid in `Bidding-Service`.
   - **Widespread IDOR (Insecure Direct Object Reference):** `GET /api/bids/bidder/{bidderId}`, `GET /api/payments/winner/{winnerId}`, `GET /api/payments/{paymentId}`, `GET /api/payments/auction/{auctionId}`, and `GET /auctions/seller/{sellerId}` enforce **no** caller ownership or `ADMIN` checks.
   - **Silent verification bypass in `PaymentService`:** `PaymentService.createPayment` catches generic `Exception` from `AuctionClient.getAuctionById` and logs a warning while still creating the payment record.
   - **Incomplete Role Separation:** `Role.SELLER` exists in `Auth-Service` (`Role.java` and `SecurityConfig.java`), yet registration hardcodes `Role.BIDDER`, no `/auth/admin/**` or `/auth/seller/**` endpoints exist, and `Auction-Service` / `Bidding-Service` / `Payment-Service` `SecurityConfig` files define zero role-restricted endpoints.

3. **Faculty Rubric Score:** **`17 / 30`** (Rubric 1: `5/10` Level 3, Rubric 2: `7/10` Level 2, Rubric 3: `5/10` Level 3).

---

## 2. Project Architecture

### 2.1 Actual Technology Stack & Verified Versions

| Layer | Technology | Actual Version / Configuration (Observed) | Evidence |
|---|---|---|---|
| Language / Runtime | Java JDK | Java `17` (`17.0.6` in startup scripts & logs) | All `pom.xml`, `start-services.ps1`, `logs/Auth-Service.log` |
| Backend Framework | Spring Boot | `4.0.8` (embedded Apache Tomcat `11.0.24`, Hibernate ORM `7.2.24.Final`) | All `pom.xml`, `logs/Auth-Service.log` |
| Microservices Stack | Spring Cloud | `2025.1.3` | All `pom.xml` |
| Service Discovery | Spring Cloud Netflix Eureka | `spring-cloud-starter-netflix-eureka-server` / `client` (Port `8761`) | `eureka-server/pom.xml`, `eureka-server/src/main/resources/application.properties` |
| API Gateway | Spring Cloud Gateway Server WebMVC + LoadBalancer | `spring-cloud-starter-gateway-server-webmvc`, `spring-cloud-starter-loadbalancer` (Port `8000`) | `Api-Gateway/pom.xml`, `Api-Gateway/src/main/resources/application.properties` |
| Inter-Service RPC | Spring Cloud OpenFeign | `spring-cloud-starter-openfeign` | `Auction-Service/pom.xml`, `Bidding-Service/pom.xml`, `Payment-Service/pom.xml` |
| Security & Auth | Spring Security + JJWT + BCrypt | `jjwt-api`, `jjwt-impl`, `jjwt-jackson` `0.12.6`, `BCryptPasswordEncoder` | `Auth-Service/pom.xml`, `SecurityConfig.java` |
| Persistence | Spring Data JPA / PostgreSQL | PostgreSQL `18.6` on `localhost:5433`, `spring.jpa.hibernate.ddl-auto=update` | `logs/Auth-Service.log`, service `application.properties` |
| Frontend | React + Vite + Axios + Router | React `^18.3.1`, Vite `^5.4.2`, Axios `^1.7.7`, `react-router-dom` `^6.26.2`, `lucide-react` `^0.441.0` | `frontend/package.json` |
| Build & Tooling | Maven Wrapper & npm | `mvnw` / `mvnw.cmd`, `npm` | Service root directories, `frontend/package.json` |

### 2.2 Microservices Coupling & Boundary Assessment

- **What follows microservices principles properly:**
  - **Database-per-service isolation:** Four separate PostgreSQL databases (`authdb`, `auctiondb`, `bidvelocity_bidding`, `bidvelocity_payment`) are configured with no shared schemas or cross-database foreign keys.
  - **Discovery-backed routing:** `Api-Gateway` uses `lb://AUTH-SERVICE`, `lb://AUCTION-SERVICE`, `lb://BIDDING-SERVICE`, and `lb://PAYMENT-SERVICE` via Eureka rather than hardcoded service ports.
- **Where responsibilities are improperly coupled or boundaries leak:**
  1. **Synchronous Circular Dependency (`Auction-Service` ↔ `Payment-Service`):** `AuctionService.closeAuction` calls `PaymentClient.createPayment` (`POST /api/payments`), and `PaymentService.createPayment` calls `AuctionClient.getAuctionById` (`GET /auctions/{id}`). If either service experiences latency or failure during auction closure, synchronous circular coupling risks timeouts or partial state.
  2. **Distributed Transaction / Split-Brain Risk (`Bidding-Service` → `Auction-Service`):** `BidService.placeBid` is `@Transactional` only over `bidvelocity_bidding`. It first executes an HTTP `PUT /auctions/{id}/highest-bid` on `Auction-Service` (which commits immediately in `auctiondb`), and then saves the `Bid` entity in `bidvelocity_bidding`. If `bidRepository.save` fails, `Auction-Service` is **not** rolled back.
  3. **Leaked Internal Mutating Endpoint (`AuctionController.updateHighestBid`):** `PUT /auctions/{id}/highest-bid` is intended only for `Bidding-Service` Feign calls, yet it is exposed through `Api-Gateway` (`/auctions/**`) to any authenticated user.
  4. **Missing User Identity Read Boundary:** `Auth-Service` exposes no internal or admin user-lookup APIs, forcing `Auction-Service`, `Bidding-Service`, `Payment-Service`, and the frontend to display raw numeric IDs (`User #10`, `Bidder #26`) instead of usernames, and forcing admin/seller workflows to rely solely on `Auction-Service` data.

### 2.3 Actual Architecture Diagram (Code-Verified)

```text
+-------------------------------------------------------------------------+
|                    React SPA (Vite 5 / React 18) :5173                  |
|  - AuthContext (localStorage: bv_token, bv_user; no multi-tab sync)     |
|  - Axios baseURL: http://localhost:8000 + Bearer token interceptor      |
|  - Periodic REST polling (3s-5s via usePeriodicRefresh)                 |
+------------------------------------+------------------------------------+
                                     | HTTP / REST + Authorization: Bearer <JWT>
                                     v
+-------------------------------------------------------------------------+
|              Api-Gateway (Spring Cloud Gateway WebMVC) :8000            |
|  - CorsFilter (allowedOriginPatterns="*", allowCredentials=true)        |
|  - JwtAuthenticationFilter (Highest Precedence; wraps filterChain in    |
|    try/catch -> downstream errors become 401; does not strip X-User-*)  |
|  - Routes: /auth/**, /auctions/**, /api/bids/**, /api/payments/**       |
+------+--------------------+--------------------+--------------------+---+
       | lb://AUTH-SERVICE  | lb://AUCTION-SERV. | lb://BIDDING-SERV. | lb://PAYMENT-SERV.
       v                    v                    v                    v
+--------------+    +---------------+    +---------------+    +----------------+
| Auth-Service |    |Auction-Service|    |Bidding-Service|    |Payment-Service |
|    :8001     |    |     :8002     |    |     :8003     |    |     :8004      |
| - BCrypt     |    | - CRUD/Start/ |    | - Place Bid   |    | - Create/Proc. |
| - JWT Issue  |    |   Close       |    | - Bid History |    |   Payment      |
| - /profile   |    | - @Version    |    | - JWT Filter  |    | - Duplicate    |
|              |    | - Trusts X-*  |    |   (JWT only)  |    |   Check (App)  |
|              |    |   header fbk  |    |               |    | - Trusts X-*   |
+------+-------+    +---+-------+---+    +-------+-------+    +---+--------+---+
       |                |       ^                |                |        ^
       |                |       +--- Feign ------+                |        |
       |                |            GET /auctions/{id}           |        |
       |                |            PUT /auctions/{id}/highest-bid        |
       |                |                                         |        |
       |                +----------- Feign POST /api/payments ----+--------+
       |                |            & Feign GET /auctions/{id} <----------+
       v                v                        v                         v
+--------------+  +-----------+      +--------------------+    +--------------------+
|  PostgreSQL  |  |PostgreSQL |      |     PostgreSQL     |    |     PostgreSQL     |
| :5433/authdb |  |:5433/     |      |:5433/              |    |:5433/              |
|   [users]    |  |auctiondb  |      |bidvelocity_bidding |    |bidvelocity_payment |
|              |  |[auctions] |      |       [bids]       |    |    [payments]      |
+--------------+  +-----------+      +--------------------+    +--------------------+

+-------------------------------------------------------------------------+
|                    Eureka Discovery Server :8761                        |
|  Registers: API-GATEWAY, AUTH-SERVICE, AUCTION-SERVICE,                 |
|             BIDDING-SERVICE, PAYMENT-SERVICE                            |
+-------------------------------------------------------------------------+
```

---

## 3. Current Project Status

| Area / Component | Classification | Summary |
|---|---|---|
| Service Discovery (`eureka-server` & clients) | **Implemented and verified** | Configured on `:8761`; logs (`logs/eureka-server.log`) show all 5 services registered as `UP`. |
| API Gateway Routing (`Api-Gateway`) | **Implemented but potentially defective** | Routes all 4 service prefixes via `lb://` and enforces CORS/JWT, but masks downstream exceptions as `401` and fails to strip/harden `X-User-*` headers. |
| User Registration & BCrypt Login (`Auth-Service`) | **Implemented and verified** | `AuthService.register` & `login` hash with BCrypt, default new users to `ROLE_BIDDER`, and issue signed JWTs with `sub`, `userId`, `role`, `exp`. |
| Session Stability & Multi-Tab Auth (`frontend`) | **Implemented but potentially defective** | Shared `localStorage` with no `storage` listener, no JWT `exp` decoding, unused `/auth/profile`, and 401 interceptor leaving stale React state cause mixed/unstable user sessions. |
| Role-Based Access Control (`ADMIN` / `SELLER` / `BIDDER`) | **Partially implemented** | `Role` enum defines `ADMIN`, `SELLER`, `BIDDER`, and frontend `AdminDashboard` checks `role === 'ADMIN'`, but backend microservices lack endpoint role enforcement and `SELLER` is unused. |
| Auction Lifecycle (`Auction-Service`) | **Implemented but potentially defective** | Create/list/get/update/delete/start/close and seller ownership work, but `AuctionRequest` requires `sellerId` (breaking Postman/client payloads that omit it), no scheduled auto-close exists, and `PUT /highest-bid` is exposed externally. |
| Distributed Bidding & Concurrency (`Bidding-Service` + `Auction-Service`) | **Implemented but potentially defective** | Uses server-time check, seller self-bid guard, and `@Version` optimistic locking (`409 Conflict`), but lacks distributed rollback/saga if `BidRepository.save` fails, lacks backend min-increment rules, and does not log `REJECTED` bids. |
| Winner Clearance & Payment (`Payment-Service`) | **Implemented but potentially defective** | Auto-creates `PENDING` payment on auction close and enforces winner/admin on `processPayment`, but `AuctionDetails.jsx` tries `createPayment` again (causing `409 Conflict`), `PaymentService` swallows `AuctionClient` errors, and read endpoints lack ownership checks. |
| Automated Test Suite | **Partially implemented** | 56 JUnit tests exist across modules (per surefire reports from `10/29/2026`), mostly Mockito unit tests + `@SpringBootTest` context loads; no real multi-service HTTP integration tests, no concurrency race tests, no security endpoint `MockMvc` tests, and zero frontend tests. |
| Documentation & Deployment | **Partially implemented** | `README.md`, `BiddingProject.txt`, Postman collection, and PowerShell scripts exist, but formal SRS/UML/ER diagrams, Swagger/OpenAPI docs, externalized secrets, and production containerization are missing. |

---

## 4. Authentication and Session Stability Analysis

### 4.1 Backend `Auth-Service` Audit

- **Login & Authentication (`AuthController.java`, `AuthService.java`):**
  - `AuthController.login` (`POST /auth/login`) delegates to `AuthService.login(LoginRequest)`.
  - `AuthService.login` trims `username`, fetches `User` via `userRepository.findByUsername(username)`, and checks `passwordEncoder.matches(request.getPassword(), user.getPassword())` using `BCryptPasswordEncoder` (`SecurityConfig.java:25`).
  - **Finding:** The backend **does** authenticate the exact user whose credentials were submitted and does **not** swap users during login.
- **JWT Claims & Generation (`Auth-Service/.../JwtService.java:34-52`):**
  - `generateToken(Long userId, String username, String role)` sets:
    - `subject` (`sub`): `username`
    - `userId`: `user.getId()` (PostgreSQL primary key)
    - `role`: `user.getRole().name()`
    - `issuedAt` (`iat`) and `expiration` (`exp` = `now + 86400000` ms / 24h)
    - Signed with HMAC-SHA using `jwt.secret`.
- **Token Validation & Identity Extraction Across Services:**
  - `Auth-Service/.../JwtService.java:71-85`: Validates signature and `claims.getExpiration().after(new Date())`. `AuthController.getProfile` uses `Authentication.getName()` from `SecurityContextHolder` (populated from JWT `sub` by `JwtAuthenticationFilter`).
  - `Auction-Service/.../JwtService.java:34-41`: Calls `extractAllClaims(token)` without explicit `getExpiration()` check (relies on JJWT `ExpiredJwtException`).
  - `Bidding-Service/.../JwtService.java:38` and `Payment-Service/.../JwtService.java:38`: Contain `return claims.getExpiration() == null || claims.getExpiration().after(new Date());` — **defect:** a signed token missing an `exp` claim would be treated as valid forever.
  - **CRITICAL IDENTITY DEFECT (`Auction-Service` & `Payment-Service`):** Both `Auction-Service/.../JwtAuthenticationFilter.java:58-65` and `Payment-Service/.../JwtAuthenticationFilter.java:56-63` contain a fallback that trusts raw `X-User-Id`, `X-User-Role`, and `X-Username` request headers whenever `userId == null` (i.e., when `Authorization` is omitted or invalid!). Because services bind directly to ports `8002` and `8004` without mTLS or an internal trust token, any client can spoof identity directly.
  - **Client-Supplied ID Overriding:**
    - `AuctionService.createAuction` (`lines 57-62`) overrides `request.setSellerId(currentUserId)` from `SecurityContextHolder`—good, though `AuctionRequest.sellerId` still has `@NotNull`.
    - `BidService.placeBid` (`lines 45-53`) overrides `request.setBidderId(currentUserId)` from `SecurityContextHolder` if principal is `Long`—good.
    - **However**, `AuctionController.updateHighestBid` (`lines 100-108`) accepts `@RequestParam Long bidderId` blindly without checking `SecurityContextHolder`!
    - And `PaymentService.processPayment` (`lines 100-120`) skips the winner ownership check if `currentUserId == null` (e.g., if principal is a `String` username rather than `Long`).

### 4.2 Root Cause Analysis: Why Users Experience Mixed / Unstable Sessions

All five symptoms reported in Part 2 trace directly to the interaction between `frontend/src/context/AuthContext.jsx`, `frontend/src/services/api.js`, `frontend/src/pages/Login.jsx`, and `Api-Gateway/.../JwtAuthenticationFilter.java`:

1. **Multi-Tab `localStorage` Overwrite Without Cross-Tab Sync (`AuthContext.jsx:7-53`, `api.js:12`):**
   - `AuthProvider` stores `bv_token` and `bv_user` in `localStorage` (which is shared across every tab of `http://localhost:5173`), initializes React `user` state once on mount, and **never registers a `window.addEventListener('storage', ...)` listener**.
   - When Tab 1 is logged in as Bidder A and Tab 2 logs in as Admin (or Bidder B), `bv_token` in `localStorage` becomes Admin/Bidder B's JWT.
   - Tab 1 continues rendering Bidder A (`user.username`, `user.role`, `user.userId`) from in-memory React state, while `api.js` reads `localStorage.getItem('bv_token')` dynamically on every request—sending **Admin/Bidder B's JWT** with **Bidder A's `userId`** in URL paths/bodies (`/api/bids/bidder/${user.userId}`, `/api/payments/winner/${user.userId}`). Refreshing Tab 1 then suddenly switches Tab 1 into Admin/Bidder B!
2. **Blind Trust in Cached `bv_user` Without Token Decoding or `/auth/profile` Check (`AuthContext.jsx:18-29`):**
   - On page load/refresh, `AuthContext` reads `bv_token` and `bv_user` and sets `user = JSON.parse(storedUser)`. It never decodes the JWT payload to confirm `bv_user` matches `bv_token`, never checks JWT `exp` expiration, and never calls `authService.getProfile()` (`GET /auth/profile`, defined in `frontend/src/services/authService.js:14-17` but unused anywhere).
   - Furthermore, line 21 checks `if (token && storedUser)` without an `else` branch clearing `user` if `bv_token` was removed while `bv_user` remained.
3. **Gateway `401` Masking + Frontend `401` Zombie State (`Api-Gateway/.../JwtAuthenticationFilter.java:74-102`, `frontend/src/services/api.js:21-33`):**
   - In `Api-Gateway`, `filterChain.doFilter(wrappedRequest, response)` executes inside the JWT `try` block. Any downstream exception (`ResourceAccessException`, `ConnectException`, `500`) is caught and returned as `401 {"error": "Invalid JWT token"}`.
   - When `api.js` receives **any** `401` outside `/login` or `/register`, it deletes `bv_token` and `bv_user` from `localStorage` **without** resetting React `AuthContext` (`setUser(null)`) or redirecting to `/login`. Meanwhile, `AuctionDetails.jsx:62-64` and `Dashboard.jsx:46,54` silently swallow errors in empty `catch {}` blocks—so a user can lose their token silently while still appearing logged in.
4. **Polling Hook Stale State on Account Change (`frontend/src/hooks/usePeriodicRefresh.js:9-28`, `Dashboard.jsx`, `MyBids.jsx`, `MyAuctions.jsx`, `PaymentPage.jsx`):**
   - `usePeriodicRefresh` runs `savedCallback.current()` immediately only when `[intervalMs, enabled]` change, not when `callback` (which depends on `user?.userId`) changes. Neither `Dashboard`, `MyBids`, `MyAuctions`, nor `PaymentPage` resets component data (`bids`, `payments`, `auctions`, `stats`) when `user?.userId` changes or logs out.
5. **Missing Role-Based Redirect (`Login.jsx:16-29`):**
   - `Login.jsx` sets `const from = location.state?.from?.pathname || '/auctions';` and navigates there regardless of whether `data.role` is `ADMIN`, `SELLER`, or `BIDDER`.

### 4.3 Authentication Stability Report (12 Scenarios)

| Test Scenario | Expected Result | Code-Level Assessment | Status |
|---|---|---|---|
| 1. Admin login → Admin dashboard | Admin authenticates and lands on `/admin` with admin controls. | `AuthService.login` issues JWT with `role=ADMIN` if user exists in DB (`users` table), but `Login.jsx:16,29` redirects all users to `/auctions` (never `/admin`). No API/UI exists to create an `ADMIN` user. | **FAIL** |
| 2. Admin logout → Session cleared | Token/user cleared across app, protected views inaccessible, token invalidated. | `AuthContext.logout` clears `bv_token`/`bv_user` and `Navbar` navigates to `/login`, but other open tabs keep stale React state and JWT remains valid on backend until 24h expiry (no server revocation). | **PARTIAL** |
| 3. Bidder A login → Bidder A dashboard | Bidder A authenticates and lands on `/dashboard` showing Bidder A's data. | `AuthService.login` authenticates Bidder A accurately, but `Login.jsx` redirects to `/auctions` rather than `/dashboard`. | **FAIL** |
| 4. Bidder A logout → Session cleared | All Bidder A session data and tokens cleared cleanly. | Same as Scenario 2: current tab clears `localStorage` and navigates to `/login`, but no cross-tab sync and no backend token invalidation. | **PARTIAL** |
| 5. Bidder B login → Bidder B dashboard | Bidder B logs in and sees only Bidder B's dashboard. | `Login.jsx` redirects to `/auctions`; logging in as Bidder B in a second tab overwrites Tab 1's `bv_token` while Tab 1 still displays Bidder A's React state. | **FAIL** |
| 6. Bidder B must not see Bidder A's data | Backend and UI block Bidder B from reading Bidder A's bids, payments, or private data. | `BidController.getBidderBids`, `PaymentController.getWinnerPayments`, `PaymentController.getPayment`, and `PaymentController.getAuctionPayments` perform **no** caller ID or `ADMIN` check. Multi-tab `localStorage` collision also mixes UI data. | **FAIL** |
| 7. Refresh the page → Correct user remains logged in | Reload validates token and restores exact authenticated user. | Single-tab refresh restores `bv_user` from `localStorage`, but never checks JWT `exp`, never verifies token against `/auth/profile`, and switches user if another tab wrote `localStorage`. | **PARTIAL** |
| 8. Expired JWT → User is redirected to login | Expired token is detected and user is logged out and redirected to `/login`. | `AuthContext.jsx` ignores `exp`; `api.js` 401 interceptor deletes `localStorage` keys without updating `AuthContext` or navigating to `/login`. | **FAIL** |
| 9. Bidder accesses admin route → Access denied | `/admin` route and admin APIs deny `ROLE_BIDDER` with 403. | `AdminDashboard.jsx:62` silently redirects non-admins to `/auctions` (no Access Denied UI). Backend `Auction-Service`/`Bidding-Service`/`Payment-Service` have no admin-only route guards, and `Auction-Service`/`Payment-Service` trust spoofable `X-User-Role: ADMIN` headers. | **PARTIAL** |
| 10. User A cannot access User B's protected resources | Backend rejects cross-user reads and mutations with 403. | `AuctionService` (`update`/`delete`/`start`/`close`) and `PaymentService.processPayment` (when principal is `Long`) check ownership; however, `GET /api/bids/bidder/{id}`, `GET /api/payments/**`, `POST /api/payments`, and `PUT /auctions/{id}/highest-bid` lack caller ownership/role enforcement. | **FAIL** |
| 11. Two users log in from separate browser sessions → Identities remain independent | Separate sessions never leak or mix identities. | Independent across **different browsers/incognito profiles** (though backend IDOR still exposes User A's bids/payments by ID); **FAILS** across tabs in the same browser due to unsynchronized shared `localStorage`. | **PARTIAL** |
| 12. Invalid credentials → Login rejected | Wrong username/password returns 401 and displays error without setting session. | `AuthService.login` throws `InvalidCredentialsException` (HTTP `401`); `Login.jsx` displays `err.response.data.error` and does not set `bv_token`/`bv_user`. | **PASS** |

---

## 5. Admin and Bidder Authorization Analysis

### 5.1 Role Implementation Status

- **`Role` Enum (`Auth-Service/.../Role.java`):** Defines `ADMIN`, `SELLER`, `BIDDER`.
- **Registration Role Assignment (`AuthService.java:58`):** Hardcodes `user.setRole(Role.BIDDER)` and ignores any extra JSON fields (`RegisterRequest` only contains `username`, `email`, `password`). Normal users **cannot** self-register as `ADMIN` via `/auth/register`—this protection works as intended.
- **`SELLER` Role Status:** **Dead / Unconnected.** Although `Role.SELLER` is defined in `Role.java` and referenced in `Auth-Service/.../SecurityConfig.java:42` (`.requestMatchers("/auth/seller/**").hasAnyRole("SELLER", "ADMIN")`), no user can ever receive `SELLER` via API, no `/auth/seller/**` endpoints exist, and `Auction-Service` lets any authenticated `BIDDER` create auctions (`POST /auctions`).

### 5.2 Endpoint & Route Authorization Matrix

| Layer / Endpoint | Intended Access | Actual Enforcement in Code | Gap / Vulnerability |
|---|---|---|---|
| `Auth-Service` `/auth/admin/**`, `/auth/seller/**` | `ADMIN` / `SELLER` | Configured in `Auth-Service/.../SecurityConfig.java:41-42` | **No controller mappings exist** under `/auth/admin/**` or `/auth/seller/**`. |
| `Auction-Service` `POST /auctions` | `SELLER` / `ADMIN` (or seller-capable user) | `.anyRequest().authenticated()` (`Auction-Service/.../SecurityConfig.java:46`) | Any `BIDDER` can create auctions; `Navbar.jsx` shows `Create Auction` and `My Auctions` to all logged-in users including `BIDDER` and `ADMIN`. |
| `Auction-Service` `PUT / DELETE / POST start / POST close` | Auction Owner (`sellerId`) or `ADMIN` | `AuctionService.checkOwnership` (`lines 268-298`) checks `ROLE_ADMIN` or `sellerId == currentUserId` | Bypassable if attacker hits port `8002` directly with spoofed `X-User-Id` / `X-User-Role: ADMIN` headers (`JwtAuthenticationFilter.java:58-65`). |
| `Auction-Service` `PUT /auctions/{id}/highest-bid` | Internal (`Bidding-Service` only) | `.anyRequest().authenticated()` — **no internal/role restriction** | Any authenticated user can call via Gateway (`PUT /auctions/1/highest-bid?amount=999999&bidderId=5`) and forge bids directly in `Auction-Service`! |
| `Auction-Service` `GET /auctions/seller/{sellerId}` | Seller or `ADMIN` (or public) | `SecurityConfig` permits all `GET /auctions/**` (`line 45`), while Gateway requires JWT for `/auctions/seller/*` | Any authenticated user can query any seller's auctions; direct port `8002` allows it unauthenticated. |
| `Bidding-Service` `POST /api/bids` | `BIDDER` (non-seller) | `.anyRequest().authenticated()`; `BidService` enforces `bidderId == JWT userId` and `bidderId != sellerId` | Even `ADMIN` can place bids; no `ROLE_BIDDER` check. |
| `Bidding-Service` `GET /api/bids/bidder/{bidderId}` | Owner (`bidderId`) or `ADMIN` | `.anyRequest().authenticated()` — **no ownership/role check** | **IDOR:** Any authenticated user can read any other user's complete bidding history. |
| `Bidding-Service` `GET /api/bids/auction/{auctionId}` | Public or Authenticated (masked) | `.anyRequest().authenticated()`; returns raw `bidderId` | Frontend `AuctionDetails.jsx` masks `bidderId` in JS (`maskBidderId`), but API leaks raw `bidderId` to any authenticated caller and fails for guests. |
| `Payment-Service` `POST /api/payments` | Internal (`Auction-Service`) or `ADMIN` | `.anyRequest().authenticated()` — **no role check** | Any user can invoke `POST /api/payments`, and if `Auction-Service` fails, `PaymentService` swallows the exception and creates the payment anyway (`lines 71-73`). |
| `Payment-Service` `PUT /api/payments/{id}/process` | Winner (`winnerId`) or `ADMIN` | Checks `isAdmin` or `currentUserId.equals(payment.getWinnerId())` (`lines 100-120`) | Bypassable via direct port `8004` `X-User-Id`/`X-User-Role` spoofing, or if `currentUserId == null`. |
| `Payment-Service` `GET /api/payments/**` | Owner (`winnerId`) or `ADMIN` | `.anyRequest().authenticated()` — **no ownership/role check** | **IDOR:** Any authenticated user can view any payment by `paymentId`, `winnerId`, or `auctionId`. |
| Frontend `/admin` (`App.jsx:92-98`, `AdminDashboard.jsx:62`) | `ADMIN` only | `ProtectedRoute` checks `isAuthenticated` only; `AdminDashboard` redirects if `!isAdmin` | `ProtectedRoute` itself is not role-aware; `AdminDashboard` lacks user/bid/payment management and relies on general `Auction-Service` endpoints. |

---

## 6. Faculty Rubric Evaluation

### Rubric 1: Problem Analysis and Requirement Specification

- **Actual Level:** **Level 3 — Basic understanding (5 / 10)**
- **Observed Evidence:**
  - `BiddingProject.txt` defines the problem domain (`PS025 — Real-Time Distributed Bidding & Auction Clearance Engine`), gives a concrete laptop auction example, identifies simultaneous bidding/closing fairness/JWT/PostgreSQL/Eureka/Gateway/Load Balancing/Payment goals, and outlines entity models and a phased build order.
  - `README.md` summarizes the implemented design patterns (JWT identity contract, public browsing, optimistic locking, seller self-bid guard, BigDecimal clearance).
- **Why not Level 2 (7/10) or Level 1 (10/10):**
  - `BiddingProject.txt` is an informal tutorial/implementation guide rather than a structured Software Requirements Specification (SRS).
  - Missing formal numbered Functional Requirements (FRs) and Non-Functional Requirements (NFRs) with measurable SLAs (e.g., bid latency, concurrency throughput, consistency guarantees, clock synchronization, recovery objectives).
  - Missing formal system constraints, threat model / RBAC security specification, formal auction tie-breaking/auto-expiry rules, and missing architectural/UML/ER diagrams (`BiddingProject.txt` Section 52-53 lists `documentation/*.png` and `api-documentation.pdf`, none of which exist in the repository).

### Rubric 2: Microservice Identification and Service Discovery

- **Actual Level:** **Level 2 — Well-structured services implemented (7 / 10)**
- **Observed Evidence:**
  - Clear domain decomposition into 6 Spring Boot services: `eureka-server` (`:8761`), `Api-Gateway` (`:8000`), `Auth-Service` (`:8001`), `Auction-Service` (`:8002`), `Bidding-Service` (`:8003`), `Payment-Service` (`:8004`).
  - Dedicated PostgreSQL database per bounded context (`authdb`, `auctiondb`, `bidvelocity_bidding`, `bidvelocity_payment`).
  - Verified Eureka registration across all 5 client services (`logs/eureka-server.log:47-51`).
  - Discovery-backed OpenFeign clients (`Bidding-Service -> AUCTION-SERVICE`, `Auction-Service -> PAYMENT-SERVICE`, `Payment-Service -> AUCTION-SERVICE`).
- **Why not Level 1 (10/10):**
  - Circular synchronous Feign dependency (`Auction-Service` ↔ `Payment-Service`).
  - No Saga/Outbox or compensating action when `BidService.placeBid` succeeds on `Auction-Service` (`PUT /highest-bid`) but fails locally on `BidRepository.save`.
  - No circuit breakers (`Resilience4j`), timeouts, retries, or dead-letter handling; `PaymentService` silently ignores `AuctionClient` failures.
  - Internal mutating endpoint (`PUT /auctions/{id}/highest-bid`) leaks across the service boundary.
  - Single-instance scripts only (`start-services.ps1`, `run-prod-jars.ps1`) and default LoadBalancer cache warning (`logs/Api-Gateway.log:19`).

### Rubric 3: API Gateway Configuration

- **Actual Level:** **Level 3 — Basic routing (5 / 10)**
- **Observed Evidence:**
  - `Api-Gateway` (`:8000`) routes `/auth/**`, `/auctions/**`, `/api/bids/**`, and `/api/payments/**` to `lb://` Eureka services using Spring Cloud Gateway Server WebMVC + Spring Cloud LoadBalancer (`Api-Gateway/src/main/resources/application.properties`).
  - `JwtAuthenticationFilter.java` validates HMAC-SHA JWT signatures/expiry on protected endpoints, allows public routes (`/auth/register`, `/auth/login`, `/auth/health`, public `GET /auctions`), and forwards `X-User-Id`, `X-User-Role`, `X-Username`.
  - `CorsConfig.java` enables CORS preflight and browser access.
- **Why not Level 2 (7/10) or Level 1 (10/10):**
  - **Critical filter bug:** `filterChain.doFilter(wrappedRequest, response)` sits inside the JWT `try/catch` block (`JwtAuthenticationFilter.java:94-102`), turning downstream connectivity/5xx errors into `401 Invalid JWT token` (`logs/Api-Gateway.log:44`).
  - **Header-spoofing & direct-port exposure:** Gateway does not strip incoming `X-User-*` headers, and downstream `Auction-Service`/`Payment-Service` accept raw `X-User-*` headers on direct ports `8002`/`8004`.
  - **No Gateway RBAC, resilience, or rate limiting:** No role checks at Gateway, no `Resilience4j`/timeouts/rate-limiter, wildcard CORS `*` with `allowCredentials(true)`, `/actuator/**` publicly exposed, and internal `PUT /auctions/{id}/highest-bid` routed publicly.

### Rubric Summary Table

| Rubric | Actual Level | Weightage | Evidence | Improvements Required |
|---|---|---:|---|---|
| Problem Analysis and Requirement Specification | Level 3 — Basic understanding | 5 / 10 | `BiddingProject.txt` (problem statement, entity sketches, phased guide); `README.md` (design patterns) | Create formal SRS with FR/NFR IDs, measurable SLAs, security/RBAC matrix, system constraints, and ER/Sequence/Use-Case/Architecture diagrams. |
| Microservice Identification and Service Discovery | Level 2 — Well-structured services implemented | 7 / 10 | 6 Spring Boot apps; 4 isolated PostgreSQL DBs; Eureka registration verified in `logs/eureka-server.log`; 3 OpenFeign clients; `@Version` locking | Break `Auction`↔`Payment` cyclic Feign call; add Saga/Outbox for `Bid`↔`Auction`; add Resilience4j circuit breakers/timeouts; isolate internal endpoints; configure multi-instance LB + Caffeine cache. |
| API Gateway Configuration | Level 3 — Basic routing | 5 / 10 | `Api-Gateway` `:8000` with `lb://` routes, `JwtAuthenticationFilter` public whitelist, `CorsConfig` | Move `filterChain.doFilter` outside JWT `try/catch`; strip/sign `X-User-*` headers and block direct port bypass; block external `PUT /auctions/*/highest-bid`; restrict CORS & `/actuator/**`; add Gateway RBAC & rate limiting. |
| **Total** | — | **17 / 30** | **56.7% across the 3 evaluated criteria** | **Fix Gateway filter bug, header trust, cyclic coupling, and formal requirements/diagrams.** |

---

## 7. Complete Phase-by-Phase Audit

### Phase 1 — Problem Analysis and Requirements
- **Status:** Partially implemented
- **Evidence:** `BiddingProject.txt` (lines 3-32, 601-886), `README.md` (lines 1-105).
- **Missing:** Formal SRS, measurable NFRs (throughput/latency/availability), formal security/RBAC matrix, concurrency/tie-breaking specification, UML/ER diagrams.
- **Defects:** `README.md` line 87 claims login returns `type: "Bearer"` (not in `LoginResponse.java`), and `BiddingProject.txt` uses `biddingdb`/`paymentdb` and `/bids/**`/`/payments/**` while code uses `bidvelocity_bidding`/`bidvelocity_payment` and `/api/bids/**`/`/api/payments/**`.
- **Priority:** MEDIUM

### Phase 2 — Microservice Architecture
- **Status:** Implemented and verified (core separation) / Partially implemented (resilience & boundaries)
- **Evidence:** Six distinct Maven modules (`eureka-server`, `Api-Gateway`, `Auth-Service`, `Auction-Service`, `Bidding-Service`, `Payment-Service`) with independent `pom.xml`, packages, and PostgreSQL DBs.
- **Missing:** Saga/Outbox distributed consistency, circuit breakers, event-driven decoupling (or acyclic orchestration).
- **Defects:** Circular Feign dependency (`Auction-Service` ↔ `Payment-Service`); leaked internal `PUT /auctions/{id}/highest-bid`; split `@Transactional` across `BidService` and `AuctionService`.
- **Priority:** HIGH

### Phase 3 — Service Discovery
- **Status:** Implemented and verified
- **Evidence:** `EurekaServerApplication.java` (`@EnableEurekaServer`, `:8761`), `eureka.client.*` in all 5 client services, `logs/eureka-server.log:47-51` showing all 5 services `UP`, `AuctionController.getInstanceInfo` (`X-Instance-Port`).
- **Missing:** Multi-instance deployment configuration (`start-services.ps1` / `run-prod-jars.ps1` launch 1 instance each) and Caffeine cache for `Spring Cloud LoadBalancer` (warned in `logs/Api-Gateway.log:19`).
- **Defects:** Mixed-case `spring.application.name` in `Auction-Service`, `Bidding-Service`, `Payment-Service`, `Api-Gateway` vs uppercase `AUTH-SERVICE` (works via Eureka normalization, inconsistent).
- **Priority:** MEDIUM

### Phase 4 — API Gateway
- **Status:** Implemented but potentially defective
- **Evidence:** `Api-Gateway/src/main/resources/application.properties`, `CorsConfig.java`, `JwtAuthenticationFilter.java`.
- **Missing:** Role-based route filtering, rate limiting, circuit breakers/fallbacks, incoming `X-User-*` header stripping, Caffeine LB cache.
- **Defects:** `filterChain.doFilter` inside JWT `try/catch` turns downstream errors into `401 Invalid JWT token` (`logs/Api-Gateway.log:44`); wildcard CORS with `allowCredentials(true)`; `/actuator/**` open publicly; internal `PUT /auctions/{id}/highest-bid` exposed.
- **Priority:** CRITICAL

### Phase 5 — Authentication and Authorization
- **Status:** Implemented but potentially defective
- **Evidence:** `Auth-Service` (`AuthController`, `AuthService`, `JwtService`, `SecurityConfig`, `BCryptPasswordEncoder`), `JwtAuthenticationFilter` in Gateway and services, frontend `AuthContext.jsx` & `api.js`.
- **Missing:** Multi-tab `storage` sync, JWT `exp` check & `/auth/profile` validation on frontend startup, role-based login redirects, backend role enforcement on endpoints, `ADMIN`/`SELLER` provisioning, token revocation/logout endpoint, Gateway-to-service trust verification.
- **Defects:** `X-User-Id`/`X-User-Role` fallback trust in `Auction-Service` & `Payment-Service`; missing `exp == null` rejection in `Bidding-Service` & `Payment-Service` `JwtService`; IDOR on `GET /api/bids/bidder/{id}` & `GET /api/payments/**`; `api.js` 401 handler clears `localStorage` without clearing React state; `AuthController` lacks `/auth/validate` referenced in Postman collection.
- **Priority:** CRITICAL

### Phase 6 — Auction Management
- **Status:** Implemented but potentially defective
- **Evidence:** `AuctionController.java`, `AuctionService.java`, `Auction.java`, `AuctionStatus.java` (`UPCOMING`, `ACTIVE`, `CLOSED`). Supports create, get all, get by id, get by seller, update, delete, start, close, status.
- **Missing:** Scheduled auto-start (`UPCOMING → ACTIVE`) and auto-close (`ACTIVE → CLOSED`) at `startTime`/`endTime`; `startAuction` check preventing starting an already-expired auction; `SELLER` role restriction.
- **Defects:** `AuctionRequest.sellerId` is `@NotNull` (`AuctionRequest.java:23-24`) even though `AuctionService.createAuction` overrides it from JWT (causes Postman `Create Auction` to fail 400); `updateAuction`/`deleteAuction` check `currentHighestBid > startingPrice` instead of actual bid count.
- **Priority:** HIGH

### Phase 7 — Distributed Bidding
- **Status:** Implemented but potentially defective
- **Evidence:** `BidController.java`, `BidService.java`, `Bid.java`, `BidRepository.java`, `AuctionService.updateHighestBid`, `Auction.version` (`@Version`). Enforces `ACTIVE` status, server-clock `[startTime, endTime)` window (`validateAuctionTime`), seller self-bid prevention (in both `BidService` and `AuctionService`), `amount > currentHighestBid`, and `409 Conflict` handling for `OptimisticLockingFailureException`.
- **Missing:** Backend minimum bid increment validation (frontend hints `+1000`, backend allows `+0.01`); optimistic lock retry mechanism; audit logging of `REJECTED` bids; distributed compensation if `bidRepository.save` fails after `AuctionClient.updateHighestBid`.
- **Defects:** `PUT /auctions/{id}/highest-bid` callable directly via Gateway bypassing `Bidding-Service`; `GET /api/bids/bidder/{bidderId}` has no ownership check; `GET /api/bids/auction/{auctionId}` fails for unauthenticated viewers despite `AuctionDetails.jsx` being public.
- **Priority:** HIGH

### Phase 8 — Auction Clearance and Winner Determination
- **Status:** Implemented but potentially defective
- **Evidence:** `AuctionService.closeAuction` (`lines 172-211`) sets `CLOSED`, keeps `highestBidder` and `currentHighestBid`, and calls `PaymentClient.createPayment`.
- **Missing:** Automatic scheduler to close expired auctions; reconciliation with `Bidding-Service` highest valid bid; retry/outbox if `PaymentClient.createPayment` fails (currently `catch (Exception e)` logs and commits `CLOSED` with no payment).
- **Defects:** **UI Clearance Bug (`AuctionDetails.jsx:204-233, 254`):** `AuctionDetails.jsx` checks only `paymentStatus === 'SUCCESS'` and calls `paymentService.createPayment(...)` instead of `processPayment(pendingPayment.id)` when a `PENDING` payment was already auto-created on close—triggering HTTP `409 Conflict` (`DuplicatePaymentException`).
- **Priority:** CRITICAL

### Phase 9 — Payment Processing
- **Status:** Implemented but potentially defective
- **Evidence:** `PaymentController.java`, `PaymentService.java`, `Payment.java` (`BigDecimal(15,2)`, unique `transactionReference`), `DuplicatePaymentException.java`. Checks auction `CLOSED`, winner match, amount match, and duplicate active payment; `processPayment` enforces winner/admin.
- **Missing:** `FAILED`/`CANCELLED` payment simulation/endpoints; DB-level unique constraint on active `auctionId` (race condition on concurrent `POST /api/payments`); ownership/admin checks on `GET /api/payments/{id}`, `/winner/{id}`, `/auction/{id}`; role guard on `POST /api/payments`.
- **Defects:** `PaymentService.createPayment:71-73` catches `Exception` from `AuctionClient.getAuctionById` and **proceeds without verifying** auction status, winner, or amount; `processPayment:115` skips check if `currentUserId == null`; `Payment-Service` `AuctionResponse.java:9` has `title` instead of `itemName`.
- **Priority:** CRITICAL

### Phase 10 — Frontend
- **Status:** Implemented but potentially defective
- **Evidence:** 11 pages (`AuctionList`, `AuctionDetails`, `Login`, `Register`, `Dashboard`, `AdminDashboard`, `CreateAuction`, `EditAuction`, `MyAuctions`, `MyBids`, `PaymentPage`), `Navbar`, `AuthContext`, 4 API service modules, responsive `@media` CSS (`960px`, `600px` in `frontend/src/index.css`).
- **Missing:** Role-based dashboard routing on login; role-aware `ProtectedRoute` & `Navbar` (separating `ADMIN`, `SELLER`, `BIDDER`); dedicated 403 Access Denied view; cross-tab auth sync; token expiry check + `/auth/profile` verification; admin user/payment/bid management console; WebSocket/STOMP real-time updates (currently 3s–5s REST polling); frontend unit/E2E tests.
- **Defects:** Multi-tab `localStorage` overwrite; 401 interceptor leaves stale React `user` state; `AuctionDetails.jsx` payment `409` bug; `usePeriodicRefresh` stale display on user change; empty `catch {}` blocks hiding errors.
- **Priority:** CRITICAL

### Phase 11 — Database Design
- **Status:** Implemented and verified (schema separation) / Partially implemented (constraints & consistency)
- **Evidence:** Separate DBs (`authdb`, `auctiondb`, `bidvelocity_bidding`, `bidvelocity_payment`); JPA entities `User` (unique `username`, `email`), `Auction` (`BigDecimal(15,2)`, `@Version`), `Bid` (`BigDecimal(15,2)`), `Payment` (`BigDecimal(15,2)`, unique `transactionReference`).
- **Missing:** DB indexes on `bids(auction_id, amount)`, `bids(bidder_id)`, `auctions(seller_id)`, `auctions(status)`, `payments(auction_id)`, `payments(winner_id)`; unique constraint on active payment per `auctionId`; migration tool (Flyway/Liquibase instead of `ddl-auto=update`); seed script for `ADMIN` account.
- **Defects:** Plaintext DB passwords and `ddl-auto=update` in `application.properties`; cross-DB identity consistency relies on unvalidated `Long` IDs.
- **Priority:** MEDIUM

### Phase 12 — Testing
- **Status:** Partially implemented
- **Evidence:** Existing Maven surefire reports (`10/29/2026`) show 56 tests across 6 services (`eureka-server`: 1, `Api-Gateway`: 9, `Auth-Service`: 7, `Auction-Service`: 25, `Bidding-Service`: 6, `Payment-Service`: 13 — all reported 0 failures at last build). PowerShell E2E script `test-full-workflow.ps1` and `test-live-system.ps1` exist.
- **Missing:**
  - **True integration tests:** `AuctionWorkflowIntegrationTest` and `BidVelocityFullClearanceWorkflowTest` use `@ExtendWith(MockitoExtension.class)` with mocked repositories/clients—they are unit tests, not real Spring/DB/HTTP integration tests.
  - **Concurrent bidding tests:** Zero multi-threaded concurrency tests proving `@Version` optimistic locking under simultaneous bids.
  - **Security/RBAC controller tests:** Zero `@WebMvcTest`/`MockMvc` tests for 401/403 across `AuthController`, `AuctionController`, `BidController`, `PaymentController`.
  - **Frontend tests:** Zero unit or E2E tests (`frontend/package.json` has no test runner).
- **Defects:** `logs/Api-Gateway.log:44` shows a failed `POST /api/bids` (`Connection refused` to `8003`) during the `10/29/2026` live test run, and `test-full-workflow.ps1` catches exceptions without `exit 1`, masking failures in automation.
- **Priority:** HIGH

### Phase 13 — Documentation and Deployment
- **Status:** Partially implemented
- **Evidence:** `README.md`, `BiddingProject.txt`, `BidVelocity_Marketplace.postman_collection.json`, `start-services.ps1`, `stop-services.ps1`, `run-prod-jars.ps1`, `verify-all-tests.ps1`.
- **Missing:** OpenAPI/Swagger (`springdoc-openapi`), formal architecture/ER/sequence/use-case diagrams, DB schema docs, `.env` / externalized secrets (secrets & DB passwords are hardcoded in `application.properties`), structured/centralized logging, Prometheus/Grafana metrics, Docker/Docker Compose deployment files.
- **Defects:** Hardcoded JDK path (`C:\Users\balij\Downloads\Telegram Desktop\sts-4.18.0.RELEASE\...`) in all `.ps1` scripts; `Auth-Service` exposes `/actuator/**` with `show-details=always` unauthenticated; Postman collection references non-existent `GET /auth/validate` and omits required `sellerId` on `POST /auctions`.
- **Priority:** MEDIUM

### Final Completion Table

| Phase | Status | Evidence | Missing Work | Priority |
|---|---|---|---|---|
| 1. Problem Analysis & Requirements | Partially implemented | `BiddingProject.txt`, `README.md` | Formal SRS, NFR SLAs, threat/RBAC matrix, UML/ER diagrams | MEDIUM |
| 2. Microservice Architecture | Partially implemented | 6 modules, 4 PostgreSQL DBs, OpenFeign | Break `Auction`↔`Payment` cycle, Saga/Outbox, isolate internal APIs | HIGH |
| 3. Service Discovery | Implemented and verified | `eureka-server` `:8761`, `logs/eureka-server.log` | Multi-instance scripts, Caffeine LB cache, naming consistency | MEDIUM |
| 4. API Gateway | Implemented but potentially defective | `Api-Gateway` `:8000`, `application.properties`, `JwtAuthenticationFilter` | Fix `try/catch` 401 masking, strip `X-User-*`, Gateway RBAC, rate limit | CRITICAL |
| 5. Authentication & Authorization | Implemented but potentially defective | `Auth-Service`, `JwtService`, `AuthContext.jsx`, `api.js` | Multi-tab sync, JWT `exp` + `/auth/profile` check, remove `X-User-*` fallback, fix IDOR & RBAC | CRITICAL |
| 6. Auction Management | Implemented but potentially defective | `AuctionController`, `AuctionService`, `Auction` | Auto-start/close scheduler, fix `@NotNull sellerId` in `AuctionRequest` | HIGH |
| 7. Distributed Bidding | Implemented but potentially defective | `BidController`, `BidService`, `@Version` | Block direct `PUT /highest-bid`, backend min increment, `REJECTED` bid log, compensation | HIGH |
| 8. Auction Clearance & Winner | Implemented but potentially defective | `AuctionService.closeAuction`, `PaymentClient` | Auto-close scheduler, outbox retry on payment failure, fix `AuctionDetails.jsx` 409 bug | CRITICAL |
| 9. Payment Processing | Implemented but potentially defective | `PaymentController`, `PaymentService`, `Payment` | Fail hard on `AuctionClient` error, DB unique active payment, IDOR checks, `FAILED` flow | CRITICAL |
| 10. Frontend | Implemented but potentially defective | `frontend/src/**` (11 pages, 4 services, `AuthContext`) | Role-based redirects & route guards, cross-tab sync, fix payment/401 bugs | CRITICAL |
| 11. Database Design | Partially implemented | 4 DBs, JPA entities (`User`, `Auction`, `Bid`, `Payment`) | DB indexes, partial unique payment index, Flyway/Liquibase, externalized creds | MEDIUM |
| 12. Testing | Partially implemented | 56 JUnit unit/context tests, `.ps1` E2E scripts | Real multi-service integration, concurrency stress, `MockMvc` security, frontend tests | HIGH |
| 13. Documentation & Deployment | Partially implemented | `README.md`, Postman JSON, `.ps1` runners | OpenAPI/Swagger, diagrams, Docker/env config, portable scripts, Postman fixes | MEDIUM |

---

## 8. Critical Bugs and Security Vulnerabilities

1. **[CRITICAL — Security / Auth Bypass] Spoofable `X-User-Id` & `X-User-Role` Trust in Downstream Services:**  
   `Auction-Service/.../JwtAuthenticationFilter.java:58-65` and `Payment-Service/.../JwtAuthenticationFilter.java:56-63` accept `X-User-Id` and `X-User-Role` headers whenever a JWT is absent or invalid, and `Api-Gateway` neither blocks direct port access (`8002`, `8004`) nor strips client-supplied `X-User-*` headers (`Api-Gateway/.../JwtAuthenticationFilter.java`). Any caller can impersonate `ADMIN` or any user ID.
2. **[CRITICAL — Auth Stability] Gateway `filterChain.doFilter` Inside JWT `try/catch` + Broken Frontend 401 Handling:**  
   `Api-Gateway/.../JwtAuthenticationFilter.java:74-102` catches downstream exceptions (e.g., `ResourceAccessException` in `logs/Api-Gateway.log:44`) and returns `401 Invalid JWT token`. `frontend/src/services/api.js:24-30` wipes `localStorage` on any `401` without resetting React `AuthContext` or redirecting to `/login`, leaving users in a broken session.
3. **[CRITICAL — Session Stability] Multi-Tab `localStorage` Collision & Unverified Cached User State:**  
   `frontend/src/context/AuthContext.jsx:7-53` uses shared `localStorage` without a `storage` event listener, never checks JWT `exp`, and never validates against `GET /auth/profile`. Logging in across two tabs mixes User A's React UI with User B's JWT.
4. **[CRITICAL — Security / Business Integrity] Unprotected Internal `PUT /auctions/{id}/highest-bid` Endpoint:**  
   `AuctionController.java:100-108` exposes `PUT /auctions/{id}/highest-bid?amount=...&bidderId=...` to any authenticated user through the Gateway (`/auctions/**`), letting attackers forge arbitrary `highestBidder` and `currentHighestBid` values while bypassing `Bidding-Service`.
5. **[CRITICAL — Security / IDOR] Missing Ownership & Role Checks on Bid & Payment Read Endpoints:**  
   `BidController.getBidderBids` (`GET /api/bids/bidder/{bidderId}`), `PaymentController.getWinnerPayments` (`GET /api/payments/winner/{winnerId}`), `PaymentController.getPayment` (`GET /api/payments/{paymentId}`), and `PaymentController.getAuctionPayments` (`GET /api/payments/auction/{auctionId}`) allow any authenticated user to view any other user's bids and payment records.
6. **[CRITICAL — Security / Payment Integrity] `PaymentService.createPayment` Silently Swallows `AuctionClient` Errors:**  
   `PaymentService.java:71-73` catches `Exception` from `auctionClient.getAuctionById` and logs a warning while still saving a `PENDING` payment—bypassing `CLOSED` status, winner ID, and bid amount verification whenever `Auction-Service` errors or is unreachable.
7. **[CRITICAL — Functional Bug] `AuctionDetails.jsx` Triggers `409 DuplicatePaymentException` on Winner Checkout:**  
   `AuctionService.closeAuction:194-200` automatically creates a `PENDING` payment via Feign. However, `AuctionDetails.jsx:204-233, 254` only checks `paymentStatus === 'SUCCESS'` and calls `paymentService.createPayment(...)` first when the winner clicks *Pay Clearance Amount*, causing `DuplicatePaymentException` (`409 Conflict`).
8. **[HIGH — Security] JWT Missing `exp` Accepted + Plaintext Secrets in Repo:**  
   `Bidding-Service/.../JwtService.java:38` and `Payment-Service/.../JwtService.java:38` return `true` if `claims.getExpiration() == null`. All 5 services and `JwtAuthenticationFilterTest.java` hardcode `jwt.secret` and DB credentials in plaintext.
9. **[HIGH — Data Consistency] Distributed Transaction Gap in `BidService.placeBid` & `AuctionService.closeAuction`:**  
   `BidService.placeBid` commits remote `Auction-Service` state via HTTP before saving `Bid` locally (`BidService.java:74-88`). `AuctionService.closeAuction` swallows `PaymentClient` exceptions (`lines 193-205`) and still marks the auction `CLOSED`.
10. **[HIGH — Functional / API Contract] `AuctionRequest` `@NotNull sellerId` + Unchecked `PaymentService.processPayment` Fallback:**  
    `AuctionRequest.java:23-24` rejects requests without `sellerId` (breaking the Postman collection), even though `AuctionService` overwrites it from JWT. `PaymentService.processPayment:115` skips the winner check if `currentUserId == null`.

---

## 9. Missing Features

- **Automatic Auction Lifecycle Scheduler:** No `@Scheduled` / background task to transition `UPCOMING → ACTIVE` at `startTime` and `ACTIVE → CLOSED` (with winner clearance) at `endTime`.
- **Functional `SELLER` Role & Admin User Provisioning:** `Role.SELLER` is unused; no endpoint or seed mechanism exists to create/promote `ADMIN` or `SELLER` users.
- **Admin Management APIs & UI:** `AdminDashboard.jsx` only manages auctions; there are no admin APIs/views for users, bids, payments, audit logs, or dispute resolution.
- **Role-Based Frontend Routing & Separation:** No role-based login redirect (`/admin` for `ADMIN`, `/dashboard` for `BIDDER`/`SELLER`), no role-enforced `ProtectedRoute`, and `Navbar` shows all links to every role.
- **Backend Minimum Bid Increment & Rejected-Bid Persistence:** Only strict `>` check exists (`0.01` allowed); rejected bids are not logged in `bids`.
- **Failed/Cancelled Payment Flow & Gateway/Payment Resilience:** No `FAILED`/`CANCELLED` payment transitions, no `Resilience4j` circuit breakers, no rate limiting, and no WebSocket/STOMP real-time push (REST polling only).
- **Concurrency, Security (`MockMvc`), Real Integration, and Frontend Tests.**
- **Formal SRS, Architecture/UML/ER Diagrams, OpenAPI/Swagger, and Containerized Deployment.**

---

## 10. Areas Requiring Improvement

1. **Identity & Token Architecture:** Unify `JwtService` across services (mandatory `exp` claim, shared library or consistent validation), eliminate `X-User-*` header fallback unless signed/authenticated internally, and enforce role-based access in `SecurityConfig` (`@PreAuthorize` / `hasRole`).
2. **Frontend Auth State Machine:** Make `bv_token` the single source of truth, validate `exp` and fetch `/auth/profile` on boot, add `storage` event listeners for cross-tab synchronization (or isolate test sessions via `sessionStorage` option), and trigger centralized logout + redirect on `401`.
3. **Gateway Hardening:** Separate JWT parsing `try/catch` from `filterChain.doFilter`, strip incoming `X-User-*` headers, block external access to `/auctions/*/highest-bid`, restrict CORS origins, lock down `/actuator/**`, and add `Caffeine` cache + `Resilience4j`.
4. **Workflow Reliability:** Fix `AuctionDetails.jsx` to process existing `PENDING` payments directly; add `@Scheduled` auction auto-closure; fail hard in `PaymentService.createPayment` if `AuctionClient` fails; add DB unique partial index on active `payments.auction_id`.
5. **Testing & Documentation:** Replace mock-only "integration" tests with Testcontainers/`MockMvc`/multi-threaded concurrency tests; add Vitest tests for `AuthContext`; fix Postman collection and `README.md` mismatches; produce SRS and UML/ER diagrams.

---

## 11. Recommended Implementation Roadmap

### Stage 1: Critical Authentication and Security Fixes (Immediate / Highest Priority)
1. **Fix `Api-Gateway/.../JwtAuthenticationFilter.java`:** Move `filterChain.doFilter(...)` outside the JWT `try/catch` block so downstream errors return `502`/`503` instead of `401`. Strip incoming `X-User-Id`, `X-User-Role`, `X-Username` headers before setting verified ones.
2. **Remove Spoofable Header Fallback:** Remove `X-User-*` fallback auth from `Auction-Service` and `Payment-Service` `JwtAuthenticationFilter.java`—require valid JWT validation everywhere (including Feign calls, which already forward `Authorization`).
3. **Fix Frontend Auth Stability (`AuthContext.jsx`, `api.js`, `Login.jsx`, `App.jsx`, `Navbar.jsx`):**
   - Decode JWT `exp` on mount and call `authService.getProfile()` to verify identity; clear session if invalid/expired.
   - Add `window.addEventListener('storage', ...)` in `AuthProvider` so login/logout in one tab immediately updates or clears all tabs (and reset page-level state on `user?.userId` changes).
   - Connect `api.js` 401 interceptor to trigger `AuthContext` logout and redirect to `/login`.
   - Implement role-based redirect in `Login.jsx` (`ADMIN → /admin`, `BIDDER`/`SELLER → /dashboard`), add `allowedRoles` to `ProtectedRoute`, and render role-appropriate `Navbar` items + a 403 Unauthorized page.
4. **Fix Backend RBAC & IDORs:**
   - Restrict `PUT /auctions/{id}/highest-bid` to internal service auth or remove from public Gateway routing.
   - Enforce caller `userId == pathId || ROLE_ADMIN` on `GET /api/bids/bidder/{bidderId}`, `GET /api/payments/winner/{winnerId}`, `GET /api/payments/{paymentId}`, `GET /api/payments/auction/{auctionId}`, and `GET /auctions/seller/{sellerId}`.
   - Decide `SELLER` vs `BIDDER` policy: either enable `SELLER` registration/promotion and restrict `POST /auctions` to `SELLER`/`ADMIN`, or document unified `USER`/`BIDDER` trader role and clean up unused `SELLER` rules.
   - Externalize `jwt.secret` and DB passwords to environment variables; remove `claims.getExpiration() == null` bypass in `Bidding-Service` and `Payment-Service`.

### Stage 2: Core Bidding and Auction Correctness
1. Remove `@NotNull` from `AuctionRequest.sellerId` (derive strictly from JWT).
2. Add `@Scheduled` job in `Auction-Service` to auto-activate `UPCOMING` auctions at `startTime` and auto-close `ACTIVE` auctions at `endTime` (invoking `closeAuction` logic).
3. Enforce configurable minimum bid increment in `AuctionService.updateHighestBid` and validate `endTime` is in the future when starting an auction.
4. Add transactional compensation or outbox pattern between `Bidding-Service` and `Auction-Service` so a failed local `Bid` insert never leaves `Auction.currentHighestBid` mutated; optionally record `REJECTED` bid attempts.

### Stage 3: Payment and Winner Determination
1. Fix `AuctionDetails.jsx:204-233` to check for an existing `PENDING` payment in `payments` and call `paymentService.processPayment(pending.id)` instead of `createPayment`.
2. In `PaymentService.createPayment`, remove the silent `catch (Exception e)` around `AuctionClient.getAuctionById` so unreachable `Auction-Service` fails payment creation safely; require `currentUserId != null` in `processPayment`.
3. Add a PostgreSQL partial unique index on `payments(auction_id)` where `payment_status NOT IN ('FAILED', 'CANCELLED')`, fix `Payment-Service/.../AuctionResponse.java` (`itemName`), and implement `FAILED`/`CANCELLED` payment state transitions for demo completeness.
4. Break the `Auction-Service` ↔ `Payment-Service` circular dependency (e.g., pass verified auction snapshot from `Auction-Service` or use an internal event/outbox).

### Stage 4: Testing and Reliability
1. Add `Resilience4j` circuit breakers/timeouts on Gateway and Feign clients, plus Caffeine cache for `Spring Cloud LoadBalancer`.
2. Write real Spring `@WebMvcTest` / `MockMvc` security tests covering all 12 auth scenarios (401, 403, IDOR, admin vs bidder, expired JWT).
3. Write a multi-threaded concurrency test (`ExecutorService` + `CountDownLatch`) proving `@Version` optimistic locking consistency under simultaneous bids.
4. Fix `test-full-workflow.ps1` to exit non-zero on failure and add Vitest + React Testing Library tests for `AuthContext`, `Login`, and `ProtectedRoute`.

### Stage 5: Frontend and User Experience
1. Add `Auth-Service` safe user-display endpoint (e.g., username lookup) or store non-sensitive display names so `AdminDashboard` and `AuctionDetails` don't show raw `User #id`.
2. Clear stale component state immediately on `user?.userId` change in `Dashboard`, `MyBids`, `MyAuctions`, and `PaymentPage`, and replace silent `catch {}` blocks with visible error/auth states.
3. Add admin tabs in `AdminDashboard.jsx` for viewing payments, bids, and users.

### Stage 6: Documentation and Final Review Preparation
1. Create a formal SRS/Architecture document containing numbered FRs/NFRs, system constraints, RBAC matrix, and Architecture, Use-Case, ER, and Sequence diagrams.
2. Add `springdoc-openapi` Swagger UI to all services, align `README.md` (`type: "Bearer"` claim) and `BidVelocity_Marketplace.postman_collection.json` (remove `/auth/validate` or implement it; remove `sellerId` requirement), and parameterize `JAVA_HOME` in `.ps1` scripts.
3. Prepare a repeatable multi-instance load-balancing demo (`Bidding-Service` on `:8003` and `:8013` or `Auction-Service` instances) verified via `GET /auctions/instance-info`.

---

## 12. Final Review Readiness

- **Current Verdict:** **NOT READY for final faculty review without Stage 1 and Stage 3 fixes.**
- **Why:** While the project already has real working microservices, Eureka discovery, Gateway routing, BCrypt + JWT issuance, `@Version` optimistic locking, and a polished React UI, a faculty reviewer testing **two users logging in, switching accounts, bidder-vs-admin access control, or winner payment from `AuctionDetails`** will immediately hit:
  1. Mixed user sessions across browser tabs (`localStorage` overwrite + missing `/auth/profile` & `exp` check).
  2. Admin and Bidder landing on `/auctions` instead of role-specific dashboards.
  3. Any bidder able to view another bidder's bids/payments (IDOR) and even forge bids via `PUT /auctions/{id}/highest-bid`.
  4. `409 Conflict` when a winner tries to pay from the `AuctionDetails` page after auto-clearance.
- **Estimated Readiness After Stage 1 + Stage 3:** Fixing those targeted items will stabilize authentication, eliminate all critical security/workflow failures, and lift the project from **17/30** into the **24–27/30** range for final defense.

---

## 13. Evidence and Source File References

- **Root Documentation & Scripts:**
  - `README.md`
  - `BiddingProject.txt`
  - `BidVelocity_Marketplace.postman_collection.json`
  - `start-services.ps1`, `stop-services.ps1`, `run-prod-jars.ps1`, `test-full-workflow.ps1`, `test-live-system.ps1`, `verify-all-tests.ps1`
- **Eureka Server:**
  - `eureka-server/pom.xml`, `eureka-server/src/main/java/com/bidvelocity/eureka/EurekaServerApplication.java`, `eureka-server/src/main/resources/application.properties`
  - `logs/eureka-server.log`
- **API Gateway:**
  - `Api-Gateway/pom.xml`, `Api-Gateway/src/main/resources/application.properties`
  - `Api-Gateway/src/main/java/com/bidvelocity/gateway/security/JwtAuthenticationFilter.java`
  - `Api-Gateway/src/main/java/com/bidvelocity/gateway/config/CorsConfig.java`
  - `Api-Gateway/src/test/java/com/bidvelocity/gateway/security/JwtAuthenticationFilterTest.java`
  - `logs/Api-Gateway.log`
- **Auth-Service:**
  - `Auth-Service/pom.xml`, `Auth-Service/src/main/resources/application.properties`
  - `Auth-Service/src/main/java/com/bidvelocity/auth/controller/AuthController.java`
  - `Auth-Service/src/main/java/com/bidvelocity/auth/service/AuthService.java`
  - `Auth-Service/src/main/java/com/bidvelocity/auth/entity/User.java`, `Role.java`
  - `Auth-Service/src/main/java/com/bidvelocity/auth/dto/LoginRequest.java`, `LoginResponse.java`, `RegisterRequest.java`
  - `Auth-Service/src/main/java/com/bidvelocity/auth/security/JwtService.java`, `JwtAuthenticationFilter.java`, `SecurityConfig.java`
  - `Auth-Service/src/test/java/com/bidvelocity/auth/service/AuthServiceTest.java`
  - `logs/Auth-Service.log`
- **Auction-Service:**
  - `Auction-Service/pom.xml`, `Auction-Service/src/main/resources/application.properties`
  - `Auction-Service/src/main/java/com/bidvelocity/auction/controller/AuctionController.java`
  - `Auction-Service/src/main/java/com/bidvelocity/auction/service/AuctionService.java`
  - `Auction-Service/src/main/java/com/bidvelocity/auction/entity/Auction.java`, `AuctionStatus.java`
  - `Auction-Service/src/main/java/com/bidvelocity/auction/dto/AuctionRequest.java`, `AuctionResponse.java`
  - `Auction-Service/src/main/java/com/bidvelocity/auction/client/PaymentClient.java`, `FeignConfig.java`
  - `Auction-Service/src/main/java/com/bidvelocity/auction/security/JwtService.java`, `JwtAuthenticationFilter.java`, `SecurityConfig.java`
  - `Auction-Service/src/main/java/com/bidvelocity/auction/exception/GlobalExceptionHandler.java`
  - `Auction-Service/src/test/java/com/bidvelocity/auction/service/AuctionServiceTest.java`
  - `Auction-Service/src/test/java/com/bidvelocity/auction/integration/AuctionWorkflowIntegrationTest.java`, `BidVelocityFullClearanceWorkflowTest.java`
- **Bidding-Service:**
  - `Bidding-Service/pom.xml`, `Bidding-Service/src/main/resources/application.properties`
  - `Bidding-Service/src/main/java/com/bidvelocity/bidding/controller/BidController.java`
  - `Bidding-Service/src/main/java/com/bidvelocity/bidding/service/BidService.java`
  - `Bidding-Service/src/main/java/com/bidvelocity/bidding/entity/Bid.java`, `repository/BidRepository.java`
  - `Bidding-Service/src/main/java/com/bidvelocity/bidding/client/AuctionClient.java`, `FeignConfig.java`
  - `Bidding-Service/src/main/java/com/bidvelocity/bidding/security/JwtService.java`, `JwtAuthenticationFilter.java`, `SecurityConfig.java`
  - `Bidding-Service/src/main/java/com/bidvelocity/bidding/exception/GlobalExceptionHandler.java`
  - `Bidding-Service/src/test/java/com/bidvelocity/bidding/service/BidServiceTest.java`
- **Payment-Service:**
  - `Payment-Service/pom.xml`, `Payment-Service/src/main/resources/application.properties`
  - `Payment-Service/src/main/java/com/bidvelocity/payment/controller/PaymentController.java`
  - `Payment-Service/src/main/java/com/bidvelocity/payment/service/PaymentService.java`
  - `Payment-Service/src/main/java/com/bidvelocity/payment/entity/Payment.java`, `repository/PaymentRepository.java`
  - `Payment-Service/src/main/java/com/bidvelocity/payment/dto/AuctionResponse.java`, `PaymentRequest.java`, `PaymentResponse.java`
  - `Payment-Service/src/main/java/com/bidvelocity/payment/client/AuctionClient.java`, `FeignConfig.java`
  - `Payment-Service/src/main/java/com/bidvelocity/payment/security/JwtService.java`, `JwtAuthenticationFilter.java`, `SecurityConfig.java`
  - `Payment-Service/src/test/java/com/bidvelocity/payment/service/PaymentServiceTest.java`
- **Frontend:**
  - `frontend/package.json`, `frontend/vite.config.js`, `frontend/src/App.jsx`, `frontend/src/index.css`
  - `frontend/src/context/AuthContext.jsx`, `frontend/src/hooks/useAuth.js`, `frontend/src/hooks/usePeriodicRefresh.js`
  - `frontend/src/services/api.js`, `authService.js`, `auctionService.js`, `bidService.js`, `paymentService.js`
  - `frontend/src/components/Navbar.jsx`, `AuctionCard.jsx`, `StatusBadge.jsx`, `LoadingSpinner.jsx`
  - `frontend/src/pages/Login.jsx`, `Register.jsx`, `Dashboard.jsx`, `AdminDashboard.jsx`, `AuctionList.jsx`, `AuctionDetails.jsx`, `CreateAuction.jsx`, `EditAuction.jsx`, `MyAuctions.jsx`, `MyBids.jsx`, `PaymentPage.jsx`
- **Test Artifacts:**
  - `*/target/surefire-reports/*.txt` (last run `2026-10-29`)
