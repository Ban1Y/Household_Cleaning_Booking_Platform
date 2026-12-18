package com.jingjia.server.availability.admin;

public record CleanerView(
        String cleanerId,
        String displayName,
        boolean enabled,
        String qualificationStatus,
        String healthCertValidUntil,
        String scheduleVersion) {
}
