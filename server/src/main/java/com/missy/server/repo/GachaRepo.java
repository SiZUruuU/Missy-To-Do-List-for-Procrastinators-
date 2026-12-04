package com.missy.server.repo;

import com.missy.server.config.Database;
import com.missy.server.model.GachaModels.CosmeticDto;
import com.missy.server.model.GachaModels.GachaBannerDto;
import com.missy.server.model.GachaModels.UserCosmeticDto;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;

public class GachaRepo {

    private final Database database;

    public GachaRepo(Database database) {
        this.database = database;
    }

    public List<GachaBannerDto> findBanners(boolean activeOnly) throws SQLException {
        String sql = activeOnly
            ? "SELECT banner_id, name, pull_cost, remaining_pulls, is_active FROM gacha_banners WHERE is_active = TRUE ORDER BY banner_id ASC"
            : "SELECT banner_id, name, pull_cost, remaining_pulls, is_active FROM gacha_banners ORDER BY banner_id ASC";

        List<GachaBannerDto> banners = new ArrayList<>();
        try (Connection conn = database.connect();
             PreparedStatement ps = conn.prepareStatement(sql);
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                int bannerId = rs.getInt("banner_id");
                List<CosmeticDto> cosmetics = findCosmeticsByBanner(conn, bannerId, activeOnly);
                banners.add(new GachaBannerDto(
                    bannerId,
                    rs.getString("name"),
                    rs.getInt("pull_cost"),
                    rs.getInt("remaining_pulls"),
                    rs.getBoolean("is_active"),
                    cosmetics
                ));
            }
        }
        return banners;
    }

    public List<CosmeticDto> findCosmeticsByBanner(Connection conn, int bannerId, boolean activeOnly) throws SQLException {
        String sql = activeOnly
            ? "SELECT cosmetic_id, banner_id, name, category, rarity, is_active FROM cosmetics WHERE banner_id = ? AND is_active = TRUE ORDER BY cosmetic_id ASC"
            : "SELECT cosmetic_id, banner_id, name, category, rarity, is_active FROM cosmetics WHERE banner_id = ? ORDER BY cosmetic_id ASC";
        List<CosmeticDto> list = new ArrayList<>();
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, bannerId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    list.add(new CosmeticDto(
                        rs.getInt("cosmetic_id"),
                        rs.getInt("banner_id"),
                        rs.getString("name"),
                        rs.getString("category"),
                        rs.getString("rarity"),
                        rs.getBoolean("is_active")
                    ));
                }
            }
        }
        return list;
    }

    public List<UserCosmeticDto> findUserCosmetics(int userId) throws SQLException {
        String sql = """
            SELECT uc.cosmetic_id, c.name, c.category, c.rarity,
                   uc.quantity, uc.is_equipped, uc.acquired_at
            FROM user_cosmetics uc
            JOIN cosmetics c ON c.cosmetic_id = uc.cosmetic_id
            WHERE uc.user_id = ?
            ORDER BY uc.acquired_at DESC
            """;
        List<UserCosmeticDto> items = new ArrayList<>();
        try (Connection conn = database.connect();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, userId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    items.add(new UserCosmeticDto(
                        rs.getInt("cosmetic_id"),
                        rs.getString("name"),
                        rs.getString("category"),
                        rs.getString("rarity"),
                        rs.getInt("quantity"),
                        rs.getBoolean("is_equipped"),
                        rs.getTimestamp("acquired_at").toLocalDateTime()
                    ));
                }
            }
        }
        return items;
    }

    public boolean updateBannerStock(Connection conn, int bannerId, int newRemainingPulls) throws SQLException {
        String sql = "UPDATE gacha_banners SET remaining_pulls = ? WHERE banner_id = ?";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, newRemainingPulls);
            ps.setInt(2, bannerId);
            return ps.executeUpdate() > 0;
        }
    }

    public CosmeticDto createCosmetic(
        Connection conn,
        int bannerId,
        String name,
        String category,
        String rarity
    ) throws SQLException {
        String sql = """
            INSERT INTO cosmetics (banner_id, name, category, rarity, is_active)
            VALUES (?, ?, ?, ?, TRUE)
            RETURNING cosmetic_id, banner_id, name, category, rarity, is_active
            """;
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, bannerId);
            ps.setString(2, name);
            ps.setString(3, category);
            ps.setString(4, rarity);
            try (ResultSet rs = ps.executeQuery()) {
                rs.next();
                return new CosmeticDto(
                    rs.getInt("cosmetic_id"),
                    rs.getInt("banner_id"),
                    rs.getString("name"),
                    rs.getString("category"),
                    rs.getString("rarity"),
                    rs.getBoolean("is_active")
                );
            }
        }
    }
}