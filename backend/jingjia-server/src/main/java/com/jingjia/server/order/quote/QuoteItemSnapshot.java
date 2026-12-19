package com.jingjia.server.order.quote;

/** 报价条目快照（规格 §6.7 QuoteItemSnapshot）。 */
public record QuoteItemSnapshot(
        String lineKey,
        String serviceItemId,
        String nameSnapshot,
        String pricingMode,
        String areaSqm,
        String unitPrice,
        String currency,
        int quantity,
        int durationMinutes,
        int lineMinutes,
        boolean isExtra) {
}
