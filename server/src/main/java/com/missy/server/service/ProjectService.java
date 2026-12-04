package com.missy.server.service;

import com.missy.server.config.Database;
import com.missy.server.exception.ApiException;
import com.missy.server.model.ProjectModels.ProjectDto;
import com.missy.server.model.ProjectModels.ProjectMemberDto;
import com.missy.server.model.ProjectModels.ProjectTaskCompletedResultDto;
import com.missy.server.model.ProjectModels.ProjectTaskDto;
import com.missy.server.repo.AuditLogRepo;
import com.missy.server.repo.ProjectRepo;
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

/**
 * Business rules, project-scoped RBAC (LEADER vs MEMBER), and ACID transactions
 * for collaborative projects.
 */
public class ProjectService {

    private static final Set<String> VALID_PRIORITIES = Set.of("LOW", "MEDIUM", "HIGH");
    private static final Set<String> EDITABLE_STATUSES = Set.of("OPEN", "IN_PROGRESS");
    private static final Set<String> ALL_STATUSES = Set.of("OPEN", "IN_PROGRESS", "COMPLETED");

    private final Database database;
    private final ProjectRepo projectRepo;
    private final UserRepo userRepo;
    private final AuditLogRepo auditRepo;

    public ProjectService(
        Database database,
        ProjectRepo projectRepo,
        UserRepo userRepo,
        AuditLogRepo auditRepo
    ) {
        this.database = database;
        this.projectRepo = projectRepo;
        this.userRepo = userRepo;
        this.auditRepo = auditRepo;
    }

    public List<ProjectDto> listProjects(int userId) throws SQLException {
        return projectRepo.findProjectsForUser(userId);
    }

    public ProjectDto createProject(
        int userId,
        String projectCode,
        String name,
        String description
    ) throws SQLException {
        if (projectCode == null || !projectCode.trim().matches("^[A-Za-z0-9_-]{3,20}$")) {
            throw ApiException.badRequest("Project code must be 3-20 alphanumeric, '_' or '-' characters");
        }
        if (name == null || name.isBlank()) {
            throw ApiException.badRequest("Project name is required");
        }

        String normalizedCode = projectCode.trim().toUpperCase();
        String safeName = name.trim();
        String safeDesc = description == null ? "" : description.trim();

        try (Connection conn = database.connect()) {
            conn.setAutoCommit(false);
            try {
                int projectId = projectRepo.insertProject(conn, normalizedCode, safeName, safeDesc);
                projectRepo.insertOrReactivateMember(conn, projectId, userId, "LEADER");
                auditRepo.insert(
                    conn, userId, "PROJECT_CREATED", "PROJECT", projectId,
                    "Created project " + normalizedCode + " (" + safeName + ") as LEADER"
                );
                ProjectDto created = projectRepo.findByIdForUser(conn, projectId, userId)
                    .orElseThrow(() -> new IllegalStateException("Created project not found"));
                conn.commit();
                return created;
            } catch (SQLException e) {
                conn.rollback();
                if ("23505".equals(e.getSQLState())) {
                    throw ApiException.conflict("Project code already exists");
                }
                throw e;
            } catch (RuntimeException e) {
                conn.rollback();
                throw e;
            }
        }
    }

    public ProjectDto joinProjectByCode(int userId, String projectCode) throws SQLException {
        if (projectCode == null || projectCode.isBlank()) {
            throw ApiException.badRequest("Project code is required");
        }
        String code = projectCode.trim().toUpperCase();

        try (Connection conn = database.connect()) {
            conn.setAutoCommit(false);
            try {
                int projectId = projectRepo.findActiveProjectIdByCode(conn, code)
                    .orElseThrow(() -> ApiException.notFound("Project not found for code: " + code));

                var existingActive = projectRepo.findMemberActiveFlag(conn, projectId, userId);
                if (existingActive.isPresent() && existingActive.get()) {
                    throw ApiException.conflict("You are already an active member of this project");
                }

                projectRepo.insertOrReactivateMember(conn, projectId, userId, "MEMBER");
                auditRepo.insert(
                    conn, userId, "PROJECT_JOINED", "PROJECT", projectId,
                    "Joined project " + code + " as MEMBER"
                );
                ProjectDto joined = projectRepo.findByIdForUser(conn, projectId, userId)
                    .orElseThrow(() -> new IllegalStateException("Joined project not found"));
                conn.commit();
                return joined;
            } catch (RuntimeException | SQLException e) {
                conn.rollback();
                throw e;
            }
        }
    }

