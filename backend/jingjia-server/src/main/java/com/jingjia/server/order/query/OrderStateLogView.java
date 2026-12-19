package com.jingjia.server.order.query;

import com.jingjia.server.order.OrderStateLogRow;
import com.jingjia.server.web.UtcTimes;

/** 订单状态流水视图（规格 §6.6 stateLog[]）。 */
public record OrderStateLogView(
        String stateLogId,
        String fromState,
        String toState,
        String action,
        String actorId,
        String requestId,
        String createdAt) {

    public static OrderStateLogView from(OrderStateLogRow row) {
        return new OrderStateLogView(
                String.valueOf(row.getId()),
                row.getFromState(),
                row.getToState(),
                row.getAction(),
                String.valueOf(row.getActorId()),
                row.getRequestId(),
                UtcTimes.format(row.getCreatedAt()));
    }
}
