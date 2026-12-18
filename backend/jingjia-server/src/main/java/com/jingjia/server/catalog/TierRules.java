package com.jingjia.server.catalog;

import com.jingjia.common.error.ApiException;
import com.jingjia.common.error.FieldErrors;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

/**
 * 阶梯规则校验（规格 §4.2）：
 * <ul>
 *   <li>{@code AREA_TIER}：1–10 档；首档 min=0.00；档 i max == 档 i+1 min；末档 max=null；每档 max > min；</li>
 *   <li>{@code FIXED}：恰好 1 档，min=0.00、max=null。</li>
 * </ul>
 * 数组顺序即 tierNo（从 1 连续递增），返回值里的 tierNo 按此重排。
 */
public final class TierRules {

    public static final int MIN_TIERS = 1;
    public static final int MAX_TIERS = 10;
    private static final BigDecimal MAX_PRICE = new BigDecimal("99999.99");
    private static final BigDecimal ZERO = new BigDecimal("0.00");

    private TierRules() {
    }

    public static List<ServiceTier> validate(PricingMode mode, List<ServiceTier> rawTiers) {
        if (mode == null) {
            throw new IllegalArgumentException("pricingMode 不能为空");
        }
        if (rawTiers == null) {
            throw ApiException.invalid(FieldErrors.invalidType("/tiers", "必须为数组"));
        }
        int size = rawTiers.size();
        if (size < MIN_TIERS || size > MAX_TIERS) {
            throw ApiException.invalid(FieldErrors.outOfRange("/tiers", "阶梯数量必须为 1 至 10 档"));
        }

        List<ServiceTier> tiers = new ArrayList<>(size);
        for (int i = 0; i < size; i++) {
            ServiceTier tier = rawTiers.get(i);
            String base = "/tiers/" + i;
            if (tier == null) {
                throw ApiException.invalid(FieldErrors.invalidType(base, "阶梯不能为空"));
            }
            if (tier.minAreaSqm() == null) {
                throw ApiException.invalid(FieldErrors.required(base + "/minAreaSqm"));
            }
            if (tier.minAreaSqm().compareTo(BigDecimal.ZERO) < 0) {
                throw ApiException.invalid(FieldErrors.outOfRange(
                        base + "/minAreaSqm", "最小面积不能小于 0.00"));
            }
            if (tier.maxAreaSqm() != null && tier.maxAreaSqm().compareTo(tier.minAreaSqm()) <= 0) {
                throw ApiException.invalid(FieldErrors.outOfRange(
                        base + "/maxAreaSqm", "每档最大面积必须大于最小面积"));
            }
            if (tier.price() == null) {
                throw ApiException.invalid(FieldErrors.required(base + "/price"));
            }
            if (tier.price().compareTo(BigDecimal.ZERO) < 0 || tier.price().compareTo(MAX_PRICE) > 0) {
                throw ApiException.invalid(FieldErrors.outOfRange(
                        base + "/price", "金额必须在 0.00 至 99999.99 之间"));
            }
            if (tier.durationMinutes() < 1 || tier.durationMinutes() > 1440) {
                throw ApiException.invalid(FieldErrors.outOfRange(
                        base + "/durationMinutes", "工时必须在 1 至 1440 分钟之间"));
            }
            tiers.add(new ServiceTier(
                    i + 1,
                    AreaFormat.normalize(tier.minAreaSqm()),
                    tier.maxAreaSqm() == null ? null : AreaFormat.normalize(tier.maxAreaSqm()),
                    MoneyFormat.normalize(tier.price()),
                    tier.durationMinutes()));
        }

        if (mode == PricingMode.FIXED) {
            validateFixed(tiers);
        } else {
            validateAreaTier(tiers);
        }
        return List.copyOf(tiers);
    }

    private static void validateFixed(List<ServiceTier> tiers) {
        if (tiers.size() != 1) {
            throw ApiException.invalid(FieldErrors.outOfRange("/tiers", "FIXED 模式必须恰好 1 档"));
        }
        ServiceTier only = tiers.get(0);
        if (only.minAreaSqm().compareTo(ZERO) != 0) {
            throw ApiException.invalid(FieldErrors.invalidFormat(
                    "/tiers/0/minAreaSqm", "FIXED 模式首档最小面积必须为 0.00"));
        }
        if (only.maxAreaSqm() != null) {
            throw ApiException.invalid(FieldErrors.invalidFormat(
                    "/tiers/0/maxAreaSqm", "FIXED 模式必须无上限（maxAreaSqm 为 null）"));
        }
    }

    private static void validateAreaTier(List<ServiceTier> tiers) {
        if (tiers.get(0).minAreaSqm().compareTo(ZERO) != 0) {
            throw ApiException.invalid(FieldErrors.invalidFormat(
                    "/tiers/0/minAreaSqm", "首档最小面积必须为 0.00"));
        }
        int last = tiers.size() - 1;
        for (int i = 0; i <= last; i++) {
            ServiceTier tier = tiers.get(i);
            if (i < last) {
                if (tier.maxAreaSqm() == null) {
                    throw ApiException.invalid(FieldErrors.invalidFormat(
                            "/tiers/" + i + "/maxAreaSqm", "非末档必须提供最大面积"));
                }
                ServiceTier next = tiers.get(i + 1);
                if (next.minAreaSqm().compareTo(tier.maxAreaSqm()) != 0) {
                    throw ApiException.invalid(FieldErrors.invalidFormat(
                            "/tiers/" + (i + 1) + "/minAreaSqm",
                            "阶梯必须连续衔接：最小面积应等于上一档最大面积"));
                }
            } else if (tier.maxAreaSqm() != null) {
                throw ApiException.invalid(FieldErrors.invalidFormat(
                        "/tiers/" + i + "/maxAreaSqm", "末档最大面积必须为 null"));
            }
        }
    }
}
