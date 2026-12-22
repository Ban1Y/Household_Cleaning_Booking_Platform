package com.jingjia.server.task;

import com.jingjia.common.error.ApiException;
import com.jingjia.common.error.ErrorCode;
import jakarta.annotation.PreDestroy;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Configuration;
import org.springframework.lang.Nullable;
import org.springframework.scheduling.annotation.Scheduled;

import java.util.List;
import java.util.Set;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.Executors;
import java.util.concurrent.Semaphore;
import java.util.concurrent.SynchronousQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/** 无处理器时不领取；先占本地容量再领取，提交拒绝时释放租约进入退避。 */
@Configuration
@EnableConfigurationProperties(TaskProperties.class)
public class JobDispatcher {

    private static final List<String> JOB_TYPES = List.of("KNOWLEDGE_INDEX", "QUOTE_ANALYSIS");

    private final JobService jobs;
    private final TaskProperties properties;
    private final List<JobHandler> handlers;
    private final Semaphore slots;
    private final ThreadPoolExecutor executor;
    private final ScheduledExecutorService heartbeats;
    private final AtomicBoolean scanning = new AtomicBoolean();

    public JobDispatcher(JobService jobs, TaskProperties properties,
                         @Nullable List<JobHandler> handlers) {
        this.jobs = jobs;
        this.properties = properties;
        this.handlers = handlers == null ? List.of() : List.copyOf(handlers);
        for (String type : JOB_TYPES) {
            long count = this.handlers.stream().filter(h -> h.supports(type)).count();
            if (count > 1) {
                throw new IllegalArgumentException("Duplicate task handler for " + type);
            }
        }
        this.slots = new Semaphore(properties.workers() + properties.queueCapacity());
        BlockingQueue<Runnable> queue = properties.queueCapacity() == 0
                ? new SynchronousQueue<>()
                : new ArrayBlockingQueue<>(properties.queueCapacity());
        this.executor = new ThreadPoolExecutor(
                properties.workers(),
                properties.workers(),
                0L,
                TimeUnit.MILLISECONDS,
                queue,
                Thread.ofPlatform().name("jingjia-jobs-", 0).factory(),
                new ThreadPoolExecutor.AbortPolicy());
        this.heartbeats = Executors.newSingleThreadScheduledExecutor(
                Thread.ofPlatform().name("jingjia-lease-", 0).factory());
    }

    @Scheduled(
            fixedDelayString = "${jingjia.tasks.job-poll-interval:2s}",
            initialDelayString = "${jingjia.tasks.job-poll-initial-delay:2s}")
    public void scan() {
        if (!properties.enabled() || !scanning.compareAndSet(false, true)) {
            return;
        }
        try {
            for (String type : JOB_TYPES) {
                JobHandler handler = handlers.stream()
                        .filter(h -> h.supports(type))
                        .findFirst()
                        .orElse(null);
                if (handler == null) {
                    continue;
                }
                for (int i = 0; i < properties.workers() + properties.queueCapacity(); i++) {
                    if (!slots.tryAcquire()) {
                        return;
                    }
                    JobLease lease;
                    try {
                        lease = jobs.claim(type, properties.workerName());
                    } catch (RuntimeException e) {
                        slots.release();
                        throw e;
                    }
                    if (lease == null) {
                        slots.release();
                        break;
                    }
                    try {
                        executor.execute(() -> run(handler, lease));
                    } catch (RejectedExecutionException e) {
                        slots.release();
                        jobs.fail(lease, ErrorCode.AI_QUEUE_FULL, true);
                        return;
                    }
                }
            }
        } finally {
            scanning.set(false);
        }
    }

    private void run(JobHandler handler, JobLease lease) {
        ScheduledFuture<?> heartbeat = null;
        try {
            JobRow job = jobs.beforeExecution(lease);
            heartbeat = heartbeats.scheduleWithFixedDelay(() -> {
                try {
                    jobs.renew(lease);
                } catch (RuntimeException ignored) {
                    // 到期后发布仍会被 fencing 拒绝
                }
            }, properties.heartbeat().toMillis(), properties.heartbeat().toMillis(),
                    TimeUnit.MILLISECONDS);
            var result = handler.prepare(lease, job);
            jobs.complete(lease, result);
        } catch (JobService.StaleLeaseException ignored) {
            // 新领取者负责，旧工作者不能改写新领取者的状态
        } catch (ApiException e) {
            jobs.fail(lease, e.errorCode(), e.errorCode().retryable());
        } catch (Exception e) {
            jobs.fail(lease, ErrorCode.INTERNAL_ERROR, false);
        } finally {
            if (heartbeat != null) {
                heartbeat.cancel(false);
            }
            slots.release();
        }
    }

    public int availableCapacity() {
        return slots.availablePermits();
    }

    @PreDestroy
    public void close() {
        executor.shutdownNow();
        heartbeats.shutdownNow();
    }
}
