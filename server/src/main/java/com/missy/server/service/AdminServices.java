package com.missy.server.service;

import com.missy.server.config.Database;
import com.missy.server.exception.ApiException;
import com.missy.server.model.AuditLogDto;
import com.missy.server.model.GachaModels.CosmeticDto;
import com.missy.server.model.GachaModels.GachaBannerDto;
import com.missy.server.model.SystemAnalyticsDto;
import com.missy.server.model.UserAccount;
import com.missy.server.repo.AuditLogRepo;
import com.missy.server.repo.GachaRepo;
import com.missy.server.repo.UserRepo;
import com.missy.server.security.TokenStore;
import org.mindrot.jbcrypt.BCrypt;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;
import java.util.Set;

public class AdminServices {

    private static final Set<String> VALID_CATEGORIES = Set.of("HAT", "OUTFIT", "ACCESSORY", "THEME", "BADGE");
    private static final Set<String> VALID_RARITIES = Set.of("COMMON", "RARE", "EPIC", "LEGENDARY");
    private static final Set<String> VALID_ROLES = Set.of("MEMBER", "ADMIN");

    private final Database database;
    private final UserRepo userRepo;
    private final GachaRepo gachaRepo;
    private final AuditLogRepo auditRepo;
    private final TokenStore tokenStore;

    public AdminServices(
        Database database,
        UserRepo userRepo,
        GachaRepo gachaRepo,
        AuditLogRepo auditRepo,
        TokenStore tokenStore
    ) {
        this.database = database;
        this.userRepo = userRepo;
        this.gachaRepo = gachaRepo;
        this.auditRepo = auditRepo;
        this.tokenStore = tokenStore;
    }

    public List<UserAccount> listUsers() throws SQLException {
        return userRepo.findAll();
    }

