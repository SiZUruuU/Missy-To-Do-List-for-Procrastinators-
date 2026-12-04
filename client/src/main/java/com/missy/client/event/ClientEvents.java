package com.missy.client.event;

import com.missy.client.ui.States;

public final class ClientEvents {

    private ClientEvents() {}

    public record TaskCreatedEvent(int taskId) implements AppEvent {}
    public record TaskUpdatedEvent(int taskId) implements AppEvent {}
    public record TaskCompletedEvent(int taskId, int pointsAwarded, int newBalance) implements AppEvent {}
    public record TaskDeletedEvent(int taskId) implements AppEvent {}
    public record GachaPulledEvent(String cosmeticName, String rarity, int newBalance) implements AppEvent {}
    public record AdminDataChangedEvent(String summary) implements AppEvent {}
    public record ProjectChangedEvent(String summary) implements AppEvent {}
    public record AuthChangedEvent(boolean authenticated, String username, String roleName) implements AppEvent {}
    public record ScreenChangedEvent(States previous, States current) implements AppEvent {}
}
