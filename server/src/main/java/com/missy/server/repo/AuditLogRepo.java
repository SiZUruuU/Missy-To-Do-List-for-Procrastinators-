package com.missy.server.repo;

import com.missy.server.config.Database;
import com.missy.server.model.AuditLogDto;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Types;
import java.util.ArrayList;
import java.util.List;

public class AuditLogRepo{

    private final Database database;

    public AuditLogRepo(Database database) {
        this.database = database;
    }

    public void insert(
        Connection conn,
        Integer actorUserId,
        String actionType,
        String targetEntity,
        Integer targetId,
        String details
    ) throws SQLException {
        String sql = """
            INSERT INTO audit_logs (actor_user_id, action_type, target_entity, target_id, details)
            VALUES (?, ?, ?, ?, ?)
            """;
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            if (actorUserId == null) {
                ps.setNull(1, Types.INTEGER);
            } else {
                ps.setInt(1, actorUserId);
            }
            ps.setString(2, actionType);
            ps.setString(3, targetEntity);
            if (targetId == null) {
                ps.setNull(4, Types.INTEGER);
            } else {
                ps.setInt(4, targetId);
            }
            ps.setString(5, details == null ? "" : details);
            ps.executeUpdate();
        }
    }

    public List<AuditLogDto> findRecent(int limit) throws SQLException {
        int safeLimit = Math.max(1, Math.min(limit, 200));
        String sql = """
            SELECT a.log_id, a.actor_user_id, u.username AS actor_username,
                   a.action_type, a.target_entity, a.target_id, a.details, a.created_at
            FROM audit_logs a
            LEFT JOIN users u ON u.user_id = a.actor_user_id
            ORDER BY a.created_at DESC, a.log_id DESC
            LIMIT ?
            """;
        List<AuditLogDto> rows = new ArrayList<>();
        try (Connection conn = database.connect();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, safeLimit);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    Integer actorId = rs.getObject("actor_user_id") == null ? null : rs.getInt("actor_user_id");
                    Integer targetId = rs.getObject("target_id") == null ? null : rs.getInt("target_id");
                    rows.add(new AuditLogDto(
                        rs.getInt("log_id"),
                        actorId,
                        rs.getString("actor_username"),
                        rs.getString("action_type"),
                        rs.getString("target_entity"),
                        targetId,
                        rs.getString("details"),
                        rs.getTimestamp("created_at").toLocalDateTime()
                    ));
                }
            }
        }
        return rows;
    }
}