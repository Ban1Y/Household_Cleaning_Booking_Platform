package com.jingjia.server.ai;

import com.jingjia.ai.booking.BookingDraft;
import com.jingjia.ai.booking.BookingDraftParser;
import com.jingjia.ai.booking.DraftValidationException;
import com.jingjia.ai.booking.DraftValidator;
import com.jingjia.common.error.ApiException;
import com.jingjia.common.error.ErrorCode;
import com.jingjia.common.error.FieldErrors;
import com.jingjia.common.identity.Role;
import com.jingjia.server.catalog.ServiceItemMapper;
import com.jingjia.server.user.UserEntity;
import com.jingjia.server.user.UserMapper;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Service;
import tools.jackson.databind.JsonNode;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.regex.Pattern;

@Service
public class BookingDraftService {

    private static final Set<String> BODY_FIELDS = Set.of("text", "timeZone");
    private static final String PROMPT_VERSION = "booking-draft-v1";
    private static final String SCENE = "BOOKING_DRAFT";
    private static final String UTC_FORMAT =
            "^[0-9]{4}-[0-9]{2}-[0-9]{2}T[0-9]{2}:[0-9]{2}:[0-9]{2}\\.[0-9]{3}Z$";
    private static final Pattern UTC_TIME = Pattern.compile(UTC_FORMAT);

    private final BookingDraftParser parser;
    private final BookingAiProperties properties;
    private final UserMapper users;
    private final AiRateLimiter rateLimiter;
    private final AiAdmission admission;
    private final AiCallLogService callLogs;
    private final Environment env;
    private final ServiceItemMapper catalog;

