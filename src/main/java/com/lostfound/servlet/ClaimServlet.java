package com.lostfound.servlet;

import com.google.gson.Gson;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.JsonSyntaxException;
import com.lostfound.dao.ClaimDAO;
import com.lostfound.dao.ItemDAO;
import com.lostfound.dao.UserDAO;
import com.lostfound.model.Claim;
import com.lostfound.model.Item;
import com.lostfound.model.User;
import com.lostfound.util.CsrfUtil;
import jakarta.servlet.annotation.WebServlet;
import jakarta.servlet.http.HttpServlet;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;

import java.io.BufferedReader;
import java.io.IOException;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

/**
 * Handles claim creation, listing, approval, and rejection:
 * <ul>
 *   <li>GET  /api/claims?itemId={id} — owner-only pending claims for an item</li>
 *   <li>GET  /api/claims?mine=true   — claims submitted by the logged-in user</li>
 *   <li>POST /api/claims             — create a PENDING claim (auth + CSRF required)</li>
 *   <li>POST /api/claims/approve     — approve a claim transactionally (owner + CSRF required)</li>
 *   <li>POST /api/claims/reject      — reject a pending claim (owner + CSRF required)</li>
 * </ul>
 *
 * Delegates all transactional locking, ownership enforcement, and +10 reward-point
 * derivation to {@link ClaimDAO}. Never trusts client-supplied user IDs, item types, or points.
 */
@WebServlet(urlPatterns = {
        "/api/claims",
        "/api/claims/approve",
        "/api/claims/reject"
})
public class ClaimServlet extends HttpServlet {

    private static final String SESSION_USER_ID = "userId";
    private static final int MAX_BODY_CHARS = 8_192;

    private static final Gson GSON = new Gson();
    private final ClaimDAO claimDAO = new ClaimDAO();
    private final ItemDAO itemDAO = new ItemDAO();
    private final UserDAO userDAO = new UserDAO();

    @Override
    protected void doGet(HttpServletRequest req, HttpServletResponse resp) throws IOException {
        prepareJsonResponse(resp);

        Long userId = getAuthenticatedUserId(req);
        if (userId == null) {
            sendError(resp, HttpServletResponse.SC_UNAUTHORIZED, "Please login to view claims.");
            return;
        }

        if (!"/api/claims".equals(req.getServletPath())) {
            sendError(resp, HttpServletResponse.SC_NOT_FOUND, "Endpoint not found.");
            return;
        }

        String mineParam = req.getParameter("mine");
        if ("true".equalsIgnoreCase(mineParam)) {
            handleGetMyClaims(userId, resp);
            return;
        }

        String itemIdParam = req.getParameter("itemId");
        if (itemIdParam != null && !itemIdParam.isBlank()) {
            handleGetItemClaims(itemIdParam.trim(), userId, resp);
            return;
        }

        sendError(resp, HttpServletResponse.SC_BAD_REQUEST,
                "Provide either itemId or mine=true query parameter.");
    }

    @Override
    protected void doPost(HttpServletRequest req, HttpServletResponse resp) throws IOException {
        prepareJsonResponse(resp);

        Long userId = getAuthenticatedUserId(req);
        if (userId == null) {
            sendError(resp, HttpServletResponse.SC_UNAUTHORIZED, "Please login first.");
            return;
        }

        if (!CsrfUtil.isValid(req)) {
            sendError(resp, HttpServletResponse.SC_FORBIDDEN,
                    "Invalid or missing CSRF token. Refresh the page and try again.");
            return;
        }

        switch (req.getServletPath()) {
            case "/api/claims" -> handleCreateClaim(req, resp, userId);
            case "/api/claims/approve" -> handleApproveClaim(req, resp, userId);
            case "/api/claims/reject" -> handleRejectClaim(req, resp, userId);
            default -> sendError(resp, HttpServletResponse.SC_NOT_FOUND, "Endpoint not found.");
        }
    }

