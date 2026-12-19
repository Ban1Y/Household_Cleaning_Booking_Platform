package com.jingjia.server.order;

import java.time.Instant;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

/** 订单号生成：{@code "JJ" + yyyyMMdd(serviceStart 的 Asia/Shanghai 日期) + %03d(id)}。 */
public final class OrderNo {

    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("yyyyMMdd");

    private OrderNo() {
    }

    public static String generate(Instant serviceStart, long orderId) {
        String date = DATE.format(serviceStart.atZone(OrderTimes.serviceZone()).toLocalDate());
        return "JJ" + date + String.format(Locale.ROOT, "%03d", orderId);
    }
}
