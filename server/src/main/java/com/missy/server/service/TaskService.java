package com.missy.server.service;

import com.missy.server.config.Database;
import com.missy.server.exception.ApiException;
import com.missy.server.model.MiniTaskDto;
import com.missy.server.model.TaskCompletedResultDto;
import com.missy.server.model.TaskDto;
import com.missy.server.model.TaskGroupDto;
import com.missy.server.repo.AuditLogRepo;
import com.missy.server.repo.TaskRepo;
import com.missy.server.repo.UserRepo;

import java.sql.Connection;
import java.sql.Date;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeParseException;
import java.util.List;
import java.util.Set;

public class TaskService {

    private static final Set<String> VALID_PRIORITIES = Set.of("LOW", "MEDIUM", "HIGH");
    private static final Set<String> EDITABLE_STATUSES = Set.of("PENDING", "IN_PROGRESS");
    private static final Set<String> ALL_STATUSES = Set.of("PENDING", "IN_PROGRESS", "COMPLETED");

    private final Database database;
    private final TaskRepo taskRepo;
    private final UserRepo userRepo;
    private final AuditLogRepo auditRepo;

    public TaskService(Database database, TaskRepo taskRepo, UserRepo userRepo, AuditLogRepo auditRepo) {
        this.database = database;
        this.taskRepo = taskRepo;
        this.userRepo = userRepo;
        this.auditRepo = auditRepo;
    }

    public List<TaskDto> listTasks(int userId) throws SQLException {
        return taskRepo.findByUser(userId);
    }

    public List<TaskDto> searchTasks(
        int userId,
        String query,
        String status,
        String priority
    ) throws SQLException {
        String q = (query == null || query.isBlank()) ? null : query.trim();

        String st = null;
        if (status != null && !status.isBlank() && !"ALL".equalsIgnoreCase(status.trim())) {
            st = status.trim().toUpperCase();
            if (!ALL_STATUSES.contains(st)) {
                throw ApiException.badRequest("Status filter must be PENDING, IN_PROGRESS, COMPLETED, or ALL");
            }
        }

        String pr = null;
        if (priority != null && !priority.isBlank() && !"ALL".equalsIgnoreCase(priority.trim())) {
            pr = priority.trim().toUpperCase();
            if (!VALID_PRIORITIES.contains(pr)) {
                throw ApiException.badRequest("Priority filter must be LOW, MEDIUM, HIGH, or ALL");
            }
        }

        if (q == null && st == null && pr == null) {
            return taskRepo.findByUser(userId);
        }
        return taskRepo.searchByUser(userId, q, st, pr);
    }

    public TaskDto createTask(
        int userId,
        Integer groupId,
        String title,
        String description,
        String deadlineStr,
        String priority,
        Integer rewardPoints
    ) throws SQLException {
        if (title == null || title.isBlank()) {
            throw ApiException.badRequest("Task title is required");
        }
        LocalDateTime deadline = parseDeadline(deadlineStr);
        String safePriority = normalizePriority(priority);
        int points = (rewardPoints == null) ? defaultPointsForPriority(safePriority) : rewardPoints;
        if (points < 0) {
            throw ApiException.badRequest("Reward points cannot be negative");
        }

        return taskRepo.create(
            userId, groupId, title.trim(),
            description == null ? "" : description.trim(),
            deadline, safePriority, points
        );
    }

    public TaskDto updateTask(
        int userId,
        int taskId,
        Integer groupId,
        String title,
        String description,
        String deadlineStr,
        String priority,
        String status,
        Integer rewardPoints
    ) throws SQLException {
        if (title == null || title.isBlank()) {
            throw ApiException.badRequest("Task title is required");
        }
        LocalDateTime deadline = parseDeadline(deadlineStr);
        String safePriority = normalizePriority(priority);
        String safeStatus = (status == null || status.isBlank()) ? "PENDING" : status.trim().toUpperCase();
        if (!EDITABLE_STATUSES.contains(safeStatus)) {
            throw ApiException.badRequest(
                "Status can only be PENDING or IN_PROGRESS here. Use POST /api/tasks/{id}/complete to finish a task."
            );
        }
        int points = (rewardPoints == null) ? defaultPointsForPriority(safePriority) : rewardPoints;
        if (points < 0) {
            throw ApiException.badRequest("Reward points cannot be negative");
        }

        return taskRepo.update(
            taskId, userId, groupId, title.trim(),
            description == null ? "" : description.trim(),
            deadline, safePriority, safeStatus, points
        ).orElseThrow(() -> ApiException.conflict("Task not found, not owned by you, or already completed"));
    }

