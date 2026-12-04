package com.missy.server.model;

import java.time.LocalDateTime;

public record UserAccount(
    int userId,
    String username,
    String email,
    String roleName,
    boolean isActive,
    LocalDateTime createdAt
) {}