package com.jingjia.server.order.booking;

import com.jingjia.common.error.ApiException;
import com.jingjia.common.error.FieldError;
import com.jingjia.common.error.FieldErrors;
import com.jingjia.server.web.InputValues;
import tools.jackson.databind.JsonNode;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** createOrder 的严格请求体校验（规格 §6.6.1）。 */
final class CreateOrderInputs {

    private static final Set<String> FIELDS = Set.of(
            "houseId", "cleanerId", "serviceStart", "items", "address", "description", "aiParseId");
    private static final Set<String> ITEM_FIELDS = Set.of("serviceItemId", "quantity", "catalogVersion");
    private static final int MAX_ITEMS = 20;

    private CreateOrderInputs() {
    }

    record Item(int index, long serviceItemId, int quantity, int catalogVersion) {
    }

    record Input(long houseId, long cleanerId, Instant serviceStart, List<Item> items,
                 String address, String description, Long aiParseId) {
    }

    static Input parse(JsonNode body) {
        InputValues.object(body, FIELDS);
        long houseId = requiredId(body, "houseId");
        long cleanerId = requiredId(body, "cleanerId");
        LocalDateTime serviceStartUtc = InputValues.time(body, "serviceStart");
        List<Item> items = parseItems(body.get("items"));
        String address = InputValues.boundedText(body, "address", 500);
        String description = parseDescription(body);
        Long aiParseId = parseAiParseId(body);
        return new Input(houseId, cleanerId,
                serviceStartUtc.toInstant(ZoneOffset.UTC),
                items, address, description, aiParseId);
    }

    private static long requiredId(JsonNode body, String field) {
        String path = "/" + field;
        JsonNode node = InputValues.required(body, field);
        if (!node.isString()) {
            throw ApiException.invalid(FieldErrors.invalidType(path, "必须为字符串形态的ID"));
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

    private static List<Item> parseItems(JsonNode itemsNode) {
        if (itemsNode == null || itemsNode.isNull()) {
            if (itemsNode == null) {
                throw ApiException.invalid(FieldErrors.required("/items"));
            }
            throw ApiException.invalid(FieldErrors.nullNotAllowed("/items"));
        }
        if (!itemsNode.isArray()) {
            throw ApiException.invalid(FieldErrors.invalidType("/items", "必须为数组"));
        }
        int size = itemsNode.size();
        if (size < 1 || size > MAX_ITEMS) {
            throw ApiException.invalid(FieldErrors.outOfRange("/items", "必须为 1—" + MAX_ITEMS + " 项"));
        }
        List<Item> items = new ArrayList<>(size);
        Set<Long> seen = new HashSet<>();
        for (int i = 0; i < size; i++) {
            String prefix = "/items/" + i;
            JsonNode node = itemsNode.get(i);
            if (node == null || !node.isObject()) {
                throw ApiException.invalid(FieldErrors.invalidType(prefix, "必须为对象"));
            }
            long serviceItemId;
            int quantity;
            int catalogVersion;
            try {
                InputValues.object(node, ITEM_FIELDS);
                String rawItemId = InputValues.text(node, "serviceItemId");
                serviceItemId = parseId(rawItemId);
                quantity = InputValues.integer(node, "quantity", 1, 99);
                catalogVersion = InputValues.version(node, "catalogVersion");
            } catch (ApiException e) {
                throw withPrefix(e, prefix);
            }
            if (!seen.add(serviceItemId)) {
                throw ApiException.invalid(FieldErrors.duplicate(
                        prefix + "/serviceItemId", "同一保洁项目不得重复提交"));
            }
            items.add(new Item(i, serviceItemId, quantity, catalogVersion));
        }
        return List.copyOf(items);
    }

    private static long parseId(String value) {
        if (value == null || !value.matches("[1-9][0-9]{0,18}")) {
            throw ApiException.invalid(FieldErrors.invalidFormat(
                    "/serviceItemId", "必须为无前导零的十进制正整数"));
        }
        try {
            return Long.parseLong(value);
        } catch (NumberFormatException e) {
            throw ApiException.invalid(FieldErrors.outOfRange("/serviceItemId", "超出支持的整数范围"));
        }
    }

    private static String parseDescription(JsonNode body) {
        if (!body.has("description")) {
            return null;
        }
        JsonNode node = body.get("description");
        if (node == null || node.isNull()) {
            return null;
        }
        if (!node.isString()) {
            throw ApiException.invalid(FieldErrors.invalidType("/description", "必须为字符串"));
        }
        String value = node.stringValue();
        if (value.codePointCount(0, value.length()) > 2000) {
            throw ApiException.invalid(FieldErrors.outOfRange("/description", "长度必须为 0—2000"));
        }
        return value;
    }

    private static Long parseAiParseId(JsonNode body) {
        if (!body.has("aiParseId")) {
            return null;
        }
        JsonNode node = body.get("aiParseId");
        if (node == null || node.isNull()) {
            return null;
        }
        if (!node.isString()) {
            throw ApiException.invalid(FieldErrors.invalidType("/aiParseId", "必须为字符串形态的ID"));
        }
        String value = node.stringValue();
        if (!value.matches("[1-9][0-9]{0,18}")) {
            throw ApiException.invalid(FieldErrors.invalidFormat(
                    "/aiParseId", "必须为无前导零的十进制正整数"));
        }
        try {
            return Long.parseLong(value);
        } catch (NumberFormatException e) {
            throw ApiException.invalid(FieldErrors.outOfRange("/aiParseId", "超出支持的整数范围"));
        }
    }

    private static ApiException withPrefix(ApiException source, String prefix) {
        ApiException nested = ApiException.of(source.errorCode(), source.getMessage());
        for (FieldError field : source.fieldErrors()) {
            nested.field(new FieldError(prefix + field.field(), field.code(), field.message()));
        }
        return nested;
    }
}
