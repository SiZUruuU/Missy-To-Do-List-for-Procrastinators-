package com.missy.server.security;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.Optional;
import java.util.Properties;
import java.util.concurrent.ConcurrentHashMap;

public class TokenStore {

    private final ConcurrentHashMap<String, SessionUser> activeTokens = new ConcurrentHashMap<>();
    private final SecureRandom secureRandom = new SecureRandom();
    private final Path storePath;

    public TokenStore() {
        this(Path.of(System.getProperty("user.home"), ".missy-todo", "server-sessions.properties"));
    }

    public TokenStore(Path storePath) {
        this.storePath = storePath;
        loadFromDisk();
    }

    public String issue(SessionUser user) {
        byte[] bytes = new byte[32];
        secureRandom.nextBytes(bytes);
        String token = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        activeTokens.put(token, user);
        saveToDisk();
        return token;
    }

    public Optional<SessionUser> find(String token) {
        if (token == null || token.isBlank()) {
            return Optional.empty();
        }
        return Optional.ofNullable(activeTokens.get(token));
    }

    public boolean revoke(String token) {
        if (token == null || token.isBlank()) {
            return false;
        }
        boolean removed = activeTokens.remove(token) != null;
        if (removed) {
            saveToDisk();
        }
        return removed;
    }

    public void revokeByUserId(int userId) {
        boolean changed = activeTokens.entrySet().removeIf(entry -> entry.getValue().userId() == userId);
        if (changed) {
            saveToDisk();
        }
    }

    private void loadFromDisk() {
        if (storePath == null || !Files.exists(storePath)) {
            return;
        }
        Properties props = new Properties();
        try (InputStream in = Files.newInputStream(storePath)) {
            props.load(in);
        } catch (IOException ignored) {
            return;
        }
        for (String token : props.stringPropertyNames()) {
            String raw = props.getProperty(token);
            if (raw == null || raw.isBlank()) {
                continue;
            }
            String[] parts = raw.split("\\|", 3);
            if (parts.length != 3) {
                continue;
            }
            try {
                int userId = Integer.parseInt(parts[0]);
                activeTokens.put(token, new SessionUser(userId, parts[1], parts[2]));
            } catch (NumberFormatException ignored) {
            }
        }
    }

    private synchronized void saveToDisk() {
        if (storePath == null) {
            return;
        }
        try {
            if (storePath.getParent() != null) {
                Files.createDirectories(storePath.getParent());
            }
            Properties props = new Properties();
            activeTokens.forEach((token, user) ->
                props.setProperty(token, user.userId() + "|" + user.username() + "|" + user.roleName())
            );
            try (OutputStream out = Files.newOutputStream(storePath)) {
                props.store(out, "MISSY server active sessions");
            }
        } catch (IOException ignored) {
        }
    }
}
