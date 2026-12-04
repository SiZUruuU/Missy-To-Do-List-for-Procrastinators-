package com.missy.server.service;

import com.missy.server.config.Database;
import com.missy.server.exception.ApiException;
import com.missy.server.model.GachaModels.CosmeticDto;
import com.missy.server.model.GachaModels.GachaBannerDto;
import com.missy.server.model.GachaModels.GachaPullResultDto;
import com.missy.server.model.GachaModels.UserCosmeticDto;
import com.missy.server.repo.AuditLogRepo;
import com.missy.server.repo.GachaRepo;
import com.missy.server.repo.UserRepo;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;

public class GachaService {

    private final Database database;
    private final GachaRepo gachaRepo;
    private final UserRepo userRepo;
    private final AuditLogRepo auditRepo;

    public GachaService(Database database, GachaRepo gachaRepo, UserRepo userRepo, AuditLogRepo auditRepo) {
        this.database = database;
        this.gachaRepo = gachaRepo;
        this.userRepo = userRepo;
        this.auditRepo = auditRepo;
    }

    public List<GachaBannerDto> listActiveBanners() throws SQLException {
        return gachaRepo.findBanners(true);
    }

    public List<UserCosmeticDto> listInventory(int userId) throws SQLException {
        return gachaRepo.findUserCosmetics(userId);
    }

    /**
     * Transaction B — Constrained Resource Claim (TC-07 Row-Locked Concurrency).
     */
    public GachaPullResultDto pullFromBannerAtomic(int userId, int bannerId) throws SQLException {
        try (Connection conn = database.connect()) {
            conn.setAutoCommit(false);
            try {
                // 1. Lock user row (serializes concurrent pulls by the same user)
                try (PreparedStatement lockUser = conn.prepareStatement(
                    "SELECT user_id FROM users WHERE user_id = ? FOR UPDATE")) {
                    lockUser.setInt(1, userId);
                    try (ResultSet rs = lockUser.executeQuery()) {
                        if (!rs.next()) {
                            throw ApiException.notFound("User not found");
                        }
                    }
                }

                // 2. Row-lock the gacha banner (blocks competing users until COMMIT/ROLLBACK)
                String bannerName;
                int pullCost;
                int remainingPulls;
                boolean isActive;
                String lockBannerSql = """
                    SELECT name, pull_cost, remaining_pulls, is_active
                    FROM gacha_banners
                    WHERE banner_id = ?
                    FOR UPDATE
                    """;
                try (PreparedStatement lockBanner = conn.prepareStatement(lockBannerSql)) {
                    lockBanner.setInt(1, bannerId);
                    try (ResultSet rs = lockBanner.executeQuery()) {
                        if (!rs.next()) {
                            throw ApiException.notFound("Gacha banner not found");
                        }
                        bannerName = rs.getString("name");
                        pullCost = rs.getInt("pull_cost");
                        remainingPulls = rs.getInt("remaining_pulls");
                        isActive = rs.getBoolean("is_active");
                    }
                }

                if (!isActive) {
                    throw ApiException.conflict("This gacha banner is inactive");
                }
                if (remainingPulls <= 0) {
                    throw ApiException.conflict("Banner is sold out (remaining_pulls = 0)");
                }

                // 3. Validate user point balance
                int balance = userRepo.getPointBalance(conn, userId);
                if (balance < pullCost) {
                    throw ApiException.conflict(
                        "Insufficient points: need " + pullCost + " pts, you have " + balance + " pts"
                    );
                }

                // 4. Pick a random active cosmetic from the banner's pool
                List<CosmeticDto> pool = gachaRepo.findCosmeticsByBanner(conn, bannerId, true);
                if (pool.isEmpty()) {
                    throw ApiException.conflict("No active cosmetics in this banner");
                }
                CosmeticDto won = pool.get(ThreadLocalRandom.current().nextInt(pool.size()));

                // 5. Atomic conditional stock decrement (backed by CHECK (remaining_pulls >= 0))
                int newRemaining;
                String decSql = """
                    UPDATE gacha_banners
                    SET remaining_pulls = remaining_pulls - 1
                    WHERE banner_id = ? AND remaining_pulls > 0
                    RETURNING remaining_pulls
                    """;
                try (PreparedStatement dec = conn.prepareStatement(decSql)) {
                    dec.setInt(1, bannerId);
                    try (ResultSet rs = dec.executeQuery()) {
                        if (!rs.next()) {
                            throw ApiException.conflict("Banner is sold out");
                        }
                        newRemaining = rs.getInt("remaining_pulls");
                    }
                }

                // 6. Deduct points, grant cosmetic, insert receipt & audit log
                try (PreparedStatement pt = conn.prepareStatement("""
                    INSERT INTO point_transactions (user_id, points_delta, reason, note)
                    VALUES (?, ?, 'GACHA_PULL', ?)
                    """)) {
                    pt.setInt(1, userId);
                    pt.setInt(2, -pullCost);
                    pt.setString(3, "Pulled '" + won.name() + "' from " + bannerName);
                    pt.executeUpdate();
                }

                try (PreparedStatement uc = conn.prepareStatement("""
                    INSERT INTO user_cosmetics (user_id, cosmetic_id, quantity)
                    VALUES (?, ?, 1)
                    ON CONFLICT (user_id, cosmetic_id)
                    DO UPDATE SET quantity = user_cosmetics.quantity + 1
                    """)) {
                    uc.setInt(1, userId);
                    uc.setInt(2, won.cosmeticId());
                    uc.executeUpdate();
                }

                int pullId;
                try (PreparedStatement gp = conn.prepareStatement("""
                    INSERT INTO gacha_pulls (user_id, banner_id, cosmetic_id, points_spent)
                    VALUES (?, ?, ?, ?)
                    RETURNING pull_id
                    """)) {
                    gp.setInt(1, userId);
                    gp.setInt(2, bannerId);
                    gp.setInt(3, won.cosmeticId());
                    gp.setInt(4, pullCost);
                    try (ResultSet rs = gp.executeQuery()) {
                        rs.next();
                        pullId = rs.getInt("pull_id");
                    }
                }

                auditRepo.insert(
                    conn, userId, "GACHA_PULL", "GACHA_BANNER", bannerId,
                    "Won '" + won.name() + "' (-" + pullCost + " pts, remaining=" + newRemaining + ")"
                );

                int newBalance = userRepo.getPointBalance(conn, userId);

                // 7. Commit atomically
                conn.commit();
                return new GachaPullResultDto(
                    pullId, bannerId, bannerName, won, pullCost, newRemaining, newBalance
                );
            } catch (RuntimeException | SQLException e) {
                try {
                    conn.rollback();
                } catch (SQLException rollbackEx) {
                    e.addSuppressed(rollbackEx);
                }
                throw e;
            }
        }
    }
}