package com.jingjia.server.order;

/** 订单内预约项目快照（规格 §6.6 BookingItemSnapshot）。 */
public record BookingItemSnapshot(
        String serviceItemId,
        String code,
        String name,
        String pricingMode,
        String areaSqm,
        String unitPrice,
        String currency,
        int quantity,
        int durationMinutes,
        int lineMinutes,
        String catalogVersion) {
}
