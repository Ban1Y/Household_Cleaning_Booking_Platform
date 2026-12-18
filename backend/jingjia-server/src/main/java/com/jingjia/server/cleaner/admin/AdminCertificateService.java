package com.jingjia.server.cleaner.admin;

import com.jingjia.common.error.ApiException;
import com.jingjia.common.error.ErrorCode;
import com.jingjia.common.error.FieldErrors;
import com.jingjia.server.cleaner.CertificateRow;
import com.jingjia.server.cleaner.CertificateStorage;
import com.jingjia.server.cleaner.CleanerAccountRow;
import com.jingjia.server.cleaner.CleanerCertificateMapper;
import com.jingjia.server.cleaner.CleanerQualificationService;
import com.jingjia.server.command.CommandExecutor;
import com.jingjia.server.command.CommandOutcome;
import com.jingjia.server.command.CommandResult;
import com.jingjia.server.command.CommandSpec;
import com.jingjia.server.security.AdminAccess;
import com.jingjia.server.web.InputValues;
import com.jingjia.server.web.UtcTimes;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.MultiValueMap;
import tools.jackson.databind.JsonNode;

import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Set;

@Service
public class AdminCertificateService {

    private static final Set<String> LIST_PARAMS = Set.of(
            "reviewStatus", "cleanerId", "certType", "page", "pageSize");
    private static final Set<String> REVIEW_STATUSES = Set.of("PENDING", "APPROVED", "REJECTED");
    private static final Set<String> CERT_TYPES = Set.of(
            "HEALTH_CERT", "QUALIFICATION_CERT", "TRAINING_CERT", "ID_CARD");

    private final CleanerCertificateMapper mapper;
    private final CertificateStorage storage;
    private final CleanerQualificationService qualificationService;
    private final AdminAccess admin;
    private final CommandExecutor commands;

    public AdminCertificateService(CleanerCertificateMapper mapper,
                                   CertificateStorage storage,
                                   CleanerQualificationService qualificationService,
                                   AdminAccess admin,
                                   CommandExecutor commands) {
        this.mapper = mapper;
        this.storage = storage;
        this.qualificationService = qualificationService;
        this.admin = admin;
        this.commands = commands;
    }

