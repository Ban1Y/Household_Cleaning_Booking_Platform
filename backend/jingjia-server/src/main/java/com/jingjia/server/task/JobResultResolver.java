package com.jingjia.server.task;

/** 各任务类型的结果与过期状态解析；无对应解析器时 result 为 null。 */
public interface JobResultResolver {

    boolean supports(String type);

    Result resolve(JobRow row);

    record Result(Object result, boolean resultStale, String staleReason) {
    }
}
