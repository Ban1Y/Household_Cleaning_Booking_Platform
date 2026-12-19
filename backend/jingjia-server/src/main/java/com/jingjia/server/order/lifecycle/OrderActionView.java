package com.jingjia.server.order.lifecycle;

/** 生命周期动作、改期、延时统一返回结构（规格 §6.6 OrderActionView）。 */
public record OrderActionView(
        String orderId,
        String state,
        String rowVersion,
        String serviceStart,
        String occupiedStart,
        String committedEnd,
        String effectiveEnd,
        String acceptDeadline,
        String updatedAt) {
}
