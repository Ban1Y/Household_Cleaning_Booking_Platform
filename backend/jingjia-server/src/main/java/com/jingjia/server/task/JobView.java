package com.jingjia.server.task;

public record JobView(
        String jobId,
        String type,
        String status,
        String createdAt,
        String updatedAt,
        int attempts,
        int retryGeneration,
        String nextRunAt,
        JobErrorView error,
        Object result,
        boolean resultStale,
        String staleReason) {
}
