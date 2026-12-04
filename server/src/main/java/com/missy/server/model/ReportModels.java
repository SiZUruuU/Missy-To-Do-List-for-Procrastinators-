package com.missy.server.model;

import java.time.LocalDateTime;
import java.util.List;

public final class ReportModels {
    private ReportModels() {}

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

    public record SummaryReportDto(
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

    public record ExceptionReportDto(
        int stockThreshold,
        List<LowStockBannerRow> lowStockBanners,
        List<OverdueTaskRow> overdueTasks
    ) {}
}