    private void handleGetItemClaims(String itemIdParam, long userId, HttpServletResponse resp) throws IOException {
        Long itemId = parsePositiveId(itemIdParam);
        if (itemId == null) {
            sendError(resp, HttpServletResponse.SC_BAD_REQUEST, "Invalid itemId.");
            return;
        }

        try {
            Optional<Item> itemOpt = itemDAO.findById(itemId);
            if (itemOpt.isEmpty()) {
                sendError(resp, HttpServletResponse.SC_NOT_FOUND, "Item not found.");
                return;
            }

            Item item = itemOpt.get();
            if (item.getUserId() != userId) {
                sendError(resp, HttpServletResponse.SC_FORBIDDEN,
                        "Only the item owner can view claims for this item.");
                return;
            }

            List<Claim> pending = claimDAO.findPendingByItemId(itemId);
            Map<Long, String> userNameCache = new HashMap<>();
            List<Map<String, Object>> serialized = new ArrayList<>(pending.size());

            for (Claim claim : pending) {
                String claimantName = userNameCache.get(claim.getClaimantId());
                if (claimantName == null) {
                    Optional<User> claimantOpt = userDAO.findById(claim.getClaimantId());
                    claimantName = claimantOpt.map(User::getName).orElse("Unknown User");
                    userNameCache.put(claim.getClaimantId(), claimantName);
                }

                Map<String, Object> row = new LinkedHashMap<>();
                row.put("id", claim.getId());
                row.put("itemId", claim.getItemId());
                row.put("claimantId", claim.getClaimantId());
                row.put("claimantName", claimantName);
                row.put("status", claim.getStatus());
                row.put("createdAt", toIso(claim.getCreatedAt()));
                row.put("updatedAt", toIso(claim.getUpdatedAt()));
                serialized.add(row);
            }

            Map<String, Object> payload = new LinkedHashMap<>();
            payload.put("claims", serialized);
            payload.put("count", serialized.size());
            sendJson(resp, HttpServletResponse.SC_OK, payload);

        } catch (SQLException e) {
            logDatabaseError("Claim list database error", e);
            sendError(resp, HttpServletResponse.SC_INTERNAL_SERVER_ERROR,
                    "Service temporarily unavailable. Please try again later.");
        }
    }

    private void handleGetMyClaims(long userId, HttpServletResponse resp) throws IOException {
        try {
            List<Claim> claims = claimDAO.findByClaimantId(userId);
            Map<Long, Optional<Item>> itemCache = new HashMap<>();
            List<Map<String, Object>> serialized = new ArrayList<>(claims.size());

            for (Claim claim : claims) {
                Optional<Item> itemOpt = itemCache.computeIfAbsent(claim.getItemId(), id -> {
                    try {
                        return itemDAO.findById(id);
                    } catch (SQLException e) {
                        return Optional.empty();
                    }
                });

                Map<String, Object> row = new LinkedHashMap<>();
                row.put("id", claim.getId());
                row.put("itemId", claim.getItemId());
                row.put("status", claim.getStatus());
                row.put("createdAt", toIso(claim.getCreatedAt()));
                row.put("updatedAt", toIso(claim.getUpdatedAt()));
                itemOpt.ifPresent(item -> {
                    row.put("itemTitle", item.getTitle());
                    row.put("itemType", item.getItemType());
                    row.put("itemStatus", item.getStatus());
                });
                serialized.add(row);
            }

            Map<String, Object> payload = new LinkedHashMap<>();
            payload.put("claims", serialized);
            payload.put("count", serialized.size());
            sendJson(resp, HttpServletResponse.SC_OK, payload);

        } catch (SQLException e) {
            logDatabaseError("My claims database error", e);
            sendError(resp, HttpServletResponse.SC_INTERNAL_SERVER_ERROR,
                    "Service temporarily unavailable. Please try again later.");
        }
    }

