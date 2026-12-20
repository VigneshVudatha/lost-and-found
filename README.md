# Lost & Found — Java Web Application

A community **Lost & Found** web application migrated from Firebase to a lightweight, beginner-friendly **Java 21, Jakarta Servlet 6.0, JDBC, MySQL 8.4, Apache Tomcat 10.1, Gradle, and Docker Compose** stack.

> **Branch:** `java-conversion` (all Java + Docker work lives here; `main` and tag `legacy-firebase` preserve the original static Firebase site at `960cbc8`).
> **Architecture Highlights:** Zero XML (`@WebServlet`, `@WebFilter`, `@WebListener` — no `pom.xml`, no `web.xml`) and zero Firebase dependencies.

---

## 1. Project Overview & Features

Users can report lost or found items with map coordinates and photos, browse and search open listings, submit claims, and earn reward points when items are verified and resolved.

**Implemented features:**
- **User Authentication:** Registration (name, email, password, confirm-password check), login, logout, and persistent session state via `HttpSession`.
- **Lost & Found Item Reporting:** Authenticated submission of `LOST` or `FOUND` items with title, category, location text, contact number, description, required Leaflet/OpenStreetMap pin (`latitude`, `longitude`), and optional validated image upload.
- **Browsing, Filtering & Search:** List all `OPEN` items, filter by `LOST` / `FOUND`, fetch single item by ID, and search by title, category, location, or description (debounced backend search using SQL `LIKE`).
- **Safe Image Hosting:** Uploaded images are validated (MIME type + magic bytes, max 5 MB), renamed to UUIDs, stored outside the WAR, and streamed via `/api/images/{uuid}.{ext}`.
- **Interactive Maps & Helpers:** Leaflet `1.9.4` + OpenStreetMap picker and mini-maps, Haversine distance calculation, relative timestamps (`timeAgo`), and toast notifications.
- **Claims & Approval Workflow:** Claim submission (blocks self-claims, closed items, and duplicates), owner-only **View Claims** panel with **Approve** and **Reject** actions, automatic item resolution (`RESOLVED`), and transactional **`+10` reward points**.
- **Privacy & Security:** Reporter phone numbers are visible only to authenticated users; user emails and password hashes are never exposed in public item or claim responses.

---

## 2. Technology Stack & Versions

| Layer | Technology | Version |
| :--- | :--- | :--- |
| **Language** | Java (compiled with `options.release = 21`) | `21` |
| **Servlet API** | Jakarta Servlet API (`providedCompile`) | `6.0.0` |
| **Web Container** | Apache Tomcat | `10.1` |
| **Build Tool** | Gradle (Groovy DSL + Gradle Wrapper) | `9.9.4` |
| **Database** | MySQL (`InnoDB`, `utf8mb4`) | `8.4` (8.x+) |
| **JDBC Driver** | MySQL Connector/J (`com.mysql:mysql-connector-j`) | `26.10.0` |
| **Password Hashing** | jBCrypt (`org.mindrot:jbcrypt`, work factor `12`) | `0.4` |
| **JSON** | Gson (`com.google.code.gson:gson`) | `2.15.0` |
| **Frontend** | HTML5, CSS3, Vanilla JavaScript (ES Modules) | — |
| **Maps** | Leaflet + OpenStreetMap tiles (CDN in browser) | `1.9.4` |
| **Containerization** | Docker (multi-stage) + Docker Compose | — |

---

## 3. Architecture Overview & Request Flow

Pattern: **`Model + DAO + Servlet + JDBC`** (no Spring Boot, Hibernate, JPA, or JWT).

```text
Browser (index.html, style.css, app.js + Leaflet)
   │  Relative fetch() calls + JSESSIONID cookie + X-CSRF-Token header
   ▼
Apache Tomcat 10.1 (Jakarta Servlet 6.0)
   ├── StaticCacheFilter (@WebFilter) ──► Cache-Control: no-cache, must-revalidate
   ├── SessionConfigListener (@WebListener) ──► HttpOnly, SameSite=Lax, optional Secure
   └── Servlets (@WebServlet)
         ├── HealthServlet  (/api/health)
         ├── AuthServlet    (/api/auth/register, /login, /logout, /me)
         ├── ItemServlet    (/api/items)  ──► UploadUtil ──► External disk dir
         ├── ImageServlet   (/api/images/*) ◄────────────────────┘
         └── ClaimServlet   (/api/claims, /approve, /reject)
               │
               ▼
         DAOs (PreparedStatement + try-with-resources + transactions)
         ├── UserDAO   ──► users
         ├── ItemDAO   ──► items
         └── ClaimDAO  ──► claims (atomic approval + reward transaction)
               │
               ▼
         DBConnection.java ──► JDBC ──► MySQL 8.4 (lost_and_found)
```

