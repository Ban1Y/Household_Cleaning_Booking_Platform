package com.jingjia.server.knowledge;

import java.util.List;

public record KnowledgeDocumentListResult(
        List<KnowledgeDocumentView> items,
        int page,
        int pageSize,
        long total) {
}
