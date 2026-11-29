# BidVelocity Marketplace — Docker Deployment & Portability Guide

This guide explains how to package, run, back up, restore, and share **BidVelocity Marketplace** on Windows using **Docker Desktop** and **Docker Compose**—without manually starting PostgreSQL, Eureka, or individual Spring Boot microservices.

---

## Architecture Overview

All 8 containers run on an isolated Docker bridge network (`bidvelocity-net`):

| Container | Service | Host Port | Internal Address | Role |
|---|---|---|---|---|
| `bidvelocity-postgres` | `postgres` | *(internal only)* | `postgres:5432` | PostgreSQL 16 (`authdb`, `auctiondb`, `bidvelocity_bidding`, `bidvelocity_payment`) |
| `bidvelocity-eureka` | `eureka-server` | `8761` | `eureka-server:8761` | Service Registry & Discovery |
| `bidvelocity-auth` | `auth-service` | `8001` | `auth-service:8001` | JWT Auth, BCrypt, Roles (`ADMIN`, `SELLER`, `BIDDER`) |
| `bidvelocity-auction` | `auction-service` | `8002` | `auction-service:8002` | Auction CRUD, Lifecycle, Optimistic Locking |
| `bidvelocity-bidding` | `bidding-service` | `8003` | `bidding-service:8003` | Real-Time Bidding & Saga/Validation |
| `bidvelocity-payment` | `payment-service` | `8004` | `payment-service:8004` | Winner Settlement & Duplicate Payment Guard |
| `bidvelocity-gateway` | `api-gateway` | `8000` | `api-gateway:8000` | Edge Routing (`lb://`), JWT Filter, CORS |
| `bidvelocity-frontend` | `frontend` | `5173` | `frontend:80` | Nginx serving React SPA + `/gateway/` reverse proxy |

---

## A. Prerequisites and Installation

1. **Windows 10 / 11 (64-bit)** with virtualization enabled in BIOS/UEFI.
2. **WSL 2** enabled (run in Administrator PowerShell if not installed):
   ```powershell
   wsl --install
   ```
3. **Install Docker Desktop for Windows** from <https://www.docker.com/products/docker-desktop/>.
4. Start **Docker Desktop** and wait until the status bar says **Engine running**.
5. Verify Docker and Docker Compose in PowerShell:
   ```powershell
   docker --version
   docker compose version
   ```
6. **Configure Environment Variables (Required):**
   Open PowerShell in the project root folder (`BiddingVelocity Marketplace`) and create `.env` from `.env.example`:
   ```powershell
   Copy-Item .env.example .env
   notepad .env
   ```
   Replace `CHANGE_ME_STRONG_DB_PASSWORD` and `CHANGE_ME_MINIMUM_32_CHARACTER_JWT_SECRET_KEY` (at least 32 characters) in `.env`. Never commit `.env` to Git.

---

## B. Building All Docker Images

Build all 7 custom service images (`eureka-server`, `auth-service`, `auction-service`, `bidding-service`, `payment-service`, `api-gateway`, `frontend`) using each service's Maven Wrapper (`./mvnw`) or Vite build:

```powershell
docker compose build
```

To force a clean rebuild without Docker cache:

```powershell
docker compose build --no-cache
```

---

## C. Starting the Complete Application

Build (if needed) and start all 8 containers in the background with healthcheck-ordered startup:

```powershell
docker compose up --build -d
```

Wait 45–90 seconds for PostgreSQL, Eureka, the 4 microservices, API Gateway, and Frontend to become `healthy`.

Open in your browser:
- **React Frontend:** `http://localhost:5173`
- **API Gateway:** `http://localhost:8000`
- **Eureka Dashboard:** `http://localhost:8761`

---

## D. Checking Running Containers

```powershell
docker compose ps
```

All services should show status `Up` and `(healthy)` once initialization finishes.

Verify Eureka registered services in PowerShell:

```powershell
Invoke-RestMethod -Uri "http://localhost:8761/eureka/apps" -Headers @{ Accept = "application/json" } |
  Select-Object -ExpandProperty applications |
  Select-Object -ExpandProperty application |
  Select-Object name
```

---

## E. Viewing Logs

Stream logs from all containers:

```powershell
docker compose logs -f
```

View logs for a specific service (e.g., `api-gateway`, `auth-service`, `auction-service`, `bidding-service`, `payment-service`, `postgres`, `frontend`):

```powershell
docker compose logs -f api-gateway
docker compose logs -f auth-service
```

---

## F. Stopping the Application

Stop and remove containers while **preserving** the `pgdata` PostgreSQL volume and all database records:

```powershell
docker compose down
```

> **Safe Persistence Guarantee:** `docker compose down` does **NOT** delete the `pgdata` Docker volume. Your users, auctions, bids, and payments remain intact when you start the stack again.

