package com.jingjia.server.catalog;

public record TierView(
        int tierNo,
        String minAreaSqm,
        String maxAreaSqm,
        String price,
        int durationMinutes) {
}
