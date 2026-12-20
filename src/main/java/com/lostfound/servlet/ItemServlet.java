package com.lostfound.servlet;

import com.google.gson.Gson;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.JsonSyntaxException;
import com.lostfound.dao.ItemDAO;
import com.lostfound.model.Item;
import com.lostfound.util.CsrfUtil;
import com.lostfound.util.UploadUtil;
import jakarta.servlet.ServletException;
import jakarta.servlet.annotation.MultipartConfig;
import jakarta.servlet.annotation.WebServlet;
import jakarta.servlet.http.HttpServlet;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import jakarta.servlet.http.Part;

import java.io.BufferedReader;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

/**
 * Handles Lost & Found item browsing, search, and creation:
 * <ul>
 *   <li>GET  /api/items            — list all OPEN items</li>
 *   <li>GET  /api/items?type=LOST  — list OPEN lost items</li>
 *   <li>GET  /api/items?type=FOUND — list OPEN found items</li>
 *   <li>GET  /api/items?q=wallet   — search OPEN items by title/category/location/description</li>
 *   <li>GET  /api/items?id={id}    — fetch a single item by ID</li>
 *   <li>POST /api/items            — create a new item (auth + CSRF required; multipart or JSON)</li>
 * </ul>
 */
@WebServlet("/api/items")
@MultipartConfig(
        fileSizeThreshold = 1024 * 1024,      // 1 MB
        maxFileSize = 5L * 1024 * 1024,       // 5 MB
        maxRequestSize = 7L * 1024 * 1024     // 7 MB
)
public class ItemServlet extends HttpServlet {

    private static final String SESSION_USER_ID = "userId";
    private static final int MAX_JSON_BODY_CHARS = 32_768;
    private static final int MAX_TITLE_LENGTH = 150;
    private static final int MAX_CATEGORY_LENGTH = 100;
    private static final int MAX_LOCATION_LENGTH = 255;
    private static final int MAX_CONTACT_LENGTH = 50;
    private static final int MAX_DESC_LENGTH = 2000;
    private static final int MAX_QUERY_LENGTH = 100;

    private static final Gson GSON = new Gson();
    private final ItemDAO itemDAO = new ItemDAO();

    @Override
    protected void doGet(HttpServletRequest req, HttpServletResponse resp) throws IOException {
        prepareJsonResponse(resp);
        Long sessionUserId = getAuthenticatedUserId(req);

        String idParam = req.getParameter("id");
        if (idParam != null && !idParam.isBlank()) {
            handleGetById(idParam.trim(), sessionUserId, resp);
            return;
        }

        String rawType = req.getParameter("type");
        String itemType = null;
        if (rawType != null && !rawType.isBlank()) {
            itemType = rawType.trim().toUpperCase(Locale.ROOT);
            if (!"LOST".equals(itemType) && !"FOUND".equals(itemType)) {
                sendError(resp, HttpServletResponse.SC_BAD_REQUEST,
                        "Invalid item type. Use LOST or FOUND.");
                return;
            }
        }

        String keyword = req.getParameter("q");
        if (keyword != null) {
            keyword = keyword.trim();
            if (keyword.length() > MAX_QUERY_LENGTH) {
                keyword = keyword.substring(0, MAX_QUERY_LENGTH);
            }
        }

        try {
            List<Item> items = itemDAO.findOpenItems(itemType, keyword);
            List<Map<String, Object>> serialized = new ArrayList<>(items.size());
            for (Item item : items) {
                serialized.add(toSafeItem(item, sessionUserId));
            }

            Map<String, Object> payload = new LinkedHashMap<>();
            payload.put("items", serialized);
            payload.put("count", serialized.size());
            sendJson(resp, HttpServletResponse.SC_OK, payload);

        } catch (SQLException e) {
            logDatabaseError("Item list database error", e);
            sendError(resp, HttpServletResponse.SC_INTERNAL_SERVER_ERROR,
                    "Service temporarily unavailable. Please try again later.");
        }
    }

    private void handleGetById(String idParam, Long sessionUserId, HttpServletResponse resp) throws IOException {
        long id;
        try {
            id = Long.parseLong(idParam);
            if (id <= 0) {
                throw new NumberFormatException();
            }
        } catch (NumberFormatException e) {
            sendError(resp, HttpServletResponse.SC_BAD_REQUEST, "Invalid item id.");
            return;
        }

        try {
            Optional<Item> itemOpt = itemDAO.findById(id);
            if (itemOpt.isEmpty()) {
                sendError(resp, HttpServletResponse.SC_NOT_FOUND, "Item not found.");
                return;
            }

            Map<String, Object> payload = new LinkedHashMap<>();
            payload.put("item", toSafeItem(itemOpt.get(), sessionUserId));
            sendJson(resp, HttpServletResponse.SC_OK, payload);

        } catch (SQLException e) {
            logDatabaseError("Item lookup database error", e);
            sendError(resp, HttpServletResponse.SC_INTERNAL_SERVER_ERROR,
                    "Service temporarily unavailable. Please try again later.");
        }
    }

