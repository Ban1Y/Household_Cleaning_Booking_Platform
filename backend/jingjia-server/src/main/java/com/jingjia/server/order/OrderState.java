package com.jingjia.server.order;

/** 订单状态（规格 §4.5.1）。 */
public enum OrderState {
    RESERVED,
    ACCEPTED,
    EN_ROUTE,
    ARRIVED,
    QUOTE_PENDING,
    READY_FOR_SERVICE,
    SERVICING,
    COMPLETED,
    CLOSED,
    CANCELLED;

    public static boolean isValid(String value) {
        if (value == null) {
            return false;
        }
        for (OrderState state : values()) {
            if (state.name().equals(value)) {
                return true;
            }
        }
        return false;
    }
}
