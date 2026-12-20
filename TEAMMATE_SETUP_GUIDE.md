# Lost & Found — Teammate Setup Guide (Windows + Docker Desktop)

Welcome! This step-by-step guide helps you clone, configure, and run the **Lost & Found** Java web application completely on your own computer using **Docker Desktop**.

You do **not** need the project owner's `.env` file or database passwords — Docker gives you your own completely independent MySQL database and image storage.

---

## 1. Project Introduction & Features

**Lost & Found** is a full-stack community web app built with **Java 21, Jakarta Servlets (Apache Tomcat 10.1), JDBC, MySQL 8.4, Gradle, HTML/CSS/JavaScript, and Leaflet maps**. It runs with zero XML configuration files and zero Firebase dependencies.

**What you can do in the app:**
- Register a new account, log in, log out, and stay signed in across page refreshes (session cookies + BCrypt + CSRF protection).
- Report **Lost** or **Found** items with title, category, location text, contact number, description, an interactive map pin, and an optional image upload (JPEG, PNG, WebP, GIF — up to 5 MB).
- Browse all open items, search by keyword (title, category, location, or description), and view distance and relative timestamps.
- Submit claims on other users' open items (self-claims, closed items, and duplicate active claims are blocked automatically).
- As the item owner, open **View Claims** to **Approve** or **Reject** pending claims. Approving marks the item resolved and awards **`+10` reward points** in one atomic database transaction:
  - **`LOST` item:** the **claimant** (finder) receives `+10` points.
  - **`FOUND` item:** the **original poster** (finder) receives `+10` points.
  - **Rejected claim:** `0` points awarded.

---

## 2. Prerequisites

Install these on your Windows 10/11 computer **before** cloning (cloning the repo does **not** install Docker Desktop or Git automatically):

1. **Windows 10 or 11** (64-bit).
2. **Git for Windows:** https://git-scm.com/download/win
3. **WSL 2** (Windows Subsystem for Linux 2) — Docker Desktop uses WSL 2 on Windows. If not enabled yet, open **PowerShell as Administrator** and run:
   ```powershell
   wsl --install
   ```
   Restart your computer if prompted.
4. **Docker Desktop for Windows:** https://www.docker.com/products/docker-desktop/
   - After installing, launch Docker Desktop and wait until the bottom-left status shows **Engine running**.
5. **Internet access** in your browser (needed for Leaflet map scripts, OpenStreetMap tiles, and Google Fonts `Inter`), and during the first Docker build to pull base images and Gradle dependencies.

> **Good news:** With Docker Desktop, you do **not** need to install Java, Gradle, Apache Tomcat, or MySQL separately on your machine.

Verify Git and Docker are ready in PowerShell:
```powershell
git --version
docker --version
docker compose version
```

---

## 3. Clone the Correct GitHub Branch (`java-conversion`)

The active Java + Docker version lives on the **`java-conversion`** branch (not `main`, which still holds the legacy static Firebase site).

Open PowerShell in the folder where you keep projects and run:
```powershell
git clone https://github.com/VigneshVudatha/lost-and-found.git
```

Or clone directly onto the right branch:
```powershell
git clone -b java-conversion https://github.com/VigneshVudatha/lost-and-found.git
```

---

## 4. Navigate Into the Project

```powershell
cd lost-and-found
```

If you used the first `git clone` command above, switch to the Java branch now:
```powershell
git checkout java-conversion
```

Confirm you are on the right branch:
```powershell
git branch --show-current
```
Expected output: `java-conversion`

---

## 5. Create Your Own `.env` File from `.env.example`

Copy the safe template file to create your own private `.env`:
```powershell
Copy-Item .env.example .env
```

