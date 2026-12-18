package com.jingjia.server.availability.admin;

import java.util.List;

public record CleanerListResult(
        List<CleanerView> items,
        int page,
        int pageSize,
        long total) {
}
