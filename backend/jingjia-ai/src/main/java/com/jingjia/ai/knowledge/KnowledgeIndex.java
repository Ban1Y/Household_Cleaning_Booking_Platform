package com.jingjia.ai.knowledge;

import org.springframework.ai.document.Document;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** 解析、段落聚合切块与向量发布准备；向量化关闭时只做解析与切块。 */
public final class KnowledgeIndex {

    public static final String STRATEGY = "paragraph-800-overlap-100";
    public static final int CHUNK_TARGET = 800;
    public static final int CHUNK_OVERLAP = 100;
    public static final int MAX_CHUNKS = 10_000;

    private final KnowledgeFiles files;
    private final EmbeddingPort embeddings;
    private final SpringVectorIndex vectors;
    private final DocumentParser parser = new DocumentParser();
    private final JsonMapper json = JsonMapper.builder().build();

    public KnowledgeIndex(KnowledgeFiles files, EmbeddingPort embeddings, SpringVectorIndex vectors) {
        this.files = files;
        this.embeddings = embeddings;
        this.vectors = vectors;
    }

    public KnowledgeIndex(KnowledgeFiles files, EmbeddingPort embeddings) {
        this(files, embeddings, SpringVectorIndex.testFiles(embeddings, files.root()));
    }

    public record Chunk(String key, String locator, String hash, String text) {
    }

    public record ChunkRef(String key, String locator, String hash) {
    }

    public record Manifest(
            String space,
            String model,
            int dimensions,
            String strategy,
            String backend,
            String token,
            List<ChunkRef> chunks) {
    }

    public record Prepared(
            String path,
            String space,
            String model,
            Integer dimensions,
            String strategy,
            int pages,
            int chars,
            List<Chunk> chunks) {
    }

    public record Source(
            String documentKey,
            String version,
            String title,
            String path,
            String space) {
    }

    public record Search(
            List<Evidence> evidence,
            List<Map<String, String>> versions) {
    }

    public String space() {
        return KnowledgeFiles.hash(
                embeddings.modelId() + ":" + embeddings.dimensions() + ":"
                        + STRATEGY + ":" + vectors.backend());
    }

    public Prepared prepare(String raw, String type, String token, boolean vectorEnabled)
            throws IOException {
        if (vectorEnabled && (token == null || !token.matches("[a-f0-9-]{36}"))) {
            throw new IllegalArgumentException("Claim token required");
        }
        Path path = null;
        if (vectorEnabled) {
            path = files.root().resolve("index-" + token + ".json");
            if (Files.exists(path)) {
                throw new FileAlreadyExistsException(path.toString());
            }
        }
        DocumentParser.Parsed parsed;
        try {
            parsed = parser.parse(files.resolveOwned(raw), type);
        } catch (NoSuchFileException e) {
            throw e;
        } catch (DocumentParser.InvalidDocumentException e) {
            throw new KnowledgeFiles.InvalidFileException();
        }
        List<Chunk> chunks = chunks(parsed);
        if (!vectorEnabled) {
            return new Prepared(null, null, null, null, STRATEGY,
                    parsed.pageCount(), parsed.charCount(), chunks);
        }
        List<Document> documents = new ArrayList<>();
        for (Chunk c : chunks) {
            documents.add(new Document(
                    vectorId(token, c.key()),
                    c.text(),
                    Map.of(
                            "indexToken", token,
                            "chunkKey", c.key(),
                            "sourceLocator", c.locator(),
                            "textHash", c.hash())));
        }
        String space = space();
        String modelId = embeddings.modelId();
        int dimensions = embeddings.dimensions();
        try (OutputStream out = Files.newOutputStream(path, StandardOpenOption.CREATE_NEW)) {
            json.writeValue(out, new Manifest(
                    space,
                    modelId,
                    dimensions,
                    STRATEGY,
                    vectors.backend(),
                    token,
                    chunks.stream().map(c -> new ChunkRef(c.key(), c.locator(), c.hash())).toList()));
        }
        vectors.add(token, documents, embeddings);
        return new Prepared(path.toString(), space, modelId, dimensions, STRATEGY,
                parsed.pageCount(), parsed.charCount(), chunks);
    }

    private static String vectorId(String token, String key) {
        return UUID.nameUUIDFromBytes((token + ":" + key).getBytes(StandardCharsets.UTF_8)).toString();
    }

    public void discardUnpublished(Path path) throws IOException {
        Manifest m;
        try {
            m = json.readValue(files.resolveOwned(path.toString()).toFile(), Manifest.class);
        } catch (tools.jackson.core.JacksonException e) {
            return;
        }
        if (m.token() != null && m.token().matches("[a-f0-9-]{36}")
                && m.chunks() != null && space().equals(m.space())) {
            vectors.discard(m.token(), m.chunks().stream()
                    .map(c -> vectorId(m.token(), c.key()))
                    .toList());
        }
    }

