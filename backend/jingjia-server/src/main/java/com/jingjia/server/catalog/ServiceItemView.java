package com.jingjia.server.catalog;

import java.util.List;

public record ServiceItemView(
        String serviceItemId,
        String code,
        String name,
        String description,
        String pricingMode,
        String currency,
        boolean enabled,
        String catalogVersion,
        List<TierView> tiers,
        String createdAt,
        String updatedAt) {
}