    public void deleteTask(int userId, int taskId) throws SQLException {
        if (!taskRepo.delete(taskId, userId)) {
            throw ApiException.notFound("Task not found");
        }
    }

    /**
     * Transaction A — Atomic Task Completion (TC-05 Commit & TC-06 Rollback).
     */
    public TaskCompletedResultDto completeTaskAtomic(
        int userId,
        int taskId,
        boolean simulateFailure
    ) throws SQLException {
        try (Connection conn = database.connect()) {
            conn.setAutoCommit(false);
            try {
                // 1. Lock task row & check ownership + unfinished status
                String lockSql = """
                    SELECT task_id, title, status, reward_points
                    FROM tasks
                    WHERE task_id = ? AND user_id = ?
                    FOR UPDATE
                    """;
                String taskTitle;
                String currentStatus;
                int rewardPoints;
                try (PreparedStatement ps = conn.prepareStatement(lockSql)) {
                    ps.setInt(1, taskId);
                    ps.setInt(2, userId);
                    try (ResultSet rs = ps.executeQuery()) {
                        if (!rs.next()) {
                            throw ApiException.notFound("Task not found");
                        }
                        taskTitle = rs.getString("title");
                        currentStatus = rs.getString("status");
                        rewardPoints = rs.getInt("reward_points");
                    }
                }

                if ("COMPLETED".equals(currentStatus)) {
                    throw ApiException.conflict("Task is already completed — duplicate reward blocked");
                }

                // 2. Mark task COMPLETED
                String completeSql = """
                    UPDATE tasks
                    SET status = 'COMPLETED', completed_at = CURRENT_TIMESTAMP
                    WHERE task_id = ?
                    RETURNING task_id, user_id, group_id, title, description, deadline,
                              priority, status, reward_points, completed_at, created_at
                    """;
                TaskDto completedTask;
                try (PreparedStatement ps = conn.prepareStatement(completeSql)) {
                    ps.setInt(1, taskId);
                    try (ResultSet rs = ps.executeQuery()) {
                        rs.next();
                        completedTask = taskRepo.mapTask(rs);
                    }
                }

                // 3. Insert +points into immutable point_transactions ledger
                if (rewardPoints > 0) {
                    String txSql = """
                        INSERT INTO point_transactions (user_id, task_id, points_delta, reason, note)
                        VALUES (?, ?, ?, 'TASK_COMPLETED', ?)
                        """;
                    try (PreparedStatement ps = conn.prepareStatement(txSql)) {
                        ps.setInt(1, userId);
                        ps.setInt(2, taskId);
                        ps.setInt(3, rewardPoints);
                        ps.setString(4, "Completed task: " + taskTitle);
                        ps.executeUpdate();
                    }
                }

                // 4. Controlled failure hook for TC-06 rollback proof
                if (simulateFailure) {
                    throw new IllegalStateException(
                        "Simulated mid-transaction failure after task & points update (TC-06 rollback test)"
                    );
                }

                // 5. Update user_streaks
                int[] streakValues = updateUserStreak(conn, userId, LocalDate.now());

                // 6. Write audit_logs inside the SAME transaction
                auditRepo.insert(
                    conn, userId, "TASK_COMPLETED", "TASK", taskId,
                    "Completed '" + taskTitle + "' for +" + rewardPoints + " pts"
                );

                int newBalance = userRepo.getPointBalance(conn, userId);

                // 7. Commit all 4 tables atomically
                conn.commit();
                return new TaskCompletedResultDto(
                    completedTask, rewardPoints, newBalance, streakValues[0], streakValues[1]
                );
            } catch (RuntimeException | SQLException e) {
                try {
                    conn.rollback();
                } catch (SQLException rollbackEx) {
                    e.addSuppressed(rollbackEx);
                }
                throw e;
            }
        }
    }

