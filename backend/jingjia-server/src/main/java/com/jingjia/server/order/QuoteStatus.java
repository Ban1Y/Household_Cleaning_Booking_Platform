package com.jingjia.server.order;

/** 报价状态（规格 §4.6.1）。 */
public enum QuoteStatus {
    PENDING,
    CONFIRMED,
    REJECTED,
    EXPIRED,
    SUPERSEDED,
    WITHDRAWN
}
