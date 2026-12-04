package com.missy.server.model;

import java.time.LocalDateTime;
import java.util.List;

public final class GachaModels {

    private GachaModels() {}

    public record CosmeticDto(
        int cosmeticId,
        int bannerId,
        String name,
        String category,
        String rarity,
        boolean isActive
    ) {}

    public record GachaBannerDto(
        int bannerId,
        String name,
        int pullCost,
        int remainingPulls,
        boolean isActive,
        List<CosmeticDto> cosmetics
    ) {}

    public record UserCosmeticDto(
        int cosmeticId,
        String name,
        String category,
        String rarity,
        int quantity,
        boolean isEquipped,
        LocalDateTime acquiredAt
    ) {}

    public record GachaPullResultDto(
        int pullId,
        int bannerId,
        String bannerName,
        CosmeticDto wonCosmetic,
        int pointsSpent,
        int remainingBannerPulls,
        int newPointBalance
    ) {}
}