    public BookingDraftService(BookingDraftParser parser, BookingAiProperties properties,
                               UserMapper users, AiRateLimiter rateLimiter, AiAdmission admission,
                               AiCallLogService callLogs, Environment env, ServiceItemMapper catalog) {
        this.parser = parser;
        this.properties = properties;
        this.users = users;
        this.rateLimiter = rateLimiter;
        this.admission = admission;
        this.callLogs = callLogs;
        this.env = env;
        this.catalog = catalog;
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

        String catalogSummary = catalogSummary();
        String modelId = resolveModelId();
        AiCallRow log = new AiCallRow();
        log.scene = SCENE;
        log.actorId = actorId;
        log.inputHash = sha256(text);
        log.promptVersion = PROMPT_VERSION;
        log.modelId = modelId;
        log.documentVersions = null;

        long started = System.nanoTime();
        Instant now = Instant.now();
        BookingDraftParser.Parsed parsed;
        try (AiAdmission.Permit permit = admission.acquire()) {
            Future<BookingDraftParser.Parsed> future =
                    permit.submit(() -> parser.parse(text, now, timeZone, catalogSummary));
            try {
                parsed = future.get(properties.timeout().toMillis(), TimeUnit.MILLISECONDS);
            } catch (TimeoutException e) {
                future.cancel(true);
                finish(log, "TIMEOUT", "AI_UNAVAILABLE", started);
                throw ApiException.of(ErrorCode.AI_UNAVAILABLE);
            } catch (ExecutionException e) {
                boolean validation = isValidationFailure(e.getCause());
                finish(log, validation ? "VALIDATION_FAILED" : "FAILED", "AI_UNAVAILABLE", started);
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
        try {
            DraftValidator.validate(parsed.draft());
        } catch (DraftValidationException e) {
            finish(log, "VALIDATION_FAILED", "AI_UNAVAILABLE", started);
            throw ApiException.of(ErrorCode.AI_UNAVAILABLE);
        }
        try {
            requireEmployer(actorId);
        } catch (ApiException e) {
            finish(log, "FAILED", e.errorCode().name(), started);
            throw e;
        }
        if (parsed.modelId() != null && !parsed.modelId().isBlank()
                && parsed.modelId().length() <= 64) {
            log.modelId = parsed.modelId();
        }
        log.promptTokens = validTokens(parsed.promptTokens());
        log.completionTokens = validTokens(parsed.completionTokens());
        log.totalTokens = validTokens(parsed.totalTokens());
        finish(log, "SUCCEEDED", null, started);

        Processed processed = postProcess(parsed.draft(), text);
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("aiParseId", String.valueOf(log.id));
        data.put("houseHints", processed.houseHints());
        data.put("needs", processed.needs());
        data.put("preferredTimeText", parsed.draft().preferredTimeText());
        data.put("preferredTimeRange", processed.preferredTimeRange());
        data.put("missingFields", processed.missingFields());
        data.put("evidenceSpans", processed.evidenceSpans());
        data.put("limitations", processed.limitations());
        data.put("modelId", log.modelId);
        data.put("promptVersion", PROMPT_VERSION);
        return data;
    }

    private static Processed postProcess(BookingDraft draft, String text) {
        var limitations = new ArrayList<>(draft.limitations());
        var hints = draft.houseHints();
        BigDecimal area = null;
        if (hints.areaSqm() != null) {
            BigDecimal normalized = hints.areaSqm().setScale(2, RoundingMode.HALF_UP);
            if (normalized.compareTo(new BigDecimal("10")) < 0
                    || normalized.compareTo(new BigDecimal("1000")) > 0) {
                limitations.add("面积超出支持范围，已置空");
            } else {
                area = normalized;
            }
        }
        BookingDraft.TimeRange range = validRange(draft.preferredTimeRange(), limitations);
        List<BookingDraft.EvidenceSpan> spans = draft.evidenceSpans().stream()
                .filter(span -> validSpan(span, text))
                .toList();
        List<String> needs = List.copyOf(draft.needs());
        List<String> missing = new ArrayList<>();
        if (hints.layout() == null && area == null) {
            missing.add("houseId");
        }
        if (hints.addressHint() == null) {
            missing.add("address");
        }
        if (range == null) {
            missing.add("serviceStart");
        }
        missing.add("cleanerId");
        if (needs.isEmpty()) {
            missing.add("items");
        }
        Map<String, Object> houseHints = new LinkedHashMap<>();
        houseHints.put("layout", hints.layout());
        houseHints.put("areaSqm", area == null ? null : area.toPlainString());
        houseHints.put("labelHint", hints.labelHint());
        houseHints.put("addressHint", hints.addressHint());
        return new Processed(houseHints, needs, range, List.copyOf(missing),
                spans, List.copyOf(limitations));
    }

    private static BookingDraft.TimeRange validRange(BookingDraft.TimeRange range,
                                                     List<String> limitations) {
        if (range == null) {
            return null;
        }
        String earliest = range.earliest();
        String latest = range.latest();
        if (earliest == null || latest == null
                || !UTC_TIME.matcher(earliest).matches()
                || !UTC_TIME.matcher(latest).matches()) {
            limitations.add("时间范围不合法，已置空");
            return null;
        }
        try {
            Instant from = Instant.parse(earliest);
            Instant to = Instant.parse(latest);
            if (to.isBefore(from)) {
                limitations.add("时间范围不合法，已置空");
                return null;
            }
        } catch (RuntimeException e) {
            limitations.add("时间范围不合法，已置空");
            return null;
        }
        return range;
    }

    private static boolean validSpan(BookingDraft.EvidenceSpan span, String text) {
        if (span == null || span.start() < 0 || span.end() <= span.start()
                || span.end() > text.length() || span.text() == null) {
            return false;
        }
        return text.substring(span.start(), span.end()).equals(span.text());
    }

    private String catalogSummary() {
        var items = catalog.listEnabled(50, 0);
        if (items.isEmpty()) {
            return null;
        }
        StringBuilder summary = new StringBuilder();
        for (var item : items) {
            if (!summary.isEmpty()) {
                summary.append('\n');
            }
            summary.append(item.getCode())
                    .append(" | ")
                    .append(item.getName())
                    .append(" | ")
                    .append(item.getPricingMode() == null ? "" : item.getPricingMode().name());
        }
        return summary.toString();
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

    private static boolean isValidationFailure(Throwable error) {
        Throwable current = error;
        while (current != null) {
            if (current instanceof DraftValidationException) {
                return true;
            }
            current = current.getCause();
        }
        return false;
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

    private record Processed(
            Map<String, Object> houseHints,
            List<String> needs,
            BookingDraft.TimeRange preferredTimeRange,
            List<String> missingFields,
            List<BookingDraft.EvidenceSpan> evidenceSpans,
            List<String> limitations) {
    }
}