    @Override
    protected void doPost(HttpServletRequest req, HttpServletResponse resp) throws IOException {
        prepareJsonResponse(resp);

        Long userId = getAuthenticatedUserId(req);
        if (userId == null) {
            sendError(resp, HttpServletResponse.SC_UNAUTHORIZED,
                    "Please login before reporting an item.");
            return;
        }

        if (!CsrfUtil.isValid(req)) {
            sendError(resp, HttpServletResponse.SC_FORBIDDEN,
                    "Invalid or missing CSRF token. Refresh the page and try again.");
            return;
        }

        String contentType = req.getContentType();
        if (contentType == null) {
            sendError(resp, HttpServletResponse.SC_BAD_REQUEST, "Content-Type header is required.");
            return;
        }

        String lowerType = contentType.toLowerCase(Locale.ROOT);
        String savedImageFilename = null;

        try {
            Item item;
            if (lowerType.startsWith("multipart/form-data")) {
                item = parseMultipartItem(req, userId);
                Part imagePart = req.getPart("image");
                if (imagePart != null && imagePart.getSize() > 0) {
                    savedImageFilename = UploadUtil.saveImage(imagePart);
                    item.setImagePath(savedImageFilename);
                }
            } else if (lowerType.contains("application/json")) {
                item = parseJsonItem(req, userId);
            } else {
                sendError(resp, HttpServletResponse.SC_BAD_REQUEST,
                        "Content-Type must be multipart/form-data or application/json.");
                return;
            }

            // Always force OPEN status and session owner on creation
            item.setUserId(userId);
            item.setStatus("OPEN");

            long itemId = itemDAO.createItem(item);
            item.setId(itemId);

            Optional<Item> stored = itemDAO.findById(itemId);
            Item resultItem = stored.orElse(item);

            Map<String, Object> payload = new LinkedHashMap<>();
            payload.put("message", "Item reported successfully.");
            payload.put("item", toSafeItem(resultItem, userId));
            sendJson(resp, HttpServletResponse.SC_CREATED, payload);

        } catch (IllegalArgumentException e) {
            UploadUtil.deleteQuietly(savedImageFilename);
            sendError(resp, HttpServletResponse.SC_BAD_REQUEST, e.getMessage());
        } catch (IllegalStateException e) {
            UploadUtil.deleteQuietly(savedImageFilename);
            sendError(resp, HttpServletResponse.SC_REQUEST_ENTITY_TOO_LARGE,
                    "Uploaded file exceeds the maximum allowed size (5 MB).");
        } catch (ServletException e) {
            UploadUtil.deleteQuietly(savedImageFilename);
            sendError(resp, HttpServletResponse.SC_BAD_REQUEST, "Invalid multipart upload request.");
        } catch (SQLException e) {
            UploadUtil.deleteQuietly(savedImageFilename);
            logDatabaseError("Item create database error", e);
            sendError(resp, HttpServletResponse.SC_INTERNAL_SERVER_ERROR,
                    "Could not save item right now. Please try again later.");
        }
    }

    private Item parseMultipartItem(HttpServletRequest req, long userId) throws IOException, ServletException {
        String itemType = readPartText(req, "itemType");
        String title = readPartText(req, "title");
        String category = readPartText(req, "category");
        String location = readPartText(req, "location");
        String contact = readPartText(req, "contact");
        String description = readPartText(req, "description");
        String latStr = readPartText(req, "latitude");
        String lngStr = readPartText(req, "longitude");
        return buildValidatedItem(userId, itemType, title, category, location, contact, description, latStr, lngStr);
    }

    private Item parseJsonItem(HttpServletRequest req, long userId) throws IOException {
        StringBuilder sb = new StringBuilder();
        char[] buf = new char[1024];
        try (BufferedReader reader = req.getReader()) {
            int read;
            while ((read = reader.read(buf)) != -1) {
                sb.append(buf, 0, read);
                if (sb.length() > MAX_JSON_BODY_CHARS) {
                    throw new IllegalArgumentException("Request body is too large.");
                }
            }
        }
        if (sb.isEmpty()) {
            throw new IllegalArgumentException("Request body cannot be empty.");
        }

        JsonObject obj;
        try {
            JsonElement el = JsonParser.parseString(sb.toString());
            if (!el.isJsonObject()) {
                throw new IllegalArgumentException("Invalid JSON object.");
            }
            obj = el.getAsJsonObject();
        } catch (JsonSyntaxException e) {
            throw new IllegalArgumentException("Malformed JSON request body.");
        }

        return buildValidatedItem(
                userId,
                getJsonString(obj, "itemType"),
                getJsonString(obj, "title"),
                getJsonString(obj, "category"),
                getJsonString(obj, "location"),
                getJsonString(obj, "contact"),
                getJsonString(obj, "description"),
                getJsonNumberOrString(obj, "latitude"),
                getJsonNumberOrString(obj, "longitude")
        );
    }

