# MISSY TO-DO — Gamified & Collaborative Task Manager

**CS 213 Database Management System — SA 3 SUBMISSION**
*By Mark Joshua A. Ihalas (BSCS DS – 2)*

MISSY TO-DO is a 3-tier Client–Server productivity and database application built with a **Java 17 Swing** desktop client, a **Javalin 6.7.0** REST backend, and a **15-table Third Normal Form (3NF) PostgreSQL** database. It turns task management into a gamified workflow featuring expandable mini-task checklists, atomic points & streaks, concurrency-safe limited-stock gacha capsules, focus lock-in sessions, collaborative projects with `LEADER`/`MEMBER` RBAC, and admin SQL operational reports.

## Sample / Demo Accounts

On server startup, if the `users` table is empty, `AuthService.seedDemoAccountsIfEmpty()` automatically creates three demo accounts:

| Role | Username | Password | Capabilities |
| :--- | :--- | :--- | :--- |
| `MEMBER` | `member` | `member123` | Personal tasks, mini-tasks, gacha pulls, collaborative projects |
| `MEMBER` | `member2` | `member123` | Second member account for testing collaborative projects & concurrency |
| `ADMIN` | `admin` | `admin123` | User management, gacha stock & cosmetics, analytics, audit logs, 3 SQL reports |

*(You can also register a brand-new `MEMBER` account directly from the Login screen.)*

---

## Method 1: Run the Standalone Windows `.exe` (Zero Setup — Fastest Method)

For testing the app immediately**without installing Java, Maven, or PostgreSQL**:

1. Open the **`dist\MISSY-TODO\`** folder (or extract the distributed `MISSY-TODO` zip).
2. Double-click **`MISSY-TODO.exe`**.
   > **Important:** Keep `MISSY-TODO.exe` together with its sibling `app\` and `runtime\` folders inside `dist\MISSY-TODO\` — the embedded Java runtime lives there.
3. Log in with any sample account above (`member` / `member123`, `admin` / `admin123`). Can also create a new account by Registering to create a fresh environment.

- **How it connects:** By default, `MISSY-TODO.exe` connects directly to the live cloud server on Render (`https://missy-to-do-list-for-procrastinators.onrender.com`), backed by Supabase PostgreSQL.
- **Cold-start note:** Because Render's free instance sleeps after 15 minutes of inactivity, the very first request after an idle period may take **30–50 seconds** to wake up.
- **Rebuilding the `.exe`:** Run `build-exe.bat` (requires JDK 17+ with `jpackage` and Maven). It shades `client/` and outputs a fresh portable bundle to `dist\MISSY-TODO\MISSY-TODO.exe`.

---

## Local Database & Configuration Setup (For Local Runs & `mvn test`)

If you want to run the server locally or execute the automated JUnit 5 test suite (`mvn test`), set up a local PostgreSQL database once:

### Prerequisites
- **Java 17** (JDK 17+, tested on Eclipse Temurin `17.0.18`)
- **Apache Maven 3.9+**
- **PostgreSQL** (`15`–`19`, running on `localhost:5432`)

### 1. Create the Database & Least-Privilege Role (`missyapp`)
Open `psql` or pgAdmin Query Tool connected as the `postgres` superuser and run:
```sql
CREATE DATABASE missydb;
CREATE ROLE missyapp WITH LOGIN PASSWORD 'YOUR_MISSYAPP_PASSWORD';
```

### 2. Load the 15-Table Schema & Seed Data
Run `sql/schema.sql` against `missydb`:
```powershell
psql -U postgres -d missydb -f sql/schema.sql
```
*(If adding collaborative projects onto an older Stage 2 database without resetting data, run `sql/migrations/add-collab-proj.sql` instead.)*

`sql/schema.sql` creates all 15 tables, constraints, indexes, initial gacha banners/cosmetics, static `MEMBER`/`ADMIN` roles, and grants strictly `SELECT, INSERT, UPDATE, DELETE` privileges on tables (plus sequence usage) to `missyapp`.

### 3. Configure Database Credentials
Copy `config.properties.example` to `config.properties` in the project root:
```powershell
Copy-Item config.properties.example config.properties
```
Edit `config.properties`:
```properties
db.url=jdbc:postgresql://localhost:5432/missydb
db.user=missyapp
db.password=YOUR_MISSYAPP_PASSWORD
server.port=7070
```
> **Environment variable alternative (used in Docker / Render):** `Database.java` also reads `MISSY_DB_URL`, `MISSY_DB_USER`, `MISSY_DB_PASSWORD`, and `PORT` (or `MISSY_SERVER_PORT`). When set, they override `config.properties`.