- All frontend API paths are relative (`api/...`), so the app works identically whether deployed as `ROOT.war` (`http://localhost:8080/`) or `lost-and-found.war` (`http://localhost:8080/lost-and-found/`).

---

## 4. Project Folder Structure

```text
lost-and-found/
├── Dockerfile                          # Multi-stage Java 21 Gradle build -> Tomcat 10.1 (ROOT.war)
├── compose.yaml                        # app + mysql:8.4 services, healthchecks, named volumes
├── .dockerignore                       # Excludes secrets, .git, build/, .gradle/, docs
├── .env.example                        # Safe Docker environment template (copy to .env)
├── .gitignore                          # Ignores .env, db.properties, build/, .gradle/, IDE files
├── build.gradle                        # Groovy DSL build config (WAR packaging, Java 21)
├── settings.gradle                     # rootProject.name = 'lost-and-found'
├── gradlew / gradlew.bat               # Gradle 9.9.4 Wrapper (gradlew has mode 100755)
├── gradle/wrapper/                     # Wrapper JAR and properties (SHA-256 pinned)
├── README.md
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
        │   │   ├── HealthServlet.java
        │   │   ├── AuthServlet.java
        │   │   ├── ItemServlet.java
        │   │   ├── ImageServlet.java
        │   │   └── ClaimServlet.java
        │   └── util/
        │       ├── DBConnection.java
        │       ├── PasswordUtil.java
        │       ├── CsrfUtil.java
        │       ├── SessionConfigListener.java
        │       ├── StaticCacheFilter.java
        │       └── UploadUtil.java
        ├── resources/
        │   └── db.properties.example   # Local JDBC credential template
        └── webapp/
            ├── index.html              # Single-page UI shell (loads app.js?v=6)
            ├── style.css               # Responsive styles and form/card rules
            └── app.js                  # Java API client, Leaflet maps, safe DOM rendering
```

---

## 5. Database Schema (`database/schema.sql`)

Database name: **`lost_and_found`** (`InnoDB`, `utf8mb4` / `utf8mb4_unicode_ci`).

| Table | Key Columns | Constraints & Indexes |
| :--- | :--- | :--- |
| **`users`** | `id`, `name`, `email`, `password_hash`, `points` (default `0`), `created_at` | PK `id`, `UNIQUE (email)`, `CHECK (points >= 0)` |
| **`items`** | `id`, `user_id`, `title`, `description`, `item_type` (`LOST`/`FOUND`), `category`, `location`, `contact`, `latitude`, `longitude`, `image_path`, `status` (`OPEN`/`CLAIMED`/`RESOLVED`, default `OPEN`), `created_at` | PK `id`, FK `user_id -> users(id) ON DELETE CASCADE`, WGS-84 `CHECK` bounds on `latitude` (`[-90, 90]`) & `longitude` (`[-180, 180]`), indexes on `user_id`, `(item_type, status, created_at)`, `category` |
| **`claims`** | `id`, `item_id`, `claimant_id`, `status` (`PENDING`/`APPROVED`/`REJECTED`, default `PENDING`), `created_at`, `updated_at`, virtual `active_flag`, virtual `approved_flag` | PK `id`, FKs `item_id -> items(id)` & `claimant_id -> users(id)` (`ON DELETE CASCADE`), `UNIQUE (item_id, claimant_id, active_flag)` (blocks duplicate active claims while allowing re-claims after rejection), `UNIQUE (item_id, approved_flag)` (guarantees at most one `APPROVED` claim per item) |

> **Why `VIRTUAL` generated columns?** Referencing only `status` in `VIRTUAL` columns avoids MySQL InnoDB `ERROR 1215` caused by `STORED` generated columns combined with `ON DELETE CASCADE` foreign keys.

---

## 6. Authentication & Session Security

