package com.jingjia.server.order.exception;

import com.jingjia.server.web.UtcTimes;

/** 异常记录视图（规格 §6.11.5 ExceptionView）。 */
public record ExceptionView(
        String exceptionId,
        String type,
        String orderId,
        String requestId,
        String requestedTargetEnd,
        String committedEnd,
        String actualFinish,
        Integer overPlanMinutes,
        String recordedAt,
        boolean resolved,
        String createdAt) {

    public static ExceptionView from(OrderExceptionRow row) {
        return new ExceptionView(
                String.valueOf(row.getId()),
                row.getType(),
                String.valueOf(row.getOrderId()),
                row.getRequestId(),
                UtcTimes.format(row.getRequestedTargetEnd()),
                UtcTimes.format(row.getCommittedEnd()),
                UtcTimes.format(row.getActualFinish()),
                row.getOverPlanMinutes(),
                UtcTimes.format(row.getRecordedAt()),
                row.isResolved(),
                UtcTimes.format(row.getCreatedAt()));
    }
}
