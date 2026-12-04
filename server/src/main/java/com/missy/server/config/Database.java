package com.missy.server.config;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.Properties;

public class Database {

    private final Path configPath;

    public Database() {
        this(resolveDefaultConfigPath());
    }

    public Database(Path configPath) {
        this.configPath = configPath;
    }

    private static Path resolveDefaultConfigPath() {
        Path direct = Path.of("config.properties");
        if (Files.exists(direct)) {
            return direct;
        }
        Path parent = Path.of("..", "config.properties");
        if (Files.exists(parent)) {
            return parent;
        }
        return direct;
    }

    public Properties loadConfig() throws SQLException {
        Properties props = new Properties();
        if (Files.exists(configPath)) {
            try (InputStream in = Files.newInputStream(configPath)) {
                props.load(in);
            } catch (IOException e) {
                throw new SQLException("Failed to read config.properties", e);
            }
        }

        overrideFromEnv(props, "db.url", "MISSY_DB_URL");
        overrideFromEnv(props, "db.user", "MISSY_DB_USER");
        overrideFromEnv(props, "db.password", "MISSY_DB_PASSWORD");

        String url = props.getProperty("db.url");
        String user = props.getProperty("db.user");
        String password = props.getProperty("db.password");

        if (url == null || url.isBlank() || user == null || user.isBlank() || password == null) {
            throw new SQLException(
                "Database config missing: set MISSY_DB_URL/MISSY_DB_USER/MISSY_DB_PASSWORD env vars or provide "
                    + configPath.toAbsolutePath()
            );
        }
        return props;
    }

    private static void overrideFromEnv(Properties props, String propKey, String envKey) {
        String val = System.getenv(envKey);
        if (val != null && !val.isBlank()) {
            props.setProperty(propKey, val.trim());
        }
    }

    public Connection connect() throws SQLException {
        Properties props = loadConfig();
        return DriverManager.getConnection(
            props.getProperty("db.url").trim(),
            props.getProperty("db.user").trim(),
            props.getProperty("db.password")
        );
    }

    public int getServerPort() {
        Integer envPort = parsePort(System.getenv("PORT"));
        if (envPort != null) {
            return envPort;
        }
        Integer customEnvPort = parsePort(System.getenv("MISSY_SERVER_PORT"));
        if (customEnvPort != null) {
            return customEnvPort;
        }
        try {
            Properties props = loadConfig();
            Integer cfgPort = parsePort(props.getProperty("server.port"));
            return cfgPort != null ? cfgPort : 7070;
        } catch (Exception e) {
            return 7070;
        }
    }

    private static Integer parsePort(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            int port = Integer.parseInt(raw.trim());
            return port > 0 ? port : null;
        } catch (NumberFormatException e) {
            return null;
        }
    }

    public void verifySchemaAccess() throws SQLException {
        String sql = "SELECT COUNT(*) FROM roles";
        try (Connection c = connect();
             PreparedStatement ps = c.prepareStatement(sql);
             ResultSet rs = ps.executeQuery()) {
            if (!rs.next() || rs.getInt(1) < 2) {
                throw new SQLException(
                    "Connected to missydb, but 'roles' is missing seed rows (MEMBER/ADMIN). Run sql/schema.sql in pgAdmin 4."
                );
            }
        }
    }
}
