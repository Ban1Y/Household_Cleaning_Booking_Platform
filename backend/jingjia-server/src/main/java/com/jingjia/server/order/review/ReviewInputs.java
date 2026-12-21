package com.jingjia.server.order.review;

import com.jingjia.common.error.ApiException;
import com.jingjia.common.error.FieldErrors;
import com.jingjia.server.web.InputValues;
import tools.jackson.databind.JsonNode;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** createReview 的严格请求体校验（规格 §6.8.1）。 */
final class ReviewInputs {

    private static final Set<String> FIELDS = Set.of("rating", "content", "tags", "anonymous");

    private ReviewInputs() {
    }

    record Input(int rating, String content, List<String> tags, boolean anonymous) {
    }

    static Input parse(JsonNode body) {
        InputValues.object(body, FIELDS);
        int rating = InputValues.integer(body, "rating", 1, 5);
        String content = parseContent(body);
        List<String> tags = parseTags(body);
        boolean anonymous = parseAnonymous(body);
        return new Input(rating, content, tags, anonymous);
    }

    private static String parseContent(JsonNode body) {
        if (!body.has("content")) {
            return null;
        }
        JsonNode node = body.get("content");
        if (node == null || node.isNull()) {
            return null;
        }
        if (!node.isString()) {
            throw ApiException.invalid(FieldErrors.invalidType("/content", "必须为字符串"));
        }
        String stripped = node.stringValue().strip();
        if (stripped.codePointCount(0, stripped.length()) > 1000) {
            throw ApiException.invalid(FieldErrors.outOfRange(
                    "/content", "长度必须为 0—1000"));
        }
        return stripped.isEmpty() ? null : stripped;
    }

    private static List<String> parseTags(JsonNode body) {
        if (!body.has("tags")) {
            return List.of();
        }
        JsonNode array = body.get("tags");
        if (array == null || array.isNull()) {
            return List.of();
        }
        if (!array.isArray()) {
            throw ApiException.invalid(FieldErrors.invalidType("/tags", "必须为数组"));
        }
        int size = array.size();
        if (size > 5) {
            throw ApiException.invalid(FieldErrors.outOfRange("/tags", "标签数量必须为 0—5"));
        }
        List<String> tags = new ArrayList<>(size);
        Set<String> seen = new HashSet<>();
        for (int i = 0; i < size; i++) {
            String path = "/tags/" + i;
            JsonNode node = array.get(i);
            if (node == null || !node.isString()) {
                throw ApiException.invalid(FieldErrors.invalidType(path, "必须为字符串"));
            }
            String tag = node.stringValue().strip();
            int length = tag.codePointCount(0, tag.length());
            if (length < 1 || length > 16) {
                throw ApiException.invalid(FieldErrors.outOfRange(
                        path, "标签长度必须为 1—16"));
            }
            if (!seen.add(tag)) {
                throw ApiException.invalid(FieldErrors.duplicate(path, "标签不可重复"));
            }
            tags.add(tag);
        }
        return List.copyOf(tags);
    }

    private static boolean parseAnonymous(JsonNode body) {
        if (!body.has("anonymous")) {
            return false;
        }
        JsonNode node = body.get("anonymous");
        if (node == null || node.isNull()) {
            throw ApiException.invalid(FieldErrors.nullNotAllowed("/anonymous"));
        }
        if (!node.isBoolean()) {
            throw ApiException.invalid(FieldErrors.invalidType("/anonymous", "必须为布尔值"));
        }
        return node.booleanValue();
    }
}
