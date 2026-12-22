package com.jingjia.server.knowledge;

import com.jingjia.server.task.JobResultResolver;
import com.jingjia.server.task.JobRow;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

@Component
public class KnowledgeJobResultResolver implements JobResultResolver {

    private final KnowledgeMapper mapper;

    public KnowledgeJobResultResolver(KnowledgeMapper mapper) {
        this.mapper = mapper;
    }

    @Override
    public boolean supports(String type) {
        return "KNOWLEDGE_INDEX".equals(type);
    }

    @Override
    public Result resolve(JobRow row) {
        KnowledgeRow doc = mapper.byJob(row.id);
        if (doc == null || !"SUCCEEDED".equals(row.status)) {
            return new Result(null, false, null);
        }
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("documentKey", doc.documentKey);
        result.put("version", String.valueOf(doc.version));
        result.put("chunkCount", doc.chunkCount == null ? 0L : doc.chunkCount);
        boolean active = doc.published && Objects.equals(doc.activeVersion, doc.version);
        if (active) {
            return new Result(result, false, null);
        }
        String reason = doc.staleReason != null
                ? doc.staleReason
                : (!Objects.equals(doc.activeVersion, doc.version)
                ? "SUPERSEDED" : "NO_LONGER_CURRENT");
        return new Result(result, true, reason);
    }
}
