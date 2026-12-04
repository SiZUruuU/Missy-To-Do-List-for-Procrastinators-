package com.missy.server.model;

import java.time.LocalDateTime;

public record TaskDto(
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
) {}