> **WARNING — DESTRUCTIVE COMMAND:**  
> Never run `docker compose down -v` unless you intentionally want to **PERMANENTLY DELETE ALL POSTGRESQL DATABASES AND RECORDS**:
> ```powershell
> # DESTRUCTIVE: deletes pgdata volume and wipes all users, auctions, bids, and payments!
> docker compose down -v
> ```

---

## G. Restarting the Application

Restart all containers without rebuilding images:

```powershell
docker compose restart
```

Or bring containers back up after `docker compose down`:

```powershell
docker compose up -d
```

---

## H. Updating the Application After Code Changes

After editing backend Java code or frontend React code:

```powershell
docker compose up --build -d
```

To rebuild and restart only a single changed service (e.g. `frontend` or `auction-service`):

```powershell
docker compose up --build -d frontend
```

---

## I. Backing Up PostgreSQL Databases

Because `postgres` is kept internal to `bidvelocity-net` (no unnecessary host port exposure), run `pg_dump` inside the `bidvelocity-postgres` container.

Back up all 4 databases (`authdb`, `auctiondb`, `bidvelocity_bidding`, `bidvelocity_payment`) to a timestamped folder:

```powershell
$backupDir = ".\backups\$(Get-Date -Format 'yyyyMMdd-HHmmss')"
New-Item -ItemType Directory -Path $backupDir -Force | Out-Null

docker compose exec -T postgres pg_dump -U postgres -d authdb > "$backupDir\authdb.sql"
docker compose exec -T postgres pg_dump -U postgres -d auctiondb > "$backupDir\auctiondb.sql"
docker compose exec -T postgres pg_dump -U postgres -d bidvelocity_bidding > "$backupDir\bidvelocity_bidding.sql"
docker compose exec -T postgres pg_dump -U postgres -d bidvelocity_payment > "$backupDir\bidvelocity_payment.sql"

Write-Host "Backup saved to $backupDir" -ForegroundColor Green
```

---

## J. Restoring PostgreSQL Databases

> **Note:** Restoring overwrites/replays SQL into the target database. Back up current data first if needed.

Ensure `postgres` is running (`docker compose up -d postgres`), stop backend services briefly if restoring live schemas, then restore each SQL dump:

```powershell
$backupDir = ".\backups\YYYYMMDD-HHMMSS"   # Replace with your backup folder

docker compose stop auth-service auction-service bidding-service payment-service api-gateway

Get-Content "$backupDir\authdb.sql" -Raw | docker compose exec -T postgres psql -U postgres -d authdb
Get-Content "$backupDir\auctiondb.sql" -Raw | docker compose exec -T postgres psql -U postgres -d auctiondb
Get-Content "$backupDir\bidvelocity_bidding.sql" -Raw | docker compose exec -T postgres psql -U postgres -d bidvelocity_bidding
Get-Content "$backupDir\bidvelocity_payment.sql" -Raw | docker compose exec -T postgres psql -U postgres -d bidvelocity_payment

docker compose start auth-service auction-service bidding-service payment-service api-gateway
```

### Migrating Existing Non-Docker Local PostgreSQL Data into Docker

If you have demonstration auctions/users on a local PostgreSQL (`localhost:5433`) and want to copy them into Docker without deleting your local database:

```powershell
$env:PGPASSWORD = "root"
$pgDump = "C:\Program Files\PostgreSQL\18\bin\pg_dump.exe"
New-Item -ItemType Directory -Path ".\backups\local-export" -Force | Out-Null

& $pgDump -h localhost -p 5433 -U postgres -d authdb --clean --if-exists > ".\backups\local-export\authdb.sql"
& $pgDump -h localhost -p 5433 -U postgres -d auctiondb --clean --if-exists > ".\backups\local-export\auctiondb.sql"
& $pgDump -h localhost -p 5433 -U postgres -d bidvelocity_bidding --clean --if-exists > ".\backups\local-export\bidvelocity_bidding.sql"
& $pgDump -h localhost -p 5433 -U postgres -d bidvelocity_payment --clean --if-exists > ".\backups\local-export\bidvelocity_payment.sql"
```

Then restore those files using the Section J commands above.

---

## K. Running the Application on Another Computer

1. Copy the entire `BiddingVelocity Marketplace` project folder (or `git clone` the repository) to the new Windows computer.
   *(Optional: exclude `target/` and `frontend/node_modules/` when copying—Docker builds them cleanly inside containers.)*
2. Install **Docker Desktop** on the new computer and start it.
3. In the project root on the new computer:
   ```powershell
   Copy-Item .env.example .env
   notepad .env
   ```
   Set `POSTGRES_PASSWORD` and `JWT_SECRET`.
4. Start the entire platform with one command:
   ```powershell
   docker compose up --build -d
   ```
5. Verify with `docker compose ps` and open `http://localhost:5173`.
6. *(Optional)* To bring over existing database data, copy your `backups\<timestamp>` folder and run Section J.

---

