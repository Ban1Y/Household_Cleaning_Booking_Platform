package com.jingjia.server.availability.admin;

import com.jingjia.common.error.ApiException;
import com.jingjia.common.error.FieldError;
import com.jingjia.common.error.FieldErrors;
import com.jingjia.server.web.InputValues;
import com.jingjia.server.web.UtcTimes;
import tools.jackson.databind.JsonNode;

import java.time.DateTimeException;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Set;

final class WindowInputs {

    static final ZoneId SERVICE_ZONE = ZoneId.of("Asia/Shanghai");
    private static final Set<String> WINDOW_FIELDS = Set.of("windowStart", "windowEnd");
    private static final Set<String> REPLACE_FIELDS = Set.of(
            "rangeStart", "rangeEnd", "expectedScheduleVersion", "windows");
    private static final int MAX_WINDOWS = 200;

    private WindowInputs() {
    }

    record Range(LocalDate from, LocalDate to) {
        LocalDateTime start() {
            return from.atStartOfDay(SERVICE_ZONE)
                    .withZoneSameInstant(ZoneOffset.UTC)
                    .toLocalDateTime();
        }

        LocalDateTime end() {
            return to.atStartOfDay(SERVICE_ZONE)
                    .withZoneSameInstant(ZoneOffset.UTC)
                    .toLocalDateTime();
        }
    }

    record Window(LocalDateTime start, LocalDateTime end) {
        WindowView view() {
            return new WindowView(UtcTimes.format(start), UtcTimes.format(end));
        }

        boolean covers(LocalDateTime s, LocalDateTime e) {
            return !s.isBefore(start) && !e.isAfter(end);
        }
    }

    record Replacement(Range range, int version, List<Window> windows) {
    }

    static Range range(String from, String to) {
        LocalDate a = parseDate(from, "rangeStart");
        LocalDate b = parseDate(to, "rangeEnd");
        if (!a.isBefore(b)) {
            throw ApiException.invalid(FieldErrors.outOfRange(
                    "/rangeEnd", "必须晚于 rangeStart"));
        }
        if (ChronoUnit.DAYS.between(a, b) > 31) {
            throw ApiException.invalid(FieldErrors.outOfRange(
                    "/rangeEnd", "跨度不能超过31天"));
        }
        return new Range(a, b);
    }

    private static LocalDate parseDate(String raw, String field) {
        String pointer = "/" + field;
        if (raw == null || raw.isEmpty()) {
            throw ApiException.invalid(FieldErrors.required(pointer));
        }
        if (!raw.matches("[0-9]{4}-[0-9]{2}-[0-9]{2}")) {
            throw ApiException.invalid(FieldErrors.invalidFormat(
                    pointer, "必须为 YYYY-MM-DD 格式的日期"));
        }
        try {
            return LocalDate.parse(raw);
        } catch (DateTimeException e) {
            throw ApiException.invalid(FieldErrors.invalidFormat(
                    pointer, "日期不合法"));
        }
    }

    static Replacement replacement(JsonNode body) {
        InputValues.object(body, REPLACE_FIELDS);
        Range range = range(InputValues.text(body, "rangeStart"), InputValues.text(body, "rangeEnd"));
        int version = InputValues.version(body, "expectedScheduleVersion");
        JsonNode array = InputValues.required(body, "windows");
        if (!array.isArray()) {
            throw ApiException.invalid(FieldErrors.invalidType("/windows", "必须为数组"));
        }
        if (array.size() > MAX_WINDOWS) {
            throw ApiException.invalid(FieldErrors.outOfRange(
                    "/windows", "窗口数量不能超过" + MAX_WINDOWS));
        }
        List<Window> windows = new ArrayList<>();
        for (int i = 0; i < array.size(); i++) {
            windows.add(parseWindow(array.get(i), "/windows/" + i, range));
        }
        windows.sort(Comparator.comparing(Window::start).thenComparing(Window::end));
        for (int i = 1; i < windows.size(); i++) {
            if (windows.get(i).start().isBefore(windows.get(i - 1).end())) {
                throw ApiException.invalid(FieldErrors.outOfRange(
                        "/windows", "窗口不得重叠"));
            }
        }
        return new Replacement(range, version, List.copyOf(windows));
    }

    private static Window parseWindow(JsonNode node, String prefix, Range range) {
        LocalDateTime start;
        LocalDateTime end;
        try {
            if (node == null || !node.isObject()) {
                throw ApiException.invalid(FieldErrors.invalidType(prefix, "必须为对象"));
            }
            InputValues.object(node, WINDOW_FIELDS);
            start = InputValues.time(node, "windowStart");
            end = InputValues.time(node, "windowEnd");
        } catch (ApiException e) {
            throw withPrefix(e, prefix);
        }
        if (!start.isBefore(end)) {
            throw ApiException.invalid(FieldErrors.outOfRange(
                    prefix + "/windowEnd", "windowEnd 必须晚于 windowStart"));
        }
        if (start.isBefore(range.start())) {
            throw ApiException.invalid(FieldErrors.outOfRange(
                    prefix + "/windowStart", "窗口必须完整位于日期范围内"));
        }
        if (end.isAfter(range.end())) {
            throw ApiException.invalid(FieldErrors.outOfRange(
                    prefix + "/windowEnd", "窗口必须完整位于日期范围内"));
        }
        return new Window(start, end);
    }

    private static ApiException withPrefix(ApiException source, String prefix) {
        ApiException nested = ApiException.of(source.errorCode(), source.getMessage());
        for (FieldError field : source.fieldErrors()) {
            nested.field(new FieldError(prefix + field.field(), field.code(), field.message()));
        }
        return nested;
    }
}
