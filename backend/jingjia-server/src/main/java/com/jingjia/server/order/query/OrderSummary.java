package com.jingjia.server.order.query;

/** 订单列表投影（规格 §6.6 OrderSummary）。 */
public record OrderSummary(
        String orderId,
        String orderNo,
        String state,
        String rowVersion,
        String employerId,
        String houseId,
        String cleanerId,
        String serviceStart,
        String committedEnd,
        String effectiveEnd,
        String approvedQuoteId,
        String pendingQuoteId,
        String acceptDeadline,
        String createdAt,
        String updatedAt) {
}
