package com.jingjia.server.review;

import java.util.List;

/** 评价分页列表响应。 */
public record ReviewListResult(
        List<ReviewView> items,
        int page,
        int pageSize,
        long total) {
}