- **Password Hashing (`PasswordUtil.java`):** BCrypt (`jBCrypt 0.4`, work factor **`12`**), per-user random salt, 72-byte UTF-8 max length check, dummy hash check on unknown emails to reduce timing leaks.
- **Session Management (`AuthServlet.java`, `SessionConfigListener.java`):**
  - Stores only `userId` (`Long`) in `HttpSession` — client-supplied `id`, `points`, or `role` values are ignored.
  - Calls `req.changeSessionId()` after successful registration and login to prevent session fixation.
  - Cookies configured programmatically (zero XML): `HttpOnly=true`, `SameSite=Lax`, dynamic context path, 30-minute idle timeout, and `Secure=true` when `COOKIE_SECURE=true`.
  - Logout invalidates the server session and expires the `JSESSIONID` cookie (`Max-Age=0`).
- **CSRF Protection (`CsrfUtil.java`):**
  - Session-bound 32-byte `SecureRandom` synchronizer token issued by `GET /api/auth/me` and rotated on login/registration.
  - Every state-changing `POST` endpoint requires the matching `X-CSRF-Token` header (compared in constant time with `MessageDigest.isEqual`).
- **Error Hygiene:** Generic login failure message (`"Invalid email or password."`), `Cache-Control: no-store` on API responses, and sanitized servlet logs (`message`, `SQLState`, `ErrorCode`, cause class name only — never passwords or credentials).

---

## 7. Item Creation, Image Uploads & Search/Filtering

- **Item Creation (`POST /api/items`):** Requires authenticated session (`401`) and valid `X-CSRF-Token` (`403`). Accepts `multipart/form-data` (for optional image uploads) or `application/json`. Server validates `itemType` (`LOST`/`FOUND`), title (2–150), category (2–100), location (2–255), contact (5–50), description (max 2000), and coordinates (`lat` in `[-90, 90]`, `lng` in `[-180, 180]`). Owner `user_id` comes strictly from `HttpSession`; `status` is always forced to `OPEN`.
- **Image Uploads (`UploadUtil.java` + `ImageServlet.java`):**
  - Stored outside the WAR in `UPLOAD_DIR` (defaults to `<user.home>/lost-and-found-uploads`).
  - Max size: **5 MB** (`@MultipartConfig` max file 5 MB / max request 7 MB).
  - Allowed formats: **JPEG, PNG, WebP, GIF**, verified by both declared MIME type **and** file magic bytes.
  - Original filenames are discarded and replaced with UUID filenames matching `^[a-f0-9-]{36}\.(jpg|png|webp|gif)$` to prevent path traversal.
  - Failed DB inserts delete the saved file to avoid orphans; images are served with `X-Content-Type-Options: nosniff`.
- **Listing, Filtering & Search (`GET /api/items`):**
  - Returns `OPEN` items newest-first; supports `?type=LOST|FOUND`, `?q=<keyword>` (escaped `LIKE` across `title`, `category`, `location`, `description` via `ItemDAO.findOpenItems`), and `?id=<id>` (returns a single item regardless of status).
  - Frontend uses `document.createElement()` + `textContent` + `addEventListener()` to prevent stored XSS. Reporter `contact` is returned only when authenticated.

---

## 8. Claim Approval/Rejection & Reward-Point Transaction Logic

Implemented in `ClaimServlet.java` delegating strictly to `ClaimDAO.java`:

- **Claim creation (`ClaimDAO.createClaim`):** Atomic `INSERT ... SELECT` enforces that the item exists, is `OPEN`, and does not belong to the claimant (blocks self-claims). DB unique index blocks duplicate active claims (mapped to `409 Conflict`).
- **Owner-only access:** Only `items.user_id` can view pending claims (`GET /api/claims?itemId={id}`), approve (`POST /api/claims/approve`), or reject (`POST /api/claims/reject`).
- **Reward-point rules (`ClaimDAO.REWARD_POINTS = 10`):**
  - **`LOST` item approved:** the **claimant** (finder) receives **`+10` points**.
  - **`FOUND` item approved:** the original **item poster** (finder) receives **`+10` points**.
  - **Rejected claim:** status becomes `REJECTED`, **`0` points** awarded; claimant may submit a new claim later if the item is still `OPEN`.
- **Transactional concurrency safety (`ClaimDAO.approveClaim`):**
  1. Looks up `item_id` for `claimId`.
  2. Locks the parent `items` row **first** (`FOR UPDATE`).
  3. Locks the target `claims` row second (`FOR UPDATE`). *(Strict `items -> claims` lock ordering prevents InnoDB deadlocks under concurrent approvals.)*
  4. Verifies ownership, `OPEN` item status, `PENDING` claim status, and non-self-claim; derives `rewardUserId` from `items.item_type`.
  5. Approves this claim, rejects competing `PENDING` claims on the same item, sets item `status = 'RESOLVED'`, and increments `users.points` by `10`.
  6. Commits once — or rolls back everything on any failure.

