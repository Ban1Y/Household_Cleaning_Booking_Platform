package com.jingjia.server.knowledge;

import com.jingjia.ai.knowledge.DocumentParser;
import com.jingjia.ai.knowledge.EmbeddingPort;
import com.jingjia.ai.knowledge.KnowledgeFiles;
import com.jingjia.ai.knowledge.KnowledgeIndex;
import com.jingjia.common.error.ApiException;
import com.jingjia.common.error.ErrorCode;
import com.jingjia.server.ai.AiCallLogService;
import com.jingjia.server.ai.AiCallRow;
import com.jingjia.server.task.JobHandler;
import com.jingjia.server.task.JobLease;
import com.jingjia.server.task.JobRow;
import com.jingjia.server.task.JobService;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import tools.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

@Component
public class KnowledgeIndexHandler implements JobHandler {

    private final KnowledgeMapper mapper;
    private final KnowledgeIndex index;
    private final KnowledgePublication publication;
    private final JobService jobs;
    private final AiCallLogService callLogs;
    private final EmbeddingPort embeddings;
    private final VectorProperties vectorProperties;
    private final ObjectMapper json;

    public KnowledgeIndexHandler(KnowledgeMapper mapper, KnowledgeIndex index,
                                 KnowledgePublication publication, JobService jobs,
                                 AiCallLogService callLogs, EmbeddingPort embeddings,
                                 VectorProperties vectorProperties, ObjectMapper json) {
        this.mapper = mapper;
        this.index = index;
        this.publication = publication;
        this.jobs = jobs;
        this.callLogs = callLogs;
        this.embeddings = embeddings;
        this.vectorProperties = vectorProperties;
        this.json = json;
    }

    @Override
    public boolean supports(String type) {
        return "KNOWLEDGE_INDEX".equals(type);
    }

    @Override
    public Consumer<JobRow> prepare(JobLease lease, JobRow job) {
        if (TransactionSynchronizationManager.isActualTransactionActive()) {
            throw new IllegalStateException("Knowledge indexing requires no transaction");
        }
        KnowledgeRow doc = mapper.byJob(job.id);
        if (doc == null) {
            throw ApiException.of(ErrorCode.JOB_NOT_RETRYABLE);
        }
        long started = System.nanoTime();
        KnowledgeIndex.Prepared prepared;
        try {
            if (!Files.isRegularFile(filesPath(doc.filePath))) {
                throw new NoSuchFileException(doc.filePath);
            }
            prepared = index.prepare(
                    doc.filePath, doc.contentType, lease.claimToken(), vectorProperties.isEnabled());
            if (prepared.chunks().isEmpty()) {
                logCall(job, doc, started, "VALIDATION_FAILED", "VALIDATION_FAILED");
                jobs.failWithCode(lease, "VALIDATION_FAILED",
                        "资料解析为空或没有任何可切块内容", false, r -> {
                        });
                throw new JobService.StaleLeaseException();
            }
        } catch (JobService.StaleLeaseException e) {
            throw e;
        } catch (DocumentParser.DocumentLimitException e) {
            logCall(job, doc, started, "VALIDATION_FAILED", "INVALID_ARGUMENT");
            jobs.failWithCode(lease, "INVALID_ARGUMENT", "资料超出解析上限", false,
                    r -> mapper.actual(job.id, e.pages, e.chars));
            throw new JobService.StaleLeaseException();
        } catch (KnowledgeFiles.InvalidFileException e) {
            logCall(job, doc, started, "VALIDATION_FAILED", "INVALID_ARGUMENT");
            throw ApiException.of(ErrorCode.INVALID_ARGUMENT, "资料或索引输出不合法");
        } catch (NoSuchFileException e) {
            logCall(job, doc, started, "FAILED", "RETRYABLE_STORAGE_ERROR");
            throw ApiException.of(ErrorCode.RETRYABLE_STORAGE_ERROR);
        } catch (IOException e) {
            logCall(job, doc, started, "FAILED", "RETRYABLE_STORAGE_ERROR");
            throw ApiException.of(ErrorCode.RETRYABLE_STORAGE_ERROR);
        } catch (IllegalArgumentException e) {
            logCall(job, doc, started, "VALIDATION_FAILED", "INVALID_ARGUMENT");
            throw ApiException.of(ErrorCode.INVALID_ARGUMENT, "资料或索引输出不合法");
        } catch (RuntimeException e) {
            logCall(job, doc, started, "FAILED", "AI_UNAVAILABLE");
            throw ApiException.of(ErrorCode.AI_UNAVAILABLE);
        }
        int expectedChunks = prepared.chunks().size();
        return current -> {
            if (prepared.path() != null && !Files.isRegularFile(Path.of(prepared.path()))) {
                throw ApiException.of(ErrorCode.RETRYABLE_STORAGE_ERROR);
            }
            mapper.deleteChunks(doc.id);
            for (KnowledgeIndex.Chunk chunk : prepared.chunks()) {
                mapper.chunk(doc.id, doc.version, chunk.key(), chunk.locator(),
                        chunk.hash(), chunk.text());
            }
            if (mapper.indexed(doc.id, prepared.pages(), prepared.chars(), prepared.path(),
                    prepared.space(), prepared.model(), prepared.dimensions(),
                    prepared.strategy()) != 1) {
                throw ApiException.internal();
            }
            publication.persist(current, expectedChunks);
            logCall(current, doc, started, "SUCCEEDED", null);
        };
    }

    private static Path filesPath(String raw) {
        return Path.of(raw).toAbsolutePath().normalize();
    }

    private void logCall(JobRow job, KnowledgeRow doc, long started, String outcome, String error) {
        String rawName = doc.filePath == null ? "" : Path.of(doc.filePath).getFileName().toString();
        String inputHash = rawName.matches("raw-[a-f0-9]{64}\\.bin")
                ? rawName.substring(4, 68)
                : KnowledgeFiles.hash(doc.documentKey + ":" + doc.version);
        AiCallRow row = new AiCallRow();
        row.scene = "KNOWLEDGE_INDEX";
        row.actorId = job.actorId;
        row.inputHash = inputHash;
        row.promptVersion = KnowledgeIndex.STRATEGY;
        row.modelId = embeddings.modelId();
        row.documentVersions = json.writeValueAsString(List.of(
                Map.of("documentKey", doc.documentKey, "version", String.valueOf(doc.version))));
        row.outcome = outcome;
        row.errorCode = error;
        row.latencyMs = (int) Math.min(600_000L,
                (System.nanoTime() - started) / 1_000_000L);
        callLogs.insert(row);
    }
}
