package com.jingjia.server.ai;

import com.jingjia.common.error.ApiException;
import com.jingjia.common.error.ErrorCode;
import jakarta.annotation.PreDestroy;
import org.springframework.stereotype.Component;

import java.util.concurrent.Callable;
import java.util.concurrent.Future;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.Semaphore;
import java.util.concurrent.SynchronousQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/** 全局 AI 并发准入池：满载立即 429 AI_QUEUE_FULL，不无限排队。 */
@Component
public class AiAdmission implements AutoCloseable {

    private final Semaphore slots;
    private final ThreadPoolExecutor executor;

    public AiAdmission(BookingAiProperties properties) {
        int concurrency = properties.concurrency();
        this.slots = new Semaphore(concurrency, true);
        this.executor = new ThreadPoolExecutor(
                concurrency,
                concurrency,
                0L,
                TimeUnit.MILLISECONDS,
                new SynchronousQueue<>(),
                Thread.ofPlatform().name("jingjia-ai-", 0).factory(),
                new ThreadPoolExecutor.AbortPolicy());
    }

    public Permit acquire() {
        if (!slots.tryAcquire()) {
            throw ApiException.of(ErrorCode.AI_QUEUE_FULL);
        }
        return new Permit();
    }

    public int availableSlots() {
        return slots.availablePermits();
    }

    public final class Permit implements AutoCloseable {

        private final AtomicBoolean released = new AtomicBoolean();

        public <T> Future<T> submit(Callable<T> task) {
            try {
                return executor.submit(task);
            } catch (RejectedExecutionException e) {
                close();
                throw ApiException.of(ErrorCode.AI_QUEUE_FULL);
            }
        }

        @Override
        public void close() {
            if (released.compareAndSet(false, true)) {
                slots.release();
            }
        }
    }

    @PreDestroy
    @Override
    public void close() {
        executor.shutdownNow();
    }
}
