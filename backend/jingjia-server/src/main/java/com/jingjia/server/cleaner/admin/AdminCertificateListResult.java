package com.jingjia.server.cleaner.admin;

import java.util.List;

public record AdminCertificateListResult(
        List<AdminCertificateView> items,
        int page,
        int pageSize,
        long total) {
}
