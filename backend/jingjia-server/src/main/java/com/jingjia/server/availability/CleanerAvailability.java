package com.jingjia.server.availability;

import java.util.List;

public record CleanerAvailability(
        String cleanerId,
        String displayName,
        String ratingAvg,
        long ratingCount,
        List<ServiceStartRange> serviceStartRanges) {
}
