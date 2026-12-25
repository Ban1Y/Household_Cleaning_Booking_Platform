package com.jingjia.server.knowledge;

import com.jingjia.server.web.UtcTimes;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;

import java.util.List;
import java.util.Objects;

public record KnowledgeDocumentView(
        String documentKey,
        String version,
        String title,
        List<String> topicTags,
        String source,
        String contentType,
        Long sizeBytes,
        String desiredVersion,
        String activeVersion,
        String indexStatus,
        String jobId,
        boolean published,
        String staleReason,
        String createdAt) {

    public static KnowledgeDocumentView from(KnowledgeRow row, ObjectMapper json) {
        List<String> tags = row.topicTags == null
                ? List.of()
                : json.readValue(row.topicTags, new TypeReference<List<String>>() {
                });
        boolean active = Boolean.TRUE.equals(row.published)
                && Objects.equals(row.activeVersion, row.version);
        String staleReason = Boolean.TRUE.equals(row.published) && !active
                ? "SUPERSEDED"
                : row.staleReason;
        return new KnowledgeDocumentView(
                row.documentKey,
                String.valueOf(row.version),
                row.title,
                tags,
                row.source,
                row.contentType,
                row.sizeBytes,
                row.desiredVersion == null ? null : String.valueOf(row.desiredVersion),
                row.activeVersion == null ? null : String.valueOf(row.activeVersion),
                row.indexStatus,
                row.latestJobId == null ? null : String.valueOf(row.latestJobId),
                active,
                staleReason,
                UtcTimes.format(row.createdAt));
    }
}