    private void handleCreateClaim(HttpServletRequest req, HttpServletResponse resp, long userId) throws IOException {
        JsonObject body = readJsonObject(req, resp);
        if (body == null) {
            return;
        }

        Long itemId = getPositiveLongField(body, "itemId");
        if (itemId == null) {
            sendError(resp, HttpServletResponse.SC_BAD_REQUEST, "A valid itemId is required.");
            return;
        }

        try {
            Optional<Item> itemOpt = itemDAO.findById(itemId);
            if (itemOpt.isEmpty()) {
                sendError(resp, HttpServletResponse.SC_NOT_FOUND, "Item not found.");
                return;
            }

            Item item = itemOpt.get();
            if (item.getUserId() == userId) {
                sendError(resp, HttpServletResponse.SC_FORBIDDEN, "You cannot claim your own item.");
                return;
            }
            if (!"OPEN".equals(item.getStatus())) {
                sendError(resp, HttpServletResponse.SC_CONFLICT, "This item is no longer open for claims.");
                return;
            }
            if (claimDAO.hasActiveClaim(itemId, userId)) {
                sendError(resp, HttpServletResponse.SC_CONFLICT,
                        "You already have an active claim for this item.");
                return;
            }

            long claimId = claimDAO.createClaim(itemId, userId);

            Map<String, Object> claimMap = new LinkedHashMap<>();
            claimMap.put("id", claimId);
            claimMap.put("itemId", itemId);
            claimMap.put("claimantId", userId);
            claimMap.put("status", "PENDING");

            Map<String, Object> payload = new LinkedHashMap<>();
            payload.put("message", "Claim request sent successfully.");
            payload.put("claim", claimMap);
            sendJson(resp, HttpServletResponse.SC_CREATED, payload);

        } catch (SQLException e) {
            if ("23000".equals(e.getSQLState()) || e.getErrorCode() == 1062) {
                sendError(resp, HttpServletResponse.SC_CONFLICT,
                        "You already have an active claim for this item.");
                return;
            }
            logDatabaseError("Claim create database error", e);
            sendError(resp, HttpServletResponse.SC_INTERNAL_SERVER_ERROR,
                    "Service temporarily unavailable. Please try again later.");
        }
    }

    private void handleApproveClaim(HttpServletRequest req, HttpServletResponse resp, long userId) throws IOException {
        JsonObject body = readJsonObject(req, resp);
        if (body == null) {
            return;
        }

        Long claimId = getPositiveLongField(body, "claimId");
        if (claimId == null) {
            sendError(resp, HttpServletResponse.SC_BAD_REQUEST, "A valid claimId is required.");
            return;
        }

        try {
            Optional<Claim> claimOpt = claimDAO.findById(claimId);
            if (claimOpt.isEmpty()) {
                sendError(resp, HttpServletResponse.SC_NOT_FOUND, "Claim not found.");
                return;
            }

            Claim claim = claimOpt.get();
            Optional<Item> itemOpt = itemDAO.findById(claim.getItemId());
            if (itemOpt.isEmpty()) {
                sendError(resp, HttpServletResponse.SC_NOT_FOUND, "Item not found.");
                return;
            }

            Item item = itemOpt.get();
            if (item.getUserId() != userId) {
                sendError(resp, HttpServletResponse.SC_FORBIDDEN,
                        "Only the item owner can approve claims.");
                return;
            }
            if (!"PENDING".equals(claim.getStatus()) || !"OPEN".equals(item.getStatus())) {
                sendError(resp, HttpServletResponse.SC_CONFLICT,
                        "This claim or item is no longer pending approval.");
                return;
            }

            // Authoritative transactional operation (locks, ownership, LOST/FOUND reward, +10 points)
            boolean approved = claimDAO.approveClaim(claimId, userId);
            if (!approved) {
                sendError(resp, HttpServletResponse.SC_CONFLICT,
                        "Claim could not be approved because its status changed.");
                return;
            }

            int updatedPoints = userDAO.getPoints(userId);
            String rewardedRole = "LOST".equals(item.getItemType()) ? "CLAIMANT" : "OWNER";

            Map<String, Object> payload = new LinkedHashMap<>();
            payload.put("message", "LOST".equals(item.getItemType())
                    ? "Claim approved! 10 points awarded to the claimant."
                    : "Claim approved! You earned 10 points.");
            payload.put("claimId", claimId);
            payload.put("itemId", item.getId());
            payload.put("pointsAwarded", ClaimDAO.REWARD_POINTS);
            payload.put("rewardedRole", rewardedRole);
            payload.put("userPoints", updatedPoints);
            sendJson(resp, HttpServletResponse.SC_OK, payload);

        } catch (SQLException e) {
            if ("23000".equals(e.getSQLState()) || e.getErrorCode() == 1062) {
                sendError(resp, HttpServletResponse.SC_CONFLICT,
                        "Another claim for this item has already been approved.");
                return;
            }
            logDatabaseError("Claim approve database error", e);
            sendError(resp, HttpServletResponse.SC_INTERNAL_SERVER_ERROR,
                    "Service temporarily unavailable. Please try again later.");
        }
    }