---

## 9. Complete API Endpoint Reference

Verified directly against `@WebServlet` annotations in `src/main/java/com/lostfound/servlet/`. Base path is `/` for Docker `ROOT.war` or `/lost-and-found/` when deployed locally as `lost-and-found.war`.

| Servlet | Method & Path | Auth / CSRF | Description | Status Codes |
| :--- | :--- | :--- | :--- | :--- |
| `HealthServlet` | `GET /api/health` | Public | Returns `{ status, service, timestamp }` (no DB or internal details) | `200` |
| `AuthServlet` | `GET /api/auth/me` | Public | Returns `{ authenticated, user, csrfToken }` (issues session CSRF token) | `200`, `500` |
| `AuthServlet` | `POST /api/auth/register` | CSRF | Body `{ name, email, password }`; creates user (`points: 0`), rotates session ID & CSRF | `201`, `400`, `403`, `409`, `413`, `500` |
| `AuthServlet` | `POST /api/auth/login` | CSRF | Body `{ email, password }`; BCrypt verify, rotates session ID & CSRF | `200`, `400`, `401`, `403`, `413`, `500` |
| `AuthServlet` | `POST /api/auth/logout` | CSRF | Invalidates session and clears `JSESSIONID` cookie | `200`, `403` |
| `ItemServlet` | `GET /api/items` | Public* | List all `OPEN` items (`?type=LOST\|FOUND`, `?q=<keyword>`) or fetch one (`?id=<id>`) | `200`, `400`, `404`, `500` |
| `ItemServlet` | `POST /api/items` | Session + CSRF | Create `LOST`/`FOUND` item (`multipart/form-data` with optional `image`, or JSON) | `201`, `400`, `401`, `403`, `413`, `500` |
| `ImageServlet` | `GET /api/images/{uuid}.{ext}` | Public | Streams validated uploaded image (`jpg`, `png`, `webp`, `gif`) | `200`, `400`, `404` |
| `ClaimServlet` | `GET /api/claims?itemId={id}` | Session (owner) | Lists `PENDING` claims for an item (`claimantName` only; no emails/hashes) | `200`, `400`, `401`, `403`, `404`, `500` |
| `ClaimServlet` | `GET /api/claims?mine=true` | Session | Lists claims submitted by the logged-in user (with item title/type/status) | `200`, `401`, `500` |
| `ClaimServlet` | `POST /api/claims` | Session + CSRF | Body `{ itemId }`; creates `PENDING` claim (no self-claim, no duplicates, `OPEN` only) | `201`, `400`, `401`, `403`, `404`, `409`, `413`, `500` |
| `ClaimServlet` | `POST /api/claims/approve` | Session (owner) + CSRF | Body `{ claimId }`; approves atomically, resolves item, awards `+10` points | `200`, `400`, `401`, `403`, `404`, `409`, `413`, `500` |
| `ClaimServlet` | `POST /api/claims/reject` | Session (owner) + CSRF | Body `{ claimId }`; rejects `PENDING` claim (`0` points) | `200`, `400`, `401`, `403`, `404`, `409`, `413`, `500` |

*\*`GET /api/items` hides `contact` phone numbers (`contact: null`, `contactVisible: false`) for unauthenticated requests.*

---

## 10. Environment Variables & Configuration

Never commit `.env`, `db.properties`, `src/main/resources/db.properties`, or `lost-and-found-db.properties` (all are listed in `.gitignore` and `.dockerignore`).

### Application Runtime Variables (Java / Tomcat)

| Variable | Used In | Default / Notes |
| :--- | :--- | :--- |
| `DB_URL` | `DBConnection.java` | JDBC URL (highest priority; overrides properties files) |
| `DB_USER` | `DBConnection.java` | MySQL username |
| `DB_PASSWORD` | `DBConnection.java` | MySQL password |
| `DB_CONFIG_FILE` | `DBConnection.java` | Optional path to external `db.properties` (also supports JVM `-Ddb.config.file=...`) |
| `UPLOAD_DIR` | `UploadUtil.java` | Defaults to `<user.home>/lost-and-found-uploads` (also supports `-Dupload.dir=...`); Docker sets `/app/uploads` |
| `COOKIE_SECURE` | `SessionConfigListener.java`, `AuthServlet.java` | `false` (leave `false` for local HTTP; set `true` only over HTTPS) |