    public UserAccount createUser(
        int adminUserId,
        String username,
        String email,
        String rawPassword,
        String roleName
    ) throws SQLException {
        if (username == null || username.isBlank() || username.trim().length() < 3) {
            throw ApiException.badRequest("Username must be at least 3 characters");
        }
        if (email == null || email.isBlank() || !email.contains("@")) {
            throw ApiException.badRequest("Valid email is required");
        }
        if (rawPassword == null || rawPassword.length() < 6) {
            throw ApiException.badRequest("Password must be at least 6 characters");
        }
        String safeRole = (roleName == null || roleName.isBlank()) ? "MEMBER" : roleName.trim().toUpperCase();
        if (!VALID_ROLES.contains(safeRole)) {
            throw ApiException.badRequest("Role must be MEMBER or ADMIN");
        }

        String hash = BCrypt.hashpw(rawPassword, BCrypt.gensalt(12));

        try (Connection conn = database.connect()) {
            conn.setAutoCommit(false);
            try {
                UserAccount created = userRepo.createUser(
                    conn, username.trim(), email.trim().toLowerCase(), hash, safeRole
                );
                auditRepo.insert(
                    conn, adminUserId, "USER_CREATED", "USER", created.userId(),
                    "Created " + safeRole + " account: " + created.username()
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

    public void setUserActive(int adminUserId, int targetUserId, boolean isActive) throws SQLException {
        if (adminUserId == targetUserId && !isActive) {
            throw ApiException.badRequest("Admins cannot deactivate their own account");
        }
        try (Connection conn = database.connect()) {
            conn.setAutoCommit(false);
            try {
                if (!userRepo.setActive(conn, targetUserId, isActive)) {
                    throw ApiException.notFound("Target user not found");
                }
                auditRepo.insert(
                    conn, adminUserId,
                    isActive ? "USER_ACTIVATED" : "USER_DEACTIVATED",
                    "USER", targetUserId,
                    "Set is_active=" + isActive
                );
                conn.commit();
            } catch (RuntimeException | SQLException e) {
                conn.rollback();
                throw e;
            }
        }
        if (!isActive) {
            tokenStore.revokeByUserId(targetUserId);
        }
    }

    public List<GachaBannerDto> listAllBanners() throws SQLException {
        return gachaRepo.findBanners(false);
    }

    public void updateBannerStock(int adminUserId, int bannerId, int newRemainingPulls) throws SQLException {
        if (newRemainingPulls < 0) {
            throw ApiException.badRequest("remainingPulls cannot be negative");
        }
        try (Connection conn = database.connect()) {
            conn.setAutoCommit(false);
            try {
                if (!gachaRepo.updateBannerStock(conn, bannerId, newRemainingPulls)) {
                    throw ApiException.notFound("Gacha banner not found");
                }
                auditRepo.insert(
                    conn, adminUserId, "BANNER_STOCK_UPDATED", "GACHA_BANNER", bannerId,
                    "Updated remaining_pulls to " + newRemainingPulls
                );
                conn.commit();
            } catch (RuntimeException | SQLException e) {
                conn.rollback();
                throw e;
            }
        }
    }

    public CosmeticDto createCosmetic(
        int adminUserId,
        int bannerId,
        String name,
        String category,
        String rarity
    ) throws SQLException {
        if (name == null || name.isBlank()) {
            throw ApiException.badRequest("Cosmetic name is required");
        }
        String safeCat = category == null ? "" : category.trim().toUpperCase();
        String safeRarity = rarity == null ? "" : rarity.trim().toUpperCase();
        if (!VALID_CATEGORIES.contains(safeCat)) {
            throw ApiException.badRequest("Invalid category. Allowed: " + VALID_CATEGORIES);
        }
        if (!VALID_RARITIES.contains(safeRarity)) {
            throw ApiException.badRequest("Invalid rarity. Allowed: " + VALID_RARITIES);
        }

        try (Connection conn = database.connect()) {
            conn.setAutoCommit(false);
            try {
                CosmeticDto created = gachaRepo.createCosmetic(conn, bannerId, name.trim(), safeCat, safeRarity);
                auditRepo.insert(
                    conn, adminUserId, "COSMETIC_CREATED", "COSMETIC", created.cosmeticId(),
                    "Added '" + created.name() + "' (" + safeRarity + ") to banner #" + bannerId
                );
                conn.commit();
                return created;
            } catch (SQLException e) {
                conn.rollback();
                if ("23505".equals(e.getSQLState())) {
                    throw ApiException.conflict("Cosmetic name already exists");
                }
                if ("23503".equals(e.getSQLState())) {
                    throw ApiException.notFound("Target gacha banner not found");
                }
                throw e;
            }
        }
    }

    public SystemAnalyticsDto getSystemAnalytics() throws SQLException {
        String sql = """
            SELECT
                (SELECT COUNT(*) FROM users) AS total_users,
                (SELECT COUNT(*) FROM users WHERE is_active = TRUE) AS active_users,
                (SELECT COUNT(*) FROM tasks) AS total_tasks,
                (SELECT COUNT(*) FROM tasks WHERE status = 'COMPLETED') AS completed_tasks,
                (SELECT COUNT(*) FROM gacha_pulls) AS total_gacha_pulls,
                (SELECT COUNT(*) FROM audit_logs) AS total_audit_logs
            """;
        try (Connection conn = database.connect();
             PreparedStatement ps = conn.prepareStatement(sql);
             ResultSet rs = ps.executeQuery()) {
            rs.next();
            return new SystemAnalyticsDto(
                rs.getInt("total_users"),
                rs.getInt("active_users"),
                rs.getInt("total_tasks"),
                rs.getInt("completed_tasks"),
                rs.getInt("total_gacha_pulls"),
                rs.getInt("total_audit_logs")
            );
        }
    }

    public List<AuditLogDto> getAuditLogs(int limit) throws SQLException {
        return auditRepo.findRecent(limit);
    }
}