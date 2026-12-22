package com.jingjia.server.ai;

import com.jingjia.common.error.ApiException;
import com.jingjia.common.error.ErrorCode;
import org.springframework.stereotype.Component;

import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.Map;

/** 按 actor + 场景的进程内 60 秒滑动窗口限流。 */
@Component
public class AiRateLimiter {

    private static final long WINDOW_MS = 60_000L;
    private static final int MAX_ENTRIES = 100_000;

    private final Map<String, ArrayDeque<Long>> windows = new HashMap<>();

    public void acquire(long actorId, String scene, int limitPerMinute) {
        if (scene == null || scene.isBlank()) {
            throw new IllegalArgumentException("scene required");
        }
        if (limitPerMinute < 1) {
            throw new IllegalArgumentException("limitPerMinute must be positive");
        }
        long now = System.currentTimeMillis();
        String key = scene + ":" + actorId;
        synchronized (windows) {
            if (windows.size() >= MAX_ENTRIES && !windows.containsKey(key)) {
                windows.entrySet().removeIf(e -> e.getValue().isEmpty());
                if (windows.size() >= MAX_ENTRIES) {
                    throw ApiException.of(ErrorCode.AI_QUEUE_FULL);
                }
            }
            ArrayDeque<Long> timestamps = windows.computeIfAbsent(key, k -> new ArrayDeque<>());
            long cutoff = now - WINDOW_MS;
            while (!timestamps.isEmpty() && timestamps.peekFirst() <= cutoff) {
                timestamps.pollFirst();
            }
            if (timestamps.size() >= limitPerMinute) {
                throw ApiException.of(ErrorCode.RATE_LIMITED);
            }
            timestamps.addLast(now);
        }
    }
}