    public List<ProjectMemberDto> listMembers(int userId, int projectId) throws SQLException {
        try (Connection conn = database.connect()) {
            requireMemberRole(conn, projectId, userId);
        }
        return projectRepo.findMembers(projectId);
    }

    public void transferLeadership(int currentLeaderId, int projectId, int newLeaderUserId) throws SQLException {
        if (currentLeaderId == newLeaderUserId) {
            throw ApiException.badRequest("Select a different active member to transfer leadership");
        }

        try (Connection conn = database.connect()) {
            conn.setAutoCommit(false);
            try {
                requireLeaderRole(conn, projectId, currentLeaderId);

                String targetRole = projectRepo.findUserRoleInProject(conn, projectId, newLeaderUserId)
                    .orElseThrow(() -> ApiException.notFound("Target user is not an active member of this project"));
                if ("LEADER".equals(targetRole)) {
                    throw ApiException.conflict("Target user is already the project leader");
                }

                // Demote current LEADER first to respect partial unique index uq_one_leader_per_project
                projectRepo.setMemberRole(conn, projectId, currentLeaderId, "MEMBER");
                projectRepo.setMemberRole(conn, projectId, newLeaderUserId, "LEADER");

                auditRepo.insert(
                    conn, currentLeaderId, "PROJECT_LEADER_TRANSFERRED", "PROJECT", projectId,
                    "Transferred LEADER role from user #" + currentLeaderId + " to user #" + newLeaderUserId
                );
                conn.commit();
            } catch (RuntimeException | SQLException e) {
                conn.rollback();
                throw e;
            }
        }
    }

    public void removeMember(int leaderId, int projectId, int targetUserId) throws SQLException {
        if (leaderId == targetUserId) {
            throw ApiException.badRequest("Transfer leadership before leaving as leader");
        }

        try (Connection conn = database.connect()) {
            conn.setAutoCommit(false);
            try {
                requireLeaderRole(conn, projectId, leaderId);

                if (!projectRepo.deactivateMember(conn, projectId, targetUserId)) {
                    throw ApiException.notFound("Active project member not found");
                }
                projectRepo.unassignMemberTasks(conn, projectId, targetUserId);
                auditRepo.insert(
                    conn, leaderId, "PROJECT_MEMBER_REMOVED", "PROJECT", projectId,
                    "Removed user #" + targetUserId + " from project #" + projectId
                );
                conn.commit();
            } catch (RuntimeException | SQLException e) {
                conn.rollback();
                throw e;
            }
        }
    }

    public List<ProjectTaskDto> listTasks(
        int userId,
        int projectId,
        String query,
        String status
    ) throws SQLException {
        try (Connection conn = database.connect()) {
            requireMemberRole(conn, projectId, userId);
        }

        String q = (query == null || query.isBlank()) ? null : query.trim();
        String st = null;
        if (status != null && !status.isBlank() && !"ALL".equalsIgnoreCase(status.trim())) {
            st = status.trim().toUpperCase();
            if (!ALL_STATUSES.contains(st)) {
                throw ApiException.badRequest("Status filter must be OPEN, IN_PROGRESS, COMPLETED, or ALL");
            }
        }
        return projectRepo.findTasks(projectId, q, st);
    }

    public ProjectTaskDto createTask(
        int leaderId,
        int projectId,
        Integer assignedTo,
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
        String initialStatus = (assignedTo != null) ? "IN_PROGRESS" : "OPEN";

        try (Connection conn = database.connect()) {
            conn.setAutoCommit(false);
            try {
                requireLeaderRole(conn, projectId, leaderId);
                if (assignedTo != null && projectRepo.findUserRoleInProject(conn, projectId, assignedTo).isEmpty()) {
                    throw ApiException.badRequest("Assigned user must be an active member of this project");
                }

                int taskId = projectRepo.insertTask(
                    conn, projectId, leaderId, assignedTo, title.trim(),
                    description == null ? "" : description.trim(),
                    deadline, safePriority, initialStatus, points
                );
                auditRepo.insert(
                    conn, leaderId, "PROJECT_TASK_CREATED", "PROJECT_TASK", taskId,
                    "Leader created project task '" + title.trim() + "' in project #" + projectId
                );
                ProjectTaskDto created = projectRepo.findTaskById(conn, projectId, taskId)
                    .orElseThrow(() -> new IllegalStateException("Created project task not found"));
                conn.commit();
                return created;
            } catch (RuntimeException | SQLException e) {
                conn.rollback();
                throw e;
            }
        }
    }

