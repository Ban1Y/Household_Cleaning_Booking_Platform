package com.jingjia.ai.knowledge;

import org.springframework.ai.document.Document;
import org.springframework.ai.embedding.Embedding;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.ai.embedding.EmbeddingRequest;
import org.springframework.ai.embedding.EmbeddingResponse;
import org.springframework.ai.embedding.TokenCountBatchingStrategy;
import org.springframework.ai.rag.Query;
import org.springframework.ai.rag.retrieval.search.VectorStoreDocumentRetriever;
import org.springframework.ai.vectorstore.SimpleVectorStore;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.ai.vectorstore.filter.FilterExpressionBuilder;
import org.springframework.ai.vectorstore.redis.RedisVectorStore;
import redis.clients.jedis.DefaultJedisClientConfig;
import redis.clients.jedis.HostAndPort;
import redis.clients.jedis.RedisClient;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.function.Supplier;

/** 生产使用 RedisVectorStore；SimpleVectorStore 只用于显式测试构造，不做自动回退。 */
public final class SpringVectorIndex implements AutoCloseable {

    private record RedisBackend(VectorStore store, RedisClient client) {
    }

    private final Path root;
    private final Supplier<RedisBackend> factory;
    private volatile RedisBackend shared;
    private final String backend;

    private SpringVectorIndex(EmbeddingPort embeddings, Path root,
                              Supplier<RedisBackend> factory, String backend) {
        this.root = root;
        this.factory = factory;
        this.backend = backend;
    }

    public static SpringVectorIndex testFiles(EmbeddingPort model, Path root) {
        return new SpringVectorIndex(model, root, null, "simple-test");
    }

    public static SpringVectorIndex redis(EmbeddingPort embeddings, Path root,
                                          String host, int port, String password) {
        PortModel model = new PortModel(embeddings);
        String space = KnowledgeFiles.hash(
                embeddings.modelId() + ":" + embeddings.dimensions() + ":"
                        + KnowledgeIndex.STRATEGY + ":redis-schema-2");
        return new SpringVectorIndex(embeddings, root, () -> {
            var config = DefaultJedisClientConfig.builder()
                    .password(password == null || password.isBlank() ? null : password)
                    .connectionTimeoutMillis(3000)
                    .socketTimeoutMillis(5000)
                    .build();
            RedisClient client = RedisClient.builder()
                    .hostAndPort(new HostAndPort(host, port))
                    .clientConfig(config)
                    .build();
            VectorStore store = RedisVectorStore.builder(client, model)
                    .indexName("jingjia_knowledge_" + space.substring(0, 20))
                    .prefix("jingjia:knowledge:" + space + ":")
                    .initializeSchema(true)
                    .metadataFields(
                            RedisVectorStore.MetadataField.tag("indexToken"),
                            RedisVectorStore.MetadataField.tag("chunkKey"))
                    .batchingStrategy(new TokenCountBatchingStrategy())
                    .build();
            try {
                ((RedisVectorStore) store).afterPropertiesSet();
                return new RedisBackend(store, client);
            } catch (RuntimeException e) {
                client.close();
                throw e;
            }
        }, "redis");
    }

    public String backend() {
        return backend;
    }

    public void discard(String token, List<String> ids) throws IOException {
        if (factory != null) {
            for (int i = 0; i < ids.size(); i += 100) {
                shared().delete(ids.subList(i, Math.min(i + 100, ids.size())));
            }
        } else {
            Files.deleteIfExists(root.resolve("vector-" + token + ".json"));
        }
    }

    private synchronized VectorStore shared() {
        if (shared == null) {
            shared = factory.get();
        }
        return shared.store();
    }

    @Override
    public synchronized void close() {
        if (shared != null) {
            shared.client().close();
            shared = null;
        }
    }

    private SimpleVectorStore simple(EmbeddingPort embeddings) {
        return SimpleVectorStore.builder(new PortModel(embeddings))
                .batchingStrategy(new TokenCountBatchingStrategy())
                .build();
    }

