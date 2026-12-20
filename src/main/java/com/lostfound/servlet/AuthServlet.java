package com.lostfound.servlet;

import com.google.gson.Gson;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.JsonSyntaxException;
import com.lostfound.dao.UserDAO;
import com.lostfound.model.User;
import com.lostfound.util.CsrfUtil;
import com.lostfound.util.PasswordUtil;
import jakarta.servlet.annotation.WebServlet;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServlet;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;

import java.io.BufferedReader;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.sql.SQLException;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Pattern;

/**
 * Handles session-based user authentication endpoints:
 * <ul>
 *   <li>POST /api/auth/register</li>
 *   <li>POST /api/auth/login</li>
 *   <li>POST /api/auth/logout</li>
 *   <li>GET  /api/auth/me</li>
 * </ul>
 * Uses HttpSession + BCrypt + session-bound CSRF tokens (no JWT, no XML).
 */
@WebServlet(urlPatterns = {
        "/api/auth/register",
        "/api/auth/login",
        "/api/auth/logout",
        "/api/auth/me"
})
public class AuthServlet extends HttpServlet {

    private static final String SESSION_USER_ID = "userId";
    private static final int MAX_BODY_CHARS = 16_384;
    private static final int MIN_NAME_LENGTH = 2;
    private static final int MAX_NAME_LENGTH = 100;
    private static final int MAX_EMAIL_LENGTH = 255;
    private static final int MIN_PASSWORD_LENGTH = 8;
    private static final int MAX_PASSWORD_BYTES = 72; // BCrypt input limit

    private static final Pattern EMAIL_PATTERN =
            Pattern.compile("^[^\\s@]+@[^\\s@]+\\.[^\\s@]+$");

    private static final Gson GSON = new Gson();
    private final UserDAO userDAO = new UserDAO();

    @Override
    protected void doGet(HttpServletRequest req, HttpServletResponse resp) throws IOException {
        prepareJsonResponse(resp);

        if ("/api/auth/me".equals(req.getServletPath())) {
            handleMe(req, resp);
            return;
        }
        sendError(resp, HttpServletResponse.SC_NOT_FOUND, "Endpoint not found.");
    }

    @Override
    protected void doPost(HttpServletRequest req, HttpServletResponse resp) throws IOException {
        prepareJsonResponse(resp);
        String path = req.getServletPath();

        if (!CsrfUtil.isValid(req)) {
            sendError(resp, HttpServletResponse.SC_FORBIDDEN,
                    "Invalid or missing CSRF token. Refresh the page and try again.");
            return;
        }

        switch (path) {
            case "/api/auth/register" -> handleRegister(req, resp);
            case "/api/auth/login" -> handleLogin(req, resp);
            case "/api/auth/logout" -> handleLogout(req, resp);
            default -> sendError(resp, HttpServletResponse.SC_NOT_FOUND, "Endpoint not found.");
        }
    }

    private void handleRegister(HttpServletRequest req, HttpServletResponse resp) throws IOException {
        JsonObject body = readJsonObject(req, resp);
        if (body == null) {
            return;
        }

        String name = getStringField(body, "name");
        String email = normalizeEmail(getStringField(body, "email"));
        String password = getRawStringField(body, "password");

        if (name == null || name.length() < MIN_NAME_LENGTH || name.length() > MAX_NAME_LENGTH) {
            sendError(resp, HttpServletResponse.SC_BAD_REQUEST,
                    "Name must be between 2 and 100 characters.");
            return;
        }
        if (email == null || email.length() > MAX_EMAIL_LENGTH || !EMAIL_PATTERN.matcher(email).matches()) {
            sendError(resp, HttpServletResponse.SC_BAD_REQUEST, "Please enter a valid email address.");
            return;
        }
        if (password == null || password.length() < MIN_PASSWORD_LENGTH) {
            sendError(resp, HttpServletResponse.SC_BAD_REQUEST,
                    "Password must be at least 8 characters long.");
            return;
        }
        if (password.getBytes(StandardCharsets.UTF_8).length > MAX_PASSWORD_BYTES) {
            sendError(resp, HttpServletResponse.SC_BAD_REQUEST,
                    "Password must not exceed 72 bytes.");
            return;
        }

        try {
            if (userDAO.emailExists(email)) {
                sendError(resp, HttpServletResponse.SC_CONFLICT,
                        "An account with this email already exists.");
                return;
            }

            // Client-supplied id/points/role fields are ignored; points always start at 0
            User user = new User();
            user.setName(name);
            user.setEmail(email);
            user.setPasswordHash(PasswordUtil.hashPassword(password));
            user.setPoints(0);

            long userId = userDAO.createUser(user);
            user.setId(userId);

            // Establish authenticated session, regenerate session ID, and rotate CSRF token
            HttpSession session = req.getSession(true);
            req.changeSessionId();
            session.setAttribute(SESSION_USER_ID, userId);
            String csrfToken = CsrfUtil.rotateToken(session);

            Map<String, Object> payload = new LinkedHashMap<>();
            payload.put("authenticated", true);
            payload.put("message", "Account created successfully.");
            payload.put("user", toSafeUser(user));
            payload.put("csrfToken", csrfToken);
            sendJson(resp, HttpServletResponse.SC_CREATED, payload);

        } catch (SQLException e) {
            if ("23000".equals(e.getSQLState()) || e.getErrorCode() == 1062) {
                sendError(resp, HttpServletResponse.SC_CONFLICT,
                        "An account with this email already exists.");
                return;
            }
            logDatabaseError("Registration database error", e);
            sendError(resp, HttpServletResponse.SC_INTERNAL_SERVER_ERROR,
                    "Service temporarily unavailable. Please try again later.");
        }
    }

