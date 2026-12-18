package com.jingjia.server.command;

/**
 * 命令的业务动作——只在幂等键未见过的路上执行，且与幂等登记、响应回填同处一笔事务。
 *
 * <p>动态业务检查与业务写入放在这里；失败抛 {@code ApiException}，整笔事务回滚，
 * 幂等占位行一起消失（契约：失败不缓存，可用同键重试）。
 */
@FunctionalInterface
public interface CommandAction<T> {

    /** 执行。同一笔事务内、登记幂等键之后调用。 */
    CommandOutcome<T> run();
}
