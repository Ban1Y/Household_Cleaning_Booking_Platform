package com.jingjia.server.availability.admin;

import java.util.List;

public record CleanerWindowsResult(
        String cleanerId,
        String rangeStart,
        String rangeEnd,
        String scheduleVersion,
        List<WindowView> windows) {
}
