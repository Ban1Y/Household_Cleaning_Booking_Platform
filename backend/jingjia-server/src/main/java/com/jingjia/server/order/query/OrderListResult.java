package com.jingjia.server.order.query;

import java.util.List;

public record OrderListResult(List<OrderSummary> items, int page, int pageSize, long total) {
}
