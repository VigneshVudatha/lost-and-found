# Lost & Found — Java Web Application

Beginner-friendly **Lost & Found** web application being converted from Firebase to **Java 21, Jakarta Servlets (Apache Tomcat 10.1), JDBC, MySQL 8.x+, and Gradle (XML-free)**.

> **Current Stage:** **Phase 7 — Dockerized (Java 21 + Tomcat 10.1 + MySQL 8.4)**  
> - **Local Git Safety:** Tag `legacy-firebase` preserves the original Firebase static site (`960cbc8`); work is isolated on local branch `java-conversion`. Do **not** push `java-conversion` over `main` if Vercel auto-deploys from `main`.  
> - **Zero XML & Zero Firebase:** No `pom.xml`, no `web.xml`, no Firebase SDK — Servlets, Filters, and Listeners use Jakarta annotations.  
> - **Completed:** Authentication (`AuthServlet`), Item Management & Image Uploads (`ItemServlet`, `ImageServlet`), Claims & Rewards (`ClaimServlet`), static cache revalidation (`StaticCacheFilter`), and Docker Compose setup (`Dockerfile`, `compose.yaml`).

---

## Docker Compose Quickstart (Recommended)

Run the entire app (**Java 21 + Tomcat 10.1 + MySQL 8.4**) with isolated database and image storage.

### 1. Install Docker Desktop
Download and install **Docker Desktop** from https://www.docker.com/products/docker-desktop/ and make sure it is running.

### 2. Clone the Repository
```bash
git clone https://github.com/VigneshVudatha/lost-and-found.git
cd lost-and-found
```
*(If working on the conversion branch locally before merge, checkout `java-conversion`.)*

### 3. Create `.env` from `.env.example`
PowerShell (Windows):
```powershell
Copy-Item .env.example .env
```
macOS / Linux:
```bash
cp .env.example .env
```
Open `.env` and replace `CHANGE_ME_APP_PASSWORD` and `CHANGE_ME_ROOT_PASSWORD` with your own passwords. Keep `MYSQL_DATABASE=lost_and_found` to match `database/schema.sql`. If port `8080` is already busy on your machine (for example, a local Tomcat service), change `APP_PORT=8081`.