    public ProjectTaskDto updateTask(
        int leaderId,
        int projectId,
        int projectTaskId,
        Integer assignedTo,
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
        String safeStatus = (status == null || status.isBlank())
            ? (assignedTo != null ? "IN_PROGRESS" : "OPEN")
            : status.trim().toUpperCase();
        if (!EDITABLE_STATUSES.contains(safeStatus)) {
            throw ApiException.badRequest("Status can only be OPEN or IN_PROGRESS here. Use /complete to finish.");
        }
        int points = (rewardPoints == null) ? defaultPointsForPriority(safePriority) : rewardPoints;
        if (points < 0) {
            throw ApiException.badRequest("Reward points cannot be negative");
        }

        try (Connection conn = database.connect()) {
            conn.setAutoCommit(false);
            try {
                requireLeaderRole(conn, projectId, leaderId);
                if (assignedTo != null && projectRepo.findUserRoleInProject(conn, projectId, assignedTo).isEmpty()) {
                    throw ApiException.badRequest("Assigned user must be an active member of this project");
                }

                boolean updated = projectRepo.updateTask(
                    conn, projectId, projectTaskId, assignedTo, title.trim(),
                    description == null ? "" : description.trim(),
                    deadline, safePriority, safeStatus, points
                );
                if (!updated) {
                    throw ApiException.conflict("Project task not found or already completed");
                }
                auditRepo.insert(
                    conn, leaderId, "PROJECT_TASK_UPDATED", "PROJECT_TASK", projectTaskId,
                    "Leader updated project task #" + projectTaskId
                );
                ProjectTaskDto dto = projectRepo.findTaskById(conn, projectId, projectTaskId)
                    .orElseThrow(() -> new IllegalStateException("Updated project task not found"));
                conn.commit();
                return dto;
            } catch (RuntimeException | SQLException e) {
                conn.rollback();
                throw e;
            }
        }
    }

    public void deleteTask(int leaderId, int projectId, int projectTaskId) throws SQLException {
        try (Connection conn = database.connect()) {
            conn.setAutoCommit(false);
            try {
                requireLeaderRole(conn, projectId, leaderId);
                if (!projectRepo.deleteTask(conn, projectId, projectTaskId)) {
                    throw ApiException.notFound("Project task not found");
                }
                auditRepo.insert(
                    conn, leaderId, "PROJECT_TASK_DELETED", "PROJECT_TASK", projectTaskId,
                    "Leader deleted project task #" + projectTaskId + " in project #" + projectId
                );
                conn.commit();
            } catch (RuntimeException | SQLException e) {
                conn.rollback();
                throw e;
            }
        }
    }

    /**
     * Row-locked concurrent claim for an OPEN unassigned project task.
     * Two members claiming simultaneously -> exactly 1 wins; 2nd gets 409 Conflict.
     */
    public ProjectTaskDto claimTaskAtomic(int userId, int projectId, int projectTaskId) throws SQLException {
        try (Connection conn = database.connect()) {
            conn.setAutoCommit(false);
            try {
                requireMemberRole(conn, projectId, userId);

                String lockSql = """
                    SELECT assigned_to, status, title
                    FROM project_tasks
                    WHERE project_task_id = ? AND project_id = ?
                    FOR UPDATE
                    """;
                Integer assignedTo;
                String status;
                String title;
                try (PreparedStatement ps = conn.prepareStatement(lockSql)) {
                    ps.setInt(1, projectTaskId);
                    ps.setInt(2, projectId);
                    try (ResultSet rs = ps.executeQuery()) {
                        if (!rs.next()) {
                            throw ApiException.notFound("Project task not found");
                        }
                        assignedTo = rs.getObject("assigned_to") == null ? null : rs.getInt("assigned_to");
                        status = rs.getString("status");
                        title = rs.getString("title");
                    }
                }

                if ("COMPLETED".equals(status) || assignedTo != null) {
                    throw ApiException.conflict("Task is already claimed or completed");
                }

                String claimSql = """
                    UPDATE project_tasks
                    SET assigned_to = ?, status = 'IN_PROGRESS'
                    WHERE project_task_id = ? AND assigned_to IS NULL
                    """;
                try (PreparedStatement ps = conn.prepareStatement(claimSql)) {
                    ps.setInt(1, userId);
                    ps.setInt(2, projectTaskId);
                    if (ps.executeUpdate() == 0) {
                        throw ApiException.conflict("Task is already claimed or completed");
                    }
                }

                auditRepo.insert(
                    conn, userId, "PROJECT_TASK_CLAIMED", "PROJECT_TASK", projectTaskId,
                    "Claimed '" + title + "' in project #" + projectId
                );
                ProjectTaskDto claimed = projectRepo.findTaskById(conn, projectId, projectTaskId)
                    .orElseThrow(() -> new IllegalStateException("Claimed task not found"));
                conn.commit();
                return claimed;
            } catch (RuntimeException | SQLException e) {
                conn.rollback();
                throw e;
            }
        }
    }

