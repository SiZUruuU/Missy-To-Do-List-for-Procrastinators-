package com.missy.server.repo;

import com.missy.server.config.Database;
import com.missy.server.model.MiniTaskDto;
import com.missy.server.model.TaskDto;
import com.missy.server.model.TaskGroupDto;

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

public class TaskRepo {

    private final Database database;

    public TaskRepo(Database database) {
        this.database = database;
    }

    public List<TaskDto> findByUser(int userId) throws SQLException {
        String sql = """
            SELECT task_id, user_id, group_id, title, description, deadline,
                   priority, status, reward_points, completed_at, created_at
            FROM tasks
            WHERE user_id = ?
            ORDER BY (status = 'COMPLETED') ASC, deadline ASC, task_id ASC
            """;
        List<TaskDto> list = new ArrayList<>();
        try (Connection conn = database.connect();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, userId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    list.add(mapTask(rs));
                }
            }
        }
        return list;
    }

    public List<TaskDto> searchByUser(
        int userId,
        String query,
        String status,
        String priority
    ) throws SQLException {
        StringBuilder sql = new StringBuilder("""
            SELECT task_id, user_id, group_id, title, description, deadline,
                   priority, status, reward_points, completed_at, created_at
            FROM tasks
            WHERE user_id = ?
            """);
        List<Object> params = new ArrayList<>();
        params.add(userId);

        if (query != null && !query.isBlank()) {
            sql.append(" AND (LOWER(title) LIKE LOWER(?) OR LOWER(description) LIKE LOWER(?))");
            String pattern = "%" + query.trim() + "%";
            params.add(pattern);
            params.add(pattern);
        }
        if (status != null && !status.isBlank()) {
            sql.append(" AND status = ?");
            params.add(status);
        }
        if (priority != null && !priority.isBlank()) {
            sql.append(" AND priority = ?");
            params.add(priority);
        }
        sql.append(" ORDER BY (status = 'COMPLETED') ASC, deadline ASC, task_id ASC");

        List<TaskDto> list = new ArrayList<>();
        try (Connection conn = database.connect();
             PreparedStatement ps = conn.prepareStatement(sql.toString())) {
            for (int i = 0; i < params.size(); i++) {
                Object param = params.get(i);
                if (param instanceof Integer intVal) {
                    ps.setInt(i + 1, intVal);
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

    public TaskDto create(
        int userId,
        Integer groupId,
        String title,
        String description,
        LocalDateTime deadline,
        String priority,
        int rewardPoints
    ) throws SQLException {
        String sql = """
            INSERT INTO tasks (user_id, group_id, title, description, deadline, priority, status, reward_points)
            VALUES (?, ?, ?, ?, ?, ?, 'PENDING', ?)
            RETURNING task_id, user_id, group_id, title, description, deadline,
                      priority, status, reward_points, completed_at, created_at
            """;
        try (Connection conn = database.connect();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, userId);
            if (groupId == null) {
                ps.setNull(2, Types.INTEGER);
            } else {
                ps.setInt(2, groupId);
            }
            ps.setString(3, title);
            ps.setString(4, description);
            ps.setTimestamp(5, Timestamp.valueOf(deadline));
            ps.setString(6, priority);
            ps.setInt(7, rewardPoints);
            try (ResultSet rs = ps.executeQuery()) {
                rs.next();
                return mapTask(rs);
            }
        }
    }

    public Optional<TaskDto> update(
        int taskId,
        int userId,
        Integer groupId,
        String title,
        String description,
        LocalDateTime deadline,
        String priority,
        String status,
        int rewardPoints
    ) throws SQLException {
        String sql = """
            UPDATE tasks
            SET group_id = ?, title = ?, description = ?, deadline = ?,
                priority = ?, status = ?, reward_points = ?
            WHERE task_id = ? AND user_id = ? AND status <> 'COMPLETED'
            RETURNING task_id, user_id, group_id, title, description, deadline,
                      priority, status, reward_points, completed_at, created_at
            """;
        try (Connection conn = database.connect();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            if (groupId == null) {
                ps.setNull(1, Types.INTEGER);
            } else {
                ps.setInt(1, groupId);
            }
            ps.setString(2, title);
            ps.setString(3, description);
            ps.setTimestamp(4, Timestamp.valueOf(deadline));
            ps.setString(5, priority);
            ps.setString(6, status);
            ps.setInt(7, rewardPoints);
            ps.setInt(8, taskId);
            ps.setInt(9, userId);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    return Optional.of(mapTask(rs));
                }
            }
        }
        return Optional.empty();
    }

    public boolean delete(int taskId, int userId) throws SQLException {
        String sql = "DELETE FROM tasks WHERE task_id = ? AND user_id = ?";
        try (Connection conn = database.connect();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, taskId);
            ps.setInt(2, userId);
            return ps.executeUpdate() > 0;
        }
    }

    // ---- Task Groups ----

    public List<TaskGroupDto> findGroupsByUser(int userId) throws SQLException {
        String sql = """
            SELECT group_id, user_id, group_name, color_hex, created_at
            FROM task_groups
            WHERE user_id = ?
            ORDER BY group_name ASC
            """;
        List<TaskGroupDto> groups = new ArrayList<>();
        try (Connection conn = database.connect();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, userId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    groups.add(new TaskGroupDto(
                        rs.getInt("group_id"),
                        rs.getInt("user_id"),
                        rs.getString("group_name"),
                        rs.getString("color_hex"),
                        rs.getTimestamp("created_at").toLocalDateTime()
                    ));
                }
            }
        }
        return groups;
    }

    public TaskGroupDto createGroup(int userId, String groupName, String colorHex) throws SQLException {
        String sql = """
            INSERT INTO task_groups (user_id, group_name, color_hex)
            VALUES (?, ?, ?)
            RETURNING group_id, user_id, group_name, color_hex, created_at
            """;
        try (Connection conn = database.connect();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, userId);
            ps.setString(2, groupName);
            ps.setString(3, colorHex);
            try (ResultSet rs = ps.executeQuery()) {
                rs.next();
                return new TaskGroupDto(
                    rs.getInt("group_id"),
                    rs.getInt("user_id"),
                    rs.getString("group_name"),
                    rs.getString("color_hex"),
                    rs.getTimestamp("created_at").toLocalDateTime()
                );
            }
        }
    }

    public boolean deleteGroup(int groupId, int userId) throws SQLException {
        String sql = "DELETE FROM task_groups WHERE group_id = ? AND user_id = ?";
        try (Connection conn = database.connect();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, groupId);
            ps.setInt(2, userId);
            return ps.executeUpdate() > 0;
        }
    }

    // ---- Mini Tasks ----

    public List<MiniTaskDto> findMiniTasks(int taskId, int userId) throws SQLException {
        String sql = """
            SELECT m.mini_task_id, m.task_id, m.title, m.is_done, m.sort_order
            FROM mini_tasks m
            JOIN tasks t ON t.task_id = m.task_id
            WHERE m.task_id = ? AND t.user_id = ?
            ORDER BY m.sort_order ASC, m.mini_task_id ASC
            """;
        List<MiniTaskDto> list = new ArrayList<>();
        try (Connection conn = database.connect();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, taskId);
            ps.setInt(2, userId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    list.add(new MiniTaskDto(
                        rs.getInt("mini_task_id"),
                        rs.getInt("task_id"),
                        rs.getString("title"),
                        rs.getBoolean("is_done"),
                        rs.getInt("sort_order")
                    ));
                }
            }
        }
        return list;
    }

    public MiniTaskDto createMiniTask(int taskId, int userId, String title) throws SQLException {
        String checkSql = "SELECT 1 FROM tasks WHERE task_id = ? AND user_id = ?";
        String insertSql = """
            INSERT INTO mini_tasks (task_id, title, is_done, sort_order)
            VALUES (?, ?, FALSE, (SELECT COALESCE(MAX(sort_order) + 1, 0) FROM mini_tasks WHERE task_id = ?))
            RETURNING mini_task_id, task_id, title, is_done, sort_order
            """;
        try (Connection conn = database.connect()) {
            try (PreparedStatement check = conn.prepareStatement(checkSql)) {
                check.setInt(1, taskId);
                check.setInt(2, userId);
                try (ResultSet rs = check.executeQuery()) {
                    if (!rs.next()) {
                        return null;
                    }
                }
            }
            try (PreparedStatement ps = conn.prepareStatement(insertSql)) {
                ps.setInt(1, taskId);
                ps.setString(2, title);
                ps.setInt(3, taskId);
                try (ResultSet rs = ps.executeQuery()) {
                    rs.next();
                    return new MiniTaskDto(
                        rs.getInt("mini_task_id"),
                        rs.getInt("task_id"),
                        rs.getString("title"),
                        rs.getBoolean("is_done"),
                        rs.getInt("sort_order")
                    );
                }
            }
        }
    }

    public boolean toggleMiniTask(int miniTaskId, int userId, boolean isDone) throws SQLException {
        String sql = """
            UPDATE mini_tasks m
            SET is_done = ?
            FROM tasks t
            WHERE m.task_id = t.task_id AND m.mini_task_id = ? AND t.user_id = ?
            """;
        try (Connection conn = database.connect();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setBoolean(1, isDone);
            ps.setInt(2, miniTaskId);
            ps.setInt(3, userId);
            return ps.executeUpdate() > 0;
        }
    }

    public boolean deleteMiniTask(int miniTaskId, int userId) throws SQLException {
        String sql = """
            DELETE FROM mini_tasks m
            USING tasks t
            WHERE m.task_id = t.task_id AND m.mini_task_id = ? AND t.user_id = ?
            """;
        try (Connection conn = database.connect();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, miniTaskId);
            ps.setInt(2, userId);
            return ps.executeUpdate() > 0;
        }
    }

    public TaskDto mapTask(ResultSet rs) throws SQLException {
        Integer groupId = rs.getObject("group_id") == null ? null : rs.getInt("group_id");
        Timestamp completedTs = rs.getTimestamp("completed_at");
        return new TaskDto(
            rs.getInt("task_id"),
            rs.getInt("user_id"),
            groupId,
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