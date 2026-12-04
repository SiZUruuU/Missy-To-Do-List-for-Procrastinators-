package com.missy.server.model;

public record TaskCompletedResultDto(
    TaskDto task,
    int pointsAwarded,
    int newPointBalance,
    int currentStreak,
    int longestStreak
) {}