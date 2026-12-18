package com.jingjia.server.command;

/**
 * 重放前的可见性复核：「这份老结果指向的那个东西，现在对这位 actor 还够得着吗」。
 *
 * <p>只在命中重放时执行；只查存在与归属，不检查状态、版本、过期等动态业务条件。
 * 返回 false → 执行器抛 404 RESOURCE_NOT_FOUND 且不返回旧 data。
 *
 * <p>{@code resourceId} 取自幂等记录的 {@code resource_id} 列（VARCHAR(64)），可能为 null；
 * 实现方需显式处理 null 分支。
 */
@FunctionalInterface
public interface ReplayVisibility {

    /**
     * @param actorId    当前身份（取自安全上下文）
     * @param resourceId 幂等记录里的业务主键，可能为 null
     * @return true = 仍可见，放行重放；false = 已不可见
     */
    boolean isVisibleTo(long actorId, String resourceId);
}