    private Item buildValidatedItem(long userId, String rawType, String rawTitle, String rawCategory,
                                    String rawLocation, String rawContact, String rawDesc,
                                    String rawLat, String rawLng) {
        String itemType = rawType == null ? "" : rawType.trim().toUpperCase(Locale.ROOT);
        if (!"LOST".equals(itemType) && !"FOUND".equals(itemType)) {
            throw new IllegalArgumentException("Item type must be LOST or FOUND.");
        }

        String title = requireLength(rawTitle, "Item title", 2, MAX_TITLE_LENGTH);
        String category = requireLength(rawCategory, "Category", 2, MAX_CATEGORY_LENGTH);
        String location = requireLength(rawLocation, "Location", 2, MAX_LOCATION_LENGTH);
        String contact = requireLength(rawContact, "Contact number", 5, MAX_CONTACT_LENGTH);

        String description = rawDesc == null ? "" : rawDesc.trim();
        if (description.length() > MAX_DESC_LENGTH) {
            throw new IllegalArgumentException("Description must not exceed 2000 characters.");
        }

        double lat = parseCoordinate(rawLat, "Latitude", -90.0, 90.0);
        double lng = parseCoordinate(rawLng, "Longitude", -180.0, 180.0);

        Item item = new Item();
        item.setUserId(userId);
        item.setItemType(itemType);
        item.setTitle(title);
        item.setCategory(category);
        item.setLocation(location);
        item.setContact(contact);
        item.setDescription(description.isEmpty() ? null : description);
        item.setLatitude(lat);
        item.setLongitude(lng);
        item.setStatus("OPEN");
        return item;
    }

    private String requireLength(String raw, String fieldLabel, int min, int max) {
        String val = raw == null ? "" : raw.trim();
        if (val.length() < min || val.length() > max) {
            throw new IllegalArgumentException(
                    fieldLabel + " must be between " + min + " and " + max + " characters.");
        }
        return val;
    }

    private double parseCoordinate(String raw, String label, double min, double max) {
        if (raw == null || raw.isBlank()) {
            throw new IllegalArgumentException("Please select the exact location on the map.");
        }
        try {
            double val = Double.parseDouble(raw.trim());
            if (!Double.isFinite(val) || val < min || val > max) {
                throw new IllegalArgumentException(label + " is out of valid range.");
            }
            return val;
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException(label + " must be a valid number.");
        }
    }

    private String readPartText(HttpServletRequest req, String name) throws IOException, ServletException {
        Part part = req.getPart(name);
        if (part == null) {
            return null;
        }
        if (part.getSize() > MAX_JSON_BODY_CHARS) {
            throw new IllegalArgumentException("Field '" + name + "' is too large.");
        }
        return new String(part.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
    }

    private String getJsonString(JsonObject obj, String field) {
        if (!obj.has(field) || obj.get(field).isJsonNull()) {
            return null;
        }
        JsonElement el = obj.get(field);
        return (el.isJsonPrimitive() && el.getAsJsonPrimitive().isString()) ? el.getAsString() : null;
    }

    private String getJsonNumberOrString(JsonObject obj, String field) {
        if (!obj.has(field) || obj.get(field).isJsonNull()) {
            return null;
        }
        JsonElement el = obj.get(field);
        if (!el.isJsonPrimitive()) {
            return null;
        }
        return el.getAsString();
    }

    private Map<String, Object> toSafeItem(Item item, Long sessionUserId) {
        boolean isLoggedIn = (sessionUserId != null);
        boolean isOwner = isLoggedIn && sessionUserId.equals(item.getUserId());

        Map<String, Object> map = new LinkedHashMap<>();
        map.put("id", item.getId());
        map.put("userId", item.getUserId());
        map.put("isOwner", isOwner);
        map.put("title", item.getTitle());
        map.put("description", item.getDescription() != null ? item.getDescription() : "");
        map.put("itemType", item.getItemType());
        map.put("category", item.getCategory());
        map.put("location", item.getLocation());
        // Expose reporter phone number only to authenticated users
        map.put("contact", isLoggedIn ? item.getContact() : null);
        map.put("contactVisible", isLoggedIn);
        map.put("latitude", item.getLatitude());
        map.put("longitude", item.getLongitude());
        map.put("imageUrl", UploadUtil.isSafeFilename(item.getImagePath())
                ? "api/images/" + item.getImagePath()
                : null);
        map.put("status", item.getStatus());
        map.put("createdAt", item.getCreatedAt() != null
                ? item.getCreatedAt().toInstant().toString()
                : null);
        return map;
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
