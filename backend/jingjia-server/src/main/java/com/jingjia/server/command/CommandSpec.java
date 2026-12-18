package com.jingjia.server.command;

import java.util.Objects;

/**
 * 一条命令的「身份」：幂等作用域里的服务端命令名 {@code operationId}，
 * 加上用于计算请求摘要的 HTTP 方法与路径。
 *
 * <p>幂等唯一键为 {@code (actor_id, operation, idempotency_key)}；
 * 摘要按规格 §3.4 为 {@code SHA-256(method + path + canonicalJson(body))}。
 * 路径取实际请求路径（含具名资源 ID），因此同一 key 用于不同订单/项目时摘要不同，返回 409。
 */
public record CommandSpec(String operationId, String method, String path) {

    public CommandSpec {
        Objects.requireNonNull(operationId, "operationId");
        Objects.requireNonNull(method, "method");
        Objects.requireNonNull(path, "path");
        if (operationId.isBlank()) {
            throw new IllegalArgumentException("operationId 不能为空白");
        }
        if (method.isBlank()) {
            throw new IllegalArgumentException("method 不能为空白");
        }
        if (path.isBlank() || !path.startsWith("/")) {
            throw new IllegalArgumentException("path 必须以 / 开头");
        }
        method = method.toUpperCase(java.util.Locale.ROOT);
    }

    /** 非订单资源写命令（例如 {@code createHouse}）。 */
    public static CommandSpec of(String operationId, String method, String path) {
        return new CommandSpec(operationId, method, path);
    }

    /** 订单类命令：仅作为语义标记（净家 {@code keep_until} 恒为空，不设置过期清理）。 */
    public CommandSpec orderLinked() {
        return this;
    }
}
