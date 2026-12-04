package com.missy.server.model;

public record MiniTaskDto(
    int miniTaskId,
    int taskId,
    String title,
    boolean isDone,
    int sortOrder
) {}