    private int[] updateUserStreak(Connection conn, int userId, LocalDate today) throws SQLException {
        String selectSql = """
            SELECT current_streak, longest_streak, last_completed_date
            FROM user_streaks
            WHERE user_id = ?
            FOR UPDATE
            """;
        try (PreparedStatement ps = conn.prepareStatement(selectSql)) {
            ps.setInt(1, userId);
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) {
                    try (PreparedStatement ins = conn.prepareStatement("""
                        INSERT INTO user_streaks (user_id, current_streak, longest_streak, last_completed_date, updated_at)
                        VALUES (?, 1, 1, ?, CURRENT_TIMESTAMP)
                        """)) {
                        ins.setInt(1, userId);
                        ins.setDate(2, Date.valueOf(today));
                        ins.executeUpdate();
                    }
                    return new int[] { 1, 1 };
                }

                int current = rs.getInt("current_streak");
                int longest = rs.getInt("longest_streak");
                Date lastSqlDate = rs.getDate("last_completed_date");
                LocalDate lastDate = (lastSqlDate == null) ? null : lastSqlDate.toLocalDate();

                int nextCurrent;
                if (lastDate != null && lastDate.equals(today)) {
                    nextCurrent = Math.max(1, current);
                } else if (lastDate != null && lastDate.equals(today.minusDays(1))) {
                    nextCurrent = current + 1;
                } else {
                    nextCurrent = 1;
                }
                int nextLongest = Math.max(longest, nextCurrent);

                try (PreparedStatement upd = conn.prepareStatement("""
                    UPDATE user_streaks
                    SET current_streak = ?, longest_streak = ?, last_completed_date = ?, updated_at = CURRENT_TIMESTAMP
                    WHERE user_id = ?
                    """)) {
                    upd.setInt(1, nextCurrent);
                    upd.setInt(2, nextLongest);
                    upd.setDate(3, Date.valueOf(today));
                    upd.setInt(4, userId);
                    upd.executeUpdate();
                }
                return new int[] { nextCurrent, nextLongest };
            }
        }
    }

    // ---- Groups & Mini-Tasks ----

    public List<TaskGroupDto> listGroups(int userId) throws SQLException {
        return taskRepo.findGroupsByUser(userId);
    }

    public TaskGroupDto createGroup(int userId, String groupName, String colorHex) throws SQLException {
        if (groupName == null || groupName.isBlank()) {
            throw ApiException.badRequest("Group name is required");
        }
        String safeColor = (colorHex == null || colorHex.isBlank()) ? "#5E60CE" : colorHex.trim();
        if (!safeColor.matches("^#[0-9A-Fa-f]{6}$")) {
            throw ApiException.badRequest("colorHex must be like #5E60CE");
        }
        try {
            return taskRepo.createGroup(userId, groupName.trim(), safeColor);
        } catch (SQLException e) {
            if ("23505".equals(e.getSQLState())) {
                throw ApiException.conflict("Group name already exists");
            }
            throw e;
        }
    }

    public void deleteGroup(int userId, int groupId) throws SQLException {
        if (!taskRepo.deleteGroup(groupId, userId)) {
            throw ApiException.notFound("Group not found");
        }
    }

    public List<MiniTaskDto> listMiniTasks(int userId, int taskId) throws SQLException {
        return taskRepo.findMiniTasks(taskId, userId);
    }

    public MiniTaskDto createMiniTask(int userId, int taskId, String title) throws SQLException {
        if (title == null || title.isBlank()) {
            throw ApiException.badRequest("Mini-task title is required");
        }
        MiniTaskDto created = taskRepo.createMiniTask(taskId, userId, title.trim());
        if (created == null) {
            throw ApiException.notFound("Parent task not found");
        }
        return created;
    }

    public void toggleMiniTask(int userId, int miniTaskId, boolean isDone) throws SQLException {
        if (!taskRepo.toggleMiniTask(miniTaskId, userId, isDone)) {
            throw ApiException.notFound("Mini-task not found");
        }
    }

    public void deleteMiniTask(int userId, int miniTaskId) throws SQLException {
        if (!taskRepo.deleteMiniTask(miniTaskId, userId)) {
            throw ApiException.notFound("Mini-task not found");
        }
    }

    private LocalDateTime parseDeadline(String raw) {
        if (raw == null || raw.isBlank()) {
            throw ApiException.badRequest("Deadline is required (YYYY-MM-DD or YYYY-MM-DDTHH:MM:SS)");
        }
        String trimmed = raw.trim();
        try {
            if (trimmed.length() == 10) {
                return LocalDate.parse(trimmed).atTime(23, 59, 0);
            }
            return LocalDateTime.parse(trimmed);
        } catch (DateTimeParseException e) {
            throw ApiException.badRequest("Invalid deadline format. Use YYYY-MM-DD or YYYY-MM-DDTHH:MM:SS");
        }
    }

    private String normalizePriority(String priority) {
        String p = (priority == null || priority.isBlank()) ? "MEDIUM" : priority.trim().toUpperCase();
        if (!VALID_PRIORITIES.contains(p)) {
            throw ApiException.badRequest("Priority must be LOW, MEDIUM, or HIGH");
        }
        return p;
    }

    private int defaultPointsForPriority(String priority) {
        return switch (priority) {
            case "HIGH" -> 50;
            case "LOW" -> 15;
            default -> 25;
        };
    }
}