`DBConnection.java` credential resolution order: **(1)** `DB_URL`/`DB_USER`/`DB_PASSWORD` env vars → **(2)** `DB_CONFIG_FILE` / `-Ddb.config.file` → **(3)** optional gitignored classpath `db.properties` (template: `src/main/resources/db.properties.example`).

### Docker Compose Variables (`.env.example` → `.env`)

| Variable | Default in `.env.example` | Purpose |
| :--- | :--- | :--- |
| `MYSQL_DATABASE` | `lost_and_found` | Keep as `lost_and_found` to match `database/schema.sql` |
| `MYSQL_USER` | `lostfound_app` | App DB user created by MySQL on first boot |
| `MYSQL_PASSWORD` | `CHANGE_ME_APP_PASSWORD` | Required password for `MYSQL_USER` (replace in `.env`) |
| `MYSQL_ROOT_PASSWORD` | `CHANGE_ME_ROOT_PASSWORD` | Required MySQL root password for init & healthcheck (replace in `.env`) |
| `APP_PORT` | `8080` | Host port mapped to container port `8080` (`http://localhost:<APP_PORT>/`) |
| `COOKIE_SECURE` | `false` | Leave `false` for local HTTP; `true` only behind HTTPS |

---

## 11. Local Development Setup (Gradle + MySQL + Tomcat 10.1)

**Prerequisites:** JDK 21 (or JDK 25+, compiling with `options.release = 21`), MySQL Server 8.x+, and Apache Tomcat 10.1.x. No global Gradle install is needed (`gradlew.bat` / `./gradlew` included).

1. **Initialize MySQL database:**
   ```powershell
   Get-Content database\schema.sql -Raw | mysql -u root -p
   ```
   Create a dedicated local MySQL user:
   ```sql
   CREATE USER 'lostfound_app'@'localhost' IDENTIFIED BY 'YOUR_STRONG_PASSWORD';
   GRANT SELECT, INSERT, UPDATE, DELETE ON lost_and_found.* TO 'lostfound_app'@'localhost';
   FLUSH PRIVILEGES;
   ```
2. **Configure DB credentials (pick one):**
   - Set environment variables `DB_URL`, `DB_USER`, and `DB_PASSWORD`, **or**
   - Copy `src/main/resources/db.properties.example` to an external location (e.g., `C:\ProgramData\lost-and-found\db.properties`) and set Machine env var `DB_CONFIG_FILE`. *(Avoid placing it inside restricted user profile folders when Tomcat runs as `NT AUTHORITY\LocalService`.)*
3. **Build the WAR:**
   ```powershell
   .\gradlew.bat clean build
   ```
   Output: `build\libs\lost-and-found.war`
4. **Deploy to Tomcat 10.1:**
   Copy `build\libs\lost-and-found.war` into Tomcat's `webapps\` folder and start/restart Tomcat (for Windows service: `Stop-Service Tomcat10`, replace WAR & exploded folder, `Start-Service Tomcat10`).
5. **Open locally:**
   - App: `http://localhost:8080/lost-and-found/`
   - Health check: `http://localhost:8080/lost-and-found/api/health`

---

## 12. Docker Compose Setup & Persistent Volumes

Run the full stack (**Java 21 + Tomcat 10.1 + MySQL 8.4**) without installing Java, Gradle, Tomcat, or MySQL locally.

1. **Install & start Docker Desktop:** https://www.docker.com/products/docker-desktop/
2. **Clone and switch to `java-conversion`:**
   ```bash
   git clone https://github.com/VigneshVudatha/lost-and-found.git
   cd lost-and-found
   git checkout java-conversion
   ```
3. **Create `.env` from `.env.example`:**
   - PowerShell: `Copy-Item .env.example .env`
   - macOS/Linux: `cp .env.example .env`
   Replace `CHANGE_ME_APP_PASSWORD` and `CHANGE_ME_ROOT_PASSWORD`. Keep `MYSQL_DATABASE=lost_and_found`. If port `8080` is busy, set `APP_PORT=8081`.
4. **Validate and start:**
   ```bash
   docker compose config --quiet
   docker compose up --build -d
   docker compose ps
   ```
   - `app` is deployed as `ROOT.war` → **`http://localhost:8080/`** *(or `http://localhost:<APP_PORT>/`)*
   - Health check → **`http://localhost:8080/api/health`**
   - `mysql` port `3306` is **not** exposed to the host; `app` connects via service hostname `mysql`.
   - `app` waits until `mysql` passes its `mysqladmin ping` healthcheck.