*(MySQL port `3306` is intentionally **not** exposed to the host by default — the app connects over Docker's private network using service name `mysql`.)*

### 4. Build and Start Containers
```bash
docker compose up --build -d
```
MySQL initializes `database/schema.sql` automatically on first run. Tomcat waits for MySQL to pass its healthcheck before starting.

### 5. Open the Application
- Web app: `http://localhost:8080/` *(or `http://localhost:<APP_PORT>/`)*
- Health check: `http://localhost:8080/api/health`

### 6. View Logs
```bash
docker compose logs -f
docker compose logs -f app
docker compose logs -f mysql
```

### 7. Stop Containers (Keeps All Data & Images)
```bash
docker compose down
```
Your MySQL database (`mysql_data` volume) and uploaded images (`uploads_data` volume) are preserved across restarts and rebuilds.

### 8. Reset Database & Uploaded Images (Deliberate Wipe Only)
> **Warning:** This permanently deletes all MySQL data and all uploaded images in your Docker volumes.
```bash
docker compose down -v
```
Next time you run `docker compose up --build -d`, `database/schema.sql` will re-initialize a fresh empty database.

---

## Technology Stack

- **Java:** 21 (compiled with `options.release = 21`)
- **Web Container:** Apache Tomcat 10.1 (Jakarta EE 10 / Servlet 6.0)
- **Servlet Namespace:** `jakarta.servlet.*` (`@WebServlet`, `@WebListener` annotations)
- **Build Tool:** Gradle `9.9.4` (Groovy DSL + Gradle Wrapper; zero XML)
- **Database Access:** JDBC (`com.mysql:mysql-connector-j:26.10.0`)
- **Database:** MySQL 8.x+ (`utf8mb4` / InnoDB)
- **Password Hashing:** jBCrypt (`org.mindrot:jbcrypt:0.4`, work factor `12`)
- **JSON Library:** Gson (`com.google.code.gson:gson:2.15.0`)
- **Frontend:** HTML, CSS, JavaScript (`src/main/webapp/`)
- **Architecture:** `Model + DAO + Servlet + JDBC`

---

## Project Structure

```text
lost-and-found/
├── build.gradle                        # Gradle build & dependencies (Groovy DSL)
├── settings.gradle                     # rootProject.name = 'lost-and-found'
├── gradlew / gradlew.bat               # Gradle 9.9.4 Wrapper scripts
├── gradle/wrapper/                     # Wrapper JAR & properties (SHA-256 pinned)
├── .gitignore
├── README.md
├── JAVA_CONVERSION_AUDIT.md            # Phase 1 audit report
├── GRADLE_MIGRATION_REPORT.md          # Phase 2.6 migration report
├── CONSOLIDATION_REPORT.md             # Consolidation verification report
├── PHASE_3_REPORT.md                   # Phase 3 database foundation report
├── database/
│   └── schema.sql                      # MySQL 8.x+ schema (users, items, claims)
└── src/
    └── main/
        ├── java/com/lostfound/
        │   ├── model/
        │   │   ├── User.java
        │   │   ├── Item.java
        │   │   └── Claim.java
        │   ├── dao/
        │   │   ├── UserDAO.java
        │   │   ├── ItemDAO.java
        │   │   └── ClaimDAO.java
        │   ├── servlet/
        │   │   └── HealthServlet.java  # @WebServlet("/api/health")
        │   └── util/
        │       └── DBConnection.java   # MySQL JDBC helper (no hardcoded secrets)
        ├── resources/
        │   └── db.properties.example   # Credential template (no real passwords)
        └── webapp/
            ├── index.html              # Original frontend (moved via git mv)
            ├── style.css               # Original frontend (moved via git mv)
            └── app.js                  # Original frontend (moved via git mv)
```

---

## Required Software

1. **JDK 21** (or JDK 25+, which compiles Java 21 bytecode via `options.release = 21`).
2. **MySQL Server 8.x+** (Community Server + MySQL CLI or Workbench).
3. **Apache Tomcat 10.1.x** (Tomcat 9 and older use `javax.servlet.*` and will **not** work).
4. **No global Gradle install required** — use the included `gradlew.bat` (Windows) or `./gradlew` (macOS/Linux).

---

## MySQL Database Setup (Phase 3)

### 1. Install MySQL 8.x+
Download **MySQL Community Server 8.x** (or 8.4 LTS) from https://dev.mysql.com/downloads/mysql/, complete the installer, note your `root` password, and ensure the Windows `MySQL80` (or equivalent) service is running.

### 2. Create the Database and Execute `database/schema.sql`
`database/schema.sql` creates the `lost_and_found` database (`utf8mb4`) and all three tables (`users`, `items`, `claims`).

Using PowerShell (replace `root` with your MySQL username):

```powershell
Get-Content database\schema.sql -Raw | mysql -u root -p
```

Or inside the MySQL shell:

```sql
SOURCE C:/Users/hp/Desktop/lost-and-found/database/schema.sql;
SHOW DATABASES LIKE 'lost_and_found';
USE lost_and_found;
SHOW TABLES;
```

Expected tables: `users`, `items`, `claims`.

### 3. Configure Database Credentials (No Hardcoded Passwords)
Create a dedicated local MySQL user (recommended over using `root`):

```sql
CREATE USER 'lostfound_app'@'localhost' IDENTIFIED BY 'CHANGE_THIS_PASSWORD';
GRANT SELECT, INSERT, UPDATE, DELETE ON lost_and_found.* TO 'lostfound_app'@'localhost';
FLUSH PRIVILEGES;
```

`DBConnection.java` reads credentials in this order:

1. **Environment variables:**
   ```powershell
   $env:DB_URL = "jdbc:mysql://localhost:3306/lost_and_found?useSSL=false&allowPublicKeyRetrieval=true&serverTimezone=UTC"
   $env:DB_USER = "lostfound_app"
   $env:DB_PASSWORD = "YOUR_PASSWORD"
   ```
2. **External properties file:** set `DB_CONFIG_FILE` (or `-Ddb.config.file=...`) pointing to a copy of `src/main/resources/db.properties.example`.
3. **Local classpath file:** copy `src/main/resources/db.properties.example` to `src/main/resources/db.properties` (**gitignored** — never commit real credentials).

### 4. Test Database Connectivity
First verify MySQL CLI access:

```powershell
mysql -u lostfound_app -p -D lost_and_found -e "SHOW TABLES; SELECT COUNT(*) AS users_count FROM users;"
```

Once Phase 4 servlets are added, JDBC connectivity can also be verified programmatically using `DBConnection.testConnection()` (returns `true` when `conn.isValid(5)` succeeds without exposing credentials).

---

## Build Instructions

From `C:\Users\hp\Desktop\lost-and-found`:

```powershell
.\gradlew.bat clean build
```

Generated WAR file:

```text
build\libs\lost-and-found.war
```

*(Note: If Java's HTTP client times out on Windows IPv6 when downloading dependencies, set `$env:JAVA_TOOL_OPTIONS='-Djava.net.preferIPv4Stack=true'` before running Gradle.)*

---

## Apache Tomcat 10.1 Setup & Local Run

1. Extract **Apache Tomcat 10.1.x** (e.g., `C:\apache-tomcat-10.1`).
2. Copy `build\libs\lost-and-found.war` into `C:\apache-tomcat-10.1\webapps\`.
3. Start Tomcat (`C:\apache-tomcat-10.1\bin\startup.bat`).
4. Verify:
   - Health endpoint: `http://localhost:8080/lost-and-found/api/health`
   - Baseline frontend: `http://localhost:8080/lost-and-found/`
5. Stop Tomcat (`C:\apache-tomcat-10.1\bin\shutdown.bat`).

---

## Authentication Endpoints (Phase 4)

All state-changing `POST` endpoints require `X-CSRF-Token` fetched from `GET /api/auth/me` (with `credentials: "same-origin"`).

| Method & Path | Purpose |
| :--- | :--- |
| `GET /api/auth/me` | Returns `{ authenticated, user, csrfToken }` (no password hash) |
| `POST /api/auth/register` | Registers `{ name, email, password }`, hashes with BCrypt, starts session |
| `POST /api/auth/login` | Verifies `{ email, password }`, regenerates session ID, rotates CSRF token |
| `POST /api/auth/logout` | Invalidates session and clears `JSESSIONID` cookie |

For HTTPS production deployment on Tomcat 10.1, set environment variable `COOKIE_SECURE=true` so `SessionConfigListener` marks session cookies as `Secure`.

## Firebase Removal Status

All Firebase dependencies (Authentication, Firestore, Storage, and hardcoded config) have been completely removed from the application source code (`src/` and `database/`). All features run on Java 21 + Jakarta Servlets + JDBC + MySQL.