    // ------------------------------------------------------------------ 列表 / 详情 / 文件

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public AdminCertificateListResult list(long actor, MultiValueMap<String, String> query) {
        admin.require(actor);
        assertAllowedQueryParams(query);
        String reviewStatus = parseOptionalEnum(
                query.getFirst("reviewStatus"), "reviewStatus", REVIEW_STATUSES);
        String certType = parseOptionalEnum(
                query.getFirst("certType"), "certType", CERT_TYPES);
        Long cleanerId = null;
        String rawCleanerId = query.getFirst("cleanerId");
        if (rawCleanerId != null) {
            if (rawCleanerId.isEmpty()) {
                throw ApiException.invalid(FieldErrors.invalidFormat(
                        "/cleanerId", "必须为正整数字符串"));
            }
            cleanerId = InputValues.id(rawCleanerId, "cleanerId");
        }
        int page = parsePaging(query.getFirst("page"), "page", 1, 1, 10000);
        int pageSize = parsePaging(query.getFirst("pageSize"), "pageSize", 20, 1, 100);
        int offset = (page - 1) * pageSize;
        List<AdminCertificateView> items = mapper.listAdmin(
                        reviewStatus, cleanerId, certType, pageSize, offset).stream()
                .map(AdminCertificateView::from)
                .toList();
        return new AdminCertificateListResult(
                items, page, pageSize, mapper.countAdmin(reviewStatus, cleanerId, certType));
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public AdminCertificateView get(long actor, String rawCertificateId) {
        admin.require(actor);
        long certificateId = InputValues.id(rawCertificateId, "certificateId");
        CertificateRow row = mapper.findAdminById(certificateId);
        if (row == null) {
            throw ApiException.of(ErrorCode.RESOURCE_NOT_FOUND);
        }
        return AdminCertificateView.from(row);
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public CertificateFile file(long actor, String rawCertificateId) {
        admin.require(actor);
        long certificateId = InputValues.id(rawCertificateId, "certificateId");
        CertificateRow row = mapper.findById(certificateId);
        if (row == null) {
            throw ApiException.of(ErrorCode.RESOURCE_NOT_FOUND);
        }
        Path path = storage.resolve(row.getFilePath())
                .orElseThrow(() -> ApiException.of(ErrorCode.RESOURCE_NOT_FOUND));
        return new CertificateFile(row.getContentType(), row.getFileName(), storage.read(path));
    }

    // ------------------------------------------------------------------ 审核

    public CommandResult approve(long actor, String rawCertificateId, JsonNode body,
                                 String key, String requestId) {
        admin.require(actor);
        long certificateId = InputValues.id(rawCertificateId, "certificateId");
        InputValues.object(body, Set.of("expectedVersion"));
        int expectedVersion = InputValues.version(body, "expectedVersion");
        CertificateRow existing = mapper.findById(certificateId);
        if (existing == null) {
            throw ApiException.of(ErrorCode.RESOURCE_NOT_FOUND);
        }
        return commands.execute(
                CommandSpec.of("approveCertificate", "POST",
                        "/api/v1/admin/certificates/" + certificateId + "/approve"),
                key,
                body,
                requestId,
                () -> applyReview(actor, certificateId, existing.getCleanerId(),
                        expectedVersion, "APPROVED", null),
                this::isVisible);
    }

    public CommandResult reject(long actor, String rawCertificateId, JsonNode body,
                                String key, String requestId) {
        admin.require(actor);
        long certificateId = InputValues.id(rawCertificateId, "certificateId");
        InputValues.object(body, Set.of("expectedVersion", "reason"));
        int expectedVersion = InputValues.version(body, "expectedVersion");
        String reason = parseReason(body);
        CertificateRow existing = mapper.findById(certificateId);
        if (existing == null) {
            throw ApiException.of(ErrorCode.RESOURCE_NOT_FOUND);
        }
        return commands.execute(
                CommandSpec.of("rejectCertificate", "POST",
                        "/api/v1/admin/certificates/" + certificateId + "/reject"),
                key,
                body,
                requestId,
                () -> applyReview(actor, certificateId, existing.getCleanerId(),
                        expectedVersion, "REJECTED", reason),
                this::isVisible);
    }

    private CommandOutcome<AdminCertificateView> applyReview(long actor, long certificateId, long cleanerId,
                                                             int expectedVersion, String newStatus,
                                                             String reason) {
        admin.require(actor);
        // 规格锁顺序：先锁 t_cleaner → 再锁证书行
        CleanerAccountRow cleaner = mapper.lockCleaner(cleanerId);
        if (cleaner == null) {
            throw ApiException.of(ErrorCode.RESOURCE_NOT_FOUND);
        }
        CertificateRow current = mapper.lockById(certificateId);
        if (current == null) {
            throw ApiException.of(ErrorCode.RESOURCE_NOT_FOUND);
        }
        if (current.getRowVersion() == null || current.getRowVersion() != expectedVersion) {
            throw ApiException.of(ErrorCode.RESOURCE_VERSION_CONFLICT)
                    .field(FieldErrors.versionMismatch("/expectedVersion", "证书版本不一致"));
        }
        if (!"PENDING".equals(current.getReviewStatus())) {
            throw ApiException.of(ErrorCode.CERTIFICATE_STATE_CONFLICT);
        }
        LocalDateTime now = UtcTimes.nowUtc();
        int affected = mapper.review(certificateId, newStatus, actor, now, reason,
                expectedVersion, now);
        if (affected != 1) {
            throw new IllegalStateException("证书审核影响行数异常");
        }
        qualificationService.recalculateLocked(current.getCleanerId(), now);
        CertificateRow updated = mapper.findAdminById(certificateId);
        if (updated == null) {
            throw new IllegalStateException("证书审核后未找到记录");
        }
        return CommandOutcome.ok(AdminCertificateView.from(updated), String.valueOf(certificateId));
    }

    // ------------------------------------------------------------------ 校验

    private static String parseReason(JsonNode body) {
        JsonNode node = body.get("reason");
        if (node == null) {
            throw ApiException.invalid(FieldErrors.required("/reason"));
        }
        if (node.isNull()) {
            throw ApiException.invalid(FieldErrors.nullNotAllowed("/reason"));
        }
        if (!node.isString()) {
            throw ApiException.invalid(FieldErrors.invalidType("/reason", "必须为字符串"));
        }
        String raw = node.stringValue();
        if (raw.codePoints().anyMatch(Character::isISOControl)) {
            throw ApiException.invalid(FieldErrors.invalidFormat("/reason", "不得含控制字符"));
        }
        String trimmed = raw.strip();
        if (trimmed.isEmpty()) {
            throw ApiException.invalid(FieldErrors.required("/reason", "驳回原因不能为空"));
        }
        if (trimmed.codePointCount(0, trimmed.length()) > 500) {
            throw ApiException.invalid(FieldErrors.outOfRange("/reason", "长度必须为1—500"));
        }
        return trimmed;
    }

    private static String parseOptionalEnum(String raw, String field, Set<String> allowed) {
        if (raw == null || raw.isEmpty()) {
            return null;
        }
        if (!allowed.contains(raw)) {
            throw ApiException.invalid(FieldErrors.invalidFormat("/" + field, "取值不合法"));
        }
        return raw;
    }

    private static void assertAllowedQueryParams(MultiValueMap<String, String> query) {
        for (var entry : query.entrySet()) {
            String name = entry.getKey();
            if (!LIST_PARAMS.contains(name) || entry.getValue().size() != 1) {
                throw ApiException.invalid(FieldErrors.notAllowed(
                        "/" + name, "本接口不接受该参数或重复参数"));
            }
        }
    }

    private static int parsePaging(String raw, String name, int defaultValue, int min, int max) {
        if (raw == null || raw.isEmpty()) {
            return defaultValue;
        }
        int value;
        try {
            value = Integer.parseInt(raw);
        } catch (NumberFormatException e) {
            throw ApiException.invalid(FieldErrors.invalidFormat("/" + name, "必须为整数"));
        }
        if (value < min || value > max) {
            throw ApiException.invalid(FieldErrors.outOfRange(
                    "/" + name, "必须为 " + min + " 至 " + max + " 的整数"));
        }
        return value;
    }

    private boolean isVisible(long actor, String resource) {
        admin.require(actor);
        if (resource == null) {
            return false;
        }
        try {
            return mapper.findById(Long.parseLong(resource)) != null;
        } catch (NumberFormatException e) {
            return false;
        }
    }
}
