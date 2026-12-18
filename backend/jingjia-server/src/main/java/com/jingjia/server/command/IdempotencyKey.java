package com.jingjia.server.command;

import com.jingjia.common.error.ApiException;
import com.jingjia.common.error.FieldErrors;

import java.util.Objects;
import java.util.regex.Pattern;

/**
 * 幂等键：已经过校验、可以拿去当坐标用的键。
 *
 * <p>格式按净家规格 §3.4：{@code ^[A-Za-z0-9_-]{8,64}$}，与 {@code t_idempotency.idempotency_key}
 * 的 {@code VARCHAR(64)} 对齐。
 *
 * <p>口径：
 * <ul>
 *   <li>缺失 → 400 {@code INVALID_ARGUMENT}，字段级子码 {@code REQUIRED}；</li>
 *   <li>格式非法 → 400 {@code INVALID_ARGUMENT}，字段级子码 {@code INVALID_FORMAT}。</li>
 * </ul>
 * 字段路径固定为 {@code /headers/Idempotency-Key}。
 */
public record IdempotencyKey(String value) {

    /** 请求头名字。 */
    public static final String HEADER_NAME = "Idempotency-Key";

    /** 规格 §3.4：{@code ^[A-Za-z0-9_-]{8,64}$}。不做 trim。 */
    private static final Pattern FORMAT = Pattern.compile("^[A-Za-z0-9_-]{8,64}$");

    public IdempotencyKey {
        Objects.requireNonNull(value, "value");
    }

    /**
     * 解析并校验请求头里的键。
     *
     * @param raw 请求头的原始值，可以为 null（表示客户端没有携带）
     * @return 合法的键
     * @throws ApiException 缺失（{@code REQUIRED}）或格式非法（{@code INVALID_FORMAT}）
     */
    public static IdempotencyKey parse(String raw) {
        String path = FieldErrors.headerPath(HEADER_NAME);

        if (raw == null || raw.isEmpty()) {
            throw ApiException.invalid("请求头不合法",
                    FieldErrors.required(path, "该操作必须携带幂等键"));
        }
        if (!FORMAT.matcher(raw).matches()) {
            throw ApiException.invalid("请求头不合法",
                    FieldErrors.invalidFormat(path,
                            "幂等键须为 8 至 64 个字符，只允许字母、数字、下划线 _ 与连字符 -"));
        }
        return new IdempotencyKey(raw);
    }

    @Override
    public String toString() {
        return value;
    }
}
