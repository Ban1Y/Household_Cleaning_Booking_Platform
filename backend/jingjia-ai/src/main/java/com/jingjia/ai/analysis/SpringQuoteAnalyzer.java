package com.jingjia.ai.analysis;

import com.jingjia.ai.knowledge.Evidence;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.metadata.EmptyUsage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.converter.BeanOutputConverter;
import org.springframework.core.io.ClassPathResource;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.MapperFeature;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public final class SpringQuoteAnalyzer implements QuoteAnalyzer {

    private final ChatClient client;
    private final String modelId;
    private final String system;
    private final JsonMapper strict = JsonMapper.builder()
            .enable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
            .enable(DeserializationFeature.FAIL_ON_NULL_FOR_PRIMITIVES)
            .enable(DeserializationFeature.FAIL_ON_MISSING_CREATOR_PROPERTIES)
            .disable(MapperFeature.ALLOW_COERCION_OF_SCALARS)
            .build();
    private final JsonMapper json = JsonMapper.builder().build();

    public SpringQuoteAnalyzer(ChatModel model, String modelId) {
        this.client = ChatClient.create(model);
        this.modelId = modelId;
        try {
            this.system = new ClassPathResource("prompts/quote-analysis-v1.st")
                    .getContentAsString(StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new IllegalStateException("Missing analysis prompt", e);
        }
    }

    public static QuoteAnalyzer deepSeek(URI url, String secret, String modelId, Duration timeout) {
        var factory = new org.springframework.http.client.SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(timeout);
        factory.setReadTimeout(timeout);
        var api = org.springframework.ai.deepseek.api.DeepSeekApi.builder()
                .baseUrl(url.toString())
                .apiKey(secret)
                .restClientBuilder(org.springframework.web.client.RestClient.builder()
                        .requestFactory(factory))
                .build();
        var model = org.springframework.ai.deepseek.DeepSeekChatModel.builder()
                .deepSeekApi(api)
                .options(org.springframework.ai.deepseek.DeepSeekChatOptions.builder()
                        .model(modelId)
                        .disableThinking()
                        .maxTokens(4096)
                        .build())
                .retryTemplate(new org.springframework.core.retry.RetryTemplate(
                        org.springframework.core.retry.RetryPolicy.builder().maxRetries(0).build()))
                .build();
        return new SpringQuoteAnalyzer(model, modelId);
    }

    public record ModelCitation(
            String documentKey,
            String version,
            String title,
            String sourceLocator) {
    }

    public record ModelFinding(
            String code,
            String severity,
            String title,
            String detail,
            List<ModelCitation> citations) {
    }

    public record ModelResult(
            List<ModelFinding> findings,
            List<String> missingEvidence,
            List<ModelCitation> citations,
            List<String> limitations) {
    }

    @Override
    public Answer analyze(Context quote, List<Evidence> candidates) {
        var converter = new BeanOutputConverter<>(ModelResult.class, strict);
        var response = client.prompt()
                .system(s -> s.text(system).param("format", converter.getFormat()))
                .user(json.writeValueAsString(Map.of(
                        "quote", quote,
                        "authorizedEvidence", candidates)))
                .call()
                .chatResponse();
        ModelResult rawResult;
        try {
            String raw = response.getResult().getOutput().getText();
            if (raw == null || !strict.readTree(raw).isObject()) {
                throw new AnalysisValidator.InvalidAnalysisException();
            }
            rawResult = converter.convert(raw);
            if (rawResult == null) {
                throw new AnalysisValidator.InvalidAnalysisException();
            }
        } catch (RuntimeException e) {
            throw new AnalysisValidator.InvalidAnalysisException();
        }
        Result result = convert(rawResult);
        var usage = response.getMetadata().getUsage();
        if (usage instanceof EmptyUsage || (usage != null && usage.getNativeUsage() == null)) {
            usage = null;
        }
        return new Answer(
                result,
                modelId,
                usage == null ? null : valid(usage.getPromptTokens()),
                usage == null ? null : valid(usage.getCompletionTokens()),
                usage == null ? null : valid(usage.getTotalTokens()));
    }

    private Result convert(ModelResult model) {
        var citationIds = new LinkedHashMap<String, String>();
        var citations = new ArrayList<Citation>();
        if (model.citations() != null) {
            for (ModelCitation citation : model.citations()) {
                addCitation(citation, citationIds, citations);
            }
        }
        var findings = new ArrayList<Finding>();
        if (model.findings() != null) {
            for (ModelFinding finding : model.findings()) {
                if (finding == null) {
                    findings.add(null);
                    continue;
                }
                List<String> ids = null;
                if (finding.citations() != null) {
                    ids = new ArrayList<>();
                    for (ModelCitation citation : finding.citations()) {
                        ids.add(addCitation(citation, citationIds, citations));
                    }
                }
                findings.add(new Finding(finding.code(), finding.severity(),
                        finding.title(), finding.detail(), ids));
            }
        }
        return new Result(findings, model.missingEvidence(), citations, model.limitations());
    }

    private static String addCitation(ModelCitation citation,
                                      Map<String, String> ids,
                                      List<Citation> citations) {
        if (citation == null) {
            throw new AnalysisValidator.InvalidAnalysisException();
        }
        String key = String.valueOf(citation.documentKey()) + "\n"
                + String.valueOf(citation.version()) + "\n"
                + String.valueOf(citation.title()) + "\n"
                + String.valueOf(citation.sourceLocator());
        String existing = ids.get(key);
        if (existing != null) {
            return existing;
        }
        if (citations.size() >= 50) {
            throw new AnalysisValidator.InvalidAnalysisException();
        }
        String id = "c" + (citations.size() + 1);
        ids.put(key, id);
        citations.add(new Citation(id, citation.documentKey(), citation.version(),
                citation.sourceLocator(), citation.title()));
        return id;
    }

    private static Integer valid(Integer tokens) {
        return tokens != null && tokens >= 0 && tokens <= 1_000_000 ? tokens : null;
    }
}
