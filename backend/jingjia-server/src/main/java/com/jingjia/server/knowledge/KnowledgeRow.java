package com.jingjia.server.knowledge;

import java.time.LocalDateTime;

/** t_knowledge_document + head + 最新任务状态投影，内部使用。 */
public class KnowledgeRow {

    public Long id;
    public String documentKey;
    public Integer version;
    public String title;
    public String topicTags;
    public String source;
    public String contentType;
    public Long sizeBytes;
    public String filePath;
    public Integer pageCount;
    public Integer charCount;
    public Boolean published;
    public String staleReason;
    public Long latestJobId;
    public LocalDateTime createdAt;
    public String indexPath;
    public String indexSpace;
    public String embeddingModel;
    public Integer embeddingDimensions;
    public String chunkStrategy;
    public Integer desiredVersion;
    public Integer activeVersion;
    public String indexStatus;
    public Long chunkCount;
}
