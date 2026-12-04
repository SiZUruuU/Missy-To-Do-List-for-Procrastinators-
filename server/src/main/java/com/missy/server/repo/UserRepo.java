package com.missy.server.repo;

import com.missy.server.config.Database;
import com.missy.server.model.UserAccount;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

public class UserRepo {

    public record AuthRecord(UserAccount account, String passwordHash) {}
    public record StreakSummary(int currentStreak, int longestStreak) {}

    private final Database database;

    public UserRepo(Database database) {
        this.database = database;
    }

    public int countUsers() throws SQLException {
        try (Connection conn = database.connect();
             PreparedStatement ps = conn.prepareStatement("SELECT COUNT(*) FROM users");
             ResultSet rs = ps.executeQuery()) {
            return rs.next() ? rs.getInt(1) : 0;
        }
    }

    public int findRoleIdByName(Connection conn, String roleName) throws SQLException {
        String sql = "SELECT role_id FROM roles WHERE role_name = ?";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, roleName);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    return rs.getInt("role_id");
                }
            }
        }
        throw new SQLException("Role not found: " + roleName);
    }

    public Optional<AuthRecord> findAuthByUsername(String username) throws SQLException {
        String sql = """
            SELECT u.user_id, u.username, u.email, r.role_name, u.password_hash, u.is_active, u.created_at
            FROM users u
            JOIN roles r ON r.role_id = u.role_id
            WHERE LOWER(u.username) = LOWER(?)
            """;
        try (Connection conn = database.connect();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, username);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    return Optional.of(new AuthRecord(mapAccount(rs), rs.getString("password_hash")));
                }
            }
        }
        return Optional.empty();
    }

    public Optional<UserAccount> findById(int userId) throws SQLException {
        String sql = """
            SELECT u.user_id, u.username, u.email, r.role_name, u.is_active, u.created_at
            FROM users u
            JOIN roles r ON r.role_id = u.role_id
            WHERE u.user_id = ?
            """;
        try (Connection conn = database.connect();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, userId);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    return Optional.of(mapAccount(rs));
                }
            }
        }
        return Optional.empty();
    }

    public List<UserAccount> findAll() throws SQLException {
        String sql = """
            SELECT u.user_id, u.username, u.email, r.role_name, u.is_active, u.created_at
            FROM users u
            JOIN roles r ON r.role_id = u.role_id
            ORDER BY u.user_id ASC
            """;
        List<UserAccount> users = new ArrayList<>();
        try (Connection conn = database.connect();
             PreparedStatement ps = conn.prepareStatement(sql);
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                users.add(mapAccount(rs));
            }
        }
        return users;
    }

    public UserAccount createUser(
        Connection conn,
        String username,
        String email,
        String passwordHash,
        String roleName
    ) throws SQLException {
        int roleId = findRoleIdByName(conn, roleName);
        String sql = """
            INSERT INTO users (role_id, username, email, password_hash, is_active)
            VALUES (?, ?, ?, ?, TRUE)
            RETURNING user_id, created_at
            """;
        int newId;
        LocalDateTime createdAt;
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, roleId);
            ps.setString(2, username);
            ps.setString(3, email);
            ps.setString(4, passwordHash);
            try (ResultSet rs = ps.executeQuery()) {
                rs.next();
                newId = rs.getInt("user_id");
                createdAt = rs.getTimestamp("created_at").toLocalDateTime();
            }
        }

        // Create the 1-to-1 streak row for the new user
        try (PreparedStatement ps = conn.prepareStatement(
            "INSERT INTO user_streaks (user_id, current_streak, longest_streak) VALUES (?, 0, 0)")) {
            ps.setInt(1, newId);
            ps.executeUpdate();
        }

        return new UserAccount(newId, username, email, roleName, true, createdAt);
    }

    public boolean setActive(Connection conn, int userId, boolean isActive) throws SQLException {
        String sql = "UPDATE users SET is_active = ? WHERE user_id = ?";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setBoolean(1, isActive);
            ps.setInt(2, userId);
            return ps.executeUpdate() > 0;
        }
    }

    public int getPointBalance(Connection conn, int userId) throws SQLException {
        String sql = "SELECT COALESCE(SUM(points_delta), 0) FROM point_transactions WHERE user_id = ?";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, userId);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getInt(1) : 0;
            }
        }
    }

    public int getPointBalance(int userId) throws SQLException {
        try (Connection conn = database.connect()) {
            return getPointBalance(conn, userId);
        }
    }

    public StreakSummary getStreak(int userId) throws SQLException {
        String sql = "SELECT current_streak, longest_streak FROM user_streaks WHERE user_id = ?";
        try (Connection conn = database.connect();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, userId);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    return new StreakSummary(rs.getInt("current_streak"), rs.getInt("longest_streak"));
                }
            }
        }
        return new StreakSummary(0, 0);
    }

    public int countOwnedCosmetics(int userId) throws SQLException {
        String sql = "SELECT COALESCE(SUM(quantity), 0) FROM user_cosmetics WHERE user_id = ?";
        try (Connection conn = database.connect();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, userId);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getInt(1) : 0;
            }
        }
    }

    private UserAccount mapAccount(ResultSet rs) throws SQLException {
        return new UserAccount(
            rs.getInt("user_id"),
            rs.getString("username"),
            rs.getString("email"),
            rs.getString("role_name"),
            rs.getBoolean("is_active"),
            rs.getTimestamp("created_at").toLocalDateTime()
        );
    }
}