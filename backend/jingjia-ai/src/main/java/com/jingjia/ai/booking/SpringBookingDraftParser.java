package com.jingjia.ai.booking;

import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.metadata.EmptyUsage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.converter.BeanOutputConverter;
import org.springframework.core.io.ClassPathResource;
import org.springframework.core.retry.RetryPolicy;
import org.springframework.core.retry.RetryTemplate;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.MapperFeature;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;

public final class SpringBookingDraftParser implements BookingDraftParser {

    private static final ZoneId SERVICE_ZONE = ZoneId.of("Asia/Shanghai");

    private final ChatClient client;
    private final String modelId;
    private final String system;

    private SpringBookingDraftParser(ChatModel model, String modelId) {
        this.client = ChatClient.create(model);
        this.modelId = modelId;
        try {
            this.system = new ClassPathResource("prompts/booking-draft-v1.st")
                    .getContentAsString(StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new IllegalStateException("Missing booking prompt", e);
        }
    }

    public static BookingDraftParser deepSeek(URI baseUrl, String secret, String modelId,
                                               Duration timeout) {
        if (baseUrl == null || secret == null || secret.isBlank() || timeout == null) {
            throw new IllegalArgumentException("Invalid booking AI endpoint");
        }
        var factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(timeout);
        factory.setReadTimeout(timeout);
        var api = org.springframework.ai.deepseek.api.DeepSeekApi.builder()
                .baseUrl(baseUrl.toString())
                .apiKey(secret)
                .restClientBuilder(RestClient.builder().requestFactory(factory))
                .build();
        var model = org.springframework.ai.deepseek.DeepSeekChatModel.builder()
                .deepSeekApi(api)
                .options(org.springframework.ai.deepseek.DeepSeekChatOptions.builder()
                        .model(modelId)
                        .disableThinking()
                        .maxTokens(4096)
                        .build())
                .retryTemplate(new RetryTemplate(RetryPolicy.builder().maxRetries(0).build()))
                .build();
        return new SpringBookingDraftParser(model, modelId);
    }

    @Override
    public Parsed parse(String text, Instant now, String timeZone) {
        return parse(text, now, timeZone, null);
    }

    @Override
    public Parsed parse(String text, Instant now, String timeZone, String catalogSummary) {
        var strict = JsonMapper.builder()
                .enable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
                .enable(DeserializationFeature.FAIL_ON_NULL_FOR_PRIMITIVES)
                .enable(DeserializationFeature.FAIL_ON_MISSING_CREATOR_PROPERTIES)
                .disable(MapperFeature.ALLOW_COERCION_OF_SCALARS)
                .build();
        var converter = new BeanOutputConverter<>(BookingDraft.class, strict);
        String shanghaiNow = DateTimeFormatter.ISO_OFFSET_DATE_TIME.format(now.atZone(SERVICE_ZONE));
        String catalog = catalogSummary == null || catalogSummary.isBlank() ? "（无）" : catalogSummary;
        var response = client.prompt()
                .system(s -> s.text(system)
                        .param("now", now.toString())
                        .param("shanghaiNow", shanghaiNow)
                        .param("zone", timeZone)
                        .param("catalog", catalog)
                        .param("format", converter.getFormat()))
                .user(text)
                .call()
                .chatResponse();
        BookingDraft draft;
        try {
            String raw = response.getResult().getOutput().getText();
            if (raw == null || !strict.readTree(raw).isObject()) {
                throw new DraftValidationException();
            }
            draft = converter.convert(raw);
        } catch (RuntimeException e) {
            throw new DraftValidationException();
        }
        DraftValidator.validate(draft);
        var usage = response.getMetadata().getUsage();
        if (usage instanceof EmptyUsage || (usage != null && usage.getNativeUsage() == null)) {
            usage = null;
        }
        String actual = response.getMetadata().getModel();
        return new Parsed(
                draft,
                actual == null || actual.isBlank() ? modelId : actual,
                usage == null ? null : usage.getPromptTokens(),
                usage == null ? null : usage.getCompletionTokens(),
                usage == null ? null : usage.getTotalTokens());
    }
}
