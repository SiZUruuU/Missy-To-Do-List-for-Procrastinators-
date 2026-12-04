package com.missy.server.service;

import com.missy.server.config.Database;
import com.missy.server.exception.ApiException;
import com.missy.server.model.ProfileSummaryDto;
import com.missy.server.model.UserAccount;
import com.missy.server.repo.AuditLogRepo;
import com.missy.server.repo.UserRepo;
import com.missy.server.security.SessionUser;
import com.missy.server.security.TokenStore;
import org.mindrot.jbcrypt.BCrypt;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.util.Map;

public class AuthService {

    private final Database database;
    private final UserRepo userRepo;
    private final AuditLogRepo auditRepo;
    private final TokenStore tokenStore;

    public AuthService(
        Database database,
        UserRepo userRepo,
        AuditLogRepo auditRepo,
        TokenStore tokenStore
    ) {
        this.database = database;
        this.userRepo = userRepo;
        this.auditRepo = auditRepo;
        this.tokenStore = tokenStore;
    }

    public UserAccount registerMember(String username, String email, String rawPassword) throws SQLException {
        if (username == null || username.isBlank() || username.trim().length() < 3) {
            throw ApiException.badRequest("Username must be at least 3 characters");
        }
        if (email == null || email.isBlank() || !email.contains("@")) {
            throw ApiException.badRequest("Valid email is required");
        }
        if (rawPassword == null || rawPassword.length() < 6) {
            throw ApiException.badRequest("Password must be at least 6 characters");
        }

        String hash = BCrypt.hashpw(rawPassword, BCrypt.gensalt(12));

        try (Connection conn = database.connect()) {
            conn.setAutoCommit(false);
            try {
                UserAccount created = userRepo.createUser(
                    conn, username.trim(), email.trim().toLowerCase(), hash, "MEMBER"
                );
                auditRepo.insert(
                    conn, created.userId(), "USER_REGISTERED", "USER", created.userId(),
                    "Registered MEMBER account: " + created.username()
                );
                conn.commit();
                return created;
            } catch (SQLException e) {
                conn.rollback();
                if ("23505".equals(e.getSQLState())) {
                    throw ApiException.conflict("Username or email already exists");
                }
                throw e;
            }
        }
    }

    public Map<String, Object> login(String username, String rawPassword) throws SQLException {
        if (username == null || username.isBlank() || rawPassword == null || rawPassword.isBlank()) {
            throw ApiException.badRequest("Username and password are required");
        }

        UserRepo.AuthRecord auth = userRepo.findAuthByUsername(username.trim())
            .orElseThrow(() -> ApiException.unauthorized("Invalid username or password"));

        if (!auth.account().isActive()) {
            throw ApiException.unauthorized("Account is deactivated");
        }
        if (!BCrypt.checkpw(rawPassword, auth.passwordHash())) {
            throw ApiException.unauthorized("Invalid username or password");
        }

        SessionUser session = new SessionUser(
            auth.account().userId(),
            auth.account().username(),
            auth.account().roleName()
        );
        String token = tokenStore.issue(session);
        return Map.of("token", token, "user", auth.account());
    }

    public void logout(String token) {
        tokenStore.revoke(token);
    }

    public ProfileSummaryDto getProfile(int userId) throws SQLException {
        UserAccount user = userRepo.findById(userId)
            .orElseThrow(() -> ApiException.notFound("User not found"));
        if (!user.isActive()) {
            throw ApiException.unauthorized("Account is deactivated");
        }
        int balance = userRepo.getPointBalance(userId);
        UserRepo.StreakSummary streak = userRepo.getStreak(userId);
        int owned = userRepo.countOwnedCosmetics(userId);
        return new ProfileSummaryDto(user, balance, streak.currentStreak(), streak.longestStreak(), owned);
    }

    public void seedDemoAccountsIfEmpty() throws SQLException {
        if (userRepo.countUsers() > 0) {
            return;
        }

        try (Connection conn = database.connect()) {
            conn.setAutoCommit(false);
            try {
                UserAccount m1 = userRepo.createUser(
                    conn, "member", "member@missy.local",
                    BCrypt.hashpw("member123", BCrypt.gensalt(12)), "MEMBER"
                );
                UserAccount m2 = userRepo.createUser(
                    conn, "member2", "member2@missy.local",
                    BCrypt.hashpw("member123", BCrypt.gensalt(12)), "MEMBER"
                );
                UserAccount admin = userRepo.createUser(
                    conn, "admin", "admin@missy.local",
                    BCrypt.hashpw("admin123", BCrypt.gensalt(12)), "ADMIN"
                );

                String ptSql = """
                    INSERT INTO point_transactions (user_id, points_delta, reason, note)
                    VALUES (?, 150, 'ADMIN_ADJUSTMENT', 'Starter demo points')
                    """;
                try (PreparedStatement ps = conn.prepareStatement(ptSql)) {
                    ps.setInt(1, m1.userId());
                    ps.executeUpdate();
                    ps.setInt(1, m2.userId());
                    ps.executeUpdate();
                }

                auditRepo.insert(
                    conn, admin.userId(), "DEMO_ACCOUNTS_SEEDED", "USER", admin.userId(),
                    "Seeded member, member2, and admin accounts"
                );
                conn.commit();
            } catch (SQLException e) {
                conn.rollback();
                throw e;
            }
        }
    }
}