---

## Method 2: Run Locally via One-Click Batch Scripts (Windows)

Once your local PostgreSQL setup is complete, use the launcher scripts in the repository root:

- **Start Server + Client (`start-missy.bat`):**  
  Stops any stale server on port `7070`, compiles both modules, starts the local Javalin server minimized in the background, waits for `http://localhost:7070/api/health`, and launches the Swing client pointed at `http://localhost:7070`.
- **Open a Second Client (`open-second-client.bat`):**  
  Opens an extra Swing client window with `--fresh` (bypassing any saved Remember-Me token) so you can log in simultaneously as `member` and `member2` to test **Collaborative Projects** and **row-locked task claiming** side-by-side.
- **Stop Local Server (`stop-missy.bat`):**  
  Terminates the background server listening on port `7070`.

---

## Method 3: Run via Maven CLI

From the project root directory (`MISSY THE TO-DO`):

### 1. Start the Backend Server
```powershell
mvn -pl server exec:java
```
*(Or build and run the shaded fat JAR directly:)*
```powershell
mvn -pl server package -DskipTests
java -jar server/target/missy-server-2.0.0-SNAPSHOT.jar
```

### 2. Start the Swing Client (in a second terminal)
- **Connect to your local server (`localhost:7070`):**
  ```powershell
  $env:MISSY_API_URL="http://localhost:7070"
  mvn -pl client exec:java
  ```
- **Connect to the live cloud server on Render (default when `MISSY_API_URL` is unset):**
  ```powershell
  mvn -pl client exec:java
  ```
- **Force a fresh login screen (ignore saved Remember-Me session):**
  ```powershell
  mvn -pl client exec:java "-Dexec.args=--fresh"
  ```

---

## Running the Automated Test Suite

Run all 11 JUnit 5 integration tests against your configured PostgreSQL database:
```powershell
mvn test
```
*(Or `mvn clean test` / `mvn clean package` to compile from scratch and build shaded JARs.)*

| Test Suite | Tests | Coverage |
| :--- | :---: | :--- |
| `PathARubricTest` | 6 | Search & filter (`TC-01`), unique constraint `409` (`TC-02`), auth/logout & admin user deactivation (`TC-03`/`SEC-01`), 3 SQL operational reports (`TC-08`/`09`/`10`), audit trail (`TC-12`), mini-tasks CRUD & ownership isolation |
| `PathBProjectTest` | 3 | Leader-only project RBAC `403`, 2-thread concurrent `OPEN` project task claiming (`CountDownLatch`), project task completion point award & leadership transfer |
| `Stage2TransactionTest` | 2 | Atomic task completion commit & mid-transaction rollback (`TC-05`/`TC-06`), 2-thread concurrent gacha pull on stock `1` (`TC-07`) |
| **Total** | **11** | **All 11 pass (`0` failures, `0` errors)** |

---

## Repository Structure

```text
MISSY THE TO-DO/
├── pom.xml                       # Multi-module Maven parent (missy-parent)
├── Dockerfile                    # Multi-stage Docker build for Render deployment
├── config.properties.example     # Local PostgreSQL & port configuration template
├── start-missy.bat               # One-click local compile + server + client launcher
├── open-second-client.bat        # Launch a second --fresh Swing client for collaboration
├── stop-missy.bat                # Stop local background server on port 7070
├── build-exe.bat                 # Package standalone dist/MISSY-TODO/MISSY-TODO.exe
├── sql/
│   ├── schema.sql                # Full 15-table 3NF PostgreSQL DDL, indexes, seed data & grants
│   └── migrations/
│       └── add-collab-proj.sql   # Additive migration for Path B collaborative projects
├── docs/
│   └── erds/                     # Crow's Foot Conceptual, Logical & Physical ERDs (.png & .svg)
├── dist/
│   └── MISSY-TODO/               # Portable Windows app bundle (MISSY-TODO.exe + runtime)
├── server/                       # Javalin 6.7.0 REST API, services, JDBC repos & JUnit 5 tests
└── client/                       # Java 17 Swing desktop UI, HTTP ApiClient & EventBus
```
