package com.missy.server.model;

public record SystemAnalyticsDto(
    int totalUsers,
    int activeUsers,
    int totalTasks,
    int completedTasks,
    int totalGachaPulls,
    int totalAuditLogs
) {}