package com.jingjia.server.catalog;

import java.math.BigDecimal;
import java.util.List;

/** 按房屋面积解析阶梯档（左闭右开）与行工时计算。 */
public final class TierPricingResolver {

    private TierPricingResolver() {
    }

    /**
     * 解析面积命中的阶梯：找到唯一满足 {@code min <= area && (max == null || area < max)} 的档。
     * {@code FIXED} 模式任意面积取唯一档。
     */
    public static ServiceTier resolve(PricingMode mode, List<ServiceTier> tiers, BigDecimal areaSqm) {
        if (mode == PricingMode.FIXED) {
            if (tiers == null || tiers.size() != 1) {
                throw new IllegalStateException("FIXED 模式必须恰好一档");
            }
            return tiers.get(0);
        }
        if (mode != PricingMode.AREA_TIER) {
            throw new IllegalArgumentException("未知计价模式：" + mode);
        }
        if (tiers == null || tiers.isEmpty()) {
            throw new IllegalStateException("AREA_TIER 模式缺少阶梯");
        }
        if (areaSqm == null) {
            throw new IllegalArgumentException("areaSqm 不能为空");
        }
        for (ServiceTier tier : tiers) {
            boolean atLeastMin = areaSqm.compareTo(tier.minAreaSqm()) >= 0;
            boolean belowMax = tier.maxAreaSqm() == null || areaSqm.compareTo(tier.maxAreaSqm()) < 0;
            if (atLeastMin && belowMax) {
                return tier;
            }
        }
        throw new IllegalStateException("面积 " + areaSqm.toPlainString() + " 未匹配任何阶梯");
    }

    /** 行工时：{@code durationMinutes * quantity}，整数计算。 */
    public static int lineMinutes(int durationMinutes, int quantity) {
        return Math.multiplyExact(durationMinutes, quantity);
    }
}