## L. Accessing the Application from Another Device on the Same Wi-Fi Network

The Docker configuration avoids hardcoded `localhost` URLs in production:
- `frontend` builds with `VITE_API_URL=/gateway`, and Nginx proxies `/gateway/*` internally to `http://api-gateway:8000` over `bidvelocity-net`.
- `api-gateway` is also exposed on `0.0.0.0:8000` with configurable CORS (`CORS_ALLOWED_ORIGIN_PATTERNS=*` by default).

### Step 1: Find the Host Computer's Wi-Fi IP Address

Run on the Windows host running Docker:

```powershell
Get-NetIPAddress -AddressFamily IPv4 |
  Where-Object { $_.InterfaceAlias -match 'Wi-Fi|Ethernet' -and $_.IPAddress -notlike '169.254.*' } |
  Select-Object InterfaceAlias, IPAddress
```

Example output: `192.168.1.42`.

### Step 2: Set Your Windows Network Profile to Private & Open Windows Firewall

1. Ensure the Wi-Fi network is set to **Private** (Settings -> Network & internet -> Wi-Fi -> Network profile type -> **Private**).
2. Allow inbound TCP traffic on ports `5173` (Frontend) and `8000` (API Gateway) in **Windows Defender Firewall** (run in **Administrator PowerShell**):

   ```powershell
   New-NetFirewallRule -DisplayName "BidVelocity Frontend (5173)" -Direction Inbound -Protocol TCP -LocalPort 5173 -Action Allow -Profile Private
   New-NetFirewallRule -DisplayName "BidVelocity API Gateway (8000)" -Direction Inbound -Protocol TCP -LocalPort 8000 -Action Allow -Profile Private
   ```

   *(Optionally allow `8761` if you want another LAN device to view the Eureka dashboard.)*

### Step 3: Open from Another Device on the Same Wi-Fi

On a phone, tablet, or second laptop connected to the **same Wi-Fi** (not guest Wi-Fi with AP/client isolation enabled):
- **Frontend UI:** `http://<HOST_IP>:5173` (for example, `http://192.168.1.42:5173`)
- **Direct Gateway API:** `http://<HOST_IP>:8000` (for example, `http://192.168.1.42:8000/auctions`)

### Public Internet Access Notice

Running `docker compose up` on your laptop makes the app reachable **only on your local machine and same Wi-Fi/LAN**—it is **not** automatically reachable over the public internet. For public internet deployment you would additionally need:
1. Cloud hosting (e.g., AWS ECS/EC2, Azure VM/ACA, GCP Cloud Run/GCE) or a public static IP with router port forwarding.
2. A registered **domain name** and DNS `A` record pointing to the server/load balancer.
3. **HTTPS/TLS termination** (e.g., Let's Encrypt / Caddy / Traefik / Cloud Load Balancer) in front of Nginx and API Gateway.
4. Tightened `CORS_ALLOWED_ORIGIN_PATTERNS` (e.g., `https://bidvelocity.yourdomain.com`) and strong production secrets.

---

## M. Troubleshooting

| Symptom | Likely Cause | Fix |
|---|---|---|
| `Set POSTGRES_PASSWORD in .env` error | `.env` file was not created from `.env.example` | Run `Copy-Item .env.example .env`, set `POSTGRES_PASSWORD` and `JWT_SECRET`, then re-run `docker compose up -d`. |
| Port already in use (`Bind for 0.0.0.0:8000` / `5173` / `8761`) | Local non-Docker services are still running | Run `.\stop-services.ps1` or stop local processes on ports `8761, 8000-8004, 5173` before `docker compose up -d`. |
| `mvnw: not found` or `\r` error during build | Windows CRLF line endings | Dockerfiles run `sed -i 's/\r$//' mvnw && chmod +x mvnw` automatically. Ensure `.mvn/` and `mvnw` exist in each service directory. |
| Services start, then exit with `Connection refused` to `postgres` or `eureka-server` | Database or Eureka still warming up | Healthchecks handle startup ordering; inspect logs with `docker compose logs -f <service>` and check `docker compose ps`. |
| `401 Unauthorized` across services | Different `JWT_SECRET` values | Ensure `.env` has one shared `JWT_SECRET` (at least 32 chars) and recreate containers: `docker compose up -d --force-recreate`. |
| `No instances available` in API Gateway (`503`) | Microservices haven't finished Eureka heartbeat | Wait 15–30s after containers turn `healthy` and verify `http://localhost:8761` lists `AUTH-SERVICE`, `AUCTION-SERVICE`, `BIDDING-SERVICE`, `PAYMENT-SERVICE`. |
| Another Wi-Fi device times out opening `http://<HOST_IP>:5173` | Windows Firewall blocking `5173`, Public Wi-Fi profile, or Router AP isolation | Set Wi-Fi profile to Private, add Firewall rule (Section L), and disable AP/client isolation on the router. |
