package com.jingjia.server.order.quote;

import com.jingjia.common.error.ApiException;
import com.jingjia.common.error.FieldErrors;
import com.jingjia.server.web.InputValues;
import tools.jackson.databind.JsonNode;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/** submitQuote / 报价审批请求体严格校验（规格 §6.7.2、§6.7.3–6.7.5）。 */
final class QuoteInputs {

    private static final Set<String> SUBMISSION_FIELDS = Set.of(
            "purpose", "expectedRowVersion", "expectedApprovedQuoteId",
            "expectedPendingQuoteId", "items");
    private static final Set<String> ITEM_FIELDS = Set.of(
            "lineKey", "serviceItemId", "quantity", "catalogVersion");
    private static final int MAX_ITEMS = 30;

    private QuoteInputs() {
    }

    record Item(int index, String lineKey, long serviceItemId, int quantity, int catalogVersion) {
    }

    record Submission(String purpose, int expectedRowVersion,
                      Long expectedApprovedQuoteId, Long expectedPendingQuoteId,
                      List<Item> items) {
    }

    record Decision(int version, String reason) {
    }

    static Submission submission(JsonNode body) {
        InputValues.object(body, SUBMISSION_FIELDS);
        String purpose = InputValues.text(body, "purpose");
        if (!"INITIAL".equals(purpose) && !"EXTRA".equals(purpose)) {
            throw ApiException.invalid(FieldErrors.invalidFormat(
                    "/purpose", "必须为 INITIAL 或 EXTRA"));
        }
        int expectedRowVersion = version(body, "expectedRowVersion", "");
        Long expectedApprovedQuoteId = nullableId(body, "expectedApprovedQuoteId");
        Long expectedPendingQuoteId = nullableId(body, "expectedPendingQuoteId");
        List<Item> items = parseItems(body.get("items"));
        return new Submission(purpose, expectedRowVersion,
                expectedApprovedQuoteId, expectedPendingQuoteId, items);
    }

    static Decision decision(JsonNode body, boolean reject) {
        InputValues.object(body, reject ? Set.of("version", "reason") : Set.of("version"));
        int version = version(body, "version", "");
        String reason = reject ? InputValues.boundedText(body, "reason", 200) : null;
        return new Decision(version, reason);
    }

    static long pathId(String raw, String field) {
        if (raw == null || !raw.matches("[1-9][0-9]{0,18}")) {
            throw ApiException.invalid(FieldErrors.invalidFormat(
                    "/" + field, "必须为正整数字符串"));
        }
        try {
            return Long.parseLong(raw);
        } catch (NumberFormatException e) {
            throw ApiException.invalid(FieldErrors.outOfRange("/" + field, "ID超出范围"));
        }
    }

    private static Long nullableId(JsonNode body, String name) {
        String path = "/" + name;
        if (!body.has(name)) {
            throw ApiException.invalid(FieldErrors.required(path));
        }
        JsonNode node = body.get(name);
        if (node == null || node.isNull()) {
            return null;
        }
        if (!node.isString()) {
            throw ApiException.invalid(FieldErrors.invalidType(path, "必须为字符串形态的ID或 null"));
        }
        String value = node.stringValue();
        if (!value.matches("[1-9][0-9]{0,18}")) {
            throw ApiException.invalid(FieldErrors.invalidFormat(
                    path, "必须为无前导零的十进制正整数"));
        }
        try {
            return Long.parseLong(value);
        } catch (NumberFormatException e) {
            throw ApiException.invalid(FieldErrors.outOfRange(path, "超出支持的整数范围"));
        }
    }

