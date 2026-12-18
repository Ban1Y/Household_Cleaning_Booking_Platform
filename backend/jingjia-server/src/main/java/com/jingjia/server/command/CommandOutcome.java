package com.jingjia.server.command;

/**
 * 业务动作跑完之后交回来的结果：状态码 + Location + data + 业务主键。
 *
 * @param <T> data 的类型（会先转成 JSON 树再存库）
 */
public record CommandOutcome<T>(int httpStatus, String location, T data, String resourceId) {

    /** 创建成功：201 + 相对 Location（例如 {@code /api/v1/houses/101}）。 */
    public static <T> CommandOutcome<T> created(String location, T data, String resourceId) {
        return new CommandOutcome<>(201, location, data, resourceId);
    }

    /** 普通命令成功：200，无 Location。 */
    public static <T> CommandOutcome<T> ok(T data, String resourceId) {
        return new CommandOutcome<>(200, null, data, resourceId);
    }

    /** 普通命令成功，且没有单独的业务主键。 */
    public static <T> CommandOutcome<T> ok(T data) {
        return new CommandOutcome<>(200, null, data, null);
    }
}
