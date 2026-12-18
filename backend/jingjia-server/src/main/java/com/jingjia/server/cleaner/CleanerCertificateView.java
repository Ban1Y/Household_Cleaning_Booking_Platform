package com.jingjia.server.cleaner;

import com.jingjia.server.web.UtcTimes;

public record CleanerCertificateView(
        String certificateId,
        String cleanerId,
        String certType,
        String certNo,
        String issuingAuthority,
        String validFrom,
        String validUntil,
        String fileName,
        String contentType,
        long sizeBytes,
        String reviewStatus,
        String rejectReason,
        String reviewedAt,
        String rowVersion,
        String createdAt,
        String updatedAt) {

    public static CleanerCertificateView from(CertificateRow row) {
        return new CleanerCertificateView(
                String.valueOf(row.getId()),
                String.valueOf(row.getCleanerId()),
                row.getCertType(),
                row.getCertNo(),
                row.getIssuingAuthority(),
                row.getValidFrom() == null ? null : row.getValidFrom().toString(),
                row.getValidUntil() == null ? null : row.getValidUntil().toString(),
                row.getFileName(),
                row.getContentType(),
                row.getSizeBytes() == null ? 0L : row.getSizeBytes(),
                row.getReviewStatus(),
                row.getRejectReason(),
                UtcTimes.format(row.getReviewedAt()),
                String.valueOf(row.getRowVersion()),
                UtcTimes.format(row.getCreatedAt()),
                UtcTimes.format(row.getUpdatedAt()));
    }
}
