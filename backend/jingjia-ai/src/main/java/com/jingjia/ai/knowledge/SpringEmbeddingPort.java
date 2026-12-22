package com.jingjia.ai.knowledge;

import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.ai.openai.OpenAiEmbeddingModel;
import org.springframework.ai.openai.OpenAiEmbeddingOptions;

import java.net.URI;
import java.time.Duration;
import java.util.List;

/** Spring AI 2.0.1 官方 Embedding 适配；凭据独立配置，不假定聊天厂商支持 Embedding。 */
public final class SpringEmbeddingPort implements EmbeddingPort {

    private final EmbeddingModel model;
    private final String id;
    private final int dimensions;

    private SpringEmbeddingPort(EmbeddingModel model, String id, int dimensions) {
        this.model = model;
        this.id = id;
        this.dimensions = dimensions;
    }

    public static EmbeddingPort openAi(URI baseUrl, String secret, String modelId,
                                       int dimensions, Duration timeout) {
        OpenAiEmbeddingOptions options = OpenAiEmbeddingOptions.builder()
                .baseUrl(baseUrl.toString())
                .apiKey(secret)
                .model(modelId)
                .dimensions(dimensions)
                .timeout(timeout)
                .maxRetries(0)
                .build();
        return new SpringEmbeddingPort(
                OpenAiEmbeddingModel.builder().options(options).build(), modelId, dimensions);
    }

    @Override
    public String modelId() {
        return id;
    }

    @Override
    public int dimensions() {
        return dimensions;
    }

    @Override
    public List<float[]> embed(List<String> texts) {
        if (texts.isEmpty() || texts.size() > 2048) {
            throw new IllegalArgumentException("Embedding batch bound exceeded");
        }
        return model.embed(texts);
    }
}
