package com.jingjia.server.catalog;

import java.math.BigDecimal;

/** 保洁项目的一档阶梯价。面积区间为左闭右开 {@code [minAreaSqm, maxAreaSqm)}；末档 max 为 null。 */
public record ServiceTier(
        int tierNo,
        BigDecimal minAreaSqm,
        BigDecimal maxAreaSqm,
        BigDecimal price,
        int durationMinutes) {

    public ServiceTier withTierNo(int newTierNo) {
        return new ServiceTier(newTierNo, minAreaSqm, maxAreaSqm, price, durationMinutes);
    }
}