5. **View logs:**
   ```bash
   docker compose logs -f
   docker compose logs -f app
   docker compose logs -f mysql
   ```
6. **Stop containers safely (keeps database & images):**
   ```bash
   docker compose down
   ```
7. **Persistent volumes:**
   - `mysql_data` → `/var/lib/mysql` (MySQL data; `database/schema.sql` runs once when empty)
   - `uploads_data` → `/app/uploads` (uploaded item images)
8. **Deliberate full reset (permanently deletes ALL database data and uploaded images):**
   ```bash
   docker compose down -v
   ```

---

## 13. Troubleshooting

| Problem | Cause & Fix |
| :--- | :--- |
| **`Port 8080 already in use`** | Stop local Windows `Tomcat10` service (`Stop-Service Tomcat10`), or set `APP_PORT=8081` in `.env` for Docker. |
| **`SQLState=28000, ErrorCode=1045`** | Invalid MySQL username/password in `DB_USER`/`DB_PASSWORD` or `db.properties`. Verify credentials with `mysql -u <user> -p -D lost_and_found`. |
| **`Database configuration file missing` or `unreadable`** | Windows `Tomcat10` runs as `NT AUTHORITY\LocalService`, which may lack access to user profile folders (`C:\Users\<you>\Desktop\`). Place `db.properties` in a neutral folder and grant read permission to `LOCAL SERVICE`, or use env vars. |
| **Stale JavaScript / old errors in browser** | `StaticCacheFilter` sets `Cache-Control: no-cache, must-revalidate` and `build.gradle` enables `preserveFileTimestamps = true`. If an old tab stays open in memory, close that tab and open `http://localhost:8080/` in a new tab or Incognito window. |
| **Gradle download timeout on Windows** | Run `$env:JAVA_TOOL_OPTIONS='-Djava.net.preferIPv4Stack=true'` before `.\gradlew.bat clean build`. |
| **Docker Compose fails: `Set MYSQL_PASSWORD in .env`** | Copy `.env.example` to `.env` and fill in both password values. |
| **`gradlew: Permission denied` on Linux/Docker** | `gradlew` is tracked with mode `100755` and `Dockerfile` runs `chmod +x gradlew`. If running manually on Linux/macOS, execute `chmod +x gradlew`. |
| **Map tiles or fonts don't load** | Leaflet, OpenStreetMap tiles, and Google Fonts (`Inter`) load in your browser and require internet access. |
| **Uploaded images vanish after manual WAR redeploy** | Ensure `UPLOAD_DIR` points outside Tomcat's `webapps/` folder (in Docker, `uploads_data` persists `/app/uploads`). |

---

## 14. Current Limitations & Future Improvements

**Known limitations:**
- **No automated JUnit / integration tests** in `src/test/` yet (`./gradlew test` currently has no test sources).
- **Docker runtime not yet verified on this host** (Docker Desktop is not installed on the original audit machine; run `docker compose up --build -d` on a Docker-enabled host before merging into `main`).
- **No UI yet** for `GET /api/claims?mine=true` ("My Claims") or owner item edit/delete (`ItemDAO.deleteByIdAndUserId` exists but is not exposed by `ItemServlet`).
- **Unbounded listings:** `GET /api/items` returns all `OPEN` rows without pagination (`LIMIT`/`OFFSET`).
- **No connection pool:** `DBConnection` opens a direct JDBC connection per DAO call (fine for local/demo use, not tuned for high concurrency).
- **No rate limiting, password reset, email verification, or admin panel.**
- **Production container hardening pending:** `tomcat:10.1-jdk21-temurin` runs as `root` by default; Leaflet CDN tags lack SRI hashes; `COOKIE_SECURE=true` requires an HTTPS reverse proxy; optional `MYSQL_PWD` tweak can silence the `mysqladmin` CLI warning.
- **Per-card Leaflet mini-maps** can slow scrolling if many items are listed simultaneously.

---

## 15. GitHub Branch Information

- **Repository:** `https://github.com/VigneshVudatha/lost-and-found.git`
- **Active Java + Docker branch:** **`java-conversion`**
  ```bash
  git clone https://github.com/VigneshVudatha/lost-and-found.git
  cd lost-and-found
  git checkout java-conversion
  ```
- **Legacy Firebase baseline:** Preserved untouched on branch **`main`** and Git tag **`legacy-firebase`** (`960cbc8`). Do not merge `java-conversion` into `main` until Docker Compose runtime testing is complete and you are ready to replace the legacy static deployment.
