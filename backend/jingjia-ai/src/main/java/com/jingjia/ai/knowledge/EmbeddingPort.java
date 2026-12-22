package com.jingjia.ai.knowledge;

import java.util.List;

/** 模型与维度共同标识向量空间；不以随机或词频向量替代真实 Embedding。 */
public interface EmbeddingPort {
    String modelId();

    int dimensions();

    List<float[]> embed(List<String> texts);
}
