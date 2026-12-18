package com.jingjia.server.cleaner;

import com.jingjia.common.error.ApiException;
import com.jingjia.common.error.ErrorCode;
import com.jingjia.common.error.FieldErrors;
import com.jingjia.common.identity.Role;
import com.jingjia.server.command.CommandExecutor;
import com.jingjia.server.command.CommandOutcome;
import com.jingjia.server.command.CommandResult;
import com.jingjia.server.command.CommandSpec;
import com.jingjia.server.user.UserEntity;
import com.jingjia.server.user.UserMapper;
import com.jingjia.server.web.UtcTimes;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.MultiValueMap;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

@Service
public class CleanerCertificateService {

    private static final Set<String> LIST_PARAMS = Set.of("page", "pageSize");

    private final CleanerCertificateMapper mapper;
    private final CertificateStorage storage;
    private final CleanerQualificationService qualificationService;
    private final UserMapper users;
    private final CommandExecutor commands;

    public CleanerCertificateService(CleanerCertificateMapper mapper,
                                     CertificateStorage storage,
                                     CleanerQualificationService qualificationService,
                                     UserMapper users,
                                     CommandExecutor commands) {
        this.mapper = mapper;
        this.storage = storage;
        this.qualificationService = qualificationService;
        this.users = users;
        this.commands = commands;
    }

    // ------------------------------------------------------------------ 上传

    public CommandResult upload(long actor, MultipartFile file, MultiValueMap<String, String> form,
                                String key, String requestId) {
        requireCleanerUser(actor);
        if (file == null) {
            throw ApiException.invalid(FieldErrors.required("/file"));
        }
        String fileName = MultipartCertificateInputs.validateFileName(file.getOriginalFilename());
        String contentType = MultipartCertificateInputs.normalizeContentType(file.getContentType());
        long declaredSize = file.getSize();
        if (declaredSize > CertificateStorage.MAX_BYTES) {
            throw ApiException.of(ErrorCode.PAYLOAD_TOO_LARGE)
                    .detail("limitBytes", CertificateStorage.MAX_BYTES);
        }
        if (declaredSize < 1) {
            throw ApiException.invalid(FieldErrors.outOfRange("/file", "文件大小必须为1字节至5MB"));
        }
        byte[] bytes;
        try {
            bytes = file.getBytes();
        } catch (IOException e) {
            throw ApiException.of(ErrorCode.RETRYABLE_STORAGE_ERROR);
        }
        if (bytes.length < 1) {
            throw ApiException.invalid(FieldErrors.outOfRange("/file", "文件大小必须为1字节至5MB"));
        }
        if (bytes.length > CertificateStorage.MAX_BYTES) {
            throw ApiException.of(ErrorCode.PAYLOAD_TOO_LARGE)
                    .detail("limitBytes", CertificateStorage.MAX_BYTES);
        }
        MultipartCertificateInputs.Form fields = MultipartCertificateInputs.parse(form);
        String fileSha256 = sha256Hex(bytes);
        UploadInput input = new UploadInput(fields, fileName, contentType, bytes, fileSha256);

        Map<String, Object> digestContent = new LinkedHashMap<>();
        digestContent.put("certType", fields.certType());
        digestContent.put("certNo", fields.certNo());
        digestContent.put("issuingAuthority", fields.issuingAuthority());
        digestContent.put("validFrom", fields.validFrom() == null ? null : fields.validFrom().toString());
        digestContent.put("validUntil", fields.validUntil() == null ? null : fields.validUntil().toString());
        digestContent.put("fileName", fileName);
        digestContent.put("contentType", contentType);
        digestContent.put("fileSha256", fileSha256);

        return commands.executeWithContentHash(
                CommandSpec.of("uploadCertificate", "POST", "/api/v1/cleaner/certificates"),
                key,
                digestContent,
                requestId,
                () -> applyUpload(actor, input),
                this::isVisible);
    }

    private CommandOutcome<CleanerCertificateView> applyUpload(long actor, UploadInput input) {
        requireCleanerUser(actor);
        CleanerAccountRow cleaner = mapper.lockCleaner(actor);
        if (cleaner == null) {
            throw ApiException.of(ErrorCode.RESOURCE_NOT_FOUND);
        }
        LocalDateTime now = UtcTimes.nowUtc();
        String storedName = storage.store(input.bytes());
        try {
            CertificateRow row = new CertificateRow();
            row.setCleanerId(actor);
            row.setCertType(input.fields().certType());
            row.setCertNo(input.fields().certNo());
            row.setIssuingAuthority(input.fields().issuingAuthority());
            row.setValidFrom(input.fields().validFrom());
            row.setValidUntil(input.fields().validUntil());
            row.setFilePath(storedName);
            row.setFileName(input.fileName());
            row.setContentType(input.contentType());
            row.setSizeBytes((long) input.bytes().length);
            row.setFileHash(input.fileSha256());
            row.setReviewStatus("PENDING");
            row.setRowVersion(1);
            row.setCreatedAt(now);
            row.setUpdatedAt(now);
            mapper.insert(row);
            qualificationService.recalculateLocked(actor, now);
            return CommandOutcome.created(
                    "/api/v1/cleaner/certificates/" + row.getId(),
                    CleanerCertificateView.from(row),
                    String.valueOf(row.getId()));
        } catch (RuntimeException e) {
            storage.deleteQuietly(storedName);
            throw e;
        }
    }

    // ------------------------------------------------------------------ 查询

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public CleanerCertificateListResult list(long actor, MultiValueMap<String, String> query) {
        requireCleanerUser(actor);
        assertAllowedQueryParams(query);
        int page = parsePaging(query.getFirst("page"), "page", 1, 1, 10000);
        int pageSize = parsePaging(query.getFirst("pageSize"), "pageSize", 20, 1, 100);
        int offset = (page - 1) * pageSize;
        List<CleanerCertificateView> items = mapper.listByCleaner(actor, pageSize, offset).stream()
                .map(CleanerCertificateView::from)
                .toList();
        return new CleanerCertificateListResult(items, page, pageSize, mapper.countByCleaner(actor));
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public CleanerQualificationView qualification(long actor) {
        requireCleanerUser(actor);
        CleanerQualificationRow row = mapper.findQualification(actor);
        if (row == null) {
            throw ApiException.of(ErrorCode.RESOURCE_NOT_FOUND);
        }
        return CleanerQualificationView.from(row);
    }

    // ------------------------------------------------------------------ 工具

    private UserEntity requireCleanerUser(long actor) {
        UserEntity user = users.findById(actor);
        if (user == null || !user.isEnabled()) {
            throw ApiException.of(ErrorCode.UNAUTHENTICATED);
        }
        if (user.getRole() != Role.CLEANER) {
            throw ApiException.of(ErrorCode.FORBIDDEN);
        }
        return user;
    }

    private boolean isVisible(long actor, String resource) {
        UserEntity user = users.findById(actor);
        if (user == null || !user.isEnabled() || user.getRole() != Role.CLEANER) {
            return false;
        }
        if (resource == null) {
            return false;
        }
        try {
            CertificateRow row = mapper.findById(Long.parseLong(resource));
            return row != null && Long.valueOf(actor).equals(row.getCleanerId());
        } catch (NumberFormatException e) {
            return false;
        }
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

    private static String sha256Hex(byte[] bytes) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(bytes));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("运行环境缺少 SHA-256", e);
        }
    }

    private record UploadInput(MultipartCertificateInputs.Form fields, String fileName,
                               String contentType, byte[] bytes, String fileSha256) {
    }
}
