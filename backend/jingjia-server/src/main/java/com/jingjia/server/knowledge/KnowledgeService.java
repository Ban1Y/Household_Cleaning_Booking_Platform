package com.jingjia.server.knowledge;

import com.jingjia.ai.knowledge.KnowledgeFiles;
import com.jingjia.common.error.ApiException;
import com.jingjia.common.error.ErrorCode;
import com.jingjia.common.error.FieldErrors;
import com.jingjia.server.command.CommandExecutor;
import com.jingjia.server.command.CommandOutcome;
import com.jingjia.server.command.CommandResult;
import com.jingjia.server.command.CommandSpec;
import com.jingjia.server.security.AdminAccess;
import com.jingjia.server.task.JobService;
import com.jingjia.server.web.UtcTimes;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.MultiValueMap;
import org.springframework.web.multipart.MultipartFile;
import tools.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

@Service
public class KnowledgeService {

    private static final String OPERATION = "uploadKnowledgeDocument";
    private static final String PATH = "/api/v1/admin/knowledge-documents";
    private static final Set<String> LIST_PARAMS = Set.of(
            "page", "pageSize", "documentKey", "topicTag");

    private final KnowledgeMapper mapper;
    private final KnowledgeFiles files;
    private final ObjectMapper json;
    private final JobService jobs;
    private final AdminAccess admin;
    private final CommandExecutor commands;

