# BidVelocity Marketplace — Implementation Report (Stages 1–10)

**Date:** 2026-11-28  
**Project:** BidVelocity Marketplace — Real-Time Distributed Bidding & Auction Clearance Engine  
**Reference Audit:** [BIDVELOCITY_FINAL_PROJECT_AUDIT.md](file:///c:/Users/balij/OneDrive/Desktop/BiddingVelocity%20Marketplace/BIDVELOCITY_FINAL_PROJECT_AUDIT.md)

---

## 1. Stages Completed

All 10 implementation stages requested have been completed and verified at the unit/build level:

1. **Stage 1 — API Gateway JWT Filter Correction:** Separated JWT parsing/validation from `filterChain.doFilter(...)`, added strict `exp` claim checks, sanitized untrusted identity/internal headers, and blocked external `PUT /auctions/{id}/highest-bid` calls.
2. **Stage 2 — Frontend Authentication Stability:** Replaced cached-user blind hydration with startup JWT expiration checks and backend `GET /auth/profile` validation, added cross-tab `storage` event synchronization, wired Axios `401` handling to clear React `AuthContext` state and redirect to `/login` (without logging out on `403` or `500`), and implemented role-based login redirects.
3. **Stage 3 — Protected Routes & Role-Based Authorization:** Added role-aware `ProtectedRoute` and `403 — Access Denied` UI in `App.jsx`, role-specific navigation in `Navbar.jsx`, backend `401`/`403` JSON exception handlers, rejection of `ADMIN` self-registration in `Auth-Service`, and `/auth/admin/users` admin endpoint.
4. **Stage 4 — Header Spoofing Prevention:** Removed raw `X-User-Id` / `X-User-Role` header fallback authentication from `Auction-Service` and `Payment-Service`, enforced mandatory non-null JWT `exp` across all services, and introduced short-lived signed `X-Internal-Service-Token` headers (using existing `${jwt.secret}`) in Feign clients.
5. **Stage 5 — Secure Auction Highest-Bid Updates:** Restricted `PUT /auctions/{id}/highest-bid` to `ROLE_INTERNAL_SERVICE` in `Auction-Service` `SecurityConfig` and `AuctionController`, blocked external Gateway calls with `403 Forbidden`, and removed `@NotNull` from `AuctionRequest.sellerId` since `sellerId` is derived from JWT.
6. **Stage 6 — Bid & Payment Ownership Security (IDOR Fixes):** Enforced caller identity/role checks (`owner || ADMIN || INTERNAL_SERVICE`) on `GET /api/bids/bidder/{bidderId}`, `GET /auctions/seller/{sellerId}`, `GET /api/payments/{paymentId}`, `GET /api/payments/winner/{winnerId}`, `GET /api/payments/auction/{auctionId}`, and `PUT /api/payments/{paymentId}/process`.
7. **Stage 7 — Payment Verification & Checkout Fix:** Made `PaymentService.createPayment` fail closed on `AuctionClient` errors and missing/unclosed/mismatched auction fields; fixed `AuctionDetails.jsx` and `PaymentPage.jsx` to process existing `PENDING` payments instead of triggering duplicate `409 Conflict` creation, and added `FAILED` outcome/retry support.
8. **Stage 8 — Auction Closing Reliability:** Made `AuctionService.closeAuction` idempotent for already-`CLOSED` auctions, ensured `CLOSED` status is persisted before calling `PaymentClient`, prevented starting already-expired auctions, added `@Scheduled` auto-closing (`closeExpiredAuctions`) for expired `ACTIVE` auctions, and prevented duplicate processing of finalized payments.
9. **Stage 9 — Testing:** Updated and expanded JUnit test suites across all 5 modified microservices and added Node built-in unit tests for frontend auth/JWT/role helpers.
10. **Stage 10 — Build & Verification:** Ran `.\mvnw.cmd test` across `Api-Gateway`, `Auth-Service`, `Auction-Service`, `Bidding-Service`, and `Payment-Service` under Java `17.0.6`, plus `npm test` and `npm run build` in `frontend`.

---

## 2. Files Modified and Created

### Modified Files
- `Api-Gateway/src/main/java/com/bidvelocity/gateway/security/JwtAuthenticationFilter.java`
- `Api-Gateway/src/test/java/com/bidvelocity/gateway/security/JwtAuthenticationFilterTest.java`
- `Auth-Service/src/main/java/com/bidvelocity/auth/controller/AuthController.java`
- `Auth-Service/src/main/java/com/bidvelocity/auth/dto/RegisterRequest.java`
- `Auth-Service/src/main/java/com/bidvelocity/auth/exception/GlobalExceptionHandler.java`
- `Auth-Service/src/main/java/com/bidvelocity/auth/security/JwtService.java`
- `Auth-Service/src/main/java/com/bidvelocity/auth/security/SecurityConfig.java`
- `Auth-Service/src/main/java/com/bidvelocity/auth/service/AuthService.java`
- `Auth-Service/src/test/java/com/bidvelocity/auth/service/AuthServiceTest.java`
- `Auction-Service/src/main/java/com/bidvelocity/auction/AuctionServiceApplication.java`
- `Auction-Service/src/main/java/com/bidvelocity/auction/client/FeignConfig.java`
- `Auction-Service/src/main/java/com/bidvelocity/auction/controller/AuctionController.java`
- `Auction-Service/src/main/java/com/bidvelocity/auction/dto/AuctionRequest.java`
- `Auction-Service/src/main/java/com/bidvelocity/auction/repository/AuctionRepository.java`
- `Auction-Service/src/main/java/com/bidvelocity/auction/security/JwtAuthenticationFilter.java`
- `Auction-Service/src/main/java/com/bidvelocity/auction/security/JwtService.java`
- `Auction-Service/src/main/java/com/bidvelocity/auction/security/SecurityConfig.java`
- `Auction-Service/src/main/java/com/bidvelocity/auction/service/AuctionService.java`
- `Auction-Service/src/test/java/com/bidvelocity/auction/service/AuctionServiceTest.java`
- `Bidding-Service/src/main/java/com/bidvelocity/bidding/client/FeignConfig.java`
- `Bidding-Service/src/main/java/com/bidvelocity/bidding/security/JwtAuthenticationFilter.java`
- `Bidding-Service/src/main/java/com/bidvelocity/bidding/security/JwtService.java`
- `Bidding-Service/src/main/java/com/bidvelocity/bidding/security/SecurityConfig.java`
- `Bidding-Service/src/main/java/com/bidvelocity/bidding/service/BidService.java`
- `Bidding-Service/src/test/java/com/bidvelocity/bidding/service/BidServiceTest.java`
- `Payment-Service/src/main/java/com/bidvelocity/payment/client/FeignConfig.java`
- `Payment-Service/src/main/java/com/bidvelocity/payment/controller/PaymentController.java`
- `Payment-Service/src/main/java/com/bidvelocity/payment/dto/AuctionResponse.java`
- `Payment-Service/src/main/java/com/bidvelocity/payment/security/JwtAuthenticationFilter.java`
- `Payment-Service/src/main/java/com/bidvelocity/payment/security/JwtService.java`
- `Payment-Service/src/main/java/com/bidvelocity/payment/security/SecurityConfig.java`
- `Payment-Service/src/main/java/com/bidvelocity/payment/service/PaymentService.java`
- `Payment-Service/src/test/java/com/bidvelocity/payment/service/PaymentServiceTest.java`
- `frontend/package.json`
- `frontend/src/App.jsx`
- `frontend/src/components/Navbar.jsx`
- `frontend/src/context/AuthContext.jsx`
- `frontend/src/hooks/usePeriodicRefresh.js`
- `frontend/src/pages/AdminDashboard.jsx`
- `frontend/src/pages/AuctionDetails.jsx`
- `frontend/src/pages/Dashboard.jsx`
- `frontend/src/pages/Login.jsx`
- `frontend/src/pages/MyAuctions.jsx`
- `frontend/src/pages/MyBids.jsx`
- `frontend/src/pages/PaymentPage.jsx`
- `frontend/src/pages/Register.jsx`
- `frontend/src/services/api.js`
- `frontend/src/services/paymentService.js`

### Created Files
- `Auth-Service/src/test/java/com/bidvelocity/auth/security/JwtServiceAndSecurityTest.java`
- `Auction-Service/src/test/java/com/bidvelocity/auction/security/AuctionSecurityTest.java`
- `Payment-Service/src/test/java/com/bidvelocity/payment/security/PaymentSecurityTest.java`
- `frontend/src/utils/authSession.js`
- `frontend/src/utils/authSession.test.mjs`
- `BIDVELOCITY_IMPLEMENTATION_REPORT.md`

---

## 3. Authentication & Session Stability Improvements

- **Verified Startup Hydration (`frontend/src/context/AuthContext.jsx` & `frontend/src/utils/authSession.js`):**
  - `AuthProvider` initializes `user` as `null` with `loading = true`, never trusting cached `bv_user` from `localStorage` before checking token integrity.
  - `decodeJwtPayload` and `isJwtExpired` validate token structure and `exp` timestamp client-side.
  - If a valid non-expired JWT exists, `validateAndHydrateSession` calls `authService.getProfile()` (`GET /auth/profile`), aborts if `bv_token` changed mid-flight, and stores the verified backend user identity.
  - Expired or rejected tokens immediately clear `bv_token` and `bv_user` and set `sessionExpired`.
- **Cross-Tab Synchronization:**
  - `AuthProvider` registers a `window` `storage` event listener on `bv_token` / `bv_user` changes so logging in as a different user or logging out in one tab immediately clears stale React state and re-hydrates from the active token in other tabs.
- **Centralized Axios `401` Handling (`frontend/src/services/api.js`):**
  - On `401 Unauthorized` (excluding `/auth/login` and `/auth/register`), clears `bv_token` and `bv_user`, invokes the registered `AuthContext` handler, and redirects to `/login` once (guarded by `isHandlingUnauthorized` to avoid redirect loops).
  - Leaves `403 Forbidden` and `500` responses untouched so permissions errors and server errors do not terminate valid sessions.
- **Stale Page Data Reset:**
  - `Dashboard.jsx`, `MyBids.jsx`, `MyAuctions.jsx`, `PaymentPage.jsx`, and `usePeriodicRefresh.js` reset user-specific state when `user?.userId` changes and gate polling cleanly.
  - `AuctionDetails.jsx` gates protected bid-history and auction-payment queries on `isAuthenticated` (and winner/admin ownership for payments) so public guests do not trigger spurious `401` responses.

---

## 4. Role-Based Authorization & Admin/Bidder/Seller Separation

- **Role-Based Login Redirects (`Login.jsx`, `Register.jsx`, `authSession.js`):**
  - `ADMIN` → `/admin`
  - `SELLER` → `/my-auctions`
  - `BIDDER` → `/dashboard`
  - Saved `location.state.from` redirects are honored only when permitted for the authenticated role.
- **Frontend Route & Navbar Guards (`App.jsx`, `Navbar.jsx`, `AdminDashboard.jsx`):**
  - `ProtectedRoute` accepts `allowedRoles` and renders `UnauthorizedAccess` (`403 — Access Denied`) on unauthorized direct URL access (for example, `BIDDER` or `SELLER` visiting `/admin`, or `SELLER` visiting `/my-bids`, `/payments`, or `/dashboard`).
  - `Navbar.jsx` renders role-specific links for `BIDDER`, `SELLER`, `ADMIN`, and unauthenticated guests.
- **Backend RBAC Enforcement:**
  - `Auth-Service/AuthService.java`: `resolveRegistrationRole` defaults blank role to `BIDDER`, allows `SELLER` or `BIDDER`, and throws `SecurityException` (`403 Forbidden`) if anyone attempts to self-register as `ADMIN`. Added `GET /auth/admin/users` (without password hashes) under `/auth/admin/**` (`hasRole("ADMIN")`).
  - `Bidding-Service/SecurityConfig.java` & `BidService.java`: Restricts `POST /api/bids` to `BIDDER` / `ADMIN` and explicitly rejects `ROLE_SELLER` with `SecurityException`.
  - `Auth-Service`, `Auction-Service`, `Bidding-Service`, and `Payment-Service` `SecurityConfig` classes return structured JSON `401` and `403` responses.

---

## 5. Gateway Security Improvements

- Refactored `Api-Gateway/.../JwtAuthenticationFilter.java` so JWT parsing (`Jwts.parser()...`) runs in its own `try/catch` block and `filterChain.doFilter(sanitizedRequest, response)` executes **outside** that `try/catch` block. Downstream exceptions no longer get converted to `401 Invalid JWT token`.
- Missing, blank, malformed, expired, or expiration-less (`exp == null`) JWTs on protected routes return `401 Unauthorized`.
- Public routes (`/auth/register`, `/auth/login`, `/auth/health`, `/actuator/**`, `/error`, and public auction `GET` routes) remain accessible, while existing Gateway routes in `application.properties` (`auth-service`, `auction-service`, `bidding-service`, `payment-service`) are preserved.
- External `PUT /auctions/{id}/highest-bid` requests arriving through the Gateway are explicitly rejected with `403 Forbidden`.

---

## 6. Header Spoofing Prevention

- **Gateway Sanitization:** `SanitizedHeaderRequestWrapper` in `Api-Gateway` case-insensitively strips incoming `X-User-Id`, `X-User-Role`, `X-Username`, and `X-Internal-Service-Token` headers on both public and protected routes, setting `X-User-Id`, `X-User-Role`, and `X-Username` strictly from validated JWT claims.
- **Downstream Trust Removal:** Removed the raw `X-User-Id` / `X-User-Role` fallback authentication blocks from `Auction-Service` and `Payment-Service` `JwtAuthenticationFilter` classes. Direct requests to ports `8002`, `8003`, and `8004` must carry a valid signed JWT (or valid signed `X-Internal-Service-Token`).
- **Mandatory Token Expiration:** Updated `JwtService.isTokenValid` in `Auth-Service`, `Auction-Service`, `Bidding-Service`, and `Payment-Service` to reject tokens where `claims.getExpiration() == null`.
- **Signed Internal Feign Propagation:** `Auction-Service`, `Bidding-Service`, and `Payment-Service` `FeignConfig` classes attach a short-lived (60s) `X-Internal-Service-Token` JWT signed with existing `${jwt.secret}` (`type = "INTERNAL_SERVICE"`), forwarding caller `Authorization` headers when present and enabling authenticated `@Scheduled` internal calls when no HTTP request context exists.

---

## 7. Auction & Bidding Security Improvements

- **Highest-Bid Endpoint Protection (`Auction-Service`):**
  - `SecurityConfig` restricts `PUT /auctions/*/highest-bid` to `hasRole("INTERNAL_SERVICE")`.
  - `AuctionController.updateHighestBid` performs an additional controller-level check requiring `ROLE_INTERNAL_SERVICE`.
  - Removed `@NotNull` from `AuctionRequest.sellerId` so clients deriving `sellerId` from JWT are not rejected by bean validation.
- **Bidding Ownership & Validation (`Bidding-Service`):**
  - `BidService.getBidsByBidder(bidderId)` verifies caller identity from `SecurityContextHolder` (`currentUserId.equals(bidderId)` or `ROLE_ADMIN`), returning `403 Forbidden` for cross-user access.
  - `BidService.placeBid` derives `bidderId` from `SecurityContextHolder`, blocks `ROLE_SELLER` and seller self-bidding, and validates `ACTIVE` status plus `[startTime, endTime)` bounds prior to invoking `AuctionClient.updateHighestBid`.
- **Auction Ownership & Lifecycle (`Auction-Service`):**
  - `AuctionService.getAuctionsBySeller(sellerId)` enforces `currentUserId.equals(sellerId)` or `ROLE_ADMIN`/`ROLE_INTERNAL_SERVICE`.
  - `AuctionService.startAuction` rejects starting an `UPCOMING` auction whose `endTime` has already passed.
  - `AuctionService.closeAuction` is idempotent for `CLOSED` auctions and persists `CLOSED` before calling `PaymentClient.createPayment`.
  - Added `@EnableScheduling` and `AuctionService.closeExpiredAuctions` (`@Scheduled`) to safely auto-close expired `ACTIVE` auctions without closing unexpired ones.

---

## 8. Payment Verification & Checkout Improvements

- **Fail-Closed Verification (`Payment-Service/.../PaymentService.java`):**
  - Removed the generic `catch (Exception e)` swallow around `auctionClient.getAuctionById`. Any Feign or connectivity error, null auction, non-`CLOSED` status, missing winner, winner mismatch, or amount mismatch aborts payment creation.
  - Restricted `createPayment` to the verified winner, `ADMIN`, or `ROLE_INTERNAL_SERVICE`.
  - Fixed `Payment-Service/.../AuctionResponse.java` to map `itemName` cleanly while keeping `title` compatibility.
- **Payment Ownership Checks (`PaymentService.java`):**
  - Enforced `winner || ADMIN || INTERNAL_SERVICE` on `getPayment`, `getPaymentsByWinner`, `getPaymentsByAuction`, and `processPayment` (removing the `currentUserId != null` skip defect).
- **Duplicate Checkout Fix & Outcome Transitions (`PaymentController.java`, `PaymentService.java`, `AuctionDetails.jsx`, `PaymentPage.jsx`, `paymentService.js`):**
  - `PUT /api/payments/{paymentId}/process` accepts optional `outcome` (`SUCCESS` default or `FAILED`), rejects non-`PENDING` payments with `DuplicatePaymentException` (`409 Conflict`), and prevents duplicate payment processing.
  - `AuctionDetails.jsx` checks for an existing `PENDING` payment first (processing it via `processPayment` instead of calling `createPayment`), preventing `409 Conflict` after auto-clearance.
  - `PaymentPage.jsx` displays `SUCCESS`, `PENDING`, and `FAILED` statuses and allows retrying failed payments cleanly.

---

## 9. Tests Added or Modified

- `Api-Gateway/.../JwtAuthenticationFilterTest.java`: Expanded to 14 tests covering public/protected routes, expired/missing-exp/invalid JWTs, downstream exception preservation outside JWT `try/catch`, case-insensitive header spoofing stripping, and `403` blocking of external `PUT /auctions/{id}/highest-bid`.
- `Auth-Service/.../AuthServiceTest.java` & `JwtServiceAndSecurityTest.java`: Added tests for `ADMIN` self-registration rejection, profile lookup, password-free admin user list, JWT claim extraction, expired/missing-exp rejection, and `JwtAuthenticationFilter` role population.
- `Auction-Service/.../AuctionServiceTest.java` & `AuctionSecurityTest.java`: Added tests for bid-before-start, bid-after-end, expired-start rejection, idempotent close, `@Scheduled` auto-close, seller ownership enforcement, raw header rejection without JWT, controller `ROLE_INTERNAL_SERVICE` enforcement on `updateHighestBid`, and multi-threaded concurrent bidding optimistic locking.
- `Bidding-Service/.../BidServiceTest.java`: Added tests for `ROLE_SELLER` bidding rejection, bid-before-start/after-end, `getBidsByBidder` ownership/admin enforcement, and missing-expiration JWT rejection.
- `Payment-Service/.../PaymentServiceTest.java` & `PaymentSecurityTest.java`: Added fail-closed `AuctionClient` failure tests, unauthorized creation/processing/retrieval IDOR tests, `FAILED` payment processing, duplicate processing rejection, and raw header spoofing rejection.
- `frontend/src/utils/authSession.test.mjs`: Added 3 Node built-in unit tests for JWT payload decoding, expiration validation, and role-based route selection.

---

## 10. Maven Test Results

Executed under Java `17.0.6` (`.\mvnw.cmd test`) after all code edits:

| Module | Command | Tests Run | Failures | Errors | Skipped | Result |
|---|---|---:|---:|---:|---:|---|
| `Api-Gateway` | `.\mvnw.cmd test` | 15 | 0 | 0 | 0 | **BUILD SUCCESS** |
| `Auth-Service` | `.\mvnw.cmd test` | 15 | 0 | 0 | 0 | **BUILD SUCCESS** |
| `Auction-Service` | `.\mvnw.cmd test` | 38 | 0 | 0 | 0 | **BUILD SUCCESS** |
| `Bidding-Service` | `.\mvnw.cmd test` | 11 | 0 | 0 | 0 | **BUILD SUCCESS** |
| `Payment-Service` | `.\mvnw.cmd test` | 20 | 0 | 0 | 0 | **BUILD SUCCESS** |

*(Note: `eureka-server` was not modified and was not re-run. Full multi-service live HTTP E2E script `test-live-system.ps1` / `test-full-workflow.ps1` was not executed in this session.)*

---

## 11. Frontend Build & Test Results

- `npm test` (`node --test src/utils/authSession.test.mjs`): **3 passed, 0 failed**.
- `npm run build` (`vite build`): **Succeeded** (`1648 modules transformed`, output generated in `frontend/dist/`).

---

## 12. Remaining Issues

1. **Multi-Service Live E2E Execution:** Although all 5 modified Spring Boot modules passed `@SpringBootTest` context loads against live PostgreSQL/Eureka and unit/security tests, an end-to-end live HTTP browser/Postman run across all 6 services simultaneously was not executed here.
2. **Distributed Compensation (`Bidding-Service` ↔ `Auction-Service`):** `BidService.placeBid` still calls `AuctionClient.updateHighestBid` over HTTP before `bidRepository.save(bid)`. If `bidRepository.save` fails locally after `Auction-Service` commits, a Saga/Outbox compensating action would be needed for full distributed atomicity.
3. **Database-Level Partial Unique Index on `payments`:** Duplicate active payment protection is enforced in `PaymentService.createPayment` (`PENDING`/`SUCCESS` check); adding a PostgreSQL partial unique index on `payments(auction_id)` where `payment_status NOT IN ('FAILED', 'CANCELLED')` would provide hard DB-level concurrency protection.
4. **Full Spring Security `MockMvc` Slice Tests & React DOM Tests:** Backend controller security was verified via filter/controller/service unit tests and full `@SpringBootTest` context loads; adding `@WebMvcTest` slice tests and React Testing Library/Vitest DOM tests would further strengthen regression coverage.
5. **Externalized Secrets & Documentation:** `jwt.secret` and DB credentials remain in `application.properties` per existing local setup; formal SRS/UML/ER diagrams referenced in the audit report remain outside the scope of these code fixes.

---

## 13. Recommended Next Improvements

1. Run `.\stop-services.ps1` followed by `.\run-prod-jars.ps1` (after rebuilding JARs with `.\mvnw.cmd clean package`) and execute `.\test-full-workflow.ps1` plus a two-tab browser verification (`ADMIN` vs `BIDDER` vs `SELLER`).
2. Externalize `jwt.secret` and PostgreSQL passwords via environment variables for non-local deployments.
3. Add a PostgreSQL partial unique index on active `payments(auction_id)` and an Outbox/retry mechanism for `Auction-Service` → `Payment-Service` clearance notifications.
4. Add Caffeine cache for `Spring Cloud LoadBalancer` and Resilience4j circuit breakers on Gateway/Feign routes.
