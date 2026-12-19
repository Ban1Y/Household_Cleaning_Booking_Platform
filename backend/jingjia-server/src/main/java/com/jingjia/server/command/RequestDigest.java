package com.jingjia.server.command;

import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Map;
import java.util.TreeMap;

/**
 * 请求摘要：把「这一次意图」压成 64 位十六进制 SHA-256。
 *
 * <p>按净家规格 §3.4：
 * <ul>
 *   <li>JSON 命令：{@code SHA-256(method + path + canonicalJson(body))}；</li>
 *   <li>multipart 命令：{@code SHA-256(method + path + SHA-256(canonical(body)))}，
 *       其中 body 是「规范化表单字段 + 文件字节 SHA-256」构成的内容对象。</li>
 * </ul>
 *
 * <p>规范化规则：对象键按 Unicode 码点升序、无多余空白、数组保序、禁止浮点数
 * （金额/ID/版本必须用字符串承载）。字节形态由本类写死，保证跨 Jackson 版本稳定。
 *
 * <p>认证 token、requestId、幂等键自身都不进摘要。
 */
@Component
public class RequestDigest {

    private final ObjectMapper objectMapper;

    public RequestDigest(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    /** JSON 命令摘要：{@code SHA-256(method + path + canonicalJson(body))}。 */
    public String compute(CommandSpec spec, Object body) {
        return sha256Hex(spec.method() + spec.path() + canonicalJson(body));
    }

    /**
     * 带内容哈希的摘要（multipart / 特定接口）：{@code SHA-256(method + path + SHA-256(canonical(content)))}。
     */
    public String computeWithContentHash(CommandSpec spec, Object content) {
        return sha256Hex(spec.method() + spec.path() + sha256Hex(canonicalJson(content)));
    }

    /** 对任意内容对象取规范 JSON 的 SHA-256 十六进制小写（报价 contentHash 等固定契约）。 */
    public String contentHash(Object content) {
        return sha256Hex(canonicalJson(content));
    }

    /** 规范 JSON 文本（对象键按码点升序、无多余空白）。 */
    public String canonicalJson(Object body) {
        if (body == null) {
            return "null";
        }
        if (body instanceof JsonNode node) {
            return node(node);
        }
        return node(objectMapper.valueToTree(body));
    }

    // ------------------------------------------------------------------ 片段

    /** 语义树 → 规范 JSON 文本。递归。 */
    private static String node(JsonNode node) {
        if (node == null || node.isNull() || node.isMissingNode()) {
            return "null";
        }
        if (node.isObject()) {
            Map<String, String> sorted = new TreeMap<>(RequestDigest::compareByCodePoint);
            for (Map.Entry<String, JsonNode> e : node.properties()) {
                sorted.put(e.getKey(), node(e.getValue()));
            }
            StringBuilder out = new StringBuilder();
            out.append('{');
            boolean first = true;
            for (Map.Entry<String, String> e : sorted.entrySet()) {
                if (!first) {
                    out.append(',');
                }
                first = false;
                out.append(jsonString(e.getKey())).append(':').append(e.getValue());
            }
            return out.append('}').toString();
        }
        if (node.isArray()) {
            StringBuilder out = new StringBuilder();
            out.append('[');
            boolean first = true;
            for (JsonNode child : node) {
                if (!first) {
                    out.append(',');
                }
                first = false;
                out.append(node(child));
            }
            return out.append(']').toString();
        }
        if (node.isString()) {
            return jsonString(node.stringValue());
        }
        if (node.isIntegralNumber()) {
            return node.bigIntegerValue().toString();
        }
        if (node.isFloatingPointNumber()) {
            throw new IllegalStateException(
                    "摘要树里出现了浮点数：" + node + "。金额、ID、版本必须用字符串承载");
        }
        if (node.isBoolean()) {
            return node.booleanValue() ? "true" : "false";
        }
        throw new IllegalStateException("摘要树出现不支持的节点类型：" + node.getNodeType());
    }

    /** JSON 字符串字面量。只转义 JSON 规范必须转义的字符，非 ASCII 原样保留。 */
    static String jsonString(String value) {
        StringBuilder out = new StringBuilder(value.length() + 2);
        out.append('"');
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            switch (c) {
                case '"' -> out.append("\\\"");
                case '\\' -> out.append("\\\\");
                case '\b' -> out.append("\\b");
                case '\f' -> out.append("\\f");
                case '\n' -> out.append("\\n");
                case '\r' -> out.append("\\r");
                case '\t' -> out.append("\\t");
                default -> {
                    if (c < 0x20) {
                        out.append(String.format("\\u%04x", (int) c));
                    } else {
                        out.append(c);
                    }
                }
            }
        }
        return out.append('"').toString();
    }

    /** 按 Unicode 码点比较，而不是按 UTF-16 code unit。 */
    static int compareByCodePoint(String a, String b) {
        int i = 0;
        int j = 0;
        while (i < a.length() && j < b.length()) {
            int ca = a.codePointAt(i);
            int cb = b.codePointAt(j);
            if (ca != cb) {
                return Integer.compare(ca, cb);
            }
            i += Character.charCount(ca);
            j += Character.charCount(cb);
        }
        return Integer.compare(a.length() - i, b.length() - j);
    }

    private static String sha256Hex(String text) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(md.digest(text.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("运行环境缺少 SHA-256", e);
        }
    }
}