    private void handleRejectClaim(HttpServletRequest req, HttpServletResponse resp, long userId) throws IOException {
        JsonObject body = readJsonObject(req, resp);
        if (body == null) {
            return;
        }

        Long claimId = getPositiveLongField(body, "claimId");
        if (claimId == null) {
            sendError(resp, HttpServletResponse.SC_BAD_REQUEST, "A valid claimId is required.");
            return;
        }

        try {
            Optional<Claim> claimOpt = claimDAO.findById(claimId);
            if (claimOpt.isEmpty()) {
                sendError(resp, HttpServletResponse.SC_NOT_FOUND, "Claim not found.");
                return;
            }

            Claim claim = claimOpt.get();
            Optional<Item> itemOpt = itemDAO.findById(claim.getItemId());
            if (itemOpt.isEmpty()) {
                sendError(resp, HttpServletResponse.SC_NOT_FOUND, "Item not found.");
                return;
            }

            if (itemOpt.get().getUserId() != userId) {
                sendError(resp, HttpServletResponse.SC_FORBIDDEN,
                        "Only the item owner can reject claims.");
                return;
            }
            if (!"PENDING".equals(claim.getStatus())) {
                sendError(resp, HttpServletResponse.SC_CONFLICT,
                        "Only pending claims can be rejected.");
                return;
            }

            boolean rejected = claimDAO.rejectClaim(claimId, userId);
            if (!rejected) {
                sendError(resp, HttpServletResponse.SC_CONFLICT,
                        "Claim could not be rejected because its status changed.");
                return;
            }

            Map<String, Object> payload = new LinkedHashMap<>();
            payload.put("message", "Claim rejected.");
            payload.put("claimId", claimId);
            sendJson(resp, HttpServletResponse.SC_OK, payload);

        } catch (SQLException e) {
            logDatabaseError("Claim reject database error", e);
            sendError(resp, HttpServletResponse.SC_INTERNAL_SERVER_ERROR,
                    "Service temporarily unavailable. Please try again later.");
        }
    }

    private Long parsePositiveId(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            long val = Long.parseLong(raw.trim());
            return val > 0 ? val : null;
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private Long getPositiveLongField(JsonObject obj, String field) {
        if (!obj.has(field) || obj.get(field).isJsonNull()) {
            return null;
        }
        JsonElement el = obj.get(field);
        if (!el.isJsonPrimitive()) {
            return null;
        }
        try {
            long val = Long.parseLong(el.getAsString().trim());
            return val > 0 ? val : null;
        } catch (NumberFormatException e) {
            return null;
        }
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

    private String toIso(java.sql.Timestamp ts) {
        return ts != null ? ts.toInstant().toString() : null;
    }

    private Long getAuthenticatedUserId(HttpServletRequest req) {
        HttpSession session = req.getSession(false);
        if (session == null) {
            return null;
        }
        Object attr = session.getAttribute(SESSION_USER_ID);
        return (attr instanceof Long id) ? id : null;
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
