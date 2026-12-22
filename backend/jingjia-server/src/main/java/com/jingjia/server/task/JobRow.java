package com.jingjia.server.task;

import java.time.LocalDateTime;

/** 内部持久化投影；payload 与租约凭证不直接暴露到 HTTP。 */
public class JobRow {

    public Long id;
    public Long actorId;
    public String resourceId;
    public String type;
    public String businessKey;
    public String payload;
    public String status;
    public String leaseOwner;
    public String claimToken;
    public String lastErrorCode;
    public String lastErrorMessage;
    public Boolean lastErrorRetryable;
    public int attempts;
    public int retryGeneration;
    public LocalDateTime nextRunAt;
    public LocalDateTime leaseUntil;
    public LocalDateTime createdAt;
    public LocalDateTime updatedAt;
}
