package com.jingjia.server.order.query;

import com.jingjia.server.order.BookingItemSnapshot;
import com.jingjia.server.order.RulesSnapshot;
import com.jingjia.server.order.exception.ExceptionView;
import com.jingjia.server.order.quote.QuoteItemSnapshot;

import java.util.List;

/** 订单详情（规格 §6.6 OrderDetail）。 */
public record OrderDetail(
        String orderId,
        String orderNo,
        String state,
        String rowVersion,
        String employerId,
        String houseId,
        String cleanerId,
        String serviceStart,
        String occupiedStart,
        String committedEnd,
        String effectiveEnd,
        String approvedQuoteId,
        String approvedQuoteVersion,
        List<QuoteItemSnapshot> approvedItems,
        String pendingQuoteId,
        String acceptDeadline,
        String address,
        String houseLabel,
        String layout,
        String areaSqm,
        List<BookingItemSnapshot> bookingItems,
        RulesSnapshot rulesSnapshot,
        String actualStart,
        String actualFinish,
        String serviceResult,
        OrderReviewView review,
        List<OrderOperationView> operations,
        List<OrderStateLogView> stateLog,
        List<ExceptionView> exceptions,
        String createdAt,
        String updatedAt) {
}
