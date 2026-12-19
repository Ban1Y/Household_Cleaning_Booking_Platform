package com.jingjia.server.order.exception;

import java.util.List;

/** 运营异常列表响应。 */
public record OrderExceptionListResult(
        List<ExceptionView> items,
        int page,
        int pageSize,
        long total) {
}
