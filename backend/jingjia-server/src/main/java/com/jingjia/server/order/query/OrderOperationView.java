package com.jingjia.server.order.query;

import com.jingjia.server.order.OrderOperationRow;
import com.jingjia.server.web.UtcTimes;

/** 订单操作记录视图（规格 §6.6 operations[]）。 */
public record OrderOperationView(
        String operationId,
        String action,
        String quoteId,
        String actorId,
        String payloadSummary,
        String requestId,
        String createdAt) {

    public static OrderOperationView from(OrderOperationRow row) {
        return new OrderOperationView(
                String.valueOf(row.getId()),
                row.getAction(),
                row.getQuoteId() == null ? null : String.valueOf(row.getQuoteId()),
                String.valueOf(row.getActorId()),
                row.getPayloadSummary(),
                row.getRequestId(),
                UtcTimes.format(row.getCreatedAt()));
    }
}
