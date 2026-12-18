package com.jingjia.server.availability;

import java.util.List;

public record CleanerAvailabilityResult(
        String date,
        String timeZone,
        int totalMinutes,
        List<CleanerAvailability> cleaners) {
}
