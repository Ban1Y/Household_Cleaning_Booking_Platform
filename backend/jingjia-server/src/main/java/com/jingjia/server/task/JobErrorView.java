package com.jingjia.server.task;

public record JobErrorView(String code, String message, Boolean retryable) {
}
