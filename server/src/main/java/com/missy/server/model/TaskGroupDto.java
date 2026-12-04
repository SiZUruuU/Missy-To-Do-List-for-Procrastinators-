package com.missy.server.model;

import java.time.LocalDateTime;

public record TaskGroupDto(
    int groupId,
    int userId,
    String groupName,
    String colorHex,
    LocalDateTime createdAt
) {}