    public ProjectTaskCompletedResultDto completeTaskAtomic(
        int userId,
        int projectId,
        int projectTaskId
    ) throws SQLException {
        try (Connection conn = database.connect()) {
            conn.setAutoCommit(false);
            try {
                String callerRole = requireMemberRole(conn, projectId, userId);

                String lockSql = """
                    SELECT assigned_to, status, reward_points, title
                    FROM project_tasks
                    WHERE project_task_id = ? AND project_id = ?
                    FOR UPDATE
                    """;
                Integer assignedTo;
                String status;
                int rewardPoints;
                String title;
                try (PreparedStatement ps = conn.prepareStatement(lockSql)) {
                    ps.setInt(1, projectTaskId);
                    ps.setInt(2, projectId);
                    try (ResultSet rs = ps.executeQuery()) {
                        if (!rs.next()) {
                            throw ApiException.notFound("Project task not found");
                        }
                        assignedTo = rs.getObject("assigned_to") == null ? null : rs.getInt("assigned_to");
                        status = rs.getString("status");
                        rewardPoints = rs.getInt("reward_points");
                        title = rs.getString("title");
                    }
                }

                if ("COMPLETED".equals(status)) {
                    throw ApiException.conflict("Project task is already completed");
                }
                if (assignedTo != null && assignedTo != userId && !"LEADER".equals(callerRole)) {
                    throw ApiException.forbidden("This task is assigned to another member");
                }

                int earnerId = (assignedTo != null) ? assignedTo : userId;

                try (PreparedStatement upd = conn.prepareStatement("""
                    UPDATE project_tasks
                    SET assigned_to = ?, status = 'COMPLETED', completed_at = CURRENT_TIMESTAMP
                    WHERE project_task_id = ?
                    """)) {
                    upd.setInt(1, earnerId);
                    upd.setInt(2, projectTaskId);
                    upd.executeUpdate();
                }

                if (rewardPoints > 0) {
                    try (PreparedStatement pt = conn.prepareStatement("""
                        INSERT INTO point_transactions (user_id, points_delta, reason, note)
                        VALUES (?, ?, 'TASK_COMPLETED', ?)
                        """)) {
                        pt.setInt(1, earnerId);
                        pt.setInt(2, rewardPoints);
                        pt.setString(3, "Completed project task: " + title);
                        pt.executeUpdate();
                    }
                }

                updateUserStreak(conn, earnerId, LocalDate.now());
                auditRepo.insert(
                    conn, userId, "PROJECT_TASK_COMPLETED", "PROJECT_TASK", projectTaskId,
                    "Completed '" + title + "' (+" + rewardPoints + " pts to user #" + earnerId + ")"
                );

                int newBalance = userRepo.getPointBalance(conn, earnerId);
                ProjectTaskDto completed = projectRepo.findTaskById(conn, projectId, projectTaskId)
                    .orElseThrow(() -> new IllegalStateException("Completed project task not found"));
                conn.commit();
                return new ProjectTaskCompletedResultDto(completed, rewardPoints, newBalance);
            } catch (RuntimeException | SQLException e) {
                conn.rollback();
                throw e;
            }
        }
    }

    private String requireMemberRole(Connection conn, int projectId, int userId) throws SQLException {
        return projectRepo.findUserRoleInProject(conn, projectId, userId)
            .orElseThrow(() -> ApiException.forbidden("Forbidden: you are not an active member of this project"));
    }

    private void requireLeaderRole(Connection conn, int projectId, int userId) throws SQLException {
        String role = requireMemberRole(conn, projectId, userId);
        if (!"LEADER".equals(role)) {
            throw ApiException.forbidden("Forbidden: project LEADER role required for this operation");
        }
    }

    private void updateUserStreak(Connection conn, int userId, LocalDate today) throws SQLException {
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
                    return;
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
            }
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