*(Never ask for or copy the project owner's `.env` file, and never commit your `.env` to Git — it is already listed in `.gitignore`.)*

Open `.env` in VS Code or Notepad:
```powershell
code .env
```
*(or `notepad .env`)*

---

## 6. Configure Environment Variables & Strong Passwords

Here is every variable in `.env.example` and what to do with it:

| Variable | Value / Guidance |
| :--- | :--- |
| `MYSQL_DATABASE` | **Keep as `lost_and_found`.** This must match `database/schema.sql`. |
| `MYSQL_USER` | Keep as `lostfound_app` (or choose your own non-root local DB username). |
| `MYSQL_PASSWORD` | **Replace `CHANGE_ME_APP_PASSWORD`** with your own strong password. |
| `MYSQL_ROOT_PASSWORD` | **Replace `CHANGE_ME_ROOT_PASSWORD`** with a different strong password. |
| `APP_PORT` | Default `8080`. If another program on your PC already uses `8080`, change it to `8081` (or another free port). |
| `COOKIE_SECURE` | **Keep as `false`** for local `http://localhost` usage. Setting `true` on plain HTTP prevents login cookies from working. |

**Tips for creating your own local passwords:**
- Use at least 12–16 characters mixing uppercase, lowercase, and numbers.
- Avoid characters like `"`, `$`, `` ` ``, or spaces so Docker Compose shell expansion stays clean.
- Use **different** passwords for `MYSQL_PASSWORD` and `MYSQL_ROOT_PASSWORD`.
- Save `.env` after editing.

Validate your Compose configuration before starting:
```powershell
docker compose config --quiet
```
If it prints nothing and returns without error, your `.env` and `compose.yaml` are valid!

---

## 7. Start the Application with Docker Compose

Make sure Docker Desktop is running, then run:
```powershell
docker compose up --build -d
```

What happens automatically:
1. Docker builds the WAR file inside a **Java 21** container using `./gradlew clean war --no-daemon`.
2. Docker deploys it into **Apache Tomcat 10.1** as `ROOT.war`.
3. **MySQL 8.4** starts, creates the `lost_and_found` database, and runs `database/schema.sql` **once** (creating `users`, `items`, and `claims`).
4. The `app` container waits until `mysql` passes its healthcheck before starting Tomcat.

*(The first run can take a few minutes to download Docker images and Gradle dependencies. Subsequent starts are much faster.)*

---

## 8. Access the Application

Open your browser using whatever `APP_PORT` you set in `.env`:

- **Default (`APP_PORT=8080`):**
  - Web app: http://localhost:8080/
  - Health check: http://localhost:8080/api/health
- **If you set `APP_PORT=8081`:**
  - Web app: http://localhost:8081/
  - Health check: http://localhost:8081/api/health

Expected health check response:
```json
{"status":"ok","service":"lost-and-found-java","timestamp":"..."}
```

**Quick smoke test:**
1. Click **Login** → **Create Account**, register **User A**.
2. Click **Report Lost**, pick a pin on the map, optionally attach an image, and submit.
3. Click **View Items** to verify your item and image appear.
4. Click **Logout**, register **User B**, and click **Claim Item** on User A's item.
5. Log back in as **User A**, click **View Claims** → **Approve**, and verify the item disappears from open items and User B now has `10` points when logged in.

---

## 9. Check Container Health & View Logs

Check container status (wait until both show `healthy`):
```powershell
docker compose ps
```

View live logs (press `Ctrl+C` to stop following logs):
```powershell
docker compose logs -f
```

View logs for a single service:
```powershell
docker compose logs -f app
docker compose logs -f mysql
```

---

## 10. Stop & Restart the Application

**Stop containers safely (keeps all your database data and images):**
```powershell
docker compose down
```

**Start again later (no rebuild needed if code didn't change):**
```powershell
docker compose up -d
```

**Start again after pulling new code changes:**
```powershell
docker compose up --build -d
```

---

## 11. Persistent Data (How Your Local Storage Works)

Docker creates two named volumes **exclusively on your computer**:

| Volume Name | Mounted Path | What It Stores |
| :--- | :--- | :--- |
| `mysql_data` | `/var/lib/mysql` | Your local MySQL database (users, items, claims, points) |
| `uploads_data` | `/app/uploads` | Your local uploaded item images |

- **Independent per teammate:** Your `mysql_data` and `uploads_data` volumes are completely separate from every other teammate's computer. Creating or deleting accounts on your PC never affects anyone else.
- **Survives normal restarts:** Running `docker compose down` and later `docker compose up -d` preserves **both** your database records and your uploaded images.
- **MySQL stays private:** Port `3306` is intentionally **not** exposed to your host machine — the app connects privately to hostname `mysql` inside Docker's network.

---

## 12. Resetting Your Local Data (Warning!)

Only do this when you deliberately want a completely blank database and empty uploads folder.

> **WARNING:** `docker compose down -v` **permanently deletes** your local `mysql_data` and `uploads_data` Docker volumes — **all users, items, claims, points, and uploaded images on your machine will be wiped.**

```powershell
docker compose down -v
docker compose up --build -d
```

When the containers start back up with empty volumes, MySQL automatically re-runs `database/schema.sql` to create fresh empty tables.

---

## 13. Common Troubleshooting

| Issue | What to Check / Fix |
| :--- | :--- |
| **`docker: error during connect` / engine not running** | Open **Docker Desktop** and wait until it shows **Engine running**, then retry. |
| **`Set MYSQL_PASSWORD in .env` (or `MYSQL_ROOT_PASSWORD`)** | Make sure you ran `Copy-Item .env.example .env` inside the `lost-and-found` folder and replaced both placeholder passwords. |
| **Port `8080` is already allocated / in use** | Change `APP_PORT=8081` in `.env`, then run `docker compose up -d` and open http://localhost:8081/. |
| **`app` container stays unhealthy or slow to start** | Run `docker compose ps` and `docker compose logs -f app` / `docker compose logs -f mysql`. On first launch, MySQL takes ~15–30 seconds to initialize before `app` starts. |
| **Database connection fails after changing passwords in `.env`** | MySQL only applies `MYSQL_PASSWORD` / `MYSQL_ROOT_PASSWORD` when `mysql_data` is first created. Either restore the original password you first used, or deliberately reset with `docker compose down -v` (deletes local data) and start fresh. |
| **Login doesn't stay logged in on `http://localhost`** | Ensure `COOKIE_SECURE=false` in `.env`. |
| **Browser shows old JavaScript / stale errors** | Close the existing browser tab completely and open http://localhost:8080/ in a new tab or Incognito window (`Ctrl+Shift+N`). |
| **Map tiles or fonts don't load** | Check your internet connection — Leaflet, OpenStreetMap tiles, and Google Fonts load directly in your browser. |
| **WSL 2 error starting Docker Desktop** | Run `wsl --update` in PowerShell as Administrator and restart Docker Desktop. |

---

## 14. Important Git Workflow & Branch Information

- **Repository:** `https://github.com/VigneshVudatha/lost-and-found.git`
- **Active development branch:** `java-conversion`
- **Legacy branch / tag (do NOT modify):** `main` and `legacy-firebase` hold the original static Firebase application.

**Basic teammate workflow:**
```powershell
# Confirm you are on java-conversion
git branch --show-current

# Get latest updates
git pull origin java-conversion

# Check changed files before committing (never commit .env!)
git status
```

If you contribute changes:
1. Create a feature branch from `java-conversion` (e.g., `git checkout -b my-feature`).
2. Never commit `.env`, passwords, `db.properties`, or `build/`.
3. Never push directly to `main` or modify `legacy-firebase`.

---

## 15. Project Architecture & Key Source Files

Pattern: **`Model + DAO + Servlet + JDBC`**

```text
Browser (index.html + style.css + app.js + Leaflet)
   │  Relative fetch() calls + JSESSIONID cookie + X-CSRF-Token
   ▼
Tomcat 10.1 (ROOT.war inside `app` container)
   ├── StaticCacheFilter & SessionConfigListener
   ├── Servlets (@WebServlet)
   │      ├── HealthServlet.java  -> GET  /api/health
   │      ├── AuthServlet.java    -> GET/POST /api/auth/*
   │      ├── ItemServlet.java    -> GET/POST /api/items
   │      ├── ImageServlet.java   -> GET  /api/images/{uuid}.{ext}
   │      └── ClaimServlet.java   -> GET/POST /api/claims*
   ├── DAOs (JDBC PreparedStatement + transactions)
   │      └── UserDAO.java, ItemDAO.java, ClaimDAO.java
   └── DBConnection.java ──► MySQL 8.4 (`mysql` container, DB: lost_and_found)
```

| Where to Look | Files |
| :--- | :--- |
| **Docker setup** | `Dockerfile`, `compose.yaml`, `.dockerignore`, `.env.example` |
| **Gradle build** | `build.gradle`, `settings.gradle`, `gradlew`, `gradlew.bat` |
| **Database schema** | `database/schema.sql` (`users`, `items`, `claims`) |
| **Data models** | `src/main/java/com/lostfound/model/` (`User`, `Item`, `Claim`) |
| **Database queries & transactions** | `src/main/java/com/lostfound/dao/` (`UserDAO`, `ItemDAO`, `ClaimDAO`) |
| **HTTP API endpoints** | `src/main/java/com/lostfound/servlet/` (`Health`, `Auth`, `Item`, `Image`, `Claim`) |
| **Security & helpers** | `src/main/java/com/lostfound/util/` (`DBConnection`, `PasswordUtil`, `CsrfUtil`, `SessionConfigListener`, `StaticCacheFilter`, `UploadUtil`) |
| **Frontend UI** | `src/main/webapp/` (`index.html`, `style.css`, `app.js`) |
| **Full technical reference** | `README.md` |
