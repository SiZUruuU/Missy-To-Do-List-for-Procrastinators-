package com.missy.server.model;

public record ProfileSummaryDto(
    UserAccount user,
    int pointBalance,
    int currentStreak,
    int longestStreak,
    int ownedCosmeticsCount
) {}