    public KnowledgeService(KnowledgeMapper mapper, KnowledgeFiles files, ObjectMapper json,
                            JobService jobs, AdminAccess admin, CommandExecutor commands) {
        this.mapper = mapper;
        this.files = files;
        this.json = json;
        this.jobs = jobs;
        this.admin = admin;
        this.commands = commands;
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public KnowledgeDocumentListResult list(long actorId, MultiValueMap<String, String> query) {
        admin.require(actorId);
        if (query != null) {
            for (var entry : query.entrySet()) {
                if (!LIST_PARAMS.contains(entry.getKey()) || entry.getValue().size() != 1) {
                    throw ApiException.invalid(FieldErrors.notAllowed(
                            "/" + entry.getKey(), "未知或重复查询参数"));
                }
            }
        }
        String documentKey = query == null ? null
                : KnowledgeInputs.documentKey(query.getFirst("documentKey"));
        String topicTag = query == null ? null
                : KnowledgeInputs.topicTag(query.getFirst("topicTag"));
        int page = KnowledgeInputs.page(
                query == null ? null : query.getFirst("page"), "page", 1, 10000);
        int pageSize = KnowledgeInputs.page(
                query == null ? null : query.getFirst("pageSize"), "pageSize", 20, 100);
        List<KnowledgeDocumentView> items = mapper
                .list(documentKey, topicTag, pageSize, (page - 1) * pageSize)
                .stream()
                .map(row -> KnowledgeDocumentView.from(row, json))
                .toList();
        return new KnowledgeDocumentListResult(
                items, page, pageSize, mapper.count(documentKey, topicTag));
    }

    public CommandResult upload(long actorId, MultipartFile file, MultiValueMap<String, String> form,
                                String idempotencyKey, String requestId) {
        admin.require(actorId);
        String title = KnowledgeInputs.title(form.getFirst("title"));
        String documentKey = KnowledgeInputs.documentKey(form.getFirst("documentKey"));
        List<String> topicTags = KnowledgeInputs.topicTags(form.getFirst("topicTags"));
        String source = KnowledgeInputs.source(form.getFirst("source"));
        if (file == null) {
            throw ApiException.invalid(FieldErrors.required("/file"));
        }
        String fileName = KnowledgeInputs.fileName(file.getOriginalFilename());
        String contentType = KnowledgeInputs.contentType(file.getContentType());
        if (file.getSize() > KnowledgeFiles.MAX_BYTES) {
            throw ApiException.of(ErrorCode.PAYLOAD_TOO_LARGE)
                    .detail("limitBytes", KnowledgeFiles.MAX_BYTES);
        }
        KnowledgeFiles.Stored stored;
        try (var in = file.getInputStream()) {
            stored = files.store(in, contentType);
        } catch (KnowledgeFiles.FileLimitException e) {
            throw ApiException.of(ErrorCode.PAYLOAD_TOO_LARGE)
                    .detail("limitBytes", KnowledgeFiles.MAX_BYTES);
        } catch (KnowledgeFiles.InvalidFileException e) {
            throw ApiException.of(ErrorCode.UNSUPPORTED_MEDIA_TYPE,
                    "文件不是有效PDF或UTF-8文本");
        } catch (IOException e) {
            throw ApiException.of(ErrorCode.RETRYABLE_STORAGE_ERROR);
        }
        // t_knowledge_document 的 CHECK 约束要求 size_bytes >= 1；零字节文件仍允许入库后由任务判定 VALIDATION_FAILED。
        long persistedSize = Math.max(1L, stored.bytes());

        Map<String, Object> digestContent = new LinkedHashMap<>();
        digestContent.put("title", title);
        digestContent.put("documentKey", documentKey);
        digestContent.put("topicTags", KnowledgeInputs.normalizedTags(topicTags));
        digestContent.put("source", source);
        digestContent.put("fileName", fileName);
        digestContent.put("contentType", stored.contentType());
        digestContent.put("fileSha256", stored.hash());

        UploadInput input = new UploadInput(title, documentKey, topicTags, source,
                fileName, stored, persistedSize);
        return commands.executeWithContentHash(
                CommandSpec.of(OPERATION, "POST", PATH),
                idempotencyKey,
                digestContent,
                requestId,
                () -> applyUpload(actorId, input),
                this::isVisible);
    }

    private CommandOutcome<Map<String, Object>> applyUpload(long actorId, UploadInput input) {
        admin.require(actorId);
        String documentKey = input.documentKey() == null
                ? generateDocumentKey()
                : input.documentKey();
        int version;
        int headInserted = mapper.insertHeadIfAbsent(documentKey);
        if (headInserted == 1) {
            version = 1;
        } else {
            Integer desired = mapper.lockHead(documentKey);
            if (desired == null) {
                throw ApiException.internal();
            }
            if (desired == Integer.MAX_VALUE) {
                throw ApiException.of(ErrorCode.RESOURCE_VERSION_CONFLICT);
            }
            version = desired + 1;
            if (mapper.advance(documentKey, desired, version) != 1) {
                throw ApiException.internal();
            }
        }
        KnowledgeRow row = new KnowledgeRow();
        row.documentKey = documentKey;
        row.version = version;
        row.title = input.title();
        row.topicTags = json.writeValueAsString(input.topicTags());
        row.source = input.source();
        row.contentType = input.stored().contentType();
        row.sizeBytes = input.persistedSize();
        row.filePath = input.stored().path();
        row.latestJobId = null;
        mapper.insert(row);

        String businessKey = "KNOWLEDGE_INDEX:" + documentKey + ":" + version;
        String payload = json.writeValueAsString(Map.of(
                "documentId", row.id,
                "documentKey", documentKey,
                "version", version));
        long jobId = jobs.enqueue("KNOWLEDGE_INDEX", businessKey, actorId, documentKey, payload);
        if (mapper.setLatestJob(row.id, jobId) != 1) {
            throw ApiException.internal();
        }

        Map<String, Object> data = new LinkedHashMap<>();
        data.put("documentKey", documentKey);
        data.put("version", String.valueOf(version));
        data.put("jobId", String.valueOf(jobId));
        data.put("indexStatus", "PENDING");
        data.put("fileName", input.fileName());
        data.put("contentType", input.stored().contentType());
        data.put("sizeBytes", input.stored().bytes());
        data.put("uploadedAt", UtcTimes.format(Instant.now()));
        return new CommandOutcome<>(202, "/api/v1/jobs/" + jobId, data, String.valueOf(jobId));
    }

    private String generateDocumentKey() {
        for (int i = 0; i < 8; i++) {
            String candidate = "doc-" + UUID.randomUUID().toString()
                    .replace("-", "").substring(0, 8);
            if (mapper.desired(candidate) == null) {
                return candidate;
            }
        }
        throw ApiException.internal();
    }

    private boolean isVisible(long actorId, String resource) {
        admin.require(actorId);
        if (resource == null) {
            return false;
        }
        try {
            return mapper.byJob(Long.parseLong(resource)) != null;
        } catch (NumberFormatException e) {
            return false;
        }
    }

    private record UploadInput(
            String title,
            String documentKey,
            List<String> topicTags,
            String source,
            String fileName,
            KnowledgeFiles.Stored stored,
            long persistedSize) {
    }
}
