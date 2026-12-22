package com.jingjia.server.knowledge;

import com.jingjia.common.error.ApiException;
import com.jingjia.common.error.ErrorCode;
import com.jingjia.server.task.JobLease;
import com.jingjia.server.task.JobRow;
import com.jingjia.server.task.JobService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import tools.jackson.databind.ObjectMapper;

/** 知识版本发布：只通过 JobService.complete 的 fenced 事务回调调用。 */
@Service
public class KnowledgePublication {

    private final KnowledgeMapper mapper;
    private final ObjectMapper json;
    private final JobService jobs;

    public KnowledgePublication(KnowledgeMapper mapper, ObjectMapper json, JobService jobs) {
        this.mapper = mapper;
        this.json = json;
        this.jobs = jobs;
    }

    public boolean publish(JobLease lease, int expectedChunks) {
        return jobs.complete(lease, job -> persist(job, expectedChunks));
    }

    public void persist(JobRow job, int expectedChunks) {
        if (!TransactionSynchronizationManager.isActualTransactionActive()) {
            throw new IllegalStateException("Publication requires fenced job transaction");
        }
        if (!"KNOWLEDGE_INDEX".equals(job.type) || expectedChunks < 1) {
            throw ApiException.internal();
        }
        String key;
        int version;
        try {
            var payload = json.readTree(job.payload);
            key = payload.has("documentKey")
                    ? payload.path("documentKey").asString()
                    : payload.path("document_key").asString();
            version = payload.path("version").asInt(-1);
        } catch (RuntimeException e) {
            throw ApiException.internal();
        }
        Integer desired = key == null || key.isBlank() ? null : mapper.lockHead(key);
        KnowledgeMapper.PublicationDocument doc =
                version < 1 ? null : mapper.document(key, version, job.id);
        if (desired == null || doc == null || doc.pageCount == null || doc.charCount == null
                || doc.chunks != expectedChunks || doc.invalidChunks != 0) {
            throw ApiException.of(ErrorCode.INVALID_ARGUMENT, "知识版本尚未完整索引");
        }
        mapper.markOldSuperseded(key, doc.id);
        if (mapper.markCurrentActive(doc.id) != 1) {
            throw ApiException.internal();
        }
        if (mapper.activate(key, version) != 1) {
            throw ApiException.internal();
        }
    }
}
