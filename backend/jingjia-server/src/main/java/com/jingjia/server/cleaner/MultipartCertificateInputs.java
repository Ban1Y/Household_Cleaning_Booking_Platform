package com.jingjia.server.cleaner;

import com.jingjia.common.error.ApiException;
import com.jingjia.common.error.FieldErrors;
import org.springframework.util.MultiValueMap;

import java.time.DateTimeException;
import java.time.LocalDate;
import java.util.Set;

final class MultipartCertificateInputs {

    static final Set<String> ALLOWED_PARTS = Set.of(
            "file", "certType", "certNo", "issuingAuthority", "validFrom", "validUntil");
    static final Set<String> CERT_TYPES = Set.of(
            "HEALTH_CERT", "QUALIFICATION_CERT", "TRAINING_CERT", "ID_CARD");
    private static final Set<String> ALLOWED_CONTENT_TYPES = Set.of(
            "application/pdf", "image/jpeg", "image/png");

    private MultipartCertificateInputs() {
    }

    record Form(String certType, String certNo, String issuingAuthority,
                LocalDate validFrom, LocalDate validUntil) {
    }

    static Form parse(MultiValueMap<String, String> form) {
        String certType = parseCertType(form.getFirst("certType"));
        String certNo = requiredText(form.getFirst("certNo"), "certNo", 64);
        String issuingAuthority = optionalText(form.getFirst("issuingAuthority"), "issuingAuthority", 128);
        LocalDate validFrom = parseOptionalDate(form.getFirst("validFrom"), "validFrom");
        LocalDate validUntil = parseOptionalDate(form.getFirst("validUntil"), "validUntil");
        if ("HEALTH_CERT".equals(certType) && validUntil == null) {
            throw ApiException.invalid(FieldErrors.required("/validUntil", "健康证必须填写有效期"));
        }
        if (validFrom != null && validUntil != null && validUntil.isBefore(validFrom)) {
            throw ApiException.invalid(FieldErrors.outOfRange(
                    "/validUntil", "validUntil 不能早于 validFrom"));
        }
        return new Form(certType, certNo, issuingAuthority, validFrom, validUntil);
    }

    static String parseCertType(String raw) {
        if (raw == null) {
            throw ApiException.invalid(FieldErrors.required("/certType"));
        }
        String value = raw.strip();
        if (!CERT_TYPES.contains(value)) {
            throw ApiException.invalid(FieldErrors.invalidFormat(
                    "/certType", "必须为 HEALTH_CERT、QUALIFICATION_CERT、TRAINING_CERT 或 ID_CARD"));
        }
        return value;
    }

    static String normalizeContentType(String raw) {
        if (raw == null) {
            throw ApiException.of(com.jingjia.common.error.ErrorCode.UNSUPPORTED_MEDIA_TYPE,
                    "证书文件仅支持 application/pdf、image/jpeg、image/png");
        }
        String value = raw.split(";", 2)[0].strip().toLowerCase(java.util.Locale.ROOT);
        if (!ALLOWED_CONTENT_TYPES.contains(value)) {
            throw ApiException.of(com.jingjia.common.error.ErrorCode.UNSUPPORTED_MEDIA_TYPE,
                    "证书文件仅支持 application/pdf、image/jpeg、image/png");
        }
        return value;
    }

    static String validateFileName(String raw) {
        if (raw == null) {
            throw ApiException.invalid(FieldErrors.invalidFormat("/file", "缺少原始文件名"));
        }
        String value = raw.strip();
        if (value.isEmpty() || value.contains("/") || value.contains("\\") || value.contains("\0")
                || ".".equals(value) || "..".equals(value)
                || value.codePoints().anyMatch(Character::isISOControl)) {
            throw ApiException.invalid(FieldErrors.invalidFormat("/file", "文件名不合法"));
        }
        if (value.codePointCount(0, value.length()) > 255) {
            throw ApiException.invalid(FieldErrors.outOfRange("/file", "文件名长度不能超过255"));
        }
        return value;
    }

    private static String requiredText(String raw, String field, int max) {
        if (raw == null) {
            throw ApiException.invalid(FieldErrors.required("/" + field));
        }
        String value = raw.strip();
        if (value.codePoints().anyMatch(Character::isISOControl)) {
            throw ApiException.invalid(FieldErrors.invalidFormat("/" + field, "不得含控制字符"));
        }
        int length = value.codePointCount(0, value.length());
        if (length < 1 || length > max) {
            throw ApiException.invalid(FieldErrors.outOfRange(
                    "/" + field, "长度必须为1—" + max));
        }
        return value;
    }

    private static String optionalText(String raw, String field, int max) {
        if (raw == null) {
            return null;
        }
        String value = raw.strip();
        if (value.codePoints().anyMatch(Character::isISOControl)) {
            throw ApiException.invalid(FieldErrors.invalidFormat("/" + field, "不得含控制字符"));
        }
        if (value.codePointCount(0, value.length()) > max) {
            throw ApiException.invalid(FieldErrors.outOfRange(
                    "/" + field, "长度不能超过" + max));
        }
        return value.isEmpty() ? null : value;
    }

    private static LocalDate parseOptionalDate(String raw, String field) {
        if (raw == null) {
            return null;
        }
        String value = raw.strip();
        if (value.isEmpty()) {
            return null;
        }
        if (!value.matches("[0-9]{4}-[0-9]{2}-[0-9]{2}")) {
            throw ApiException.invalid(FieldErrors.invalidFormat(
                    "/" + field, "必须为 YYYY-MM-DD 格式的日期"));
        }
        try {
            return LocalDate.parse(value);
        } catch (DateTimeException e) {
            throw ApiException.invalid(FieldErrors.invalidFormat(
                    "/" + field, "日期不合法"));
        }
    }
}
