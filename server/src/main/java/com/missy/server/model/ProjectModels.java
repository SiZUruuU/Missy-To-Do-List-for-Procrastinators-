package com.missy.server.model;

import java.time.LocalDateTime;

public final class ProjectModels {
    private ProjectModels() {}

    public record ProjectDto(
        int projectId,
        String projectCode,
        String name,
        String description,
        boolean isActive,
        String myRole,
        int memberCount,
        LocalDateTime createdAt
    ) {}

    public record ProjectMemberDto(
        int userId,
        String username,
        String projectRole,
        boolean isActive,
        LocalDateTime joinedAt
    ) {}

    public record ProjectTaskDto(
        int projectTaskId,
        int projectId,
        Integer createdBy,
        String createdByUsername,
        Integer assignedTo,
        String assignedToUsername,
        String title,
        String description,
        LocalDateTime deadline,
        String priority,
        String status,
        int rewardPoints,
        LocalDateTime completedAt,
        LocalDateTime createdAt
    ) {}

    public record ProjectTaskCompletedResultDto(
        ProjectTaskDto task,
        int pointsAwarded,
        int newPointBalance
    ) {}
}