    private static List<Item> parseItems(JsonNode nodes) {
        if (nodes == null) {
            throw ApiException.invalid(FieldErrors.required("/items"));
        }
        if (nodes.isNull()) {
            throw ApiException.invalid(FieldErrors.nullNotAllowed("/items"));
        }
        if (!nodes.isArray()) {
            throw ApiException.invalid(FieldErrors.invalidType("/items", "必须为数组"));
        }
        int size = nodes.size();
        if (size < 1 || size > MAX_ITEMS) {
            throw ApiException.invalid(FieldErrors.outOfRange(
                    "/items", "必须为 1—" + MAX_ITEMS + " 项"));
        }
        List<Item> items = new ArrayList<>(size);
        Set<String> lineKeys = new HashSet<>();
        Set<Long> serviceItemIds = new HashSet<>();
        for (int i = 0; i < size; i++) {
            String prefix = "/items/" + i;
            JsonNode node = nodes.get(i);
            if (node == null || !node.isObject()) {
                throw ApiException.invalid(FieldErrors.invalidType(prefix, "必须为对象"));
            }
            for (String field : node.propertyNames()) {
                if (!ITEM_FIELDS.contains(field)) {
                    throw ApiException.invalid(FieldErrors.unknownField(
                            prefix + "/" + field, "不接受的字段"));
                }
            }
            String lineKey = text(node, "lineKey", prefix);
            if (!lineKey.matches("[A-Za-z0-9][A-Za-z0-9_-]{0,63}")) {
                throw ApiException.invalid(FieldErrors.invalidFormat(
                        prefix + "/lineKey", "lineKey格式不合法"));
            }
            if (!lineKeys.add(lineKey.toLowerCase(Locale.ROOT))) {
                throw ApiException.invalid(FieldErrors.duplicate(
                        prefix + "/lineKey", "同一报价内 lineKey 不可重复"));
            }
            long serviceItemId = positiveId(node, "serviceItemId", prefix);
            if (!serviceItemIds.add(serviceItemId)) {
                throw ApiException.invalid(FieldErrors.duplicate(
                        prefix + "/serviceItemId", "同一报价内 serviceItemId 不可重复"));
            }
            int quantity = integer(node, "quantity", 1, 99, prefix);
            int catalogVersion = version(node, "catalogVersion", prefix);
            items.add(new Item(i, lineKey, serviceItemId, quantity, catalogVersion));
        }
        return List.copyOf(items);
    }

    private static String text(JsonNode node, String name, String prefix) {
        String path = prefix + "/" + name;
        JsonNode value = node.get(name);
        if (value == null) {
            throw ApiException.invalid(FieldErrors.required(path));
        }
        if (value.isNull()) {
            throw ApiException.invalid(FieldErrors.nullNotAllowed(path));
        }
        if (!value.isString()) {
            throw ApiException.invalid(FieldErrors.invalidType(path, "必须为字符串"));
        }
        return value.stringValue();
    }

    private static long positiveId(JsonNode node, String name, String prefix) {
        String path = prefix + "/" + name;
        String value = text(node, name, prefix);
        if (!value.matches("[1-9][0-9]{0,18}")) {
            throw ApiException.invalid(FieldErrors.invalidFormat(
                    path, "必须为无前导零的十进制正整数"));
        }
        try {
            return Long.parseLong(value);
        } catch (NumberFormatException e) {
            throw ApiException.invalid(FieldErrors.outOfRange(path, "超出支持的整数范围"));
        }
    }

    private static int integer(JsonNode node, String name, int min, int max, String prefix) {
        String path = prefix + "/" + name;
        JsonNode value = node.get(name);
        if (value == null) {
            throw ApiException.invalid(FieldErrors.required(path));
        }
        if (value.isNull()) {
            throw ApiException.invalid(FieldErrors.nullNotAllowed(path));
        }
        if (!value.isIntegralNumber()) {
            throw ApiException.invalid(FieldErrors.invalidType(path, "必须为整数"));
        }
        if (!value.canConvertToInt() || value.intValue() < min || value.intValue() > max) {
            throw ApiException.invalid(FieldErrors.outOfRange(
                    path, "必须为" + min + "—" + max));
        }
        return value.intValue();
    }

    private static int version(JsonNode node, String name, String prefix) {
        String path = prefix + "/" + name;
        String value = text(node, name, prefix);
        if (!value.matches("[1-9][0-9]{0,9}")) {
            throw ApiException.invalid(FieldErrors.invalidFormat(
                    path, "必须为无前导零的正整数字符串"));
        }
        try {
            return Integer.parseInt(value);
        } catch (NumberFormatException e) {
            throw ApiException.invalid(FieldErrors.outOfRange(path, "版本超出范围"));
        }
    }
}
