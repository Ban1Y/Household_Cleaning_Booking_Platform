package com.jingjia.server.cleaner;

import com.jingjia.server.web.UtcTimes;

public record CleanerQualificationView(
        String cleanerId,
        String displayName,
        boolean enabled,
        String qualificationStatus,
        String healthCertValidUntil,
        String qualificationReviewedAt,
        long pendingCertificateCount,
        long approvedCertificateCount,
        String updatedAt) {

    public static CleanerQualificationView from(CleanerQualificationRow row) {
        return new CleanerQualificationView(
                String.valueOf(row.getCleanerId()),
                row.getDisplayName(),
                row.isEnabled(),
                row.getQualificationStatus(),
                row.getHealthCertValidUntil() == null ? null : row.getHealthCertValidUntil().toString(),
                UtcTimes.format(row.getQualificationReviewedAt()),
                row.getPendingCertificateCount() == null ? 0L : row.getPendingCertificateCount(),
                row.getApprovedCertificateCount() == null ? 0L : row.getApprovedCertificateCount(),
                UtcTimes.format(row.getUpdatedAt()));
    }
}
