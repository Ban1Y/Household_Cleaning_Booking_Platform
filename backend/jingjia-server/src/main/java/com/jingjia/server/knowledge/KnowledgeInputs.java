package com.jingjia.server.knowledge;

import com.jingjia.common.error.ApiException;
import com.jingjia.common.error.ErrorCode;
import com.jingjia.common.error.FieldErrors;
import org.springframework.util.MultiValueMap;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

public final class KnowledgeInputs {

    public static final Set<String> UPLOAD_PARTS = Set.of(
            "file", "title", "documentKey", "topicTags", "source");
    private static final Set<String> CONTENT_TYPES = Set.of(
            "application/pdf", "text/plain", "text/markdown");

    private KnowledgeInputs() {
    }

    public static String title(String raw) {
        if (raw == null) {
            throw ApiException.invalid(FieldErrors.required("/title"));
        }
        String value = raw.strip();
        if (value.codePoints().anyMatch(Character::isISOControl)) {
            throw ApiException.invalid(FieldErrors.invalidFormat("/title", "标题不得含控制字符"));
        }
        int length = value.codePointCount(0, value.length());
        if (length < 1 || length > 200) {
            throw ApiException.invalid(FieldErrors.outOfRange("/title", "标题长度必须为1—200"));
        }
        return value;
    }

    public static String documentKey(String raw) {
        if (raw == null) {
            return null;
        }
        if (!raw.matches("^[a-z0-9][a-z0-9-]{2,63}$")) {
            throw ApiException.invalid(FieldErrors.invalidFormat(
                    "/documentKey", "资料标识须为3—64位小写字母、数字或连字符且以字母数字开头"));
        }
        return raw;
    }

    public static List<String> topicTags(String raw) {
        if (raw == null) {
            return List.of("GENERIC");
        }
        String[] parts = raw.split(",", -1);
        if (parts.length < 1 || parts.length > 20) {
            throw ApiException.invalid(FieldErrors.outOfRange(
                    "/topicTags", "标签数量须为1—20个"));
        }
        List<String> tags = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (String part : parts) {
            String tag = part.strip().toUpperCase(Locale.ROOT);
            if (!tag.matches("^[A-Z0-9_]{2,32}$")) {
                throw ApiException.invalid(FieldErrors.invalidFormat(
                        "/topicTags", "标签须匹配 ^[A-Z0-9_]{2,32}$"));
            }
            if (!seen.add(tag)) {
                throw ApiException.invalid(FieldErrors.duplicate("/topicTags", "标签不可重复"));
            }
            tags.add(tag);
        }
        if (tags.isEmpty() || tags.size() > 20) {
            throw ApiException.invalid(FieldErrors.outOfRange(
                    "/topicTags", "标签数量须为1—20个"));
        }
        return List.copyOf(tags);
    }

    public static String normalizedTags(List<String> tags) {
        return String.join(",", tags);
    }

    public static String source(String raw) {
        if (raw == null) {
            return null;
        }
        String value = raw.strip();
        if (value.codePoints().anyMatch(Character::isISOControl)) {
            throw ApiException.invalid(FieldErrors.invalidFormat("/source", "来源不得含控制字符"));
        }
        if (value.codePointCount(0, value.length()) > 200) {
            throw ApiException.invalid(FieldErrors.outOfRange("/source", "来源长度不能超过200"));
        }
        return value.isEmpty() ? null : value;
    }

    public static String fileName(String raw) {
        if (raw == null) {
            throw ApiException.invalid(FieldErrors.invalidFormat("/file", "缺少原始文件名"));
        }
        String value = raw.strip();
        if (value.isEmpty() || value.contains("/") || value.contains("\\")
                || value.contains("\0") || ".".equals(value) || "..".equals(value)
                || value.codePoints().anyMatch(Character::isISOControl)) {
            throw ApiException.invalid(FieldErrors.invalidFormat("/file", "文件名不合法"));
        }
        if (value.codePointCount(0, value.length()) > 255) {
            throw ApiException.invalid(FieldErrors.outOfRange("/file", "文件名长度不能超过255"));
        }
        return value;
    }

    public static String contentType(String raw) {
        String value = raw == null
                ? ""
                : raw.split(";", 2)[0].strip().toLowerCase(Locale.ROOT);
        if (!CONTENT_TYPES.contains(value)) {
            throw ApiException.of(ErrorCode.UNSUPPORTED_MEDIA_TYPE,
                    "知识文件仅支持 application/pdf、text/plain、text/markdown");
        }
        return value;
    }

    public static void rejectQuery(MultiValueMap<String, String> query) {
        if (query == null || query.isEmpty()) {
            return;
        }
        for (var entry : query.entrySet()) {
            throw ApiException.invalid(FieldErrors.notAllowed(
                    "/" + entry.getKey(), "本接口不接受查询参数或重复参数"));
        }
    }

    public static int page(String raw, String field, int fallback, int max) {
        if (raw == null) {
            return fallback;
        }
        if (!raw.matches("[1-9][0-9]{0,8}")) {
            throw ApiException.invalid(FieldErrors.outOfRange(
                    "/" + field, "分页参数超出范围"));
        }
        int value;
        try {
            value = Integer.parseInt(raw);
        } catch (NumberFormatException e) {
            throw ApiException.invalid(FieldErrors.outOfRange("/" + field, "分页参数超出范围"));
        }
        if (value > max) {
            throw ApiException.invalid(FieldErrors.outOfRange("/" + field, "分页参数超出范围"));
        }
        return value;
    }

    public static String topicTag(String raw) {
        if (raw == null) {
            return null;
        }
        String tag = raw.strip().toUpperCase(Locale.ROOT);
        if (!tag.matches("^[A-Z0-9_]{2,32}$")) {
            throw ApiException.invalid(FieldErrors.invalidFormat(
                    "/topicTag", "标签须匹配 ^[A-Z0-9_]{2,32}$"));
        }
        return tag;
    }

    public static long id(String value, String field) {
        if (value == null || !value.matches("[1-9][0-9]{0,18}")) {
            throw ApiException.invalid(FieldErrors.invalidFormat(
                    "/" + field, "必须为无前导零的十进制正整数"));
        }
        try {
            return Long.parseLong(value);
        } catch (NumberFormatException e) {
            throw ApiException.invalid(FieldErrors.outOfRange(
                    "/" + field, "超出支持的整数范围"));
        }
    }
}
