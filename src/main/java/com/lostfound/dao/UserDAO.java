package com.lostfound.dao;

import com.lostfound.model.User;
import com.lostfound.util.DBConnection;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.Optional;

/**
 * JDBC Data Access Object for the {@code users} table.
 */
public class UserDAO {

    private static final String INSERT_USER =
            "INSERT INTO users (name, email, password_hash, points) VALUES (?, ?, ?, ?)";

    private static final String SELECT_BY_EMAIL =
            "SELECT id, name, email, password_hash, points, created_at FROM users WHERE email = ?";

    private static final String SELECT_BY_ID =
            "SELECT id, name, email, password_hash, points, created_at FROM users WHERE id = ?";

    private static final String SELECT_POINTS =
            "SELECT points FROM users WHERE id = ?";

    private static final String ADD_POINTS =
            "UPDATE users SET points = points + ? WHERE id = ?";

    private static final String CHECK_EMAIL_EXISTS =
            "SELECT 1 FROM users WHERE email = ? LIMIT 1";

    public long createUser(User user) throws SQLException {
        try (Connection conn = DBConnection.getConnection();
             PreparedStatement ps = conn.prepareStatement(INSERT_USER, Statement.RETURN_GENERATED_KEYS)) {

            ps.setString(1, user.getName());
            ps.setString(2, user.getEmail());
            ps.setString(3, user.getPasswordHash());
            ps.setInt(4, user.getPoints());

            ps.executeUpdate();
            try (ResultSet keys = ps.getGeneratedKeys()) {
                if (keys.next()) {
                    long id = keys.getLong(1);
                    user.setId(id);
                    return id;
                }
            }
            throw new SQLException("Creating user failed, no generated ID returned.");
        }
    }

    public Optional<User> findByEmail(String email) throws SQLException {
        try (Connection conn = DBConnection.getConnection();
             PreparedStatement ps = conn.prepareStatement(SELECT_BY_EMAIL)) {

            ps.setString(1, email);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    return Optional.of(mapUser(rs));
                }
                return Optional.empty();
            }
        }
    }

    public Optional<User> findById(long id) throws SQLException {
        try (Connection conn = DBConnection.getConnection();
             PreparedStatement ps = conn.prepareStatement(SELECT_BY_ID)) {

            ps.setLong(1, id);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    return Optional.of(mapUser(rs));
                }
                return Optional.empty();
            }
        }
    }

    public int getPoints(long userId) throws SQLException {
        try (Connection conn = DBConnection.getConnection();
             PreparedStatement ps = conn.prepareStatement(SELECT_POINTS)) {

            ps.setLong(1, userId);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    return rs.getInt("points");
                }
                return 0;
            }
        }
    }

    public boolean addPoints(long userId, int pointsToAdd) throws SQLException {
        try (Connection conn = DBConnection.getConnection();
             PreparedStatement ps = conn.prepareStatement(ADD_POINTS)) {

            ps.setInt(1, pointsToAdd);
            ps.setLong(2, userId);
            return ps.executeUpdate() > 0;
        }
    }

    public boolean emailExists(String email) throws SQLException {
        try (Connection conn = DBConnection.getConnection();
             PreparedStatement ps = conn.prepareStatement(CHECK_EMAIL_EXISTS)) {

            ps.setString(1, email);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next();
            }
        }
    }

    private User mapUser(ResultSet rs) throws SQLException {
        return new User(
                rs.getLong("id"),
                rs.getString("name"),
                rs.getString("email"),
                rs.getString("password_hash"),
                rs.getInt("points"),
                rs.getTimestamp("created_at")
        );
    }
}
