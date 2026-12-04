package com.missy.server.security;

public record SessionUser(
    int userId,
    String username,
    String roleName
) {}