    private record Block(String locator, String text, int start, int end) {
    }

    public static List<Chunk> chunks(DocumentParser.Parsed parsed) {
        if (parsed == null || parsed.segments().isEmpty()) {
            return List.of();
        }
        List<Block> blocks = new ArrayList<>();
        StringBuilder combined = new StringBuilder();
        for (DocumentParser.Segment segment : parsed.segments()) {
            String text = segment.text() == null ? "" : segment.text().strip();
            if (text.isEmpty()) {
                continue;
            }
            if (!combined.isEmpty()) {
                combined.append("\n\n");
            }
            int start = combined.length();
            combined.append(text);
            int end = combined.length();
            blocks.add(new Block(segment.locator(), text, start, end));
        }
        String all = combined.toString();
        if (blocks.isEmpty() || all.isBlank()) {
            return List.of();
        }
        List<Chunk> result = new ArrayList<>();
        int pos = 0;
        while (pos < all.length()) {
            if (result.size() >= MAX_CHUNKS) {
                throw new IllegalArgumentException("Chunk count exceeds limit");
            }
            int end = Math.min(all.length(), pos + CHUNK_TARGET);
            if (end < all.length()) {
                int boundary = all.lastIndexOf("\n\n", end);
                if (boundary <= pos) {
                    boundary = all.lastIndexOf('\n', end);
                }
                if (boundary > pos + CHUNK_TARGET / 4) {
                    end = boundary;
                }
            }
            String text = all.substring(pos, end).strip();
            if (!text.isEmpty()) {
                int sequence = result.size() + 1;
                String locator = locatorAt(blocks, pos);
                result.add(new Chunk(
                        String.format("c%04d", sequence),
                        locator,
                        KnowledgeFiles.hash(text),
                        text));
            }
            if (end >= all.length()) {
                break;
            }
            int next = Math.max(pos + 1, end - CHUNK_OVERLAP);
            pos = next;
        }
        return List.copyOf(result);
    }

    private static String locatorAt(List<Block> blocks, int pos) {
        for (Block block : blocks) {
            if (block.end() > pos) {
                return block.locator();
            }
        }
        return blocks.get(blocks.size() - 1).locator();
    }

    public Search search(List<Source> sources, String query) throws IOException {
        if (sources.size() > 100 || query.length() > 16000) {
            throw new IllegalArgumentException("Search bound exceeded");
        }
        if (sources.isEmpty()) {
            return new Search(List.of(), List.of());
        }
        Map<String, Source> byToken = new HashMap<>();
        Map<String, ChunkRef> byChunk = new HashMap<>();
        List<Map<String, String>> versions = new ArrayList<>();
        long bytes = 0;
        int count = 0;
        for (Source s : sources) {
            if (!space().equals(s.space())) {
                throw new IllegalArgumentException("Embedding space changed; reindex required");
            }
            Path path = files.resolveOwned(s.path());
            bytes += Files.size(path);
            if (bytes > 256L * 1024 * 1024) {
                throw new IllegalArgumentException("Search byte budget exceeded");
            }
            Manifest m = json.readValue(path.toFile(), Manifest.class);
            if (!space().equals(m.space()) || !vectors.backend().equals(m.backend())
                    || !STRATEGY.equals(m.strategy()) || !m.token().matches("[a-f0-9-]{36}")) {
                throw new IllegalArgumentException("Invalid index manifest");
            }
            count += m.chunks().size();
            if (count > 10000) {
                throw new IllegalArgumentException("Search chunk budget exceeded");
            }
            byToken.put(m.token(), s);
            for (ChunkRef c : m.chunks()) {
                byChunk.put(m.token() + ":" + c.key(), c);
            }
            versions.add(Map.of("documentKey", s.documentKey(), "version", s.version()));
        }
        List<Evidence> evidence = new ArrayList<>();
        for (Document doc : vectors.search(
                byToken.keySet().stream().sorted().toList(), query, embeddings)) {
            String token = (String) doc.getMetadata().get("indexToken");
            String key = (String) doc.getMetadata().get("chunkKey");
            Source source = byToken.get(token);
            ChunkRef chunk = byChunk.get(token + ":" + key);
            String text = doc.getText();
            if (source == null || chunk == null || text == null
                    || text.codePointCount(0, text.length()) > 2000
                    || !chunk.hash().equals(KnowledgeFiles.hash(text))) {
                throw new IllegalArgumentException(
                        "Vector result not in authorized immutable candidates");
            }
            evidence.add(new Evidence(
                    source.documentKey(), source.version(), chunk.key(),
                    chunk.locator(), source.title(), text));
        }
        return new Search(List.copyOf(evidence), List.copyOf(versions));
    }
}
