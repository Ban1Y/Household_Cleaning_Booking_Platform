package com.jingjia.server.knowledge;

import com.jingjia.ai.knowledge.EmbeddingPort;
import com.jingjia.ai.knowledge.KnowledgeFiles;
import com.jingjia.ai.knowledge.KnowledgeIndex;
import com.jingjia.ai.knowledge.SpringEmbeddingPort;
import com.jingjia.ai.knowledge.SpringVectorIndex;
import com.jingjia.server.ai.BookingAiConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;

import java.net.URI;
import java.time.Duration;
import java.util.List;

@Configuration
@EnableConfigurationProperties({KnowledgeProperties.class, VectorProperties.class})
public class KnowledgeConfiguration {

    @Bean
    @ConditionalOnMissingBean(KnowledgeFiles.class)
    KnowledgeFiles knowledgeFiles(KnowledgeProperties properties) {
        if (properties.getStoragePath() == null) {
            throw new IllegalArgumentException("jingjia.knowledge.storage-path required");
        }
        return new KnowledgeFiles(properties.getStoragePath());
    }

    @Bean
    @ConditionalOnMissingBean(KnowledgeIndex.class)
    KnowledgeIndex knowledgeIndex(KnowledgeFiles files, EmbeddingPort embeddings,
                                  SpringVectorIndex vectors) {
        return new KnowledgeIndex(files, embeddings, vectors);
    }

    @Bean
    @ConditionalOnMissingBean(SpringVectorIndex.class)
    SpringVectorIndex vectorIndex(EmbeddingPort embeddings, KnowledgeFiles files,
                                  VectorProperties properties, Environment env) {
        String password = BookingAiConfiguration.firstNonBlank(
                env.getProperty("VECTOR_REDIS_PASSWORD"),
                env.getProperty("REDIS_PASSWORD"));
        return SpringVectorIndex.redis(embeddings, files.root(),
                properties.getHost(), properties.getPort(), password);
    }

    @Bean
    @ConditionalOnMissingBean(EmbeddingPort.class)
    EmbeddingPort embeddings(VectorProperties vector, Environment env) {
        String model = BookingAiConfiguration.firstNonBlank(
                env.getProperty("EMBEDDING_MODEL"),
                env.getProperty("spring.ai.embedding.model"),
                "text-embedding-3-small");
        int dimensions = parseDimensions(env.getProperty("EMBEDDING_DIMENSIONS", "1536"));
        if (!vector.isEnabled()) {
            return new EmbeddingPort() {
                @Override
                public String modelId() {
                    return model;
                }

                @Override
                public int dimensions() {
                    return dimensions;
                }

                @Override
                public List<float[]> embed(List<String> texts) {
                    throw new IllegalStateException("Embedding disabled");
                }
            };
        }
        String baseUrl = BookingAiConfiguration.firstNonBlank(
                env.getProperty("EMBEDDING_BASE_URL"),
                env.getProperty("spring.ai.embedding.base-url"));
        String secret = BookingAiConfiguration.firstNonBlank(
                env.getProperty("EMBEDDING_API_KEY"),
                env.getProperty("spring.ai.embedding.api-key"));
        if (baseUrl == null || secret == null) {
            throw new IllegalStateException(
                    "Embedding enabled but EMBEDDING_BASE_URL or EMBEDDING_API_KEY missing");
        }
        URI uri = URI.create(baseUrl);
        if (uri.getHost() == null || uri.getUserInfo() != null
                || !("http".equals(uri.getScheme()) || "https".equals(uri.getScheme()))) {
            throw new IllegalStateException("Invalid embedding endpoint");
        }
        return SpringEmbeddingPort.openAi(uri, secret, model, dimensions, Duration.ofSeconds(20));
    }

    private static int parseDimensions(String raw) {
        try {
            int value = Integer.parseInt(raw);
            if (value < 1 || value > 4096) {
                throw new NumberFormatException();
            }
            return value;
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("Invalid EMBEDDING_DIMENSIONS: " + raw);
        }
    }
}
