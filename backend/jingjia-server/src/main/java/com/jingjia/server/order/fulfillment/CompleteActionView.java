package com.jingjia.server.order.fulfillment;

import com.jingjia.server.order.lifecycle.OrderActionView;

/** 完工动作响应：OrderActionView 追加超时分钟与异常 ID（规格 §6.6）。 */
public record CompleteActionView(
        String orderId,
        String state,
        String rowVersion,
        String serviceStart,
        String occupiedStart,
        String committedEnd,
        String effectiveEnd,
        String acceptDeadline,
        String updatedAt,
        Integer overPlanMinutes,
        String exceptionId) {

    public static CompleteActionView from(OrderActionView base, Integer overPlanMinutes, String exceptionId) {
        return new CompleteActionView(
                base.orderId(),
                base.state(),
                base.rowVersion(),
                base.serviceStart(),
                base.occupiedStart(),
                base.committedEnd(),
                base.effectiveEnd(),
                base.acceptDeadline(),
                base.updatedAt(),
                overPlanMinutes,
                exceptionId);
    }
}
