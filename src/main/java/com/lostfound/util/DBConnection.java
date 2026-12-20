package com.lostfound.util;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.util.Properties;

/**
 * Provides JDBC connections to MySQL.
 *
 * Configuration loading order (highest priority first):
 * 1. Environment variables: DB_URL, DB_USER, DB_PASSWORD
 * 2. External properties file specified by env var DB_CONFIG_FILE
 *    (or JVM property -Ddb.config.file=/path/to/db.properties)
 * 3. Optional local classpath file: db.properties (gitignored)
 *
 * Credentials are never hardcoded or printed in error messages.
 */
public final class DBConnection {

    private static final String MYSQL_DRIVER = "com.mysql.cj.jdbc.Driver";
    private static final int VALIDATION_TIMEOUT_SECONDS = 5;

    private DBConnection() {
        // Utility class: prevent instantiation
    }

    static {
        try {
            Class.forName(MYSQL_DRIVER);
        } catch (ClassNotFoundException e) {
            throw new IllegalStateException(
                    "MySQL JDBC driver not found on classpath: " + MYSQL_DRIVER, e);
        }
    }

    /**
     * Opens and returns a new JDBC connection to MySQL.
     * Callers must close the connection using try-with-resources.
     *
     * @return active MySQL {@link Connection}
     * @throws SQLException if configuration is missing or connecting fails
     */
    public static Connection getConnection() throws SQLException {
        Properties props = loadProperties();

        String url = firstNonBlank(System.getenv("DB_URL"), props.getProperty("db.url"));
        String user = firstNonBlank(System.getenv("DB_USER"), props.getProperty("db.user"));
        String password = firstNonBlank(System.getenv("DB_PASSWORD"), props.getProperty("db.password"));

        String missing = "";
        if (url == null) missing += " DB_URL/db.url";
        if (user == null) missing += " DB_USER/db.user";
        if (password == null) missing += " DB_PASSWORD/db.password";

        if (!missing.isEmpty()) {
            throw new SQLException(
                    "Database configuration missing required properties:" + missing
                    + ". Set environment variables or provide db.properties via DB_CONFIG_FILE.");
        }

        try {
            return DriverManager.getConnection(url, user, password);
        } catch (SQLException e) {
            throw new SQLException(
                    "JDBC connection failure: could not connect to MySQL database. "
                    + "Verify DB_URL, credentials, and that MySQL is running.",
                    e.getSQLState(),
                    e.getErrorCode(),
                    e);
        }
    }

    /**
     * Verifies database connectivity without exposing credentials.
     *
     * @return {@code true} if a valid connection can be opened
     * @throws SQLException if configuration is missing or the database is unreachable
     */
    public static boolean testConnection() throws SQLException {
        try (Connection conn = getConnection()) {
            return conn.isValid(VALIDATION_TIMEOUT_SECONDS);
        }
    }

    private static Properties loadProperties() throws SQLException {
        Properties props = new Properties();

        String externalPath = firstNonBlank(
                System.getenv("DB_CONFIG_FILE"),
                System.getProperty("db.config.file"));

        if (externalPath != null) {
            Path path = Path.of(externalPath);
            if (!Files.exists(path)) {
                throw new SQLException("Database configuration file missing (DB_CONFIG_FILE does not exist or is not accessible).");
            }
            try (InputStream in = Files.newInputStream(path)) {
                props.load(in);
                return props;
            } catch (IOException e) {
                throw new SQLException(
                        "Database configuration file unreadable (" + e.getClass().getSimpleName() + ").", e);
            }
        }

        // Optional fallback: classpath db.properties (kept out of Git)
        try (InputStream in = DBConnection.class.getClassLoader().getResourceAsStream("db.properties")) {
            if (in != null) {
                props.load(in);
            }
        } catch (IOException e) {
            throw new SQLException(
                    "Classpath db.properties unreadable (" + e.getClass().getSimpleName() + ").", e);
        }

        return props;
    }

    private static String firstNonBlank(String primary, String fallback) {
        if (primary != null && !primary.isBlank()) {
            return primary.trim();
        }
        if (fallback != null && !fallback.isBlank()) {
            return fallback.trim();
        }
        return null;
    }
}
