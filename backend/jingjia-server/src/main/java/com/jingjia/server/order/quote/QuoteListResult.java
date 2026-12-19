package com.jingjia.server.order.quote;

import java.util.List;

/** 报价分页列表响应。 */
public record QuoteListResult(
        List<QuoteView> items,
        int page,
        int pageSize,
        long total) {
}
