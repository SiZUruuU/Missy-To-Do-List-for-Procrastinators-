package com.missy.server.model;

import java.time.LocalDateTime;

public record AuditLogDto(
    int logId,
    Integer actorUserId,
    String actorUsername,
    String actionType,
    String targetEntity,
    Integer targetId,
    String details,
    LocalDateTime createdAt
) {}