package com.jingjia.server.cleaner.admin;

import com.jingjia.server.cleaner.CertificateRow;
import com.jingjia.server.cleaner.CleanerCertificateView;
import com.jingjia.server.web.UtcTimes;

public record AdminCertificateView(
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
        String updatedAt,
        String cleanerName,
        String cleanerLoginName) {

    public static AdminCertificateView from(CertificateRow row) {
        CleanerCertificateView base = CleanerCertificateView.from(row);
        return new AdminCertificateView(
                base.certificateId(),
                base.cleanerId(),
                base.certType(),
                base.certNo(),
                base.issuingAuthority(),
                base.validFrom(),
                base.validUntil(),
                base.fileName(),
                base.contentType(),
                base.sizeBytes(),
                base.reviewStatus(),
                base.rejectReason(),
                base.reviewedAt(),
                base.rowVersion(),
                base.createdAt(),
                base.updatedAt(),
                row.getCleanerName(),
                row.getCleanerLoginName());
    }
}