    private void handleLogin(HttpServletRequest req, HttpServletResponse resp) throws IOException {
        JsonObject body = readJsonObject(req, resp);
        if (body == null) {
            return;
        }

        String email = normalizeEmail(getStringField(body, "email"));
        String password = getRawStringField(body, "password");

        if (email == null || password == null || password.isEmpty()) {
            sendError(resp, HttpServletResponse.SC_BAD_REQUEST, "Email and password are required.");
            return;
        }
        if (email.length() > MAX_EMAIL_LENGTH || password.getBytes(StandardCharsets.UTF_8).length > MAX_PASSWORD_BYTES) {
            sendError(resp, HttpServletResponse.SC_UNAUTHORIZED, "Invalid email or password.");
            return;
        }

        try {
            Optional<User> userOpt = userDAO.findByEmail(email);
            if (userOpt.isEmpty()) {
                PasswordUtil.verifyDummy(password);
                sendError(resp, HttpServletResponse.SC_UNAUTHORIZED, "Invalid email or password.");
                return;
            }

            User user = userOpt.get();
            if (!PasswordUtil.verifyPassword(password, user.getPasswordHash())) {
                sendError(resp, HttpServletResponse.SC_UNAUTHORIZED, "Invalid email or password.");
                return;
            }

            // Regenerate session ID after authentication to prevent session fixation
            HttpSession session = req.getSession(true);
            req.changeSessionId();
            session.setAttribute(SESSION_USER_ID, user.getId());
            String csrfToken = CsrfUtil.rotateToken(session);

            Map<String, Object> payload = new LinkedHashMap<>();
            payload.put("authenticated", true);
            payload.put("message", "Login successful.");
            payload.put("user", toSafeUser(user));
            payload.put("csrfToken", csrfToken);
            sendJson(resp, HttpServletResponse.SC_OK, payload);

        } catch (SQLException e) {
            logDatabaseError("Login database error", e);
            sendError(resp, HttpServletResponse.SC_INTERNAL_SERVER_ERROR,
                    "Service temporarily unavailable. Please try again later.");
        }
    }

    private void handleLogout(HttpServletRequest req, HttpServletResponse resp) throws IOException {
        HttpSession session = req.getSession(false);
        if (session != null) {
            session.invalidate();
        }
        clearSessionCookie(req, resp);

        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("authenticated", false);
        payload.put("message", "Logged out successfully.");
        sendJson(resp, HttpServletResponse.SC_OK, payload);
    }

    private void handleMe(HttpServletRequest req, HttpServletResponse resp) throws IOException {
        // Ensure a session exists so unauthenticated clients receive a CSRF token for login/register
        HttpSession session = req.getSession(true);
        String csrfToken = CsrfUtil.getOrCreateToken(session);

        Object userIdObj = session.getAttribute(SESSION_USER_ID);
        if (!(userIdObj instanceof Long userId)) {
            sendUnauthenticatedMe(resp, csrfToken);
            return;
        }

        try {
            Optional<User> userOpt = userDAO.findById(userId);
            if (userOpt.isEmpty()) {
                session.invalidate();
                HttpSession freshSession = req.getSession(true);
                String freshCsrf = CsrfUtil.rotateToken(freshSession);
                sendUnauthenticatedMe(resp, freshCsrf);
                return;
            }

            Map<String, Object> payload = new LinkedHashMap<>();
            payload.put("authenticated", true);
            payload.put("user", toSafeUser(userOpt.get()));
            payload.put("csrfToken", csrfToken);
            sendJson(resp, HttpServletResponse.SC_OK, payload);

        } catch (SQLException e) {
            logDatabaseError("Session lookup database error", e);
            sendError(resp, HttpServletResponse.SC_INTERNAL_SERVER_ERROR,
                    "Service temporarily unavailable. Please try again later.");
        }
    }

