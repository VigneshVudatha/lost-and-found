package com.lostfound.dao;

import com.lostfound.model.Item;
import com.lostfound.util.DBConnection;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Types;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * JDBC Data Access Object for the {@code items} table.
 */
public class ItemDAO {

    private static final String BASE_SELECT =
            "SELECT id, user_id, title, description, item_type, category, location, "
            + "contact, latitude, longitude, image_path, status, created_at FROM items ";

    private static final String INSERT_ITEM =
            "INSERT INTO items (user_id, title, description, item_type, category, location, "
            + "contact, latitude, longitude, image_path, status) "
            + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)";

    private static final String SELECT_BY_ID = BASE_SELECT + "WHERE id = ?";
    private static final String SELECT_ALL = BASE_SELECT + "ORDER BY created_at DESC";
    private static final String SELECT_BY_TYPE = BASE_SELECT + "WHERE item_type = ? ORDER BY created_at DESC";
    private static final String SELECT_BY_USER = BASE_SELECT + "WHERE user_id = ? ORDER BY created_at DESC";

    private static final String SEARCH_ALL = BASE_SELECT
            + "WHERE (title LIKE ? ESCAPE '\\\\' OR category LIKE ? ESCAPE '\\\\' "
            + "OR location LIKE ? ESCAPE '\\\\' OR COALESCE(description, '') LIKE ? ESCAPE '\\\\') "
            + "ORDER BY created_at DESC";

    private static final String SEARCH_BY_TYPE = BASE_SELECT
            + "WHERE item_type = ? AND (title LIKE ? ESCAPE '\\\\' OR category LIKE ? ESCAPE '\\\\' "
            + "OR location LIKE ? ESCAPE '\\\\' OR COALESCE(description, '') LIKE ? ESCAPE '\\\\') "
            + "ORDER BY created_at DESC";

    private static final String SELECT_OPEN_ALL = BASE_SELECT
            + "WHERE status = 'OPEN' ORDER BY created_at DESC";

    private static final String SELECT_OPEN_BY_TYPE = BASE_SELECT
            + "WHERE status = 'OPEN' AND item_type = ? ORDER BY created_at DESC";

    private static final String SEARCH_OPEN_ALL = BASE_SELECT
            + "WHERE status = 'OPEN' AND (title LIKE ? ESCAPE '\\\\' OR category LIKE ? ESCAPE '\\\\' "
            + "OR location LIKE ? ESCAPE '\\\\' OR COALESCE(description, '') LIKE ? ESCAPE '\\\\') "
            + "ORDER BY created_at DESC";

    private static final String SEARCH_OPEN_BY_TYPE = BASE_SELECT
            + "WHERE status = 'OPEN' AND item_type = ? AND (title LIKE ? ESCAPE '\\\\' "
            + "OR category LIKE ? ESCAPE '\\\\' OR location LIKE ? ESCAPE '\\\\' "
            + "OR COALESCE(description, '') LIKE ? ESCAPE '\\\\') "
            + "ORDER BY created_at DESC";

    private static final String UPDATE_STATUS = "UPDATE items SET status = ? WHERE id = ?";
    private static final String DELETE_OWNED = "DELETE FROM items WHERE id = ? AND user_id = ?";

    public long createItem(Item item) throws SQLException {
        try (Connection conn = DBConnection.getConnection();
             PreparedStatement ps = conn.prepareStatement(INSERT_ITEM, Statement.RETURN_GENERATED_KEYS)) {

            ps.setLong(1, item.getUserId());
            ps.setString(2, item.getTitle());
            if (item.getDescription() != null) {
                ps.setString(3, item.getDescription());
            } else {
                ps.setNull(3, Types.VARCHAR);
            }
            ps.setString(4, item.getItemType());
            ps.setString(5, item.getCategory());
            ps.setString(6, item.getLocation());
            ps.setString(7, item.getContact());
            ps.setDouble(8, item.getLatitude());
            ps.setDouble(9, item.getLongitude());
            if (item.getImagePath() != null && !item.getImagePath().isBlank()) {
                ps.setString(10, item.getImagePath());
            } else {
                ps.setNull(10, Types.VARCHAR);
            }
            ps.setString(11, item.getStatus() != null ? item.getStatus() : "OPEN");

            ps.executeUpdate();
            try (ResultSet keys = ps.getGeneratedKeys()) {
                if (keys.next()) {
                    long id = keys.getLong(1);
                    item.setId(id);
                    return id;
                }
            }
            throw new SQLException("Creating item failed, no generated ID returned.");
        }
    }

    public Optional<Item> findById(long id) throws SQLException {
        try (Connection conn = DBConnection.getConnection();
             PreparedStatement ps = conn.prepareStatement(SELECT_BY_ID)) {

            ps.setLong(1, id);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    return Optional.of(mapItem(rs));
                }
                return Optional.empty();
            }
        }
    }

    public List<Item> findAll() throws SQLException {
        List<Item> items = new ArrayList<>();
        try (Connection conn = DBConnection.getConnection();
             PreparedStatement ps = conn.prepareStatement(SELECT_ALL);
             ResultSet rs = ps.executeQuery()) {

            while (rs.next()) {
                items.add(mapItem(rs));
            }
        }
        return items;
    }

    public List<Item> findByType(String itemType) throws SQLException {
        List<Item> items = new ArrayList<>();
        try (Connection conn = DBConnection.getConnection();
             PreparedStatement ps = conn.prepareStatement(SELECT_BY_TYPE)) {

            ps.setString(1, itemType);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    items.add(mapItem(rs));
                }
            }
        }
        return items;
    }

    public List<Item> findByUserId(long userId) throws SQLException {
        List<Item> items = new ArrayList<>();
        try (Connection conn = DBConnection.getConnection();
             PreparedStatement ps = conn.prepareStatement(SELECT_BY_USER)) {

            ps.setLong(1, userId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    items.add(mapItem(rs));
                }
            }
        }
        return items;
    }

    public List<Item> searchItems(String keyword, String itemType) throws SQLException {
        String pattern = "%" + escapeLike(keyword == null ? "" : keyword.trim()) + "%";
        boolean filterType = itemType != null && !itemType.isBlank();
        String sql = filterType ? SEARCH_BY_TYPE : SEARCH_ALL;

        List<Item> items = new ArrayList<>();
        try (Connection conn = DBConnection.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {

            int idx = 1;
            if (filterType) {
                ps.setString(idx++, itemType.trim());
            }
            ps.setString(idx++, pattern);
            ps.setString(idx++, pattern);
            ps.setString(idx++, pattern);
            ps.setString(idx, pattern);

            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    items.add(mapItem(rs));
                }
            }
        }
        return items;
    }

    /**
     * Returns OPEN items filtered optionally by itemType (LOST/FOUND) and keyword.
     */
    public List<Item> findOpenItems(String itemType, String keyword) throws SQLException {
        boolean filterType = itemType != null && !itemType.isBlank();
        boolean filterKeyword = keyword != null && !keyword.isBlank();

        String sql;
        if (filterType && filterKeyword) {
            sql = SEARCH_OPEN_BY_TYPE;
        } else if (filterType) {
            sql = SELECT_OPEN_BY_TYPE;
        } else if (filterKeyword) {
            sql = SEARCH_OPEN_ALL;
        } else {
            sql = SELECT_OPEN_ALL;
        }

        List<Item> items = new ArrayList<>();
        try (Connection conn = DBConnection.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {

            int idx = 1;
            if (filterType) {
                ps.setString(idx++, itemType.trim());
            }
            if (filterKeyword) {
                String pattern = "%" + escapeLike(keyword.trim()) + "%";
                ps.setString(idx++, pattern);
                ps.setString(idx++, pattern);
                ps.setString(idx++, pattern);
                ps.setString(idx, pattern);
            }

            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    items.add(mapItem(rs));
                }
            }
        }
        return items;
    }

    public boolean updateStatus(long itemId, String status) throws SQLException {
        try (Connection conn = DBConnection.getConnection();
             PreparedStatement ps = conn.prepareStatement(UPDATE_STATUS)) {

            ps.setString(1, status);
            ps.setLong(2, itemId);
            return ps.executeUpdate() > 0;
        }
    }

    public boolean deleteByIdAndUserId(long itemId, long userId) throws SQLException {
        try (Connection conn = DBConnection.getConnection();
             PreparedStatement ps = conn.prepareStatement(DELETE_OWNED)) {

            ps.setLong(1, itemId);
            ps.setLong(2, userId);
            return ps.executeUpdate() > 0;
        }
    }

    private String escapeLike(String input) {
        return input
                .replace("\\", "\\\\")
                .replace("%", "\\%")
                .replace("_", "\\_");
    }

    private Item mapItem(ResultSet rs) throws SQLException {
        return new Item(
                rs.getLong("id"),
                rs.getLong("user_id"),
                rs.getString("title"),
                rs.getString("description"),
                rs.getString("item_type"),
                rs.getString("category"),
                rs.getString("location"),
                rs.getString("contact"),
                rs.getDouble("latitude"),
                rs.getDouble("longitude"),
                rs.getString("image_path"),
                rs.getString("status"),
                rs.getTimestamp("created_at")
        );
    }
}
