package com.missy.server.repo;

import com.missy.server.config.Database;
import com.missy.server.model.ProjectModels.ProjectDto;
import com.missy.server.model.ProjectModels.ProjectMemberDto;
import com.missy.server.model.ProjectModels.ProjectTaskDto;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.sql.Types;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

public class ProjectRepo {

    private final Database database;

    public ProjectRepo(Database database) {
        this.database = database;
    }

    public Optional<String> findUserRoleInProject(Connection conn, int projectId, int userId) throws SQLException {
        String sql = """
            SELECT pm.project_role
            FROM project_members pm
            JOIN projects p ON p.project_id = pm.project_id
            WHERE pm.project_id = ? AND pm.user_id = ? AND pm.is_active = TRUE AND p.is_active = TRUE
            """;
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, projectId);
            ps.setInt(2, userId);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    return Optional.of(rs.getString("project_role"));
                }
            }
        }
        return Optional.empty();
    }

    public Optional<String> findUserRoleInProject(int projectId, int userId) throws SQLException {
        try (Connection conn = database.connect()) {
            return findUserRoleInProject(conn, projectId, userId);
        }
    }

    public Optional<ProjectDto> findByIdForUser(Connection conn, int projectId, int userId) throws SQLException {
        String sql = """
            SELECT p.project_id, p.project_code, p.name, p.description, p.is_active,
                   pm.project_role AS my_role, p.created_at,
                   (SELECT COUNT(*) FROM project_members pm2 WHERE pm2.project_id = p.project_id AND pm2.is_active = TRUE) AS member_count
            FROM projects p
            JOIN project_members pm ON pm.project_id = p.project_id
            WHERE p.project_id = ? AND pm.user_id = ? AND pm.is_active = TRUE AND p.is_active = TRUE
            """;
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, projectId);
            ps.setInt(2, userId);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    return Optional.of(mapProject(rs));
                }
            }
        }
        return Optional.empty();
    }

    public Optional<Integer> findActiveProjectIdByCode(Connection conn, String projectCode) throws SQLException {
        String sql = "SELECT project_id FROM projects WHERE UPPER(project_code) = UPPER(?) AND is_active = TRUE";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, projectCode);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    return Optional.of(rs.getInt("project_id"));
                }
            }
        }
        return Optional.empty();
    }

    public Optional<Boolean> findMemberActiveFlag(Connection conn, int projectId, int userId) throws SQLException {
        String sql = "SELECT is_active FROM project_members WHERE project_id = ? AND user_id = ?";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, projectId);
            ps.setInt(2, userId);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    return Optional.of(rs.getBoolean("is_active"));
                }
            }
        }
        return Optional.empty();
    }

    public List<ProjectDto> findProjectsForUser(int userId) throws SQLException {
        String sql = """
            SELECT p.project_id, p.project_code, p.name, p.description, p.is_active,
                   pm.project_role AS my_role, p.created_at,
                   (SELECT COUNT(*) FROM project_members pm2 WHERE pm2.project_id = p.project_id AND pm2.is_active = TRUE) AS member_count
            FROM projects p
            JOIN project_members pm ON pm.project_id = p.project_id
            WHERE pm.user_id = ? AND pm.is_active = TRUE AND p.is_active = TRUE
            ORDER BY p.created_at DESC, p.project_id DESC
            """;
        List<ProjectDto> list = new ArrayList<>();
        try (Connection conn = database.connect();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, userId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    list.add(mapProject(rs));
                }
            }
        }
        return list;
    }

    public int insertProject(Connection conn, String projectCode, String name, String description) throws SQLException {
        String sql = """
            INSERT INTO projects (project_code, name, description, is_active)
            VALUES (?, ?, ?, TRUE)
            RETURNING project_id
            """;
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, projectCode);
            ps.setString(2, name);
            ps.setString(3, description);
            try (ResultSet rs = ps.executeQuery()) {
                rs.next();
                return rs.getInt("project_id");
            }
        }
    }

    public void insertOrReactivateMember(Connection conn, int projectId, int userId, String projectRole) throws SQLException {
        String sql = """
            INSERT INTO project_members (project_id, user_id, project_role, is_active)
            VALUES (?, ?, ?, TRUE)
            ON CONFLICT (project_id, user_id)
            DO UPDATE SET project_role = EXCLUDED.project_role,
                          is_active = TRUE,
                          joined_at = CURRENT_TIMESTAMP
            """;
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, projectId);
            ps.setInt(2, userId);
            ps.setString(3, projectRole);
            ps.executeUpdate();
        }
    }

    public void setMemberRole(Connection conn, int projectId, int userId, String projectRole) throws SQLException {
        String sql = "UPDATE project_members SET project_role = ? WHERE project_id = ? AND user_id = ? AND is_active = TRUE";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, projectRole);
            ps.setInt(2, projectId);
            ps.setInt(3, userId);
            ps.executeUpdate();
        }
    }

    public boolean deactivateMember(Connection conn, int projectId, int userId) throws SQLException {
        String sql = "UPDATE project_members SET is_active = FALSE WHERE project_id = ? AND user_id = ? AND is_active = TRUE";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, projectId);
            ps.setInt(2, userId);
            return ps.executeUpdate() > 0;
        }
    }

    public void unassignMemberTasks(Connection conn, int projectId, int userId) throws SQLException {
        String sql = """
            UPDATE project_tasks
            SET assigned_to = NULL, status = 'OPEN'
            WHERE project_id = ? AND assigned_to = ? AND status <> 'COMPLETED'
            """;
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, projectId);
            ps.setInt(2, userId);
            ps.executeUpdate();
        }
    }

    public List<ProjectMemberDto> findMembers(int projectId) throws SQLException {
        String sql = """
            SELECT pm.user_id, u.username, pm.project_role, pm.is_active, pm.joined_at
            FROM project_members pm
            JOIN users u ON u.user_id = pm.user_id
            WHERE pm.project_id = ? AND pm.is_active = TRUE
            ORDER BY CASE pm.project_role WHEN 'LEADER' THEN 1 ELSE 2 END, u.username ASC
            """;
        List<ProjectMemberDto> list = new ArrayList<>();
        try (Connection conn = database.connect();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, projectId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    list.add(new ProjectMemberDto(
                        rs.getInt("user_id"),
                        rs.getString("username"),
                        rs.getString("project_role"),
                        rs.getBoolean("is_active"),
                        rs.getTimestamp("joined_at").toLocalDateTime()
                    ));
                }
            }
        }
        return list;
    }

    public List<ProjectTaskDto> findTasks(int projectId, String query, String status) throws SQLException {
        StringBuilder sql = new StringBuilder("""
            SELECT pt.project_task_id, pt.project_id, pt.created_by, uc.username AS created_by_username,
                   pt.assigned_to, ua.username AS assigned_to_username, pt.title, pt.description,
                   pt.deadline, pt.priority, pt.status, pt.reward_points, pt.completed_at, pt.created_at
            FROM project_tasks pt
            LEFT JOIN users uc ON uc.user_id = pt.created_by
            LEFT JOIN users ua ON ua.user_id = pt.assigned_to
            WHERE pt.project_id = ?
            """);
        List<Object> params = new ArrayList<>();
        params.add(projectId);

        if (query != null && !query.isBlank()) {
            sql.append(" AND (LOWER(pt.title) LIKE LOWER(?) OR LOWER(pt.description) LIKE LOWER(?))");
            String pattern = "%" + query.trim() + "%";
            params.add(pattern);
            params.add(pattern);
        }
        if (status != null && !status.isBlank()) {
            sql.append(" AND pt.status = ?");
            params.add(status);
        }
        sql.append(" ORDER BY (pt.status = 'COMPLETED') ASC, pt.deadline ASC, pt.project_task_id ASC");

        List<ProjectTaskDto> list = new ArrayList<>();
        try (Connection conn = database.connect();
             PreparedStatement ps = conn.prepareStatement(sql.toString())) {
            for (int i = 0; i < params.size(); i++) {
                Object param = params.get(i);
                if (param instanceof Integer n) {
                    ps.setInt(i + 1, n);
                } else {
                    ps.setString(i + 1, String.valueOf(param));
                }
            }
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    list.add(mapTask(rs));
                }
            }
        }
        return list;
    }

    public Optional<ProjectTaskDto> findTaskById(Connection conn, int projectId, int projectTaskId) throws SQLException {
        String sql = """
            SELECT pt.project_task_id, pt.project_id, pt.created_by, uc.username AS created_by_username,
                   pt.assigned_to, ua.username AS assigned_to_username, pt.title, pt.description,
                   pt.deadline, pt.priority, pt.status, pt.reward_points, pt.completed_at, pt.created_at
            FROM project_tasks pt
            LEFT JOIN users uc ON uc.user_id = pt.created_by
            LEFT JOIN users ua ON ua.user_id = pt.assigned_to
            WHERE pt.project_id = ? AND pt.project_task_id = ?
            """;
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, projectId);
            ps.setInt(2, projectTaskId);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    return Optional.of(mapTask(rs));
                }
            }
        }
        return Optional.empty();
    }

    public int insertTask(
        Connection conn,
        int projectId,
        int createdBy,
        Integer assignedTo,
        String title,
        String description,
        LocalDateTime deadline,
        String priority,
        String status,
        int rewardPoints
    ) throws SQLException {
        String sql = """
            INSERT INTO project_tasks
                (project_id, created_by, assigned_to, title, description, deadline, priority, status, reward_points)
            VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)
            RETURNING project_task_id
            """;
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, projectId);
            ps.setInt(2, createdBy);
            if (assignedTo == null) {
                ps.setNull(3, Types.INTEGER);
            } else {
                ps.setInt(3, assignedTo);
            }
            ps.setString(4, title);
            ps.setString(5, description);
            ps.setTimestamp(6, Timestamp.valueOf(deadline));
            ps.setString(7, priority);
            ps.setString(8, status);
            ps.setInt(9, rewardPoints);
            try (ResultSet rs = ps.executeQuery()) {
                rs.next();
                return rs.getInt("project_task_id");
            }
        }
    }

    public boolean updateTask(
        Connection conn,
        int projectId,
        int projectTaskId,
        Integer assignedTo,
        String title,
        String description,
        LocalDateTime deadline,
        String priority,
        String status,
        int rewardPoints
    ) throws SQLException {
        String sql = """
            UPDATE project_tasks
            SET assigned_to = ?, title = ?, description = ?, deadline = ?,
                priority = ?, status = ?, reward_points = ?
            WHERE project_task_id = ? AND project_id = ? AND status <> 'COMPLETED'
            """;
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            if (assignedTo == null) {
                ps.setNull(1, Types.INTEGER);
            } else {
                ps.setInt(1, assignedTo);
            }
            ps.setString(2, title);
            ps.setString(3, description);
            ps.setTimestamp(4, Timestamp.valueOf(deadline));
            ps.setString(5, priority);
            ps.setString(6, status);
            ps.setInt(7, rewardPoints);
            ps.setInt(8, projectTaskId);
            ps.setInt(9, projectId);
            return ps.executeUpdate() > 0;
        }
    }

    public boolean deleteTask(Connection conn, int projectId, int projectTaskId) throws SQLException {
        String sql = "DELETE FROM project_tasks WHERE project_task_id = ? AND project_id = ?";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, projectTaskId);
            ps.setInt(2, projectId);
            return ps.executeUpdate() > 0;
        }
    }

    private ProjectDto mapProject(ResultSet rs) throws SQLException {
        return new ProjectDto(
            rs.getInt("project_id"),
            rs.getString("project_code"),
            rs.getString("name"),
            rs.getString("description"),
            rs.getBoolean("is_active"),
            rs.getString("my_role"),
            rs.getInt("member_count"),
            rs.getTimestamp("created_at").toLocalDateTime()
        );
    }

    private ProjectTaskDto mapTask(ResultSet rs) throws SQLException {
        Integer createdBy = rs.getObject("created_by") == null ? null : rs.getInt("created_by");
        Integer assignedTo = rs.getObject("assigned_to") == null ? null : rs.getInt("assigned_to");
        Timestamp completedTs = rs.getTimestamp("completed_at");
        return new ProjectTaskDto(
            rs.getInt("project_task_id"),
            rs.getInt("project_id"),
            createdBy,
            rs.getString("created_by_username"),
            assignedTo,
            rs.getString("assigned_to_username"),
            rs.getString("title"),
            rs.getString("description"),
            rs.getTimestamp("deadline").toLocalDateTime(),
            rs.getString("priority"),
            rs.getString("status"),
            rs.getInt("reward_points"),
            completedTs == null ? null : completedTs.toLocalDateTime(),
            rs.getTimestamp("created_at").toLocalDateTime()
        );
    }
}