    private void sendUnauthenticatedMe(HttpServletResponse resp, String csrfToken) throws IOException {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("authenticated", false);
        payload.put("user", null);
        payload.put("csrfToken", csrfToken);
        sendJson(resp, HttpServletResponse.SC_OK, payload);
    }

    private Map<String, Object> toSafeUser(User user) {
        Map<String, Object> safe = new LinkedHashMap<>();
        safe.put("id", user.getId());
        safe.put("name", user.getName());
        safe.put("email", user.getEmail());
        safe.put("points", user.getPoints());
        return safe;
    }

    private JsonObject readJsonObject(HttpServletRequest req, HttpServletResponse resp) throws IOException {
        String contentType = req.getContentType();
        if (contentType == null || !contentType.toLowerCase(Locale.ROOT).contains("application/json")) {
            sendError(resp, HttpServletResponse.SC_BAD_REQUEST, "Content-Type must be application/json.");
            return null;
        }

        StringBuilder sb = new StringBuilder();
        char[] buffer = new char[1024];
        try (BufferedReader reader = req.getReader()) {
            int read;
            while ((read = reader.read(buffer)) != -1) {
                sb.append(buffer, 0, read);
                if (sb.length() > MAX_BODY_CHARS) {
                    sendError(resp, HttpServletResponse.SC_REQUEST_ENTITY_TOO_LARGE,
                            "Request body is too large.");
                    return null;
                }
            }
        }

        if (sb.isEmpty()) {
            sendError(resp, HttpServletResponse.SC_BAD_REQUEST, "Request body cannot be empty.");
            return null;
        }

        try {
            JsonElement element = JsonParser.parseString(sb.toString());
            if (!element.isJsonObject()) {
                sendError(resp, HttpServletResponse.SC_BAD_REQUEST, "Invalid JSON object.");
                return null;
            }
            return element.getAsJsonObject();
        } catch (JsonSyntaxException e) {
            sendError(resp, HttpServletResponse.SC_BAD_REQUEST, "Malformed JSON request body.");
            return null;
        }
    }

    private String getStringField(JsonObject obj, String field) {
        String raw = getRawStringField(obj, field);
        return raw == null ? null : raw.trim();
    }

    private String getRawStringField(JsonObject obj, String field) {
        if (!obj.has(field) || obj.get(field).isJsonNull()) {
            return null;
        }
        JsonElement el = obj.get(field);
        if (!el.isJsonPrimitive() || !el.getAsJsonPrimitive().isString()) {
            return null;
        }
        return el.getAsString();
    }

    private String normalizeEmail(String email) {
        if (email == null || email.isEmpty()) {
            return null;
        }
        return email.trim().toLowerCase(Locale.ROOT);
    }

    private void clearSessionCookie(HttpServletRequest req, HttpServletResponse resp) {
        String contextPath = req.getContextPath();
        Cookie cookie = new Cookie("JSESSIONID", "");
        cookie.setPath((contextPath == null || contextPath.isEmpty()) ? "/" : contextPath);
        cookie.setHttpOnly(true);
        cookie.setAttribute("SameSite", "Lax");
        cookie.setSecure(Boolean.parseBoolean(System.getenv("COOKIE_SECURE")));
        cookie.setMaxAge(0);
        resp.addCookie(cookie);
    }

    private void prepareJsonResponse(HttpServletResponse resp) {
        resp.setContentType("application/json");
        resp.setCharacterEncoding("UTF-8");
        resp.setHeader("Cache-Control", "no-store");
    }

    private void sendJson(HttpServletResponse resp, int status, Object body) throws IOException {
        resp.setStatus(status);
        resp.getWriter().write(GSON.toJson(body));
    }

    private void sendError(HttpServletResponse resp, int status, String message) throws IOException {
        Map<String, Object> error = new LinkedHashMap<>();
        error.put("error", message);
        sendJson(resp, status, error);
    }

    private void logDatabaseError(String context, SQLException e) {
        String causeType = (e.getCause() != null) ? ", Cause=" + e.getCause().getClass().getSimpleName() : "";
        getServletContext().log(
                context + ": " + e.getMessage()
                + " (SQLState=" + e.getSQLState()
                + ", ErrorCode=" + e.getErrorCode()
                + causeType + ")");
    }
}
