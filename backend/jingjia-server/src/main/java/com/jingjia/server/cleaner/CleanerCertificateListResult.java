package com.jingjia.server.cleaner;

import java.util.List;

public record CleanerCertificateListResult(
        List<CleanerCertificateView> items,
        int page,
        int pageSize,
        long total) {
}
