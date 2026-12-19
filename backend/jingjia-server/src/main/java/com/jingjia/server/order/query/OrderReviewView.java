package com.jingjia.server.order.query;

import java.util.List;

/** 订单评价视图（规格 §6.8 ReviewView）。 */
public record OrderReviewView(
        String reviewId,
        String orderId,
        int rating,
        String content,
        List<String> tags,
        boolean anonymous,
        String createdAt) {
}