    public void add(String token, List<Document> documents) {
        if (factory != null) {
            shared().add(documents);
            return;
        }
        throw new IllegalStateException("Simple vector store requires embeddings");
    }

    public void add(String token, List<Document> documents, EmbeddingPort embeddings) {
        if (factory != null) {
            shared().add(documents);
            return;
        }
        SimpleVectorStore store = simple(embeddings);
        store.add(documents);
        Path path = root.resolve("vector-" + token + ".json");
        if (Files.exists(path)) {
            throw new IllegalArgumentException("Immutable vector snapshot already exists");
        }
        store.save(path.toFile());
    }

    public List<Document> search(List<String> tokens, String query) {
        if (tokens.isEmpty()) {
            return List.of();
        }
        var filter = new FilterExpressionBuilder()
                .in("indexToken", tokens.toArray())
                .build();
        if (factory != null) {
            return VectorStoreDocumentRetriever.builder()
                    .vectorStore(shared())
                    .filterExpression(filter)
                    .topK(8)
                    .similarityThreshold(0.25)
                    .build()
                    .retrieve(new Query(query));
        }
        throw new IllegalStateException("Simple vector store requires explicit search embeddings");
    }

    public List<Document> search(List<String> tokens, String query, EmbeddingPort embeddings) {
        if (tokens.isEmpty()) {
            return List.of();
        }
        var filter = new FilterExpressionBuilder()
                .in("indexToken", tokens.toArray())
                .build();
        if (factory != null) {
            return VectorStoreDocumentRetriever.builder()
                    .vectorStore(shared())
                    .filterExpression(filter)
                    .topK(8)
                    .similarityThreshold(0.25)
                    .build()
                    .retrieve(new Query(query));
        }
        List<Document> found = new ArrayList<>();
        for (String token : tokens) {
            Path path = root.resolve("vector-" + token + ".json");
            if (!Files.isRegularFile(path)) {
                continue;
            }
            SimpleVectorStore store = simple(embeddings);
            store.load(path.toFile());
            found.addAll(VectorStoreDocumentRetriever.builder()
                    .vectorStore(store)
                    .filterExpression(filter)
                    .topK(8)
                    .similarityThreshold(0.25)
                    .build()
                    .retrieve(new Query(query)));
        }
        return found.stream()
                .sorted(Comparator.comparing((Document d) -> d.getScore(),
                                Comparator.nullsLast(Comparator.reverseOrder()))
                        .thenComparing(Document::getId))
                .limit(8)
                .toList();
    }

    static final class PortModel implements EmbeddingModel {

        final EmbeddingPort port;

        PortModel(EmbeddingPort port) {
            this.port = port;
        }

        @Override
        public int dimensions() {
            return port.dimensions();
        }

        @Override
        public float[] embed(Document document) {
            return embed(document.getText());
        }

        @Override
        public float[] embed(String text) {
            List<float[]> vectors = port.embed(List.of(text));
            if (vectors.size() != 1) {
                throw new IllegalArgumentException("Embedding count mismatch");
            }
            return validate(vectors.get(0));
        }

        @Override
        public EmbeddingResponse call(EmbeddingRequest request) {
            List<float[]> vectors = port.embed(request.getInstructions());
            if (vectors.size() != request.getInstructions().size()) {
                throw new IllegalArgumentException("Embedding count mismatch");
            }
            List<Embedding> result = new ArrayList<>();
            for (int i = 0; i < vectors.size(); i++) {
                result.add(new Embedding(validate(vectors.get(i)), i));
            }
            return new EmbeddingResponse(result);
        }

        private float[] validate(float[] vector) {
            if (vector == null || vector.length != port.dimensions()) {
                throw new IllegalArgumentException("Embedding dimensions mismatch");
            }
            double norm = 0;
            for (float n : vector) {
                if (!Float.isFinite(n)) {
                    throw new IllegalArgumentException("Invalid embedding");
                }
                norm += (double) n * n;
            }
            if (norm == 0) {
                throw new IllegalArgumentException("Zero embedding");
            }
            return vector;
        }
    }
}
