package com.jingjia.server.ai;

import com.jingjia.common.error.ApiException;
import com.jingjia.common.error.ErrorCode;
import com.jingjia.ai.booking.BookingDraftParser;
import com.jingjia.common.error.FieldErrors;
import com.jingjia.common.identity.Role;
import com.jingjia.server.user.UserEntity;
import com.jingjia.server.user.UserMapper;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Service;
import tools.jackson.databind.JsonNode;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

@Service
public class BookingDraftService {

    private static final Set<String> BODY_FIELDS = Set.of("text", "timeZone");
    private static final String PROMPT_VERSION = "booking-draft-v1";
    private static final String SCENE = "BOOKING_DRAFT";

    private final BookingDraftParser parser;
    private final BookingAiProperties properties;
    private final UserMapper users;
    private final AiRateLimiter rateLimiter;
    private final AiAdmission admission;
    private final AiCallLogService callLogs;
    private final Environment env;

    public BookingDraftService(BookingDraftParser parser, BookingAiProperties properties,
                               UserMapper users, AiRateLimiter rateLimiter, AiAdmission admission,
                               AiCallLogService callLogs, Environment env) {
        this.parser = parser;
        this.properties = properties;
        this.users = users;
        this.rateLimiter = rateLimiter;
        this.admission = admission;
        this.callLogs = callLogs;
        this.env = env;
    }

    public void requireEmployer(long actorId) {
        UserEntity user = users.findById(actorId);
        if (user == null || !user.isEnabled()) {
            throw ApiException.of(ErrorCode.UNAUTHENTICATED);
        }
        if (user.getRole() != Role.EMPLOYER) {
            throw ApiException.of(ErrorCode.FORBIDDEN);
        }
    }

    public Map<String, Object> parse(long actorId, JsonNode body, String idempotencyKey) {
        requireEmployer(actorId);
        if (!properties.isEnabled()) {
            throw ApiException.of(ErrorCode.AI_UNAVAILABLE);
        }
        if (idempotencyKey != null) {
            throw ApiException.invalid("请求头不合法",
                    FieldErrors.notSupported("/headers/Idempotency-Key", "该操作不接受幂等键"));
        }
        String text = parseText(body);
        String timeZone = parseTimeZone(body);
        rateLimiter.acquire(actorId, SCENE, properties.getBooking().getRateLimitPerMinute());

        String modelId = resolveModelId();
        AiCallRow log = new AiCallRow();
        log.scene = SCENE;
        log.actorId = actorId;
        log.inputHash = sha256(text + "\n" + timeZone);
        log.promptVersion = PROMPT_VERSION;
        log.modelId = modelId;
        log.documentVersions = null;

        long started = System.nanoTime();
        Instant now = Instant.now();
        BookingDraftParser.Parsed parsed;
        try (AiAdmission.Permit permit = admission.acquire()) {
            Future<BookingDraftParser.Parsed> future =
                    permit.submit(() -> parser.parse(text, now, timeZone));
            try {
                parsed = future.get(properties.timeout().toMillis(), TimeUnit.MILLISECONDS);
            } catch (TimeoutException e) {
                future.cancel(true);
                finish(log, "TIMEOUT", "AI_UNAVAILABLE", started);
                throw ApiException.of(ErrorCode.AI_UNAVAILABLE);
            } catch (ExecutionException e) {
                finish(log, "FAILED", "AI_UNAVAILABLE", started);
                throw ApiException.of(ErrorCode.AI_UNAVAILABLE);
            } catch (InterruptedException e) {
                future.cancel(true);
                Thread.currentThread().interrupt();
                finish(log, "FAILED", "AI_UNAVAILABLE", started);
                throw ApiException.of(ErrorCode.AI_UNAVAILABLE);
            }
        }
        if (parsed == null || parsed.draft() == null) {
            finish(log, "VALIDATION_FAILED", "AI_UNAVAILABLE", started);
            throw ApiException.of(ErrorCode.AI_UNAVAILABLE);
        }
        requireEmployer(actorId);
        if (parsed.modelId() != null && !parsed.modelId().isBlank()
                && parsed.modelId().length() <= 64) {
            log.modelId = parsed.modelId();
        }
        log.promptTokens = validTokens(parsed.promptTokens());
        log.completionTokens = validTokens(parsed.completionTokens());
        log.totalTokens = validTokens(parsed.totalTokens());
        finish(log, "SUCCEEDED", null, started);

        var draft = parsed.draft();
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("aiParseId", String.valueOf(log.id));
        data.put("houseHints", draft.houseHints());
        data.put("needs", draft.needs() == null ? List.of() : draft.needs());
        data.put("preferredTimeText", draft.preferredTimeText());
        data.put("preferredTimeRange", draft.preferredTimeRange());
        data.put("missingFields", List.of());
        data.put("evidenceSpans", draft.evidenceSpans() == null ? List.of() : draft.evidenceSpans());
        data.put("limitations", draft.limitations() == null ? List.of() : draft.limitations());
        data.put("modelId", log.modelId);
        data.put("promptVersion", PROMPT_VERSION);
        return data;
    }

    private String parseText(JsonNode body) {
        if (body == null || !body.isObject()) {
            throw ApiException.invalid(FieldErrors.invalidFormat("/", "必须为对象"));
        }
        for (String field : body.propertyNames()) {
            if (!BODY_FIELDS.contains(field)) {
                throw ApiException.invalid(FieldErrors.unknownField("/" + field, "未知字段"));
            }
        }
        if (!body.has("text")) {
            throw ApiException.invalid(FieldErrors.required("/text"));
        }
        if (body.path("text").isNull()) {
            throw ApiException.invalid(FieldErrors.nullNotAllowed("/text"));
        }
        if (!body.path("text").isString()) {
            throw ApiException.invalid(FieldErrors.invalidFormat("/text", "必须为字符串"));
        }
        String text = body.path("text").asString().strip();
        int len = text.codePointCount(0, text.length());
        if (len < 1 || len > 4000) {
            throw ApiException.invalid(FieldErrors.outOfRange(
                    "/text", "去除首尾空白后必须为1至4000字符"));
        }
        return text;
    }

    private static String parseTimeZone(JsonNode body) {
        if (!body.has("timeZone")) {
            return "Asia/Shanghai";
        }
        if (!body.path("timeZone").isString()
                || !"Asia/Shanghai".equals(body.path("timeZone").asString())) {
            throw ApiException.invalid(FieldErrors.invalidFormat(
                    "/timeZone", "仅支持Asia/Shanghai"));
        }
        return "Asia/Shanghai";
    }

    private String resolveModelId() {
        String model = BookingAiConfiguration.firstNonBlank(
                env.getProperty("MODEL_NAME"),
                env.getProperty("spring.ai.chat.model"),
                "deepseek-chat");
        return model == null ? "deepseek-chat" : model;
    }

    private void finish(AiCallRow log, String outcome, String errorCode, long started) {
        log.outcome = outcome;
        log.errorCode = errorCode;
        log.latencyMs = (int) Math.min(600_000L, TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - started));
        callLogs.insert(log);
    }

    private static Integer validTokens(Integer value) {
        return value != null && value >= 0 && value <= 1_000_000 ? value : null;
    }

    private static String sha256(String value) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
