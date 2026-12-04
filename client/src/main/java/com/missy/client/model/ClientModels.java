package com.missy.client.model;

import java.time.LocalDateTime;
import java.util.List;

public final class ClientModels {

    private ClientModels() {}

    public record UserAccount(
        int userId,
        String username,
        String email,
        String roleName,
        boolean isActive,
        LocalDateTime createdAt
    ) {}

    public record LoginResponse(
        String token,
        UserAccount user
    ) {}

    public record ProfileSummary(
        UserAccount user,
        int pointBalance,
        int currentStreak,
        int longestStreak,
        int ownedCosmeticsCount
    ) {}

    public record TaskItem(
        int taskId,
        int userId,
        Integer groupId,
        String title,
        String description,
        LocalDateTime deadline,
        String priority,
        String status,
        int rewardPoints,
        LocalDateTime completedAt,
        LocalDateTime createdAt
    ) {
        public boolean isCompleted() {
            return "COMPLETED".equalsIgnoreCase(status);
        }

        public String displayStatus() {
            if (isCompleted()) {
                return "COMPLETED";
            }
            if (deadline != null && deadline.isBefore(LocalDateTime.now())) {
                return "OVERDUE";
            }
            return status == null ? "PENDING" : status;
        }
    }

    public record MiniTaskItem(
        int miniTaskId,
        int taskId,
        String title,
        boolean isDone,
        int sortOrder
    ) {}

    public record TaskCompletedResult(
        TaskItem task,
        int pointsAwarded,
        int newPointBalance,
        int currentStreak,
        int longestStreak
    ) {}

    public record Cosmetic(
        int cosmeticId,
        int bannerId,
        String name,
        String category,
        String rarity,
        boolean isActive
    ) {}

    public record GachaBanner(
        int bannerId,
        String name,
        int pullCost,
        int remainingPulls,
        boolean isActive,
        List<Cosmetic> cosmetics
    ) {}

    public record UserCosmetic(
        int cosmeticId,
        String name,
        String category,
        String rarity,
        int quantity,
        boolean isEquipped,
        LocalDateTime acquiredAt
    ) {}

    public record GachaPullResult(
        int pullId,
        int bannerId,
        String bannerName,
        Cosmetic wonCosmetic,
        int pointsSpent,
        int remainingBannerPulls,
        int newPointBalance
    ) {}

    public record SystemAnalytics(
        int totalUsers,
        int activeUsers,
        int totalTasks,
        int completedTasks,
        int totalGachaPulls,
        int totalAuditLogs
    ) {}

    public record AuditLogEntry(
        int logId,
        Integer actorUserId,
        String actorUsername,
        String actionType,
        String targetEntity,
        Integer targetId,
        String details,
        LocalDateTime createdAt
    ) {}

    public record DetailedTaskReportRow(
        int taskId,
        String username,
        String title,
        String priority,
        String status,
        int rewardPoints,
        LocalDateTime deadline,
        LocalDateTime completedAt
    ) {}

    public record SummaryPriorityRow(
        String priority,
        int completedTaskCount,
        int totalRewardPoints
    ) {}

    public record SummaryReport(
        List<SummaryPriorityRow> byPriority,
        int grandTotalTasks,
        int grandTotalPoints,
        int excludedUnfinishedTasks
    ) {}

    public record LowStockBannerRow(
        int bannerId,
        String name,
        int pullCost,
        int remainingPulls,
        boolean isActive
    ) {}

    public record OverdueTaskRow(
        int taskId,
        String username,
        String title,
        String priority,
        String status,
        LocalDateTime deadline
    ) {}

    public record ExceptionReport(
        int stockThreshold,
        List<LowStockBannerRow> lowStockBanners,
        List<OverdueTaskRow> overdueTasks
    ) {}

    public record ProjectSummary(
        int projectId,
        String projectCode,
        String name,
        String description,
        boolean isActive,
        String myRole,
        int memberCount,
        LocalDateTime createdAt
    ) {
        @Override
        public String toString() {
            return "[" + projectCode + "] " + name + " (" + myRole + ")";
        }
    }

    public record ProjectMember(
        int userId,
        String username,
        String projectRole,
        boolean isActive,
        LocalDateTime joinedAt
    ) {
        @Override
        public String toString() {
            return username + " (" + projectRole + ")";
        }
    }

    public record ProjectTaskItem(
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
    ) {
        public boolean isCompleted() {
            return "COMPLETED".equalsIgnoreCase(status);
        }

        public String displayStatus() {
            if (isCompleted()) {
                return "COMPLETED";
            }
            if (deadline != null && deadline.isBefore(LocalDateTime.now())) {
                return "OVERDUE";
            }
            return status == null ? "OPEN" : status;
        }
    }

    public record ProjectTaskCompletedResult(
        ProjectTaskItem task,
        int pointsAwarded,
        int newPointBalance
    ) {}
}
